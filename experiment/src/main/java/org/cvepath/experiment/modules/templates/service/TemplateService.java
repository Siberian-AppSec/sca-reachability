package org.cvepath.experiment.modules.templates.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;

@Service
public class TemplateService {

    private static final int MAX_NAME_LENGTH = 255;

    private final TemplateRepository repository;

    public TemplateService(TemplateRepository repository) {
        this.repository = repository;
    }

    public DocumentTemplate create(String name, String type, String content) {
        String effectiveName = requiredName(name);
        TemplateType effectiveType = parseType(type);
        requiredContent(content);

        LocalDateTime now = LocalDateTime.now();
        DocumentTemplate template = new DocumentTemplate(UUID.randomUUID().toString(),
                effectiveName, effectiveType, content, now, now);
        repository.insert(template);
        return template;
    }

    public List<DocumentTemplate> list() {
        return repository.findAll();
    }

    public DocumentTemplate get(String id) {
        return repository.findById(id).orElseThrow(() -> new TemplateNotFoundException(id));
    }

    public DocumentTemplate update(String id, String name, String type, String content) {
        String effectiveName = requiredName(name);
        TemplateType effectiveType = parseType(type);
        requiredContent(content);

        DocumentTemplate existing = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));

        DocumentTemplate updated = new DocumentTemplate(existing.id(), effectiveName, effectiveType,
                content, existing.createdAt(), LocalDateTime.now());
        repository.update(updated);
        return updated;
    }

    public void delete(String id) {
        DocumentTemplate existing = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));
        repository.deleteById(existing.id());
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
