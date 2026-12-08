package org.cvepath.experiment.modules.audit.journal;

import org.apache.log4j.Logger;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class AuditJournal {

    private static final Logger logger = Logger.getLogger(AuditJournal.class);

    public void documentUploaded(String title) {
        logger.info("Документ " + title + " загружен пользователем " + actor());
    }

    private String actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return "anonymous";
        }
        String name = authentication.getName();
        return name == null || name.isBlank() ? "anonymous" : name;
    }
}
