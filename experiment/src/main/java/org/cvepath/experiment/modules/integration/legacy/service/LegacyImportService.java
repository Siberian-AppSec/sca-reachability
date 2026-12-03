package org.cvepath.experiment.modules.integration.legacy.service;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.persistence.PersistenceException;

import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentAttachment;
import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentRecord;
import org.cvepath.experiment.modules.integration.legacy.persistence.LegacyDocumentRecordRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Service;

@Service
public class LegacyImportService {

    public static final String KIND_DOCUMENT = "DOCUMENT";
    public static final String KIND_ATTACHMENT = "ATTACHMENT";

    private final LegacyDocumentRecordRepository repository;

    public LegacyImportService(LegacyDocumentRecordRepository repository) {
        this.repository = repository;
    }

    public LegacyDocumentRecord register(String id, String sourceSystem, String title, String kind,
                                          String fileName, Long sizeBytes) {
        LegacyDocumentRecord record;
        if (KIND_ATTACHMENT.equals(kind)) {
            record = new LegacyDocumentAttachment(id, sourceSystem, title, LocalDateTime.now(), fileName, sizeBytes);
        } else {
            record = new LegacyDocumentRecord(id, sourceSystem, title, LocalDateTime.now());
        }
        try {
            repository.save(record);
        } catch (PersistenceException e) {
            if (e.getCause() instanceof ConstraintViolationException) {
                throw new IllegalArgumentException("Запись с id \"" + id + "\" уже существует в реестре импорта");
            }
            throw e;
        }
        return record;
    }

    public List<LegacyDocumentRecord> records(String sourceSystem) {
        return sourceSystem == null ? repository.findAll() : repository.findBySource(sourceSystem);
    }

    public int deleteBySource(String sourceSystem) {
        return repository.deleteBySourceSystem(sourceSystem);
    }
}
