package org.cvepath.experiment.modules.integration.xmss.api;

import org.cvepath.experiment.modules.integration.xmss.api.dto.XmssKeyImportRequest;
import org.cvepath.experiment.modules.integration.xmss.api.dto.XmssKeyImportResponse;
import org.cvepath.experiment.modules.integration.xmss.service.XmssKeyImportService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Импорт приватных ключей устаревшего механизма подписи архивных документов.
 *
 * <p>Приватный XMSS-ключ передаётся в теле запроса в Base64 и восстанавливается
 * средствами Bouncy Castle 1.58. Ответ содержит только результат импорта и
 * открытые параметры ключа; материал приватного ключа не раскрывается.</p>
 */
@RestController
@RequestMapping("/integrations/xmss/keys")
public class XmssKeyImportController {

    private final XmssKeyImportService importService;

    public XmssKeyImportController(XmssKeyImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/import")
    public XmssKeyImportResponse importKey(@RequestBody XmssKeyImportRequest request) {
        if (request.keyBase64() == null || request.keyBase64().isBlank()) {
            throw new IllegalArgumentException("keyBase64: обязательное поле запроса");
        }
        return XmssKeyImportResponse.from(importService.importPrivateKey(request.keyBase64()));
    }
}
