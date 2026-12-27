-- Round 3: server-persisted drafts, invitation rounds, invitation audit history and scope sign-offs.
-- Forward-only migration. Existing sessions and invitations stay unchanged.
CREATE TABLE IF NOT EXISTS invitation_drafts (
  invitation_id UUID PRIMARY KEY REFERENCES invitations(id) ON DELETE CASCADE,
  round_number INTEGER NOT NULL DEFAULT 1,
  answers JSONB NOT NULL DEFAULT '{}'::jsonb,
  version BIGINT NOT NULL DEFAULT 1,
  updated_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE IF NOT EXISTS invitation_rounds (
  id UUID PRIMARY KEY,
  invitation_id UUID NOT NULL REFERENCES invitations(id) ON DELETE CASCADE,
  round_number INTEGER NOT NULL,
  question_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
  status VARCHAR(20) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  published_at TIMESTAMPTZ,
  submitted_at TIMESTAMPTZ,
  CONSTRAINT invitation_rounds_unique UNIQUE (invitation_id, round_number)
);
CREATE INDEX IF NOT EXISTS idx_invitation_rounds_invitation ON invitation_rounds(invitation_id);
CREATE TABLE IF NOT EXISTS invitation_audit_events (
  id UUID PRIMARY KEY,
  invitation_id UUID NOT NULL REFERENCES invitations(id) ON DELETE CASCADE,
  event_type VARCHAR(40) NOT NULL,
  round_number INTEGER,
  actor VARCHAR(20) NOT NULL,
  detail VARCHAR(500) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_invitation_audit_invitation ON invitation_audit_events(invitation_id, created_at);
CREATE TABLE IF NOT EXISTS scope_signoffs (
  id UUID PRIMARY KEY,
  session_id UUID NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
  version_id VARCHAR(80) NOT NULL,
  previous_version_id VARCHAR(80),
  proposed_change TEXT NOT NULL,
  reviewer VARCHAR(120) NOT NULL,
  decision VARCHAR(30) NOT NULL,
  reason TEXT NOT NULL,
  source_evidence TEXT,
  client_response_id VARCHAR(80),
  affected_requirements JSONB NOT NULL DEFAULT '[]'::jsonb,
  affected_deliverables JSONB NOT NULL DEFAULT '[]'::jsonb,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_scope_signoffs_session_version ON scope_signoffs(session_id, version_id, created_at);
