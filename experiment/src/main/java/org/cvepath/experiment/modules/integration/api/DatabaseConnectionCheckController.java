package org.cvepath.experiment.modules.integration.api;

import org.cvepath.experiment.modules.integration.api.dto.DatabaseConnectionCheckRequest;
import org.cvepath.experiment.modules.integration.api.dto.DatabaseConnectionCheckResponse;
import org.cvepath.experiment.modules.integration.service.DatabaseConnectionCheckService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/integrations/databases")
public class DatabaseConnectionCheckController {

    private final DatabaseConnectionCheckService checkService;

    public DatabaseConnectionCheckController(DatabaseConnectionCheckService checkService) {
        this.checkService = checkService;
    }

    @PostMapping("/check")
    public DatabaseConnectionCheckResponse check(@RequestBody DatabaseConnectionCheckRequest request) {
        if (request.driverClassName() == null || request.driverClassName().isBlank()) {
            throw new IllegalArgumentException("driverClassName: обязательное поле запроса");
        }
        if (request.jdbcUrl() == null || request.jdbcUrl().isBlank()) {
            throw new IllegalArgumentException("jdbcUrl: обязательное поле запроса");
        }
        return DatabaseConnectionCheckResponse.from(checkService.check(request));
    }
}
