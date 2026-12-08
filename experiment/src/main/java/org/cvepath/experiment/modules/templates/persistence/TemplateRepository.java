package org.cvepath.experiment.modules.templates.persistence;

import java.util.List;
import java.util.Optional;

import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TemplateRepository {

    private static final RowMapper<DocumentTemplate> ROW_MAPPER = (rs, rowNum) -> new DocumentTemplate(
            rs.getString("id"),
            rs.getString("name"),
            TemplateType.valueOf(rs.getString("type")),
            rs.getString("content"),
            rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("updated_at").toLocalDateTime());

    private final JdbcClient jdbcClient;

    public TemplateRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(DocumentTemplate template) {
        jdbcClient.sql("""
                        INSERT INTO document_templates (id, name, type, content, created_at, updated_at)
                        VALUES (:id, :name, :type, :content, :createdAt, :updatedAt)
                        """)
                .param("id", template.id())
                .param("name", template.name())
                .param("type", template.type().name())
                .param("content", template.content())
                .param("createdAt", template.createdAt())
                .param("updatedAt", template.updatedAt())
                .update();
    }

    public Optional<DocumentTemplate> findById(String id) {
        return jdbcClient.sql("SELECT id, name, type, content, created_at, updated_at FROM document_templates WHERE id = :id")
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    public List<DocumentTemplate> findAll() {
        return jdbcClient.sql("SELECT id, name, type, content, created_at, updated_at FROM document_templates ORDER BY name, id")
                .query(ROW_MAPPER)
                .list();
    }

    public void update(DocumentTemplate template) {
        jdbcClient.sql("""
                        UPDATE document_templates
                        SET name = :name, type = :type, content = :content, updated_at = :updatedAt
                        WHERE id = :id
                        """)
                .param("id", template.id())
                .param("name", template.name())
                .param("type", template.type().name())
                .param("content", template.content())
                .param("updatedAt", template.updatedAt())
                .update();
    }

    public void deleteById(String id) {
        jdbcClient.sql("DELETE FROM document_templates WHERE id = :id")
                .param("id", id)
                .update();
    }
}
