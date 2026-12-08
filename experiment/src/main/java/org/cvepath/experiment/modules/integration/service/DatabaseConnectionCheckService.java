package org.cvepath.experiment.modules.integration.service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.cvepath.experiment.modules.integration.api.dto.DatabaseConnectionCheckRequest;
import org.cvepath.experiment.modules.integration.domain.DatabaseConnectionCheckException;
import org.cvepath.experiment.modules.integration.domain.DatabaseConnectionCheckResult;
import org.h2.util.JdbcUtils;
import org.springframework.stereotype.Service;

@Service
public class DatabaseConnectionCheckService {

    public DatabaseConnectionCheckResult check(DatabaseConnectionCheckRequest request) {
        String driverClassName = request.driverClassName();
        String jdbcUrl = request.jdbcUrl();
        String username = request.username();
        String password = request.password();
        try (Connection connection = JdbcUtils.getConnection(driverClassName, jdbcUrl, username, password);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT 1")) {
            if (!resultSet.next()) {
                throw new DatabaseConnectionCheckException("Проверочный запрос SELECT 1 не вернул строк");
            }
            return new DatabaseConnectionCheckResult(true, resultSet.getInt(1));
        } catch (SQLException | RuntimeException e) {
            throw new DatabaseConnectionCheckException(failureMessage(e));
        }
    }

    private static String failureMessage(Throwable e) {
        String reason = e.getMessage();
        if (reason == null || reason.isBlank()) {
            reason = e.getClass().getSimpleName();
        }
        int lineBreak = reason.indexOf('\n');
        if (lineBreak >= 0) {
            reason = reason.substring(0, lineBreak);
        }
        if (reason.length() > 300) {
            reason = reason.substring(0, 300);
        }
        return "Не удалось подключиться к внешней базе данных: " + reason;
    }
}
