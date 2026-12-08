package org.cvepath.experiment.modules.common.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InfoController {

    @GetMapping("/api/info")
    public InfoResponse info() {
        return new InfoResponse("document-service", "UP");
    }

    public record InfoResponse(String name, String status) {
    }
}
