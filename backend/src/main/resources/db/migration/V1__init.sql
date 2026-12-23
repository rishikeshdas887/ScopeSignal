-- ScopeSignal persistence schema (PostgreSQL)
CREATE TABLE IF NOT EXISTS sessions (
    id UUID PRIMARY KEY,
    access_token_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    data TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sessions_updated_at ON sessions (updated_at);

CREATE TABLE IF NOT EXISTS invitations (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(20) NOT NULL,
    responded_at TIMESTAMPTZ,
    feedback_requested BOOLEAN NOT NULL DEFAULT FALSE,
    feedback_submitted_at TIMESTAMPTZ,
    brief_published_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_invitations_session ON invitations (session_id);
CREATE INDEX IF NOT EXISTS idx_invitations_token_hash ON invitations (token_hash);

CREATE TABLE IF NOT EXISTS feedback (
    id UUID PRIMARY KEY,
    invitation_id UUID NOT NULL UNIQUE REFERENCES invitations(id) ON DELETE CASCADE,
    session_id UUID NOT NULL,
    clarity_rating INT NOT NULL CHECK (clarity_rating BETWEEN 1 AND 5),
    usefulness_rating INT NOT NULL CHECK (usefulness_rating BETWEEN 1 AND 5),
    accuracy_rating INT NOT NULL CHECK (accuracy_rating BETWEEN 1 AND 5),
    overall_rating INT NOT NULL CHECK (overall_rating BETWEEN 1 AND 5),
    comment TEXT,
    consent_public BOOLEAN NOT NULL DEFAULT FALSE,
    moderated BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_created_at ON feedback (created_at);
