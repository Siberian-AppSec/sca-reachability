package org.cvepath.experiment.modules.integration.legacy.api.dto;

import java.time.LocalDateTime;

import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentAttachment;
import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentRecord;

public record LegacyDocumentRecordResponse(
        String id,
        String sourceSystem,
        String title,
        String kind,
        LocalDateTime importedAt,
        String fileName,
        Long sizeBytes) {

    public static LegacyDocumentRecordResponse from(LegacyDocumentRecord record) {
        if (record instanceof LegacyDocumentAttachment attachment) {
            return new LegacyDocumentRecordResponse(record.getId(), record.getSourceSystem(), record.getTitle(),
                    "ATTACHMENT", record.getImportedAt(), attachment.getFileName(), attachment.getSizeBytes());
        }
        return new LegacyDocumentRecordResponse(record.getId(), record.getSourceSystem(), record.getTitle(),
                "DOCUMENT", record.getImportedAt(), null, null);
    }
}
