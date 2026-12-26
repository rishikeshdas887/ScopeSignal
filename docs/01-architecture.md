# ScopeSignal — Architecture (Phase 1, updated for Phase 2 hardening)

## 1. Goal

Turn a vague client request into an evidence-backed project brief.
No AI assumption becomes a confirmed requirement without backend validation and human review.

## 2. Repository layout

```
scopesignal/
  docs/                 design docs, API contract, progress log
  backend/              Spring Boot 4.1.1, Java 21, Maven (port 8081)
  frontend/             React + TypeScript + Vite (port 5173)
```

The workspace folder `scopesignal/` is a symlink to
`/media/whitedevil/storage3/scopesignal` (the disk with free space).

## 3. High-level flow

```
React UI  --HTTP/JSON-->  Spring Boot REST
                             |
                             +-- AnalysisService       (input checks, orchestration, in-memory sessions)
                             +-- AiProvider interface
                             |      +-- GeminiAiProvider (real HTTP, server-side key only)
                             |      +-- MockAiProvider   (tests, local demo without a key)
                             +-- AiOutputParser        (strict schema check)
                             +-- EvidenceValidator     (quote match, conservative rules)
                             +-- AmbiguityDetector     (vague-word lexicon + source check)
                             +-- MissingDecisionAnalyzer
                             +-- QuestionBuilder       (prioritised questions)
                             +-- QuestionService       (edit, approve, reorder)
                             +-- RequirementService    (accept, reject, edit requirements)
                             +-- ResponseReconciler    (rule-based answer matching)
                             +-- ResponseService       (client response rounds, answer review)
                             +-- BriefService + BriefMarkdown (confirmed-only brief, export)
                             +-- DesignReferences     (design-reference rule)
                             +-- SessionStore          (ConcurrentHashMap + TTL)
                             +-- SessionTokens        (SecureRandom session id + 256-bit token, SHA-256 hash)
                             +-- SessionAccessInterceptor (X-Session-Token check on session routes)
                             +-- RateLimiter + RateLimitInterceptor (per-IP and per-session token buckets)
                             +-- SecurityHeadersFilter (no-store, no-referrer, nosniff, frame deny)
```

## 4. Backend layering (controller -> service -> validation -> AI)

- **Controller** (`web/`): HTTP only. Receives small DTO records and maps errors
  to the public JSON error shape. Validation and business rules live in the
  services.
- **Service** (`service/`): business rules. Calls AI provider, then validates every
  AI candidate with `EvidenceValidator` before returning it.
- **AI provider** (`ai/`): one interface `AiProvider`. Gemini implementation uses
  Spring `RestClient`. The model id comes from config (`GEMINI_MODEL`). No SDK
  dependency is needed, so the build stays light.
- **Model** (`model/`): plain Java records and enums. Source types, statuses and
  review states are enums, not free strings.

### Why the backend enforces evidence rules

The browser cannot be trusted and a model output is a candidate, not truth.
So the backend checks each quote against the source text and downgrades or flags
anything it cannot support. The frontend only displays what the backend accepted.

## 5. AI integration decision

Checked December 2026 official Gemini docs (`ai.google.dev/gemini-api/docs`).

- Endpoint: `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
- Auth: header `x-goog-api-key: <GEMINI_API_KEY>` (backend only).
- Structured output: `generationConfig.responseMimeType = "application/json"` and
  `generationConfig.responseJsonSchema = <JSON Schema>`.
- Default model: `gemini-3.5-flash-lite` (stable, low cost, recommended for new
  projects). Override with `GEMINI_MODEL` (for example `gemini-helium` or
  `gemini-3.8-flash`).
- Client prompt injection defence: the client request goes in a separate `contents`
  part inside a data block, and the system instruction says to treat it as data.
- Timeout: 10 s connect, 30 s read. Retries: up to 2 retries (3 attempts) for
  429/5xx and connection errors with short backoff (400 ms, then 1200 ms).
  Schema violations from the model are rejected and reported as an error, not
  silently repaired.

## 6. State and persistence

- MVP: in-memory `SessionStore` in the backend (UUIDv4 key from `SecureRandom`,
  2 h idle TTL, max 100 sessions to cap memory). Each session also stores a
  SHA-256 hash of its 256-bit access token and the manual brief edits
  (`BriefEdits`). The frontend keeps the session id and the access token in
  `sessionStorage` for the current browser tab.
- Each session is a single aggregate record that can be serialised later to
  PostgreSQL without reshaping when the shareable client portal arrives.

## 7. Security and privacy

- `GEMINI_API_KEY` exists only in backend environment variables. `.env` is ignored
  by git; `.env.example` has no secrets.
- Request text and client responses are never logged. Errors are logged by type
  and status code only.
- Input limits: request text 100 .. 20,000 characters; client response 20,000.
  HTTP body limit 64 KB for declared Content-Length and while reading chunked
  bodies. Jackson rejects unknown fields in AI output.
- CORS: only the configured frontend origins (`APP_CORS_ORIGINS`, default
  `http://localhost:5173` and `http://127.0.0.1:5173`). `X-Session-Token` is an
  allowed request header.
- Session access: `SessionAccessInterceptor` checks `X-Session-Token` on
  `/api/analyses/{id}` and all sub-routes. Unknown or malformed session ids
  return 404; a known id with a missing or wrong token returns 403
  `FORBIDDEN`. Tokens are compared in constant time against the stored SHA-256
  hash. The raw token appears only in the `POST /api/analyses` response.
- No-login judge flow: the browser tab stores the token in `sessionStorage`, so
  the person who created the analysis continues without an account. A session
  URL opened in another browser or tab cannot be read or changed.
- `SecurityHeadersFilter` sends `Cache-Control: no-store`, `Pragma: no-cache`,
  `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer` and
  `X-Frame-Options: DENY` on `/api/**`.
- Rate limits (`RateLimitInterceptor` + `RateLimiter`): in-memory token buckets
  per backend process. `POST /api/analyses` is limited per client IP
  (default 5 per 60 s), other `/api` calls per client IP (default 120 per 60 s)
  and non-GET session calls per session id (default 40 per 60 s).
  `/api/health` and `OPTIONS` are exempt. Denied calls return 429
  `RATE_LIMITED` with `Retry-After` seconds and `Cache-Control: no-store`.
  `X-Forwarded-For` is used only when `RATE_LIMIT_TRUST_FORWARDED_HEADERS=true`.
- React escapes all rendered text by default; no `dangerouslySetInnerHTML`.
- Privacy notice in the UI: request text is sent to Google Gemini for analysis.
- Not implemented yet: user login or accounts, persistent storage, a shared
  rate-limit store for multiple backend instances, shareable client links.

## 8. Testing strategy

- Backend: JUnit 5 with the mock `AiProvider` and fixed fixtures. No real API
  calls. Unit tests for the parser, `EvidenceValidator`, `AmbiguityDetector`,
  `MissingDecisionAnalyzer`, `DesignReferences`, `QuestionBuilder`,
  question/requirement/response/brief services, the reconciler, session tokens,
  session access interceptor, rate limiter and rate limit interceptor, and
  standalone MockMvc tests for the error handler and Gemini provider tests
  against a local mock HTTP server (valid, bad JSON, empty, 400, 429, 503
  retries, timeout, exhausted retries, no secrets in logs). Filter test covers
  the 64 KB body limit.
- Frontend: Vitest + React Testing Library for input validation, states, editing
  and export, with a mocked `fetch`. API client tests cover the session token
  header.

## 9. Deployment (Phase 8)

- Backend: container or Java runtime hosting (port from `APP_PORT`, default 8081).
- Frontend: static build, `VITE_API_BASE_URL` points to the backend.
- Decide providers in Phase 8 after checking free-tier limits. No paid service
  without approval.


## Round 3 extension architecture

```
React pages
  /                 WorkspacePage -> waitForBackend() (GET /api/health retries) -> one POST /api/analyses
  /analysis/:id     AnalysisPage -> tabs: requirements, clarifications, responses, brief, share, insights
  /client/:token    ClientPortalPage -> public portal (invitation token only)
  /insights         InsightsPage -> GET /api/insights/satisfaction
Spring Boot controllers
  AnalysisController / ResponseController / BriefController / HealthController
  InvitationController (session protected under /api/analyses/{id}/invitations)
  ClientPortalController (public under /api/client/{token})
  InsightsController (/api/insights/satisfaction, /api/analyses/{id}/insights, moderation)
Services
  AnalysisService, RequirementService, QuestionService, ResponseService, BriefService (existing)
  InvitationService, ClientPortalService, FeedbackService, InsightsService, Anonymizer, ScopeEvents
Storage
  SessionRepository interface
    InMemorySessionRepository (tests, local default; not permanent)
    JdbcSessionRepository (PostgreSQL, JSON session snapshots, invitations, feedback)
  PersistenceConfig builds the pool, verifies the connection and runs db/migration SQL.
```

The existing session token security model is unchanged. Scope events are stored inside the
session snapshot and exposed through the insights endpoint. Client answers still go through
`ResponseReconciler` and still require freelancer review before they change the brief.


## Round 3 components (26–27 December 2026)

- `ScopeVersionService` builds immutable numbered `ScopeVersion` snapshots and `ScopeChange` diffs; `AnalysisService`, `RequirementService`, `BriefService` and `ResponseService` call it on meaningful state changes. Versions live inside `SessionState` and `SessionSnapshot`, so they persist in the same row and transaction as the session optimistic lock.
- `InsightsService.versions()` / `compare()` serve stored versions and explained comparisons; `ScopeVersionController` exposes them under the protected `/api/analyses/{id}/versions` path.
- `ResponseReconciliationAdvisor` runs the optional AI layer after deterministic `ResponseReconciler`: builds the data payload, calls `AiProvider.generateReconciliation`, validates with `AiReconciliationParser`, merges suggestions only, and falls back to rules on any failure.
- `AiReconciliationParser` enforces strict schema, approved question ids, exact source quotes and accepted conflict ids. `GeminiAiProvider` supports a second prompt/schema pair with wrapper-tag escaping; `MockAiProvider` remains rules-only.
- Frontend: `SessionInsightsTab` shows version history and API-backed comparison; `ResponsesTab` shows engine chips, AI notes and AI suggestion labels; `AnalysisPage` refreshes server state when entering Client responses / Client portal / Clarity tabs so portal submissions appear without a manual reload.
