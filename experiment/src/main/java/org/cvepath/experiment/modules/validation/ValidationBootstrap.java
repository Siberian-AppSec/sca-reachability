package org.cvepath.experiment.modules.validation;

import jakarta.annotation.PreDestroy;

import org.springframework.stereotype.Component;

import javax.validation.Validation;
import javax.validation.Validator;
import javax.validation.ValidatorFactory;

@Component
public class ValidationBootstrap {

    private final ValidatorFactory validatorFactory;
    private final Validator validator;

    public ValidationBootstrap() {
        this.validatorFactory = Validation.buildDefaultValidatorFactory();
        this.validator = validatorFactory.getValidator();
    }

    public Validator validator() {
        return validator;
    }

    @PreDestroy
    public void shutdown() {
        validatorFactory.close();
    }
}
