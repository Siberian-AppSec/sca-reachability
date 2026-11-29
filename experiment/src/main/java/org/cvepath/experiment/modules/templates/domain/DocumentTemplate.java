package org.cvepath.experiment.modules.templates.domain;

import java.time.LocalDateTime;

public record DocumentTemplate(
        String id,
        String name,
        TemplateType type,
        String content,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
