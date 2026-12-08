package org.cvepath.experiment.modules.documents.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.cvepath.experiment.modules.audit.diagnostics.DiagnosticsJournal;
import org.cvepath.experiment.modules.audit.journal.AuditJournal;
import org.cvepath.experiment.modules.audit.service.AuditService;
import org.cvepath.experiment.modules.documents.domain.Document;
import org.cvepath.experiment.modules.documents.persistence.DocumentRepository;
import org.cvepath.experiment.modules.validation.DocumentMetadataValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentService {

    private static final int MAX_TEXT_FIELD_LENGTH = 255;

    private final DocumentRepository repository;
    private final DocumentMetadataValidator metadataValidator;
    private final AuditService auditService;
    private final AuditJournal auditJournal;
    private final DiagnosticsJournal diagnosticsJournal;
    private final Path storageDirectory;

    public DocumentService(DocumentRepository repository,
                           DocumentMetadataValidator metadataValidator,
                           AuditService auditService,
                           AuditJournal auditJournal,
                           DiagnosticsJournal diagnosticsJournal,
                           @Value("${documents.storage.dir}") String storageDirectory) throws IOException {
        this.repository = repository;
        this.metadataValidator = metadataValidator;
        this.auditService = auditService;
        this.auditJournal = auditJournal;
        this.diagnosticsJournal = diagnosticsJournal;
        this.storageDirectory = Path.of(storageDirectory);
        Files.createDirectories(this.storageDirectory);
    }

    @Transactional
    public Document upload(InputStream content, long declaredSize, String originalFilename,
                           String mimeType, String title) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("Имя файла обязательно");
        }
        String fileName = originalFilename.strip();
        if (fileName.length() > MAX_TEXT_FIELD_LENGTH) {
            throw new IllegalArgumentException("Имя файла слишком длинное");
        }
        if (declaredSize <= 0) {
            throw new IllegalArgumentException("Файл пуст");
        }
        String effectiveTitle = resolveTitle(title, fileName);
        metadataValidator.validateTitle(effectiveTitle);
        String effectiveMimeType = mimeType == null || mimeType.isBlank()
                ? "application/octet-stream"
                : mimeType.strip();

        String id = UUID.randomUUID().toString();
        Path target = storageDirectory.resolve(id);
        long storedSize;
        try (InputStream in = content) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            storedSize = Files.size(target);
        } catch (IOException e) {
            throw new DocumentStorageException("Не удалось сохранить файл " + fileName, e);
        }
        if (storedSize == 0) {
            deleteQuietly(target);
            throw new IllegalArgumentException("Файл пуст");
        }

        Document document = new Document(id, effectiveTitle, fileName, effectiveMimeType,
                storedSize, LocalDateTime.now(), target.toString());
        repository.insert(document);
        auditService.record(AuditAction.DOCUMENT_UPLOADED, AuditResourceType.DOCUMENT,
                document.id(), "Загружен документ");
        auditJournal.documentUploaded(effectiveTitle);
        diagnosticsJournal.documentUploaded(document.id());
        return document;
    }

    public List<Document> list() {
        return repository.findAll();
    }

    public Document get(String id) {
        return repository.findById(id).orElseThrow(() -> new DocumentNotFoundException(id));
    }

    public Path contentPath(String id) {
        Document document = get(id);
        Path path = Path.of(document.storagePath());
        if (!Files.isReadable(path)) {
            throw new DocumentStorageException("Файл документа отсутствует: " + id);
        }
        return path;
    }

    private String resolveTitle(String title, String fileName) {
        if (title == null) {
            return fileName;
        }
        return title.strip();
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }
}
