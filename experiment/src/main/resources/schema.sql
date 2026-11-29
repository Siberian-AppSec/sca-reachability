CREATE TABLE IF NOT EXISTS documents (
    id                VARCHAR(36)  PRIMARY KEY,
    title             VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    mime_type         VARCHAR(127) NOT NULL,
    size              BIGINT       NOT NULL,
    uploaded_at       TIMESTAMP    NOT NULL,
    storage_path      VARCHAR(512) NOT NULL
);

CREATE TABLE IF NOT EXISTS document_templates (
    id         VARCHAR(36)  PRIMARY KEY,
    name       VARCHAR(255) NOT NULL,
    type       VARCHAR(16)  NOT NULL,
    content    CLOB         NOT NULL,
    created_at TIMESTAMP    NOT NULL,
    updated_at TIMESTAMP    NOT NULL
);
