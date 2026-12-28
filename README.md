# ScopeSignal

**From vague requests to clear expectations. One scope, understood by both sides.**

ScopeSignal turns an incomplete or vague client project request into a structured, evidence-backed project brief. It separates what the client stated (CONFIRMED), what is stated but unclear (UNCLEAR) and what is missing (MISSING). Every confirmed or unclear item keeps an exact quotation from the original request. Nothing becomes a confirmed requirement without backend checks and human review.

Built for **CodeWarriors India 2026** (BuildX / We Code Coders), Full-Stack Product Engineering track, by **Team SpeedVigilant** (Rishikesh Das).

**Live deployment (Round 3):** [scope-signal-gray.vercel.app](https://scope-signal-gray.vercel.app) · backend health [scopesignal-backend.onrender.com/api/health](https://scopesignal-backend.onrender.com/api/health) (`"persistence":"postgres"`).

## Current status

Working product through the Round 3 commitments: a secure client portal with server drafts and multiple rounds, guarded AI response reconciliation with a reviewer decision lifecycle, and versioned scope tracking with structured diff, impact, sign-off and export.

- Requirements, ambiguities, missing decisions and clarification questions are extracted and classified. Vague-word, missing-decision and question-priority rules run in the backend.
- Every quote is checked against the original request by the backend.
- Clarifications tab: question cards with priority and reason, editable text, approval, remove, reorder and add custom question.
- Client portal: invitation link with one-time token, expiry and revoke, no client account, approved questions only, draft autosave with optimistic version, multi-round follow-ups.
- Client responses tab: deterministic answer states plus an optional Gemini advisor. Nothing enters the scope without a freelancer decision.
- Reviewer decisions: `DRAFT`, `APPROVED`, `REJECTED`, `CLARIFICATION_REQUESTED`, `SETTLED`. Reject, clarification request and settle actions require a reason.
- Scope versions: immutable hashed snapshots, structured version diff, impact summary, append-only sign-offs and Markdown impact export.
- Production uses Vercel frontend + Render backend + Render PostgreSQL 16.16 (free).

## Round 3 official commitments

All three Round 3 commitments are implemented, tested and deployed.

| Official commitment | Implemented | Tested | Deployed | Evidence |
|---|---|---|---|---|
| **1. Interactive client response portal** | Yes | Yes | Yes (production verified) | One-time hashed invitation token, expiry, revoke, no client account, approved questions only, single submission, draft autosave with `409 DRAFT_CONFLICT`, draft restore, and multi-round follow-up publication. |
| **2. Response reconciliation and adaptive clarification** | Yes | Yes | Yes (production verified) | Deterministic answer states plus optional Gemini advisor with strict schema, evidence quote and question-id validation, deterministic fallback, unapproved follow-up drafts, and reviewer decision lifecycle. |
| **3. Scope evolution ledger and impact comparison** | Yes | Yes | Yes (production verified) | Hashed immutable snapshots, structured diff with origin/source/affected deliverable, impact summary, append-only sign-off and Markdown impact export. |

Supporting work:

| Capability | Status | Notes |
|---|---|---|
| Cold-start safe wake flow | Yes | Health pre-warm + GET retries. |
| Anonymous client satisfaction and public insights/reviews | Yes | Consented reviews are anonymised. |
| PostgreSQL persistence | Yes | V3 adds invitation drafts, rounds, audit events and sign-offs. |
| Security | Yes | Hashed tokens, CORS allow-list, rate limits, security headers. |
| Dark mode | Yes | Persistent saved/system theme with ferrofluid toggle, cross-tab sync, reduced-motion fallback; verified in Chromium and Firefox (local and production). |
| Security hardening | Yes | Open-round approved-question filter, bounded rate-limiter map (20k), 1 MB Gemini response cap, redacted security logging; 150-control audit (128 PASS, 11 PARTIAL, 8 NOT VERIFIED, 0 FAIL). |

Important honesty notes:

- Backend tests use the mock AI provider and never call the production database. JDBC integration tests use local PostgreSQL.
- Local Playwright and production Playwright runs used real Gemini and had 0 console/page errors.
- Base container image OS scan not completed (no OS scanner installed and no Docker daemon).
- Full cross-browser matrix and real mobile device tests were not run; Chromium and Firefox desktop and mobile-viewport checks passed.
- WebKit browser build is unavailable on the host (missing required libraries).
- Render PostgreSQL expires on 22 January 2027, 22:09 UTC.

### Round 3 verification snapshot (27 December 2026)

- Backend: **226 tests in 39 classes, 0 failures, 0 errors, 0 skipped**.
- Frontend: **96 tests in 17 files, 0 failures**.
- Frontend production build passes.
- Local Playwright E2E: analysis -> approve questions -> invitation -> draft save/restore in a fresh browser context -> submit round 1 -> follow-up draft -> publish round 2 -> client submission round 2 -> reviewer approval and settle -> versions, diff, impact, sign-off, export, brief. 0 console/page errors (Chromium had 3 expected aborted pre-warm health checks at browser close; Firefox 0).
- Production Playwright E2E: the same flow on the live services. 0 console/page errors (Chromium had 2 expected aborted pre-warm health checks at browser close).
- Dark mode/theme verification: 28 steps per browser (Chromium and Firefox) locally and on production; persistence, cross-tab sync, system preference override, reduced motion, first paint, route coverage, mobile viewport and contrast checks included.
- Clean clone verification: fresh clone from GitHub. Java 21, Maven 3.9.12, Node 24, npm 11. Backend compile, frontend build, backend tests and frontend tests pass. Backend tests: 226 in 39 classes, 0 failures. Frontend tests: 96 in 17 files, 0 failures (run with limited workers in this environment).
- Local judge journey with mock AI: the full workflow re-run on a local stack with disposable PostgreSQL. All 19 records pass. 0 console errors.
- Targeted reliability tests: 17 tests, 0 failures.
- Cross-browser: Chromium (headless Chrome 159) and Firefox journeys pass all records with 0 console errors.
- Production smoke: frontend HTTP 200 on `/`, `/client/test-token`, `/insights` and `/reviews`. Backend health HTTP 200 with `aiMode=gemini` and `persistence=postgres`.

### New REST endpoints

Freelancer:

- `POST /api/analyses`
- `GET /api/analyses/{id}`
- `PUT /api/analyses/{id}/requirements/{requirementId}`
- `POST /api/analyses/{id}/requirements/{requirementId}/review`
- `PUT /api/analyses/{id}/questions`
- `POST /api/analyses/{id}/questions/accept-unreviewed`
- `POST /api/analyses/{id}/invitations`
- `GET /api/analyses/{id}/invitations`
- `POST /api/analyses/{id}/invitations/{invitationId}/revoke`
- `POST /api/analyses/{id}/invitations/{invitationId}/request-feedback`
- `POST /api/analyses/{id}/invitations/{invitationId}/rounds`
- `GET /api/analyses/{id}/invitations/{invitationId}/history`
- `GET /api/analyses/{id}/insights`
- `GET /api/analyses/{id}/versions`
- `GET /api/analyses/{id}/versions/compare`
- `GET /api/analyses/{id}/versions/{versionId}/signoffs`
- `POST /api/analyses/{id}/versions/{versionId}/signoffs`
- `GET /api/analyses/{id}/versions/impact-report`

Public client portal:

- `GET /api/client/{token}`
- `PUT /api/client/{token}/draft`
- `POST /api/client/{token}/responses`
- `POST /api/client/{token}/feedback`

Public aggregate:

- `GET /api/insights/satisfaction`
- `POST /api/insights/feedback/{feedbackId}/moderation`

### Frontend routes

- `/` role gate
- `/analysis/:sessionId` analysis workspace with Requirements, Clarifications, Client responses, Scope brief, Client portal and Clarity & ledger tabs
- `/client/:token` client portal
- `/reviews` and `/insights` public client reviews and aggregate insights


## Stack

| Part | Technology |
|---|---|
| Frontend | React 19, TypeScript, Vite 8, hand-written CSS, Vitest |
| Backend | Java 21, Spring Boot 4.1.1, Spring Web MVC, Jackson 3, Maven |
| AI | Google Gemini REST `generateContent` with JSON schema (`gemini-3.5-flash-lite` by default) |
| State | PostgreSQL persistence when `DATABASE_URL` is set (production); explicit in-memory fallback for development (see `docs/06-database-and-deployment.md`) |

## Repository layout

```
scopesignal/
  README.md
  docs/                 architecture, API contract, AI schema and evidence rules, UI flow, progress log
  backend/              Spring Boot REST API (port 8081)
  frontend/             React + TypeScript + Vite app (port 5173)
```

## Prerequisites

- Java 21 and Maven 3.9+
- Node.js 20+ (Node 24 verified) and npm
- Optional: a Google Gemini API key from https://aistudio.google.com/api-keys

## Local setup

### 1. Backend

```sh
cd backend
cp .env.example .env
# Optional: edit .env and set GEMINI_API_KEY=...
# With no key the backend runs in mock mode (no external calls).

# Load .env into the shell, then start Spring Boot:
set -a; . ./.env; set +a
mvn spring-boot:run
```

Notes:

- Backend port is `APP_PORT` (default **8081**). Do not use `PORT`: some shells
  preset it (for example `PORT=0`).
- Maven uses `~/.m2` by default and npm uses `~/.npm` by default.
- Health check: `curl http://127.0.0.1:8081/api/health`

### 2. Frontend

```sh
cd frontend
npm install
npm run dev
```

Open http://127.0.0.1:5173 . In development Vite forwards `/api` to
`http://127.0.0.1:8081`.

For a production build set `VITE_API_BASE_URL` to the public backend URL and run:

```sh
npm run build
```

## Environment variables

### Backend (`backend/.env`)

| Variable | Default | Purpose |
|---|---|---|
| `GEMINI_API_KEY` | empty | Gemini API key. Server-side only. Never commit it. |
| `GEMINI_MODEL` | `gemini-3.5-flash-lite` | Model id. Other current options: `gemini-helium`, `gemini-3.8-flash`. |
| `AI_PROVIDER` | `auto` | `auto` (Gemini when key is set), `gemini`, or `mock`. |
| `APP_PORT` | `8081` | Backend port. |
| `APP_CORS_ORIGINS` | `http://localhost:5173,http://127.0.0.1:5173` | Comma-separated allowed frontend origins. |
| `GEMINI_CONNECT_TIMEOUT_MS` | `10000` | Connect timeout. |
| `GEMINI_READ_TIMEOUT_MS` | `30000` | Read timeout. |
| `RATE_LIMIT_ANALYSIS_LIMIT` | `5` | `POST /api/analyses` requests allowed per client IP in the analysis window. |
| `RATE_LIMIT_ANALYSIS_WINDOW_SECONDS` | `60` | Analysis rate-limit window in seconds. |
| `RATE_LIMIT_CLIENT_LIMIT` | `120` | Other `/api` requests allowed per client IP in the client window. |
| `RATE_LIMIT_CLIENT_WINDOW_SECONDS` | `60` | Client rate-limit window in seconds. |
| `RATE_LIMIT_SESSION_WRITE_LIMIT` | `40` | Non-GET session requests allowed per session id in the session write window. |
| `RATE_LIMIT_SESSION_WRITE_WINDOW_SECONDS` | `60` | Session write rate-limit window in seconds. |
| `RATE_LIMIT_TRUST_FORWARDED_HEADERS` | `false` | Set `true` only behind a reverse proxy that overwrites `X-Forwarded-For`. |

### Frontend (`frontend/.env`)

| Variable | Default | Purpose |
|---|---|---|
| `VITE_API_BASE_URL` | empty | Backend base URL. Empty means same origin (Vite proxy in development). Never put secrets here. |

## API

Base path `/api`. Every `/api/analyses/{id}` and `/api/analyses/{id}/**` call
needs the `X-Session-Token` header with the access token returned once by
`POST /api/analyses`. Without it, or with a wrong token, the API returns 403
`FORBIDDEN`; an unknown or malformed session id returns 404 `NOT_FOUND`.
`/api/health` and `POST /api/analyses` need no token.

Errors always have this shape:

```json
{ "error": { "code": "VALIDATION_FAILED", "message": "human readable text", "fields": { "requestText": "..." } } }
```

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | `{ status: "UP", service, aiMode: "gemini" \| "mock" }` |
| POST | `/api/analyses` | Body `{ "requestText": "..." }`. Returns 201 `{ session, accessToken }`. The token is returned only here. |
| GET | `/api/analyses/{id}` | Returns the stored session. Needs `X-Session-Token`. 404 when unknown or expired; 403 when the token is missing or wrong. |
| PUT | `/api/analyses/{id}/requirements/{reqId}` | Body `{ "text", "status"?, "category"? }`. Edits one requirement and runs the evidence rules again. Returns the updated requirement. |
| POST | `/api/analyses/{id}/requirements/{reqId}/review` | Body `{ "decision": "ACCEPT" \| "REJECT" }`. Records the freelancer's review of a requirement. Returns the updated requirement. |
| PUT | `/api/analyses/{id}/questions` | Replaces the question list with the freelancer's edits, approval and order. Returns the saved list. |
| POST | `/api/analyses/{id}/questions/accept-unreviewed` | Marks every question as approved. Returns the saved list. |
| GET | `/api/analyses/{id}/brief` | Returns the scope brief (composed on first request). |
| PUT | `/api/analyses/{id}/brief` | Saves the freelancer's edits to the editable brief fields. The backend stores only the fields that differ from the generated brief and keeps them when accepted data changes. |
| POST | `/api/analyses/{id}/brief/regenerate` | Rebuilds the brief from accepted data and removes all manual edits (the UI asks for confirmation first). |
| GET | `/api/analyses/{id}/export?format=md` | Downloads the brief as Markdown (`text/markdown`, filename `scopesignal-scope-brief.md`). |
| POST | `/api/analyses/{id}/responses` | Body `{ "responseText": "...", "answers"?: [{ "questionId", "answerText" }] }`. With `answers`, only those question ids are mapped and each answer must appear in `responseText`. Without `answers`, only a strict numbered list from `1.` is accepted; other text returns 400 `VALIDATION_FAILED` on field `responseText`. Returns 201 `{ responses }`. |
| PUT | `/api/analyses/{id}/responses/{responseId}/answers/{answerId}` | Saves the review of one answer (state, answer text, interpretation, `applyToScope`). Returns `{ responses }`. |

Error codes: `VALIDATION_FAILED` (400), `FORBIDDEN` (403), `NOT_FOUND` (404),
`METHOD_NOT_ALLOWED` (405), `PAYLOAD_TOO_LARGE` (413), `RATE_LIMITED` (429,
with `Retry-After` seconds header), `AI_UNAVAILABLE` (502), `AI_INVALID_OUTPUT`
(502), `AI_TIMEOUT` (504), `INTERNAL` (500). API responses also send
`Cache-Control: no-store`, `Pragma: no-cache`, `X-Content-Type-Options: nosniff`,
`Referrer-Policy: no-referrer` and `X-Frame-Options: DENY`.

Full contract: [docs/02-api-and-data-model.md](docs/02-api-and-data-model.md).

## How the evidence checks work

1. The browser sends the request text. The backend validates it (100 to 20,000
   characters, no control characters) and keeps the original text unchanged.
2. The AI provider returns JSON. `AiOutputParser` enforces the schema: required
   fields, enum values, length limits, no unknown fields. Bad output is rejected,
   never patched.
3. `EvidenceValidator` checks each candidate:
   - CONFIRMED / UNCLEAR need a quotation that exists in the original request.
     Matching ignores case, spacing, curly quotes and dashes, and stores the
     exact source text.
   - MISSING items must have an empty quotation.
   - A CONFIRMED item whose text contains a vague word is downgraded to UNCLEAR.
   - A requirement that adds numbers not present in its quotation is flagged
     "Needs review".
   - Anything unsupported is marked "Needs review" and excluded from use until a
     person accepts it.
   - An AI-listed vague term is shown only when the term occurs in the request.
     Its quote is replaced by the exact source text when the model's quote is
     not found.
   - AI "missing decision" candidates are dropped when a confirmed requirement
     already settles that topic. A DESIGN_REFERENCE topic counts as settled only
     when the requirement is a design reference or example; a budget, cost or
     other unrelated constraint does not settle it.
   - A reviewed client answer adds or updates a requirement only when the
     freelancer saves it with "Use this answer in the scope brief" ticked.
4. The result is shown in three groups: Confirmed, Unclear, Missing, each with
   its evidence and source label.

Client answers follow the same rule: the text must come from the client
response, explicit answers map by stable question id, ambiguous answers stay
unresolved, the backend suggests a state with fixed rules, and nothing enters
the brief until the freelancer reviews and applies it.

Rules in detail: [docs/03-ai-schema-and-evidence-rules.md](docs/03-ai-schema-and-evidence-rules.md).

## Tests

Automated tests never call the real Gemini API. The mock provider, fixed
fixtures and a local mock HTTP server (`GeminiAiProviderTest`) are used instead.

```sh
# Backend (JUnit 5; set DATABASE_URL to a disposable PostgreSQL for JDBC tests)
cd backend
mvn test

# Frontend (Vitest + Testing Library)
cd frontend
npm test

# Typecheck and production build
npm run build
```

Verified on 27 December 2026 (rerun): backend **226 tests in 39 classes, 0 failures, 0 errors, 0 skipped**; frontend **96 tests in 17 files, 0 failures**; production build passed. Live browser and API checks ran separately against production (see `docs/round3/TEST_REPORT.md`).

## Sample request for demos

```
Hi, we need a modern five-page website built quickly for our small consulting business. The client will provide the content. We want it to look professional and attractive so visitors trust us.
```

The same text is available in the app with the **Use sample request** button.

## Privacy and security

- `GEMINI_API_KEY` stays on the backend in environment variables. It is never
  sent to the browser. `.env` files are ignored by git.
- Request text and client responses are not written to application logs.
- Request bodies are limited to 64 KB, also when a body is sent without a
  Content-Length. CORS allows only the configured origins.
- Session access needs both the session id in the URL and the matching
  `X-Session-Token` header. Session ids are UUIDv4 values from `SecureRandom`;
  tokens are 256-bit random values stored only as SHA-256 hashes. Responses
  carry no-store, no-referrer, nosniff and frame-deny headers. The token is
  kept in `sessionStorage` for the browser tab; a link copied to another
  browser or tab opens the analysis only in the tab that created it.
- Rate limits are in memory per backend process. With more than one backend
  instance, limits are per instance. Set `RATE_LIMIT_TRUST_FORWARDED_HEADERS=true`
  only behind a reverse proxy that overwrites `X-Forwarded-For`.
- Known limitations: production sessions are stored in PostgreSQL and expire after 2 hours without updates (in-memory fallback clears on restart when `DATABASE_URL` is unset); there is no user login or account system (the session URL plus browser-tab token is the access capability); rate limits are per process; unnumbered pasted answers are rejected unless the freelancer maps answers to questions; deterministic conflict checks compare numbers only, while AI conflict suggestions depend on Gemini and require freelancer review; AI reconciliation can be unavailable or slower under free-tier quota, in which case deterministic rules are used; client portal drafts are stored server-side with optimistic version locking; each invitation accepts one response per round; the free PostgreSQL database expires on 22 January 2027; base container image scanning was not completed.
- Client reviews: only comments with explicit public consent are shown. They are anonymised (email, URL, phone, @handle removed) and appear immediately, even below the 5-submission statistics threshold. Aggregate comments additionally require moderation with `X-Moderation-Key`. No fake reviews or placeholder ratings are used; the live page shows an honest empty state until a real consenting review arrives.
- The UI states clearly that request text is sent to Google Gemini for analysis
  when a key is configured. Do not paste secrets or passwords.

## Development integrity and disclosures

- Development timeline: a functional ScopeSignal prototype existed before the
  official Round 2 build window. Round 2 work continued from that prototype;
  the documented phases are recorded in `docs/PROGRESS.md`. No unrelated
  existing project was copied or reused.
- AI assistance and external services used:
  - **Freebuff (CodebuffAI)**: AI-assisted architecture, coding and tests.
  - **Antigravity**: coding and development assistance.
  - **ChatGPT**: product planning, architecture discussions, prompts and
    technical review.
  - **Google Gemini API**: runtime AI integration for analysis of pasted
    request text.
  - **Claude Code**: not used. **Stitch / CodeRabbit MCP**: not connected and not used.
  - **Deployment and verification (24 Dec 2026)**: Freebuff assisted with the review-page fix, PostgreSQL wiring, live deployment, tests, scans and this documentation, using the existing Vercel and Render free accounts.
  - **Round 3 implementation and verification (27–28 December 2026)**: Freebuff implemented the three official commitments, tests, Playwright checks and documentation; verification used local PostgreSQL, real Gemini, headless Chrome and the existing Vercel/Render free accounts. No paid services were used.
- Libraries: Spring Boot, React, Vite, Vitest, Testing Library and Maven
  dependencies, all under their own open-source licences. No paid, proprietary
  or copied template assets are used.

## More documents

- [docs/01-architecture.md](docs/01-architecture.md)
- [docs/02-api-and-data-model.md](docs/02-api-and-data-model.md)
- [docs/03-ai-schema-and-evidence-rules.md](docs/03-ai-schema-and-evidence-rules.md)
- [docs/04-ui-flow.md](docs/04-ui-flow.md)
- [docs/PROGRESS.md](docs/PROGRESS.md)
- [docs/07-security-audit.md](docs/07-security-audit.md)
- [docs/round3/ARCHITECTURE.md](docs/round3/ARCHITECTURE.md)
- [docs/round3/DATABASE.md](docs/round3/DATABASE.md)
- [docs/round3/SECURITY.md](docs/round3/SECURITY.md)
- [docs/round3/TEST_REPORT.md](docs/round3/TEST_REPORT.md)
- [docs/round3/WORK_LOG.md](docs/round3/WORK_LOG.md)
- [docs/round3/ROADMAP.md](docs/round3/ROADMAP.md)
- [docs/round3/CHECKLIST.md](docs/round3/CHECKLIST.md)
- Round 2 submission PDF: [ScopeSignal_Round2_Submission_SpeedVigilant.pdf](ScopeSignal_Round2_Submission_SpeedVigilant.pdf)
- Round 2 submission source and screenshots: [docs/round2/](docs/round2/)
- Round 3 submission PDF (15-page final judge-facing PDF): [ScopeSignal_Round3_Submission_SpeedVigilant.pdf](ScopeSignal_Round3_Submission_SpeedVigilant.pdf)
- Round 3 submission source and real screenshots: [docs/round3/](docs/round3/)
- Structured final report (sections A-M): [FINAL_REPORT.md](FINAL_REPORT.md)
