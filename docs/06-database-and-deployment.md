# Database and Deployment

## Persistence modes
- **memory** (default): no `DATABASE_URL`. Sessions, invitations and feedback live in the
  process and are lost on restart. `/api/health` returns `"persistence":"memory"`.
- **postgres**: set `DATABASE_URL` (plus optional `DATABASE_USERNAME`, `DATABASE_PASSWORD`).
  The app creates a small HikariCP pool, verifies the connection, and applies SQL migrations
  from `backend/src/main/resources/db/migration` to `schema_migrations`.

### Migration summary (V1__init.sql)
- `sessions`: `id UUID PK`, `access_token_hash`, `created_at`, `updated_at`, `data TEXT`
  (JSON snapshot of analysis, brief, brief edits, responses and scope events).
- `invitations`: `id UUID PK`, `session_id FK -> sessions`, `token_hash UNIQUE`,
  `created_at`, `expires_at`, `status`, `responded_at`, `feedback_requested`,
  `feedback_submitted_at`, `brief_published_at`.
- `feedback`: `id UUID PK`, `invitation_id UNIQUE FK -> invitations`, `session_id`,
  four rating columns with `CHECK (1..5)`, `comment`, `consent_public`, `moderated`,
  `created_at`.
- `schema_migrations`: applied migration versions.

## Free, no-card database options
Use a provider-neutral PostgreSQL URL. Free no-card examples (verify current terms yourself):
- Neon free tier (serverless PostgreSQL; use the pooled or direct connection string).
- Supabase free project (PostgreSQL; use the direct connection string).
- Any local PostgreSQL for development.

Do not enable billing or enter card details. ScopeSignal does not provision a database itself.

Environment variables to set on Render (`sso-signal-backend`):
- `DATABASE_URL` (for example `postgresql://user:password@host:5432/dbname?sslmode=require`)
- `DATABASE_USERNAME` (optional if present in the URL)
- `DATABASE_PASSWORD` (optional if present in the URL)
- `DATABASE_POOL_SIZE` (default 3)
- `FEEDBACK_PUBLIC_THRESHOLD` (default 5)
- `FEEDBACK_MODERATION_KEY` (optional; needed to moderate public comments)

## Deployment status (honest)
- Frontend Vercel project: `scope-signal`, production URL `https://scope-signal-gray.vercel.app`.
- Backend Render service: `sso-signal-backend`, URL `https://scopesignal-backend.onrender.com`.
- In this extension pass: tests and production build passed locally. Deployment was not run.
- Database persistence is implemented and unit-tested via snapshot/repository tests and
  migration parsing, but no live PostgreSQL connection was configured or tested.
- A backend deploy without `DATABASE_URL` runs in memory and reports `"persistence":"memory"`.
- Set the variables above in Render before relying on persistence across restarts.

## Frontend routing
`frontend/vercel.json` rewrites non-asset paths to `/index.html`, so refreshing
`/analysis/<id>`, `/client/<token>` or `/insights` works on Vercel.
