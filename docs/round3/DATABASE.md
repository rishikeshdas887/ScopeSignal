# ScopeSignal Round 3 database notes

## Local connection

- Local PostgreSQL: `127.0.0.1:5434`.
- The backend uses `DATABASE_URL` from `backend/.env` or the shell.
- The app database user has only `CREATE` on schema `public`.

## Existing tables

The V1 schema creates the session analysis storage, requirements, questions,
answers, ambiguities, missing decisions and related tables. V2 adds the
versioned session snapshot support. The application also stores briefs,
responses and audit data inside the session snapshot JSON where it has
always done so.

## V3 migration

`V3__round3_portal_and_signoff.sql` adds:

- `invitation_drafts`
- `invitation_rounds`
- `invitation_audit_events`
- `scope_signoffs`

The migration is additive and idempotent. It does not rewrite or delete
existing rows. The table creation is logged in `schema_migrations` as V1, V2
and V3.

## Draft and round storage

- Each invitation has one draft lifecycle.
- `draftVersion` is optimistic. A client draft save uses the current version.
  If the version differs, the server returns `409 DRAFT_CONFLICT`.
- Each round has its own submission record.
- Revocation, expiry or round deletion removes the invitation draft and adds
  an `EXPIRED` audit event when expiry happens.

## Sign-off storage

`scope_signoffs` is append-only. A sign-off is linked to a session version
and stores decision, reviewer, reason and source evidence. Sign-offs are
separate from version snapshots, so they do not change version numbers or
snapshot hashes.

## Data safety

- Never touch `/media/whitedevil/storage3/docker-recovery/`.
- Never run prune, initdb, pg_resetwal or destructive database commands.
- Take a backup before any schema change.
- The verified local backup was
  `/tmp/scopesignal_r3_pre_v3_backup.dump`.
- The V3 migration was applied additively. No existing data was lost.
- Production uses Render PostgreSQL 16.16 with the internal connection.

## Observed table counts (local verification)

- `sessions`: 86
- `invitations`: 31
- `drafts`: 0
- `rounds`: 10
- `audit`: 30
- `signoffs`: 5

These counts include rows created by the Round 3 integration tests.
