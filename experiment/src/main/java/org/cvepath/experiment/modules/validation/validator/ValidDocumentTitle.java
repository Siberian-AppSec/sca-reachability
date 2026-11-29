package org.cvepath.experiment.modules.validation.validator;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import javax.validation.Constraint;
import javax.validation.Payload;

@Documented
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = DocumentTitleValidator.class)
public @interface ValidDocumentTitle {

    String message() default "Название документа недопустимо";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
