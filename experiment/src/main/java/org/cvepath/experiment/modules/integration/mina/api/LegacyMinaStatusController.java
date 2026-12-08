package org.cvepath.experiment.modules.integration.mina.api;

import org.cvepath.experiment.modules.integration.mina.api.dto.LegacyMinaStatusResponse;
import org.cvepath.experiment.modules.integration.mina.route.LegacyMinaRoute;
import org.cvepath.experiment.modules.integration.mina.service.LegacyMinaMessageService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Диагностический HTTP endpoint состояния устаревшего TCP-канала.
 *
 * <p>Служит только для наблюдения за каналом; сырые сериализованные данные
 * не возвращаются. Эндпоинт защищён HTTP Basic как остальные маршруты
 * {@code /integrations/*} (см. SecurityConfig). HTTP Basic не защищает сам
 * TCP listener Camel MINA — тот доступен только на loopback, что является
 * лабораторным ограничением, а не аутентификацией протокола.</p>
 */
@RestController
@RequestMapping("/integrations/legacy-wire")
public class LegacyMinaStatusController {

    private final LegacyMinaMessageService messageService;

    public LegacyMinaStatusController(LegacyMinaMessageService messageService) {
        this.messageService = messageService;
    }

    @GetMapping("/status")
    public LegacyMinaStatusResponse status() {
        return new LegacyMinaStatusResponse(
                "camel-mina-legacy-wire",
                LegacyMinaRoute.HOST,
                LegacyMinaRoute.PORT,
                messageService.getReceivedMessages(),
                messageService.getFailedMessages(),
                messageService.getLastEventId(),
                messageService.getLastError());
    }
}
