package org.cvepath.experiment.modules.integration.xmss.domain;

/** Ошибка восстановления приватного XMSS-ключа из переданных данных. */
public class XmssKeyImportException extends RuntimeException {

    public XmssKeyImportException(String message) {
        super(message);
    }
}
