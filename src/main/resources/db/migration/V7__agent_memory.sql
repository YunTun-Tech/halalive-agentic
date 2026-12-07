-- 智能体记忆表（L3 唯一真源）
-- 只存 code，不存枚举名；历史版本保留，ACTIVE 唯一。

CREATE TABLE IF NOT EXISTS tb_agent_memory (
    id             BIGINT       NOT NULL,
    space_code     VARCHAR(32)  NOT NULL DEFAULT 'default',
    tenant_id      BIGINT       NOT NULL DEFAULT 0,
    scope_code     TINYINT      NOT NULL,
    scope_ref_id   BIGINT       NOT NULL DEFAULT 0,
    scope_path     VARCHAR(255) NOT NULL DEFAULT '',
    meaning_code   TINYINT      NOT NULL,
    lifecycle_code TINYINT      NOT NULL,
    storage_code   TINYINT      NOT NULL,
    load_policy    TINYINT      NOT NULL,
    source_code    TINYINT      NOT NULL,
    confidence_k   SMALLINT     NOT NULL DEFAULT 800,
    importance_k   SMALLINT     NOT NULL DEFAULT 600,
    status_code    TINYINT      NOT NULL,
    version        INT          NOT NULL DEFAULT 1,
    valid_from     BIGINT       NOT NULL DEFAULT 0,
    valid_to       BIGINT       NOT NULL DEFAULT 0,
    memory_key     VARCHAR(64)  NOT NULL,
    value_text     TEXT,
    lang           VARCHAR(16)  DEFAULT '',
    evidence       VARCHAR(255) DEFAULT '',
    created_at     BIGINT       NOT NULL DEFAULT 0,
    updated_at     BIGINT       NOT NULL DEFAULT 0,
    hit_count      INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_memory_ident (space_code, scope_path, memory_key, meaning_code, version),
    KEY idx_agent_memory_scope (space_code, scope_path, status_code),
    KEY idx_agent_memory_updated (space_code, updated_at)
) DEFAULT CHARSET = utf8mb4 COMMENT = '智能体记忆（L3）';
