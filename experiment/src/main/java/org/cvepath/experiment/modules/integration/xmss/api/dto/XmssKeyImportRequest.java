package org.cvepath.experiment.modules.integration.xmss.api.dto;

/** Запрос на импорт приватного XMSS-ключа: ключ в Base64. */
public record XmssKeyImportRequest(String keyBase64) {
}
