package org.cvepath.experiment.modules.integration.legacy.api.dto;

public record LegacyDocumentRecordRequest(
        String id,
        String sourceSystem,
        String title,
        String kind,
        String fileName,
        Long sizeBytes) {
}
