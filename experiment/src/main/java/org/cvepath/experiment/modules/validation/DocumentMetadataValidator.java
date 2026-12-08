package org.cvepath.experiment.modules.validation;

import java.util.Set;
import java.util.stream.Collectors;

import javax.validation.ConstraintViolation;
import javax.validation.Validator;

import org.springframework.stereotype.Service;

@Service
public class DocumentMetadataValidator {

    private final Validator validator;

    public DocumentMetadataValidator(ValidationBootstrap validationBootstrap) {
        this.validator = validationBootstrap.validator();
    }

    public void validateTitle(String title) {
        Set<ConstraintViolation<DocumentMetadata>> violations = validator.validate(new DocumentMetadata(title));
        if (!violations.isEmpty()) {
            String message = violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .collect(Collectors.joining("; "));
            throw new InvalidDocumentMetadataException(message);
        }
    }
}
