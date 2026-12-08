package org.cvepath.experiment.modules.templates.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.cvepath.experiment.modules.audit.diagnostics.DiagnosticsJournal;
import org.cvepath.experiment.modules.audit.service.AuditService;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TemplateService {

    private static final int MAX_NAME_LENGTH = 255;

    private final TemplateRepository repository;
    private final AuditService auditService;
    private final DiagnosticsJournal diagnosticsJournal;

    public TemplateService(TemplateRepository repository, AuditService auditService,
                           DiagnosticsJournal diagnosticsJournal) {
        this.repository = repository;
        this.auditService = auditService;
        this.diagnosticsJournal = diagnosticsJournal;
    }

    @Transactional
    public DocumentTemplate create(String name, String type, String content) {
        String effectiveName = requiredName(name);
        TemplateType effectiveType = parseType(type);
        requiredContent(content);

        LocalDateTime now = LocalDateTime.now();
        DocumentTemplate template = new DocumentTemplate(UUID.randomUUID().toString(),
                effectiveName, effectiveType, content, now, now);
        repository.insert(template);
        auditService.record(AuditAction.TEMPLATE_CREATED, AuditResourceType.TEMPLATE,
                template.id(), "Создан шаблон документа");
        diagnosticsJournal.templateCreated(template.id());
        return template;
    }

    public List<DocumentTemplate> list() {
        return repository.findAll();
    }

    public DocumentTemplate get(String id) {
        return repository.findById(id).orElseThrow(() -> new TemplateNotFoundException(id));
    }

    @Transactional
    public DocumentTemplate update(String id, String name, String type, String content) {
        String effectiveName = requiredName(name);
        TemplateType effectiveType = parseType(type);
        requiredContent(content);

        DocumentTemplate existing = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));

        DocumentTemplate updated = new DocumentTemplate(existing.id(), effectiveName, effectiveType,
                content, existing.createdAt(), LocalDateTime.now());
        repository.update(updated);
        auditService.record(AuditAction.TEMPLATE_UPDATED, AuditResourceType.TEMPLATE,
                updated.id(), "Обновлён шаблон документа");
        diagnosticsJournal.templateUpdated(updated.id());
        return updated;
    }

    @Transactional
    public void delete(String id) {
        DocumentTemplate existing = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));
        repository.deleteById(existing.id());
        auditService.record(AuditAction.TEMPLATE_DELETED, AuditResourceType.TEMPLATE,
                existing.id(), "Удалён шаблон документа");
        diagnosticsJournal.templateDeleted(existing.id());
    }

    private String requiredName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Название шаблона обязательно");
        }
        String effective = name.strip();
        if (effective.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Название шаблона слишком длинное");
        }
        return effective;
    }

    private void requiredContent(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Содержимое шаблона обязательно");
        }
    }

    private TemplateType parseType(String type) {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Тип шаблона обязателен");
        }
        for (TemplateType candidate : TemplateType.values()) {
            if (candidate.name().equals(type.strip())) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Недопустимый тип шаблона: " + type.strip()
                + " (допустимы TEXT, HTML, XML, XSLT)");
    }
}
