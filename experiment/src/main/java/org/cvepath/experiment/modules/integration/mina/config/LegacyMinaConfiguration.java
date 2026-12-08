package org.cvepath.experiment.modules.integration.mina.config;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.ExplicitCamelContextNameStrategy;
import org.apache.camel.spi.Registry;
import org.apache.mina.filter.codec.ProtocolCodecFactory;
import org.cvepath.experiment.modules.integration.mina.codec.LegacyMinaFrameCodecFactory;
import org.cvepath.experiment.modules.integration.mina.route.LegacyMinaRoute;
import org.cvepath.experiment.modules.integration.mina.service.LegacyMinaMessageService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Конфигурация устаревшего TCP-канала обмена метаданными документов
 * (внутренняя архивная система → Document Service) на компоненте
 * Apache Camel MINA.
 *
 * <p>Используется обычный {@link DefaultCamelContext} без
 * camel-spring-boot-starter: контекст Camel встроен в жизненный цикл
 * Spring Boot через bean-методы {@code initMethod = "start"} /
 * {@code destroyMethod = "stop"} — при закрытии Spring-контекста
 * маршрут останавливается и TCP-порт освобождается.</p>
 *
 * <p>Фреймирующий codec {@link LegacyMinaFrameCodecFactory} публикуется
 * в реестре Camel под именем {@code legacyMinaFrameCodec} и подключается
 * к endpoint-у маршрута параметром {@code codec=#legacyMinaFrameCodec}
 * (при заданном codec параметр allowDefaultCodec=false страхует от
 * неявного включения ObjectSerializationCodecFactory).</p>
 */
@Configuration
public class LegacyMinaConfiguration {

    public static final String CODEC_BEAN_NAME = "legacyMinaFrameCodec";
    public static final String CAMEL_CONTEXT_NAME = "legacy-mina-wire";

    @Bean(initMethod = "start", destroyMethod = "stop")
    public CamelContext legacyMinaCamelContext(LegacyMinaMessageService messageService) throws Exception {
        Registry registry = new org.apache.camel.support.SimpleRegistry();
        registry.bind(CODEC_BEAN_NAME, ProtocolCodecFactory.class, new LegacyMinaFrameCodecFactory());

        DefaultCamelContext camelContext = new DefaultCamelContext(registry);
        camelContext.setNameStrategy(new ExplicitCamelContextNameStrategy(CAMEL_CONTEXT_NAME));
        camelContext.addRoutes(new LegacyMinaRoute(messageService));
        return camelContext;
    }
}
