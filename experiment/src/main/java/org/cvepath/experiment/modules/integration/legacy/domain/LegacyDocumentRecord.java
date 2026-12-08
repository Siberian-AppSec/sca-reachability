package org.cvepath.experiment.modules.integration.legacy.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.Table;

@Entity
@Table(name = "legacy_document_records")
@Inheritance(strategy = InheritanceType.JOINED)
public class LegacyDocumentRecord {

    @Id
    @Column(name = "id", nullable = false, length = 255)
    private String id;

    @Column(name = "source_system", nullable = false, length = 128)
    private String sourceSystem;

    @Column(name = "title", nullable = false, length = 512)
    private String title;

    @Column(name = "imported_at", nullable = false)
    private LocalDateTime importedAt;

    public LegacyDocumentRecord() {
    }

    public LegacyDocumentRecord(String id, String sourceSystem, String title, LocalDateTime importedAt) {
        this.id = id;
        this.sourceSystem = sourceSystem;
        this.title = title;
        this.importedAt = importedAt;
    }

    public String getId() {
        return id;
    }

    public String getSourceSystem() {
        return sourceSystem;
    }

    public String getTitle() {
        return title;
    }

    public LocalDateTime getImportedAt() {
        return importedAt;
    }
}
