package org.cvepath.experiment.modules.integration.tls.api.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Метаданные внешнего архива и диагностика TLS-соединения с шлюзом.
 *
 * <p>Поля верхнего уровня берутся из основного прогона сценария;
 * {@code tlsDiagnostics} — полные доказательства раннера (версия BCJSSE,
 * класс сокета, разрешённый адрес, SAN сертификата, имя в сессии,
 * лог BCJSSE), {@code runs} — все прогоны сценария (для сценария D —
 * сравнение уязвимой и контрольной проверки).</p>
 */
public record ArchiveGatewayMetadataResponse(
        String scenario,
        String description,
        String requestedUrl,
        boolean tlsHandshakeSucceeded,
        String tlsHandshakeError,
        Integer httpStatus,
        Map<String, Object> archiveMetadata,
        JsonNode tlsDiagnostics,
        List<JsonNode> runs) {
}
