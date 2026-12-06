package org.cvepath.experiment.modules.integration.mina.route;

import java.io.ObjectInput;
import java.io.ObjectInputStream;
import java.io.ObjectInputFilter;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.ExchangeHelper;
import org.apache.mina.core.buffer.IoBuffer;
import org.cvepath.experiment.modules.integration.mina.service.LegacyMinaMessageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Camel-маршрут устаревшего TCP-канала приёма событий архива.
 *
 * <p>URI: {@code mina:tcp://127.0.0.1:19073?sync=false&allowDefaultCodec=false&codec=#legacyMinaFrameCodec}</p>
 *
 * <p>{@code allowDefaultCodec=false} отключает встроенный
 * {@code ObjectSerializationCodecFactory} компонента camel-mina, который
 * десериализовал бы Java-объекты ещё до маршрута. Кастомный codec
 * {@code #legacyMinaFrameCodec} выполняет только фреймирование байтов,
 * поэтому в маршрут попадает необработанный {@link IoBuffer}.</p>
 *
 * <p>Десериализация выполняется в маршруте через штатный механизм Camel
 * TypeConverter: {@code getBody(ObjectInput.class)} разрешается в
 * {@code MinaConverter.toObjectInput(IoBuffer)} из camel-mina-4.10.7,
 * после чего вызывается {@code readObject()}.</p>
 */
public class LegacyMinaRoute extends RouteBuilder {

    /** TCP-адрес listener-а: только loopback, отдельный порт лабораторного канала. */
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 19073;

    /** URI endpoint-а Camel MINA. */
    public static final String ENDPOINT_URI = "mina:tcp://" + HOST + ":" + PORT
            + "?sync=false&allowDefaultCodec=false&codec=#legacyMinaFrameCodec";

    public static final String ROUTE_ID = "legacy-mina-wire";
    public static final String CODEC_REF = "#legacyMinaFrameCodec";

    private static final Logger LOG = LoggerFactory.getLogger(LegacyMinaRoute.class);

    private final LegacyMinaMessageService messageService;

    public LegacyMinaRoute(LegacyMinaMessageService messageService) {
        this.messageService = messageService;
    }

    @Override
    public void configure() {
        from(ENDPOINT_URI)
                .routeId(ROUTE_ID)
                .log("Route ${routeId} received body of type ${body.getClass().getName()}")
                .process(this::processLegacyWireMessage);
    }

    private void processLegacyWireMessage(Exchange exchange) {
        Message in = exchange.getIn();

        // 1. Подтверждаем фактический тип тела сообщения: необработанный IoBuffer.
        Object rawBody = in.getBody();
        if (!(rawBody instanceof IoBuffer buffer)) {
            messageService.registerTransportFailure("Неожиданный тип тела сообщения в маршруте: "
                    + (rawBody == null ? "null" : rawBody.getClass().getName())
                    + " (ожидался org.apache.mina.core.buffer.IoBuffer)");
            return;
        }
        LOG.info("[LEGACY-WIRE] Тело сообщения: IoBuffer (класс {}), remaining={} байт, position={}",
                buffer.getClass().getName(), buffer.remaining(), buffer.position());
        // Помечаем текущую позицию буфера: после readObject() позиция будет
        // восстановлена (buffer.reset) для построения ответа канала.
        buffer.mark();

        // 2. Преобразование IoBuffer -> ObjectInput через Camel TypeConverter.
        //    Реестр type-конвертеров camel-mina регистрирует пару
        //    (IoBuffer -> ObjectInput) на MinaConverter.toObjectInput(IoBuffer) —
        //    именно этот вызов является уязвимым кодом CVE-2026-40473.
        LOG.info("[LEGACY-WIRE] TypeConverterRegistry: конвертер IoBuffer -> ObjectInput: {}",
                exchange.getContext().getTypeConverterRegistry().lookup(ObjectInput.class, IoBuffer.class));
        try {
            deserializeAndHandle(exchange);
        } finally {
            // Ответ канала: потребитель Camel MINA (InOut) возвращает сообщение
            // отправителю. MINA ProtocolCodecFilter пропускает IoBuffer без
            // кодирования, поэтому ответ формируется как byte[] и проходит через
            // фреймирующий encoder — клиент получает свой кадр целиком.
            buffer.reset();
            byte[] reply = new byte[buffer.remaining()];
            buffer.get(reply);
            Message replyMessage = new DefaultMessage(exchange.getContext());
            replyMessage.setBody(reply);
            ExchangeHelper.replaceMessage(exchange, replyMessage, true);
        }
    }

    private void deserializeAndHandle(Exchange exchange) {
        Message in = exchange.getIn();

        ObjectInput input;
        try {
            input = in.getBody(ObjectInput.class);
        } catch (RuntimeException e) {
            // TypeConversionException: цепочка причин содержит кадр
            // org.apache.camel.component.mina.MinaConverter.toObjectInput —
            // воспроизводимое доказательство фактического вызова конвертера.
            LOG.warn("[LEGACY-WIRE] MinaConverter.toObjectInput(IoBuffer) завершился ошибкой "
                    + "(стек вызова конвертера см. ниже)", e);
            messageService.registerDeserializationFailure(
                    "Ошибка создания ObjectInputStream в MinaConverter.toObjectInput: "
                            + rootMessage(e));
            return;
        }
        if (input == null) {
            messageService.registerDeserializationFailure(
                    "Конвертер IoBuffer -> ObjectInput не найден в TypeConverterRegistry");
            return;
        }
        LOG.info("[LEGACY-WIRE] Camel TypeConverter вернул поток {}", input.getClass().getName());

        // 3. Диагностика фильтрации десериализации на фактическом потоке
        //    (наблюдение, а не защитная мера; глобальный jdk-фильтр не отключается).
        if (input instanceof ObjectInputStream stream) {
            ObjectInputFilter instanceFilter = stream.getObjectInputFilter();
            ObjectInputFilter globalFilter = ObjectInputFilter.Config.getSerialFilter();
            LOG.info("[LEGACY-WIRE] ObjectInputFilter: instance={}, global (jdk.serialFilter)={}",
                    instanceFilter, globalFilter);
        }

        // 4. Десериализация: readObject() на потоке, созданном MinaConverter.
        Object value;
        try {
            value = input.readObject();
        } catch (Exception e) {
            LOG.warn("[LEGACY-WIRE] ObjectInput.readObject() завершился ошибкой", e);
            messageService.registerDeserializationFailure(
                    "Ошибка readObject(): " + rootMessage(e));
            return;
        }
        LOG.info("[LEGACY-WIRE] readObject() вернул {}",
                value == null ? "null" : value.getClass().getName());

        // 5. Бизнес-обработка события (проверка типа/формата — уже после readObject()).
        messageService.handleDeserializedMessage(value);
    }

    private static String rootMessage(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
}
