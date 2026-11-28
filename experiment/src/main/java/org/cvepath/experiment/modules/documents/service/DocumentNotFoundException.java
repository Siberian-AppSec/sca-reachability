package org.cvepath.experiment.modules.documents.service;

public class DocumentNotFoundException extends RuntimeException {

    public DocumentNotFoundException(String id) {
        super("Документ не найден: " + id);
    }
}
