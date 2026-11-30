package org.cvepath.experiment.modules.audit.diagnostics;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.boolex.JaninoEventEvaluator;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.FileAppender;
import ch.qos.logback.core.filter.EvaluatorFilter;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AuditDiagnosticsConfig {

    private static final Logger setupLogger = LoggerFactory.getLogger(AuditDiagnosticsConfig.class);

    private static final String CONFIG_FILE = "data/config/logging.properties";
    private static final String LOG_FILE = "data/logs/audit-diagnostics.log";
    private static final String DEFAULT_EXPRESSION =
            "formattedMessage.startsWith(\"[DOC]\") || formattedMessage.startsWith(\"[TPL]\")";

    public AuditDiagnosticsConfig() {
        String expression = DEFAULT_EXPRESSION;
        String source = "выражение по умолчанию";

        String envExpression = System.getenv("AUDIT_FILTER_EXPRESSION");
        if (envExpression != null && !envExpression.isBlank()) {
            expression = envExpression.strip();
            source = "переменная окружения AUDIT_FILTER_EXPRESSION";
        } else {
            Path configPath = Path.of(CONFIG_FILE);
            if (Files.isReadable(configPath)) {
                Properties properties = new Properties();
                try (InputStream in = Files.newInputStream(configPath)) {
                    properties.load(in);
                } catch (IOException e) {
                    throw new IllegalStateException("Не удалось прочитать " + CONFIG_FILE, e);
                }
                String configured = properties.getProperty("filter.expression");
                if (configured != null && !configured.isBlank()) {
                    expression = configured.strip();
                    source = "файл " + CONFIG_FILE;
                }
            }
        }

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();

        JaninoEventEvaluator evaluator = new JaninoEventEvaluator();
        evaluator.setContext(context);
        evaluator.setName("auditDiagnosticsEvaluator");
        evaluator.setExpression(expression);
        boolean compiled = false;
        try {
            evaluator.start();
            compiled = evaluator.isStarted();
        } catch (RuntimeException e) {
            setupLogger.warn("Ошибка компиляции выражения фильтра: {}", e.getMessage());
        }
        if (compiled) {
            setupLogger.info("JaninoEventEvaluator скомпилирован ({}): {}", source, expression);
        } else {
            setupLogger.warn("Синтаксис выражения некорректен ({}): {}; применяется выражение по умолчанию",
                    source, expression);
            evaluator = new JaninoEventEvaluator();
            evaluator.setContext(context);
            evaluator.setName("auditDiagnosticsEvaluator");
            evaluator.setExpression(DEFAULT_EXPRESSION);
            evaluator.start();
        }

        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level %msg%n");
        encoder.start();

        FileAppender<ILoggingEvent> appender = new FileAppender<>();
        appender.setContext(context);
        appender.setName("AUDIT_DIAGNOSTICS");
        appender.setFile(LOG_FILE);
        appender.setEncoder(encoder);
        appender.setAppend(true);

        EvaluatorFilter<ILoggingEvent> filter = new EvaluatorFilter<>();
        filter.setContext(context);
        filter.setEvaluator(evaluator);
        filter.setOnMatch(FilterReply.ACCEPT);
        filter.setOnMismatch(FilterReply.DENY);
        appender.addFilter(filter);

        filter.start();
        appender.start();

        ch.qos.logback.classic.Logger diagnosticsLogger = context.getLogger(DiagnosticsJournal.LOGGER_NAME);
        diagnosticsLogger.addAppender(appender);
        diagnosticsLogger.setAdditive(false);
        diagnosticsLogger.setLevel(Level.INFO);
    }
}
