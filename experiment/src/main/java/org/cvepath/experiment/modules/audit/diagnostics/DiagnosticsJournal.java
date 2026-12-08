package org.cvepath.experiment.modules.audit.diagnostics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DiagnosticsJournal {

    public static final String LOGGER_NAME = "org.cvepath.experiment.modules.audit.diagnostics";

    private final Logger logger = LoggerFactory.getLogger(LOGGER_NAME);

    public void documentUploaded(String documentId) {
        logger.info("[DOC] Загружен документ {}", documentId);
    }

    public void templateCreated(String templateId) {
        logger.info("[TPL] Создан шаблон {}", templateId);
    }

    public void templateUpdated(String templateId) {
        logger.info("[TPL] Обновлён шаблон {}", templateId);
    }

    public void templateDeleted(String templateId) {
        logger.warn("[TPL] Удалён шаблон {}", templateId);
    }
}
