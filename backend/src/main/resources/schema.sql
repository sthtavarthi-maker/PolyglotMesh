-- Day 30: saved programs owned by authenticated accounts.
-- Field limits mirror ProgramRequest (title 120, description 1000,
-- source code 100000 characters) and are enforced again at the API boundary.
CREATE TABLE IF NOT EXISTS programs (
    id VARCHAR(36) PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    source_code CLOB NOT NULL,
    language VARCHAR(32) NOT NULL,
    owner_id VARCHAR(36) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_programs_owner_updated
    ON programs (owner_id, updated_at DESC);
