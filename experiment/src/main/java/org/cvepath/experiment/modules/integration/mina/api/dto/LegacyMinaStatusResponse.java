package org.cvepath.experiment.modules.integration.mina.api.dto;

/**
 * Состояние устаревшего TCP-канала приёма событий архива.
 *
 * @param component         фиксированное имя подсистемы
 * @param listeningAddress  адрес TCP listener-а (только loopback)
 * @param port              порт TCP listener-а
 * @param receivedMessages  количество обработанных событий архива (в памяти)
 * @param failedMessages    количество ошибок обработки сообщений (в памяти)
 * @param lastEventId       идентификатор последнего обработанного события
 * @param lastError         краткое описание последней ошибки обработки
 */
public record LegacyMinaStatusResponse(
        String component,
        String listeningAddress,
        int port,
        int receivedMessages,
        int failedMessages,
        String lastEventId,
        String lastError) {
}
