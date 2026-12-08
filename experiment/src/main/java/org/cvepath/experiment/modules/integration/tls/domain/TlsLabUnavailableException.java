package org.cvepath.experiment.modules.integration.tls.domain;

/** TLS-лаборатория недоступна (не собрана или раннер завершился некорректно). */
public class TlsLabUnavailableException extends RuntimeException {

    public TlsLabUnavailableException(String message) {
        super(message);
    }
}
