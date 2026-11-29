package org.cvepath.experiment.modules.templates.service;

import org.apache.commons.text.StringSubstitutor;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;

@Service
public class TemplateSubstitutionService {

    private final TemplateRepository repository;

    public TemplateSubstitutionService(TemplateRepository repository) {
        this.repository = repository;
    }

    public String substitute(String id) {
        DocumentTemplate template = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));
        if (template.type() != TemplateType.TEXT) {
            throw new IllegalArgumentException(
                    "Подстановка применима только к шаблонам типа TEXT, получен: " + template.type());
        }

        StringSubstitutor substitutor = StringSubstitutor.createInterpolator();
        return substitutor.replace(template.content());
    }
}
