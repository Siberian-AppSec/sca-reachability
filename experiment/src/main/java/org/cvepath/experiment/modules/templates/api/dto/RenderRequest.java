package org.cvepath.experiment.modules.templates.api.dto;

import java.util.Map;

public record RenderRequest(
        Map<String, Object> variables) {
}
