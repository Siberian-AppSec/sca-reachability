package org.cvepath.experiment.modules.integration.domain;

public class DatabaseConnectionCheckException extends RuntimeException {

    public DatabaseConnectionCheckException(String message) {
        super(message);
    }
}
