package org.cvepath.experiment.modules.integration.api.dto;

public record ImportStatusResponse(
        String component,
        String status,
        int configuredConnections,
        int activeImports,
        String lastImport) {
}
