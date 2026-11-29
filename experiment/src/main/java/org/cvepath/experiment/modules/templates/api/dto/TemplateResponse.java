package org.cvepath.experiment.modules.templates.api.dto;

import java.time.LocalDateTime;

import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;

public record TemplateResponse(
        String id,
        String name,
        String type,
        String content,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static TemplateResponse from(DocumentTemplate template) {
        return new TemplateResponse(
                template.id(),
                template.name(),
                template.type().name(),
                template.content(),
                template.createdAt(),
                template.updatedAt());
    }
}
