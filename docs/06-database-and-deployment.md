# Database and Deployment

## Persistence modes
- **postgres** (production): `DATABASE_URL` points to Render PostgreSQL; optional
  `DATABASE_USERNAME`, `DATABASE_PASSWORD`. The app creates a small HikariCP pool
  (default 3), verifies the connection at startup, and applies SQL migrations from
  `backend/src/main/resources/db/migration` recorded in `schema_migrations`.
- **memory** (fallback for local development and tests): no `DATABASE_URL`. Sessions,
  invitations and feedback live in the process and are lost on restart. `/api/health`
  returns `"persistence":"memory"`.

### Migration summary
- `V1__init.sql`:
  - `sessions`: `id UUID PK`, `access_token_hash`, `created_at`, `updated_at`, `data TEXT`
    (JSON snapshot of analysis, brief, edits, responses and scope events).
  - `invitations`: `id UUID PK`, `session_id FK -> sessions`, `token_hash UNIQUE`,
    `created_at`, `expires_at`, `status`, `responded_at`, `feedback_requested`,
    `feedback_submitted_at`, `brief_published_at`.
  - `feedback`: `id UUID PK`, `invitation_id UNIQUE FK -> invitations`, `session_id`,
    four rating columns with `CHECK (1..5)`, `comment`, `consent_public`, `moderated`,
    `created_at`.
  - `schema_migrations`: applied migration versions.
- `V2__session_version.sql`: adds `sessions.version BIGINT NOT NULL DEFAULT 1` for the
  optimistic lock used by `JdbcSessionRepository.saveSession`.
- Session reads use `updated_at > NOW() - INTERVAL '2 hours'`; a session expires 2 hours
  after its last update. Invitations keep their own 1–30 day expiry.

## Live deployment (verified 24 December 2026)
- **Frontend**: Vercel project `scope-signal`, production URL
  https://scope-signal-gray.vercel.app. Vercel Git integration auto-deploys pushes to `main`
  using repository root with project Root Directory `frontend`.
- **Backend**: Render free Docker web service `scopesignal-backend`
  (`srv-dckoslt6e07s73culfng`), Singapore, https://scopesignal-backend.onrender.com.
  Auto-deploys on push to `main`.
- **Database**: Render free PostgreSQL `scopesignal-db`
  (`dpg-dcm4d649v7es73eaq5s0-a`), PostgreSQL 16.16, Singapore, created 23 Dec 2026,
  **expires 22 January 2027, 22:09 UTC**. Internal connection only (`ipAllowList` empty).
- **Health**: `GET /api/health` returned
  `{"aiMode":"gemini","status":"UP","persistence":"postgres","service":"scopesignal-backend"}`.
- **Render environment**: `DATABASE_URL` = internal connection string, `DATABASE_USERNAME`
  and `DATABASE_PASSWORD` empty (credentials are in the URL), `DATABASE_POOL_SIZE=3`,
  `FEEDBACK_PUBLIC_THRESHOLD=5`, `APP_CORS_ORIGINS=https://scope-signal-gray.vercel.app`,
  `AI_PROVIDER=auto`, `GEMINI_MODEL=gemini-3.5-flash-lite`. No `FEEDBACK_MODERATION_KEY`
  is set, so aggregate public comments stay disabled; consented reviews do not need it.
  No paid resource, card or billing is used.
- **Verified live**: session, edited requirement, two client responses and follow-up draft
  survived a Render restart (read back with the original session token). After a later
  redeploy, an older test session returned 404 because its last update was more than
  2 hours earlier (documented TTL), not because the database was lost.
- **Verified live browser flow (fresh private context, 24 Dec)**: `/` loaded in ~1.5 s;
  **Read client reviews** button visible at y=307 of 900 (mobile 390×844: y=286, no
  horizontal overflow); pre-warm `GET /api/health` returned 200 on load; click opened
  `/reviews`; page loaded in ~1.25 s (warm) with 0 console/HTTP errors; direct reload of
  `/reviews` worked. `/reviews` showed the honest empty state and 1 of 5 feedback
  submissions because the only production feedback did not consent to a public comment.
  No fake review was added.

## Free-tier behavior and limits
- Render free web services sleep after about 15 minutes of inactivity. The first request
  after sleep can take 30–60 seconds. ScopeSignal pre-warms `/api/health` on app load,
  shows wake copy on the workspace and reviews pages, and retries only GET requests on
  network errors and bare 502/503/504 responses (delays 2, 3, 5, 8, 12, 15 s). Analysis
  POST is sent once.
- Do not enable billing, add a card or choose a paid plan. The database expires on
  22 January 2027; after that a new free PostgreSQL and updated `DATABASE_URL` are needed.
  There is no managed backup on the free tier.
- `RATE_LIMIT_TRUST_FORWARDED_HEADERS` stays `false`.

## Local development
- Copy `backend/.env.example` to `backend/.env`; never commit `.env`.
- For local JDBC tests, point `DATABASE_URL` at a disposable local PostgreSQL without
  editing `.env`, for example:
  `export DATABASE_URL="${DATABASE_URL/127.0.0.1:5433/127.0.0.1:5434}"`.
  Verified run on 24 Dec 2026: 179 tests, 0 skipped.
- Local review E2E verification (24 Dec 2026) used a local PostgreSQL, a mock AI provider
  and synthetic test data on a local build: client sent 5-star feedback with public
  consent → "Read client reviews →" → `/reviews` showed the review immediately as an
  anonymised Palimpsest card → reload kept it; 0 console/HTTP errors.

## Frontend routing
`frontend/vercel.json` rewrites non-asset paths to `/index.html`, so refreshing
`/analysis/<id>`, `/client/<token>`, `/reviews` or `/insights` works on Vercel.
`/reviews` is an alias that renders the same page as `/insights`.


## Round 3 deployment notes (26–27 December 2026)

- No new migration: immutable scope versions are stored in `sessions.data` (`SessionSnapshot.scopeVersions`). Existing rows deserialize with an empty version list and fall back to event reconstruction until the next version is recorded.
- The existing Render free PostgreSQL 16.16 instance remains the production store; `/api/health` returned `{"status":"UP","aiMode":"gemini","service":"scopesignal-backend","persistence":"postgres"}` after the Round 3 deploy.
- Render deploy `5115ceeb` reached `live`; Vercel production `scope-signal` deployment for the same commit reached `READY`.
- Production verification used fresh browser contexts against `https://scope-signal-gray.vercel.app` and the Render backend: invitation links point to the production frontend, portal submission works, AI-assisted reconciliation is labelled, applied answers create versions, and compare shows source attribution. See `docs/07-security-audit.md` for the verification snapshot.
- Environment variables are unchanged: `GEMINI_API_KEY`, `GEMINI_MODEL`, `AI_PROVIDER`, `APP_PORT`, `APP_CORS_ORIGINS`, Gemini timeout variables, `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `DATABASE_POOL_SIZE`, and rate-limit variables. No new secret or paid service is required.
