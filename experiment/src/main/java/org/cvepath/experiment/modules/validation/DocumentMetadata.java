package org.cvepath.experiment.modules.validation;

import org.cvepath.experiment.modules.validation.validator.ValidDocumentTitle;

public class DocumentMetadata {

    @ValidDocumentTitle
    private final String title;

    public DocumentMetadata(String title) {
        this.title = title;
    }

    public String getTitle() {
        return title;
    }
}
