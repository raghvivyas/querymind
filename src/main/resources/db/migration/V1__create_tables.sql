-- ============================================================
-- QueryMind Database Schema
-- V1 — Initial tables: tenants, query_logs, users
-- ============================================================

CREATE TABLE IF NOT EXISTS tenants (
    tenant_id                VARCHAR(40)   PRIMARY KEY,
    name                     VARCHAR(100)  NOT NULL,
    jdbc_url_enc             TEXT          NOT NULL,
    db_username_enc          VARCHAR(255)  NOT NULL,
    db_password_enc          TEXT          NOT NULL,
    active                   BOOLEAN       NOT NULL DEFAULT TRUE,
    table_count              INTEGER       DEFAULT 0,
    total_queries            BIGINT        DEFAULT 0,
    schema_cache             TEXT,
    schema_last_refreshed_at TIMESTAMPTZ,
    last_query_at            TIMESTAMPTZ,
    registered_at            TIMESTAMPTZ   DEFAULT NOW(),
    created_at               TIMESTAMPTZ   DEFAULT NOW()
);

-- ────────────────────────────────────────────────────────────

CREATE TABLE IF NOT EXISTS query_logs (
    id                BIGSERIAL     PRIMARY KEY,
    tenant_id         VARCHAR(40)   NOT NULL,
    question          TEXT          NOT NULL,
    generated_sql     TEXT,
    row_count         INTEGER       DEFAULT 0,
    successful        BOOLEAN       NOT NULL,
    error_message     TEXT,
    tokens_used       INTEGER       DEFAULT 0,
    latency_ms        BIGINT        DEFAULT 0,
    ai_generated      BOOLEAN       DEFAULT FALSE,
    feedback_positive BOOLEAN,
    feedback_comment  TEXT,
    executed_by       VARCHAR(50),
    executed_at       TIMESTAMPTZ   DEFAULT NOW(),
    created_at        TIMESTAMPTZ   DEFAULT NOW()
);

CREATE INDEX idx_qlog_tenant_time ON query_logs (tenant_id, executed_at DESC);
CREATE INDEX idx_qlog_executed_at ON query_logs (executed_at DESC);
CREATE INDEX idx_qlog_successful  ON query_logs (successful);

-- ────────────────────────────────────────────────────────────

CREATE TABLE IF NOT EXISTS users (
    id         BIGSERIAL    PRIMARY KEY,
    username   VARCHAR(50)  NOT NULL UNIQUE,
    password   VARCHAR(255) NOT NULL,
    role       VARCHAR(20)  NOT NULL DEFAULT 'USER',
    tenant_id  VARCHAR(40),
    created_at TIMESTAMPTZ  DEFAULT NOW(),
    CONSTRAINT chk_role CHECK (role IN ('ADMIN','USER'))
);
