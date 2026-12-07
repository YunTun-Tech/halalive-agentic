-- 智能体运行轨迹：一次执行一行，用于回放与归因。
CREATE TABLE IF NOT EXISTS tb_agent_trace (
    id                VARCHAR(64)  NOT NULL COMMENT '轨迹 id',
    agent_id          VARCHAR(64)  NOT NULL DEFAULT '',
    mode              VARCHAR(32)  NOT NULL DEFAULT '',
    session_id        VARCHAR(64)           DEFAULT NULL,
    input_text        TEXT,
    output_text       TEXT,
    steps             INT          NOT NULL DEFAULT 0,
    tool_calls_json   TEXT,
    prompt_tokens     BIGINT       NOT NULL DEFAULT 0,
    completion_tokens BIGINT       NOT NULL DEFAULT 0,
    success           TINYINT      NOT NULL DEFAULT 0,
    error_text        VARCHAR(1024)         DEFAULT NULL,
    started_at        BIGINT       NOT NULL DEFAULT 0,
    elapsed_ms        BIGINT       NOT NULL DEFAULT 0,
    created_at        BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_agent_trace_agent (agent_id, started_at),
    KEY idx_agent_trace_session (session_id, started_at)
) DEFAULT CHARSET = utf8mb4 COMMENT = '智能体运行轨迹';
