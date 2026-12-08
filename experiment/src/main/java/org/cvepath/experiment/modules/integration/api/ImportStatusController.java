package org.cvepath.experiment.modules.integration.api;

import org.cvepath.experiment.modules.integration.api.dto.ImportStatusResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ImportStatusController {

    @GetMapping("/healthz/admin")
    public ImportStatusResponse status() {
        return new ImportStatusResponse("document-import", "READY", 0, 0, null);
    }
}
