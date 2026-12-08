package org.cvepath.experiment.modules.audit.persistence;

import java.util.List;

import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditEvent;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AuditEventRepository {

    private static final RowMapper<AuditEvent> ROW_MAPPER = (rs, rowNum) -> new AuditEvent(
            rs.getString("id"),
            rs.getTimestamp("event_time").toLocalDateTime(),
            rs.getString("actor"),
            AuditAction.valueOf(rs.getString("action")),
            AuditResourceType.valueOf(rs.getString("resource_type")),
            rs.getString("resource_id"),
            rs.getString("details"));

    private final JdbcClient jdbcClient;

    public AuditEventRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(AuditEvent event) {
        jdbcClient.sql("""
                        INSERT INTO audit_events (id, event_time, actor, action, resource_type, resource_id, details)
                        VALUES (:id, :eventTime, :actor, :action, :resourceType, :resourceId, :details)
                        """)
                .param("id", event.id())
                .param("eventTime", event.eventTime())
                .param("actor", event.actor())
                .param("action", event.action().name())
                .param("resourceType", event.resourceType().name())
                .param("resourceId", event.resourceId())
                .param("details", event.details())
                .update();
    }

    public List<AuditEvent> findAll() {
        return jdbcClient.sql("""
                        SELECT id, event_time, actor, action, resource_type, resource_id, details
                        FROM audit_events
                        ORDER BY event_time DESC, id DESC
                        """)
                .query(ROW_MAPPER)
                .list();
    }
}
