package org.cvepath.experiment.modules.documents.api.dto;

import java.time.LocalDateTime;

import org.cvepath.experiment.modules.documents.domain.Document;

public record DocumentResponse(
        String id,
        String title,
        String originalFilename,
        String mimeType,
        long size,
        LocalDateTime uploadedAt) {

    public static DocumentResponse from(Document document) {
        return new DocumentResponse(
                document.id(),
                document.title(),
                document.originalFilename(),
                document.mimeType(),
                document.size(),
                document.uploadedAt());
    }
}
