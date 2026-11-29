package org.cvepath.experiment.modules.templates.api.dto;

public record TemplateRequest(
        String name,
        String type,
        String content) {
}
