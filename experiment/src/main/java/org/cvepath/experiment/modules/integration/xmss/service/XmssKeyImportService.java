package org.cvepath.experiment.modules.integration.xmss.service;

import java.util.Base64;

import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.pqc.crypto.xmss.XMSSParameters;
import org.bouncycastle.pqc.crypto.xmss.XMSSPrivateKeyParameters;
import org.cvepath.experiment.modules.integration.xmss.domain.XmssKeyImportException;
import org.cvepath.experiment.modules.integration.xmss.domain.XmssKeyImportResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Импорт приватных XMSS-ключей устаревшего механизма подписи архивных документов.
 *
 * <p>Приватный ключ приходит из внешней системы архивного хранения в Base64,
 * декодируется и передаётся в штатный API восстановления ключа Bouncy Castle
 * 1.58: {@code XMSSPrivateKeyParameters.Builder.withPrivateKey(byte[], XMSSParameters).build()}.
 * Восстановление BDS-состояния внутри библиотеки выполняется через
 * {@code XMSSUtil.deserialize()} (Java-десериализация) — приложение не создаёт
 * {@code ObjectInputStream} и не выполняет {@code readObject()} само.</p>
 *
 * <p>Параметры механизма подписи фиксированы (XMSS, высота дерева 10, SHA-256):
 * это параметры устаревшего формата, в котором исторически подписывались
 * архивные документы, и они должны совпадать с параметрами импортируемого
 * ключа.</p>
 *
 * <p>Ограничение лабораторной функции: данные ключа передаются из HTTP-запроса
 * в восстановление ключа библиотеки без предварительной проверки содержимого
 * сериализованного BDS-состояния. Это осознанное решение для экспериментального
 * стенда (исследуемый сценарий CVE-2018-1000613 — CWE-470 в десериализации
 * XMSS-ключей Bouncy Castle 1.58); в промышленном сервисе импорт
 * недоверенных сериализованных ключей должен выполняться исправленной
 * версией библиотеки (1.60+).</p>
 */
@Service
public class XmssKeyImportService {

    private static final Logger LOG = LoggerFactory.getLogger(XmssKeyImportService.class);

    static final String SCHEME = "XMSS";
    static final int LEGACY_TREE_HEIGHT = 10;
    static final String LEGACY_DIGEST = "SHA-256";

    /** Заголовок приватного ключа XMSS: index || secretKeySeed || secretKeyPRF || publicSeed || root. */
    static final int DIGEST_SIZE_BYTES = 32;
    static final int KEY_HEADER_BYTES = 4 + 4 * DIGEST_SIZE_BYTES;

    /** Минимальный размер: заголовок + непустое сериализованное BDS-состояние. */
    static final int MIN_KEY_BYTES = KEY_HEADER_BYTES + 1;

    /** Максимальный размер декодированного ключа (лимит входных данных импорта). */
    static final int MAX_KEY_BYTES = 64 * 1024;

    /** Максимальная длина Base64-строки (с запасом на 64 КиБ декодированных данных). */
    static final int MAX_BASE64_CHARS = 96 * 1024;

    /**
     * Восстанавливает приватный XMSS-ключ из переданного представления.
     *
     * @param keyBase64 приватный ключ legacy-механизма подписи в Base64
     * @return сводка импортированного ключа без секретного материала
     * @throws IllegalArgumentException некорректные входные данные запроса
     * @throws XmssKeyImportException ключ не удалось восстановить
     */
    public XmssKeyImportResult importPrivateKey(String keyBase64) {
        byte[] keyBytes = decodeBase64Key(keyBase64);

        XMSSParameters legacyParameters = new XMSSParameters(LEGACY_TREE_HEIGHT, new SHA256Digest());
        XMSSPrivateKeyParameters privateKey;
        try {
            /* Штатный путь восстановления ключа Bouncy Castle 1.58:
             * конструктор разбирает заголовок и десериализует BDS-состояние
             * внутри библиотеки (XMSSUtil.deserialize → ObjectInputStream.readObject). */
            privateKey = new XMSSPrivateKeyParameters.Builder(legacyParameters)
                    .withPrivateKey(keyBytes, legacyParameters)
                    .build();
        } catch (RuntimeException e) {
            LOG.warn("[XMSS-IMPORT] Не удалось восстановить приватный XMSS-ключ ({}): передано {} байт",
                    e.getClass().getSimpleName(), keyBytes.length, e);
            throw new XmssKeyImportException(
                    "Не удалось восстановить XMSS-ключ: повреждённые данные ключа либо несовпадение параметров"
                            + " legacy-механизма подписи (XMSS, высота " + LEGACY_TREE_HEIGHT + ", " + LEGACY_DIGEST + ")");
        }

        long index = privateKey.getIndex();
        long remainingSignatures = (1L << LEGACY_TREE_HEIGHT) - index;
        LOG.info("[XMSS-IMPORT] Импортирован приватный XMSS-ключ legacy-механизма подписи: индекс {},"
                        + " остаток подписей {}, размер {} байт (секретный материал не раскрывается и не сохраняется)",
                index, remainingSignatures, keyBytes.length);
        return new XmssKeyImportResult(SCHEME, LEGACY_TREE_HEIGHT, LEGACY_DIGEST,
                index, remainingSignatures, keyBytes.length);
    }

    /** Декодирует Base64 и проверяет размер входных данных импорта. */
    private byte[] decodeBase64Key(String keyBase64) {
        if (keyBase64.length() > MAX_BASE64_CHARS) {
            throw new IllegalArgumentException(
                    "keyBase64: превышен максимальный размер входных данных (" + MAX_BASE64_CHARS + " символов Base64)");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(keyBase64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("keyBase64: данные не являются корректным Base64");
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalArgumentException("keyBase64: размер декодированного ключа (" + keyBytes.length
                    + " байт) меньше минимального (" + MIN_KEY_BYTES + " байт)");
        }
        if (keyBytes.length > MAX_KEY_BYTES) {
            throw new IllegalArgumentException("keyBase64: размер декодированного ключа (" + keyBytes.length
                    + " байт) превышает максимальный (" + MAX_KEY_BYTES + " байт)");
        }
        return keyBytes;
    }
}
