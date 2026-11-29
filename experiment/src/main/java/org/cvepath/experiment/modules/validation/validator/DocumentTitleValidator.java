package org.cvepath.experiment.modules.validation.validator;

import java.util.regex.Pattern;

import javax.validation.ConstraintValidator;
import javax.validation.ConstraintValidatorContext;

public class DocumentTitleValidator implements ConstraintValidator<ValidDocumentTitle, String> {

    static final int MAX_TITLE_LENGTH = 150;

    private static final Pattern CONTROL_CHARACTER = Pattern.compile("\\p{Cntrl}");

    @Override
    public void initialize(ValidDocumentTitle constraintAnnotation) {
    }

    @Override
    public boolean isValid(String title, ConstraintValidatorContext context) {
        context.disableDefaultConstraintViolation();

        if (title == null || title.isBlank()) {
            context.buildConstraintViolationWithTemplate("Название документа не может быть пустым")
                    .addConstraintViolation();
            return false;
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            context.buildConstraintViolationWithTemplate("Название документа длиннее 150 символов: " + title)
                    .addConstraintViolation();
            return false;
        }
        if (CONTROL_CHARACTER.matcher(title).find()) {
            context.buildConstraintViolationWithTemplate("Название документа содержит управляющие символы: " + title)
                    .addConstraintViolation();
            return false;
        }
        return true;
    }
}
