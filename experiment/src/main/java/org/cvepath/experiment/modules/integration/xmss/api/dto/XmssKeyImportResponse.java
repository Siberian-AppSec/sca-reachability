package org.cvepath.experiment.modules.integration.xmss.api.dto;

import org.cvepath.experiment.modules.integration.xmss.domain.XmssKeyImportResult;

/**
 * Результат импорта приватного XMSS-ключа.
 *
 * <p>Содержит только статус и открытые параметры восстановленного ключа
 * (схема, высота дерева, хэш-функция, индекс, остаток подписей, размер).
 * Секретный материал ключа (seed, PRF, BDS-состояние) в ответ не включается.</p>
 */
public record XmssKeyImportResponse(
        String status,
        String scheme,
        int treeHeight,
        String digest,
        long index,
        long remainingSignatures,
        int keySizeBytes) {

    public static XmssKeyImportResponse from(XmssKeyImportResult result) {
        return new XmssKeyImportResponse(
                "IMPORTED",
                result.scheme(),
                result.treeHeight(),
                result.digest(),
                result.index(),
                result.remainingSignatures(),
                result.keySizeBytes());
    }
}
