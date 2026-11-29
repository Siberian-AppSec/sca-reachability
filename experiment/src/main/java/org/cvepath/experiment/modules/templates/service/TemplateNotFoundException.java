package org.cvepath.experiment.modules.templates.service;

public class TemplateNotFoundException extends RuntimeException {

    public TemplateNotFoundException(String id) {
        super("Шаблон не найден: " + id);
    }
}
