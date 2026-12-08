package org.cvepath.experiment.modules.integration.xmss.domain;

/** Сводка импортированного приватного XMSS-ключа (без секретного материала). */
public record XmssKeyImportResult(
        String scheme,
        int treeHeight,
        String digest,
        long index,
        long remainingSignatures,
        int keySizeBytes) {
}
