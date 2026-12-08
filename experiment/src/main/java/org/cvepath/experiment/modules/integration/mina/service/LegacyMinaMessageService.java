package org.cvepath.experiment.modules.integration.mina.service;

import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Обработка сообщений устаревшего бинарного канала обмена метаданными.
 *
 * <p>Внутренняя архивная система отправляет по TCP события внешнего
 * документооборота. Лабораторный протокол передаёт каждое событие как
 * сериализованный String вида {@code ARCHIVE_EVENT:DOCUMENT_REGISTERED:DOC-001}.</p>
 *
 * <p>Состояние хранится только в памяти (счётчик обработанных событий, последний
 * идентификатор события, последняя ошибка); в основную базу данных ничего не
 * записывается. Обработка не выполняет никаких действий на основании содержимого
 * сообщения, кроме разбора формата.</p>
 */
@Service
public class LegacyMinaMessageService {

    private static final Logger LOG = LoggerFactory.getLogger(LegacyMinaMessageService.class);

    static final String EVENT_PREFIX = "ARCHIVE_EVENT";
    static final int EVENT_SEGMENTS = 3;

    private final AtomicInteger receivedMessages = new AtomicInteger();
    private final AtomicInteger failedMessages = new AtomicInteger();

    private volatile String lastEventId;
    private volatile String lastEventText;
    private volatile String lastError;

    /**
     * Обрабатывает объект, полученный в результате readObject() в Camel-маршруте.
     *
     * <p>Проверка типа и формата выполняется уже после десериализации: это
     * бизнес-ограничение лабораторного протокола, а не защита от
     * десериализации недоверенных данных — первопричина CVE-2026-40473
     * (отсутствие фильтрации в момент создания ObjectInputStream) этим
     * не устраняется.</p>
     */
    public void handleDeserializedMessage(Object value) {
        if (!(value instanceof String text)) {
            registerFailure("Неподдерживаемый тип объекта события: "
                    + (value == null ? "null" : value.getClass().getName()));
            return;
        }
        String[] segments = text.split(":", -1);
        if (segments.length != EVENT_SEGMENTS
                || !EVENT_PREFIX.equals(segments[0])
                || segments[1].isBlank()
                || segments[2].isBlank()) {
            registerFailure("Сообщение не соответствует формату протокола "
                    + EVENT_PREFIX + ":<ACTION>:<EVENT_ID>");
            return;
        }
        String eventId = segments[2];
        receivedMessages.incrementAndGet();
        lastEventId = eventId;
        lastEventText = text;
        lastError = null;
        LOG.info("[LEGACY-WIRE] Обработано событие архива: id={}, текст={}", eventId, text);
    }

    /** Фиксирует ошибку преобразования/чтения тела сообщения (до или во время десериализации). */
    public void registerDeserializationFailure(String description) {
        registerFailure(description);
    }

    /** Фиксирует ошибку транспортного уровня (неожиданный тип тела сообщения). */
    public void registerTransportFailure(String description) {
        registerFailure(description);
    }

    public int getReceivedMessages() {
        return receivedMessages.get();
    }

    public int getFailedMessages() {
        return failedMessages.get();
    }

    public String getLastEventId() {
        return lastEventId;
    }

    public String getLastEventText() {
        return lastEventText;
    }

    public String getLastError() {
        return lastError;
    }

    private void registerFailure(String description) {
        failedMessages.incrementAndGet();
        lastError = description;
        LOG.warn("[LEGACY-WIRE] Ошибка обработки сообщения: {}", description);
    }
}
