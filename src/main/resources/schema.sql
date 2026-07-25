CREATE TABLE IF NOT EXISTS conversations (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id     VARCHAR(128) NOT NULL,
    role        VARCHAR(16)  NOT NULL,
    content     TEXT         NOT NULL,
    created_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_conv_user_time ON conversations(user_id, created_at);

CREATE TABLE IF NOT EXISTS agent_traces (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id      VARCHAR(128) NOT NULL,
    user_message TEXT         NOT NULL,
    round        INT          NOT NULL DEFAULT 1,
    tool_name    VARCHAR(64),
    tool_input   TEXT,
    tool_result  TEXT,
    final_reply  TEXT,
    latency_ms   BIGINT,
    created_at   TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trace_user_time ON agent_traces(user_id, created_at);

-- 完整 Agent 链路：一次用户消息对应一条记录，events 为 JSON 时间线
CREATE TABLE IF NOT EXISTS agent_trace_sessions (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id          VARCHAR(128) NOT NULL,
    user_message     TEXT         NOT NULL,
    message_type     VARCHAR(32)  NOT NULL,
    handler          VARCHAR(64),
    status           VARCHAR(16)  NOT NULL DEFAULT 'success',
    final_reply      TEXT,
    total_latency_ms BIGINT,
    events           CLOB         NOT NULL,
    created_at       TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trace_session_user_time ON agent_trace_sessions(user_id, created_at);
