# ScopeSignal

**From vague requests to clear expectations. One scope, understood by both sides.**

ScopeSignal turns an incomplete or vague client project request into a structured,
evidence-backed project brief. It separates what the client stated (CONFIRMED),
what is stated but unclear (UNCLEAR) and what is missing (MISSING). Every
confirmed or unclear item keeps an exact quotation from the original request.
Nothing becomes a confirmed requirement without backend checks and human review.

Built for **CodeWarriors India 2026** (BuildX / We Code Coders), Full-Stack
Product Engineering track, by **Team SpeedVigilant** (Rishikesh Das).

## Current status

Working product through Phase 6, hardened in the production hardening pass:

**Paste request -> backend -> AI provider -> schema check -> quote validation -> results -> Clarifications tab -> Client responses tab (reconcile and review) -> Scope brief tab (edit, copy, download).**

- Requirements, ambiguities, missing decisions and clarification questions are
  extracted and classified. Vague-word, missing-decision and question-priority
  rules run in the backend, so gaps stay visible even if the AI misses them.
- Every quote is checked against the original request by the backend. Failed
  checks are flagged "Needs review".
- Requirements tab: the freelancer can accept, reject or edit each requirement.
  An edit re-runs the evidence rules. Anything unverified or unsupported stays
  "Needs review" and stays out of the brief until a person accepts it.
- Clarifications tab: question cards with priority and written reason, editable
  text, answer type, options, Other / Not decided toggles, approve, remove,
  reorder, add custom question and "Mark all as approved".
- AI provider modes: Google Gemini (real) and a local heuristic mock (no API
  call). The mock is used when no API key is set.
- Scope brief tab: built from accepted data only. Confirmed deliverables,
  checklist, unresolved decisions, "To be confirmed" fields, clarification
  history and disclaimer. Editable fields can be saved, copied as Markdown or
  downloaded as `.md`. Manual edits are kept when accepted data changes, and
  the brief lists the sections you edited. "Regenerate from accepted data"
  asks for confirmation first because it replaces all manual edits.
- Client responses tab: paste the client's answers exactly as received, and
  fill in the optional per-question fields when you want exact control. The
  backend matches each answer to an approved question with fixed rules (no AI
  call), keeps the exact text as evidence, and suggests a state (fully answered,
  partially answered, ambiguous, conflicting, unanswered). Each explicit answer
  maps by stable question id and must be copied from the response text. Without
  explicit mapping, only a complete numbered list (`1.`, `2.`, ...) is accepted;
  an unnumbered or ambiguous response is rejected with a clear message instead
  of being guessed. You review each answer, edit the interpretation, override
  the state and choose whether it enters the brief. Only reviewed answers change
  the scope. The brief shows each round in the clarification history.
- Session security: session ids are random UUIDv4 values. Each new analysis
  also returns a random 256-bit access token once. Every session API call must
  send it as `X-Session-Token`; the token is stored only as a SHA-256 hash on
  the server. The browser keeps the token in `sessionStorage` for that tab, so
  the no-login judge flow still works. A known session id without the right
  token returns 403.
- Rate limits on `/api` (in memory, per backend process): 5 analyses per client
  per 60 s, 120 other API requests per client per 60 s, and 40 non-GET session
  changes per session per 60 s. A limited request returns 429 `RATE_LIMITED`
  with a `Retry-After` header.
- Planned next phases: shareable client portal and deployment.

## Round 3 extension status

Three product improvements are now implemented on top of the existing workflow.

| Capability | Implemented | Tested | Deployed | Notes |
|---|---|---|---|---|
| Cold-start safe wake flow (health GET retries, single analysis POST) | Yes | Yes | No (this pass) | Existing live deploy still has the earlier retry fix |
| Interactive Client Response Portal (`/client/:token`) | Yes | Yes | No (this pass) | Invitation links, revoke, one response, approved questions only |
| Clarity progress analytics + scope ledger/version compare | Yes | Yes | No (this pass) | Freelancer tab "6 · Clarity & ledger" |
| Anonymous client satisfaction + public `/insights` | Yes | Yes | No (this pass) | Threshold 5 submissions; moderated consented comments only |
| PostgreSQL persistence (sessions, invitations, feedback, scope events) | Yes | Yes (unit/snapshot) | No | Needs a free `DATABASE_URL` on Render; no live database tested yet |

Important honesty notes:
- Without `DATABASE_URL` the backend reports `"persistence":"memory"` in `/api/health`. Data is
  lost on restart in that mode and the app does not claim it is saved permanently.
- No database has been provisioned. To enable persistence set `DATABASE_URL`,
  `DATABASE_USERNAME` and `DATABASE_PASSWORD` in the Render service environment.
- Tests do not call Gemini or a live database.
- Documentation: `docs/05-security-and-privacy.md`, `docs/06-database-and-deployment.md`.

### New REST endpoints

Freelancer (session token required, `X-Session-Token`):
- `POST /api/analyses/{id}/invitations` body `{ expiresInDays }` -> `{ invitation, token }` (token returned once)
- `GET /api/analyses/{id}/invitations`
- `POST /api/analyses/{id}/invitations/{invitationId}/revoke`
- `POST /api/analyses/{id}/invitations/{invitationId}/request-feedback` (publishes brief, requests feedback)
- `GET /api/analyses/{id}/insights` (clarity metrics, remaining decisions, ledger timeline, versions)

Public client portal (invitation token only, no session token):
- `GET /api/client/{token}`
- `POST /api/client/{token}/responses` body `{ answers: [{ questionId, answerText }] }`
- `POST /api/client/{token}/feedback` body `{ clarity, usefulness, accuracy, overall, comment?, consentPublic? }`

Public aggregate insights:
- `GET /api/insights/satisfaction` (hidden below threshold; aggregate numbers and moderated comments only)
- `POST /api/insights/feedback/{feedbackId}/moderation` header `X-Moderation-Key`, body `{ moderated }`

### Frontend routes
- `/` workspace and new analysis
- `/analysis/:sessionId` analysis workspace (tabs: Requirements, Clarifications, Client responses, Scope brief, Client portal, Clarity & ledger)
- `/client/:token` client portal (no account)
- `/insights` anonymous satisfaction dashboard

## Stack

| Part | Technology |
|---|---|
| Frontend | React 19, TypeScript, Vite 8, hand-written CSS, Vitest |
| Backend | Java 21, Spring Boot 4.1.1, Spring Web MVC, Jackson 3, Maven |
| AI | Google Gemini REST `generateContent` with JSON schema (`gemini-3.5-flash-lite` by default) |
| State | In-memory sessions by default; optional PostgreSQL persistence via `DATABASE_URL` (see `docs/06-database-and-deployment.md`) |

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
- Node.js 20+ and npm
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
- On this laptop the storage disk already holds the Maven cache and the root
  disk is nearly full. If `~/.m2` is empty, add
  `-Dmaven.repo.local=/media/whitedevil/storage3/.m2/repository` to the Maven
  command. For the npm commands use `npm_config_cache=/media/whitedevil/storage3/.npm`.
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
# Backend (JUnit 5)
cd backend
mvn test

# Frontend (Vitest + Testing Library)
cd frontend
npm test

# Typecheck and production build
npm run build
```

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
- Known limitations: sessions are in memory (a restart clears them); there is no
  user login or account system (the session URL plus browser-tab token is the
  access capability); rate limits are per process; duplicate and contradiction
  checks are not implemented; unnumbered client answers are rejected unless the
  freelancer maps answers to questions; conflict checks compare numbers only.
  Google Gemini returned short 503 errors during testing; the backend retries
  twice and the UI shows a retry message.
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
- Libraries: Spring Boot, React, Vite, Vitest, Testing Library and Maven
  dependencies, all under their own open-source licences. No paid, proprietary
  or copied template assets are used.

## More documents

- [docs/01-architecture.md](docs/01-architecture.md)
- [docs/02-api-and-data-model.md](docs/02-api-and-data-model.md)
- [docs/03-ai-schema-and-evidence-rules.md](docs/03-ai-schema-and-evidence-rules.md)
- [docs/04-ui-flow.md](docs/04-ui-flow.md)
- [docs/PROGRESS.md](docs/PROGRESS.md)
