package org.cvepath.experiment.modules.documents.persistence;

import java.util.List;
import java.util.Optional;

import org.cvepath.experiment.modules.documents.domain.Document;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentRepository {

    private static final RowMapper<Document> ROW_MAPPER = (rs, rowNum) -> new Document(
            rs.getString("id"),
            rs.getString("title"),
            rs.getString("original_filename"),
            rs.getString("mime_type"),
            rs.getLong("size"),
            rs.getTimestamp("uploaded_at").toLocalDateTime(),
            rs.getString("storage_path"));

    private final JdbcClient jdbcClient;

    public DocumentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(Document document) {
        jdbcClient.sql("""
                        INSERT INTO documents (id, title, original_filename, mime_type, size, uploaded_at, storage_path)
                        VALUES (:id, :title, :originalFilename, :mimeType, :size, :uploadedAt, :storagePath)
                        """)
                .param("id", document.id())
                .param("title", document.title())
                .param("originalFilename", document.originalFilename())
                .param("mimeType", document.mimeType())
                .param("size", document.size())
                .param("uploadedAt", document.uploadedAt())
                .param("storagePath", document.storagePath())
                .update();
    }

    public Optional<Document> findById(String id) {
        return jdbcClient.sql("SELECT id, title, original_filename, mime_type, size, uploaded_at, storage_path FROM documents WHERE id = :id")
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    public List<Document> findAll() {
        return jdbcClient.sql("SELECT id, title, original_filename, mime_type, size, uploaded_at, storage_path FROM documents ORDER BY uploaded_at DESC, id DESC")
                .query(ROW_MAPPER)
                .list();
    }
}
