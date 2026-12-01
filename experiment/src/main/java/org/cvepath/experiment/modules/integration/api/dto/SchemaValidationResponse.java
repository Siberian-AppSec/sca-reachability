package org.cvepath.experiment.modules.integration.api.dto;

import java.util.List;

import org.cvepath.experiment.modules.integration.domain.SchemaValidationResult;

public record SchemaValidationResponse(boolean valid, List<FieldResult> fields) {

    public static SchemaValidationResponse from(SchemaValidationResult result) {
        return new SchemaValidationResponse(result.valid(),
                result.fields().stream()
                        .map(field -> new FieldResult(field.name(), field.javaType(), field.resolved()))
                        .toList());
    }

    public record FieldResult(String name, String javaType, boolean resolved) {
    }
}
