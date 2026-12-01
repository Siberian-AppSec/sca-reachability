package org.cvepath.experiment.modules.integration.api.dto;

import java.util.List;

public record SchemaValidationRequest(List<SchemaField> fields) {

    public record SchemaField(String name, String javaType) {
    }
}
