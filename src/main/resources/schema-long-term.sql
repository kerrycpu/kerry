CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS long_term_memories (
    id         BIGSERIAL PRIMARY KEY,
    user_id    VARCHAR(128) NOT NULL,
    fact       TEXT         NOT NULL,
    embedding  vector(768) NOT NULL,
    created_at TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ltm_user ON long_term_memories(user_id);
