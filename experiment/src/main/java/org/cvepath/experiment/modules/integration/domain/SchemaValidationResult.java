package org.cvepath.experiment.modules.integration.domain;

import java.util.List;

public record SchemaValidationResult(boolean valid, List<SchemaFieldResult> fields) {

    public record SchemaFieldResult(String name, String javaType, boolean resolved) {
    }
}
