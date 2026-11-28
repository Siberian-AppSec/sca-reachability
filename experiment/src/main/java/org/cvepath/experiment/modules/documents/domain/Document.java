package org.cvepath.experiment.modules.documents.domain;

import java.time.LocalDateTime;

public record Document(
        String id,
        String title,
        String originalFilename,
        String mimeType,
        long size,
        LocalDateTime uploadedAt,
        String storagePath) {
}
