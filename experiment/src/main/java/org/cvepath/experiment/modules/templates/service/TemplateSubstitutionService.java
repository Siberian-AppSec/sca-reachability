package org.cvepath.experiment.modules.templates.service;

import org.apache.commons.text.StringSubstitutor;
import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.cvepath.experiment.modules.audit.service.AuditService;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;

@Service
public class TemplateSubstitutionService {

    private final TemplateRepository repository;
    private final AuditService auditService;

    public TemplateSubstitutionService(TemplateRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    public String substitute(String id) {
        DocumentTemplate template = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));
        if (template.type() != TemplateType.TEXT) {
            throw new IllegalArgumentException(
                    "Подстановка применима только к шаблонам типа TEXT, получен: " + template.type());
        }

        StringSubstitutor substitutor = StringSubstitutor.createInterpolator();
        String result = substitutor.replace(template.content());
        auditService.record(AuditAction.TEMPLATE_SUBSTITUTED, AuditResourceType.TEMPLATE,
                template.id(), "Выполнена подстановка значений в шаблон");
        return result;
    }
}
