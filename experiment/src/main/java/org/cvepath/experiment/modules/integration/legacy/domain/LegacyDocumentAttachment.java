package org.cvepath.experiment.modules.integration.legacy.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "legacy_document_attachments")
public class LegacyDocumentAttachment extends LegacyDocumentRecord {

    @Column(name = "file_name", length = 512)
    private String fileName;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    public LegacyDocumentAttachment() {
    }

    public LegacyDocumentAttachment(String id, String sourceSystem, String title, LocalDateTime importedAt,
                                     String fileName, Long sizeBytes) {
        super(id, sourceSystem, title, importedAt);
        this.fileName = fileName;
        this.sizeBytes = sizeBytes;
    }

    public String getFileName() {
        return fileName;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }
}
