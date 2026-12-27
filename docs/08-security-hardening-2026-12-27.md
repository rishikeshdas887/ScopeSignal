# ScopeSignal security hardening audit — 27 December 2026

## 1. Audit identity and scope

- Date: 2026-12-27 (UTC); local runs completed 2026-12-28 early IST.
- Repository: `https://github.com/rishikeshdas887/ScopeSignal`.
- Base commit audited: `a14c750c86b4bc0dbea93e40628037f9da1f93fd` (`main`, also deployed frontend state at audit start).
- Hardening branch: `security-hardening`, created from `a14c750` (rollback point = `a14c750`; `main` untouched).
- Code hardening commit: `4c50ccff2f8b7b5d4f741f60e82347c973a28b34` ("Harden portal question visibility, rate limiter bounds, AI response size and security logging"). This report is committed separately after it.
- Technology: React 19 / TypeScript / Vite 8 frontend on Vercel; Java 21 / Spring Boot 4.1.1 backend on Render; PostgreSQL 16 (Render, plus disposable local PostgreSQL 127.0.0.1:55432 for tests); Google Gemini REST API with deterministic mock fallback.
- Authentication model reviewed: freelancer session id in URL + `X-Session-Token` header (SHA-256 hash stored); client invitation token in portal URL (SHA-256 hash stored, no client account); moderation endpoint protected by server-side `X-Moderation-Key`; in-memory per-process rate limiting.
- Verification reference: OWASP ASVS 5.0.0, OWASP API Security Top 10 (2023), OWASP Cheat Sheets.
- No production deployment, no production environment variable change, no production database command was made in this audit. Production checks were read-only GET/HEAD/OPTIONS/POST-without-key-denied probes described below.
- Constraints respected: no new UI, page, modal, login, registration, password, OTP, MFA, admin dashboard or role management; no new dependency; no paid service/billing; no AI provider/model/billing change; AI usage not increased.

## 2. Method

- Phase 0 baseline: branch/HEAD/working tree inspected; docs `README.md`, `docs/02-api-and-data-model.md`, `docs/05-security-and-privacy.md`, `docs/07-security-audit.md`, `docs/round3/SECURITY.md`, `docs/round3/ARCHITECTURE.md`, `docs/round3/DATABASE.md` read; all backend controllers, interceptor, filters, services, DTOs, persistence, migrations and AI provider/parsers reviewed; frontend routes, API client, CSP config and production build scanned; deployment files (`render.yaml`, `Dockerfile`, Vercel config, GitHub workflow) reviewed.
- Baseline tests before any change: backend `mvn -q test` with disposable local PostgreSQL -> **210 tests in 37 classes, 0 failures, 0 errors, 0 skipped**; frontend `npx vitest run --maxWorkers=2` -> **88 tests in 15 files, 0 failures**; `npm run build` -> pass.
- Implementation: only verified gaps fixed on `security-hardening`, each with regression tests (section 5).
- Re-verification after changes: backend full suite **226 tests in 39 classes, 0 failures, 0 errors, 0 skipped**; frontend **88 tests / 15 files, 0 failures**; `npm run build` pass; PostgreSQL integration tests executed against disposable local DB; Playwright full journey run against branch backend + repo frontend (Chromium and Firefox): **19/19 steps each, 0 console errors**; dependency and secret scans rerun.

## 3. Attack surface and HTTP route inventory

All routes are under `/api`. JSON in/out. Error envelope `{ "error": { "code", "message", "fields" } }`.

| Method | Path | Access requirement |
|---|---|---|
| GET | `/api/health` | Public; reports only `status`, `service`, `aiMode`, `persistence` |
| GET | `/api/insights/satisfaction` | Public anonymous aggregate/reviews; no ids or tokens |
| POST | `/api/analyses` | Public; creates a new freelancer session, returns raw access token once |
| GET | `/api/analyses/{id}` | Freelancer session token (`SessionAccessInterceptor`, path `/api/analyses/**`) |
| PUT | `/api/analyses/{id}/requirements/{requirementId}` | Freelancer session token |
| POST | `/api/analyses/{id}/requirements/{requirementId}/review` | Freelancer session token |
| PUT | `/api/analyses/{id}/questions` | Freelancer session token |
| POST | `/api/analyses/{id}/questions/accept-unreviewed` | Freelancer session token |
| GET | `/api/analyses/{id}/brief` | Freelancer session token |
| PUT | `/api/analyses/{id}/brief` | Freelancer session token |
| POST | `/api/analyses/{id}/brief/regenerate` | Freelancer session token |
| GET | `/api/analyses/{id}/export?format=md` | Freelancer session token; Markdown attachment |
| POST | `/api/analyses/{id}/responses` | Freelancer session token |
| PUT | `/api/analyses/{id}/responses/{responseId}/answers/{answerId}` | Freelancer session token |
| GET | `/api/analyses/{id}/insights` | Freelancer session token |
| POST | `/api/analyses/{id}/invitations` | Freelancer session token; returns raw invitation token once |
| GET | `/api/analyses/{id}/invitations` | Freelancer session token; views never contain token/hash |
| POST | `/api/analyses/{id}/invitations/{invitationId}/revoke` | Freelancer session token + invitation ownership check |
| POST | `/api/analyses/{id}/invitations/{invitationId}/request-feedback` | Freelancer session token + ownership check |
| POST | `/api/analyses/{id}/invitations/{invitationId}/rounds` | Freelancer session token + ownership check |
| GET | `/api/analyses/{id}/invitations/{invitationId}/history` | Freelancer session token + ownership check |
| GET | `/api/analyses/{id}/versions` | Freelancer session token |
| GET | `/api/analyses/{id}/versions/compare` | Freelancer session token |
| GET | `/api/analyses/{id}/versions/{versionId}/signoffs` | Freelancer session token + version check |
| POST | `/api/analyses/{id}/versions/{versionId}/signoffs` | Freelancer session token + version check |
| GET | `/api/analyses/{id}/versions/impact-report` | Freelancer session token; Markdown attachment |
| GET | `/api/client/{token}` | Invitation token only; scoped to that invitation |
| PUT | `/api/client/{token}/draft` | Invitation token only; open round only; optimistic version |
| POST | `/api/client/{token}/responses` | Invitation token only; open round only; one submission per round |
| POST | `/api/client/{token}/feedback` | Invitation token only; after feedback requested; once per invitation |
| POST | `/api/insights/feedback/{feedbackId}/moderation` | `X-Moderation-Key` only (server-side secret); rate limit 10/min/IP |

No actuator, Swagger/OpenAPI, H2 console, heap dump, env or mappings endpoint exists: the dependencies are not in `pom.xml`, `spring.web.resources.add-mappings: false`, and `/actuator*`, `/swagger*`, `/v3/api-docs`, `/h2-console`, `/.env`, `/config`, `/metrics`, `/admin`, `/api/admin*` return 404 (local test and read-only production probes).

Sensitive data inventory: session state (`originalRequest`, analysis, brief draft/edits, responses, events, immutable scope versions), access token hash (column + snapshot), invitation token hash, invitation drafts/rounds/audit events, anonymous feedback (ratings, optional comment, consent, moderated flag), sign-offs, scope version snapshots. Raw access and invitation tokens are never stored; invitation token is in the portal URL path by design.

Trust boundaries: freelancer browser <-> Vercel frontend <-> Render backend <-> Gemini API; client browser <-> Vercel portal <-> Render backend; backend <-> Render PostgreSQL (internal network); moderator tooling <-> backend moderation endpoint. Public reviews page <-> `/api/insights/satisfaction`.

## 4. Phase 2 special review — admin and moderation

- Direct paths tested against the running branch application in `SecurityHttpTest.adminDiagnosticAndFrameworkPathsAreNotExposed` (GET on `/admin`, `/api/admin`, `/api/admin/users`, `/actuator`, `/actuator/env`, `/actuator/health`, `/actuator/heapdump`, `/actuator/configprops`, `/actuator/mappings`, `/actuator/metrics`, `/swagger-ui`, `/swagger-ui/index.html`, `/v3/api-docs`, `/h2-console`, `/.env`, `/config`, `/metrics`, `/api/internal`; POST `/api/admin`): all 403/404, no secrets/config/heap/status data.
- Read-only production probes (2026-12-27 UTC, Render backend warm): `/admin` 404 JSON, `/api/admin` 404 JSON, `/actuator` 404 JSON, `/actuator/health` 404 JSON, `/actuator/env` 404 JSON, `/swagger-ui` 404 JSON, `/v3/api-docs` 404 JSON, `/h2-console` 404 JSON, `/.env` 404 JSON. `/api/analyses/<random-uuid>` with no token -> 404 `NOT_FOUND`; no-token private access model unchanged (unknown id = 404; known id without token = 403).
- An unknown frontend route serves the SPA document on Vercel (HTTP 200) but contains no privileged view or data and cannot call private APIs without a session token. No admin page was created.
- `POST /api/insights/feedback/{feedbackId}/moderation`: implemented only in `FeedbackService.moderate`; key is read from server env `FEEDBACK_MODERATION_KEY` (`scopesignal.feedback.moderation-key`). Missing key, wrong key, blank configured key -> 403. Comparison uses `SessionTokens.constantTimeEquals`. Feedback lookup happens only after key validation. Tested in `SecurityHttpTest.moderationEndpointRequiresTheServerOnlyKey` (missing key, wrong key, freelancer session token as key, client invitation token as key, session header only -> all 403; correct server-side test key on unknown id -> 404; GET -> 405), in `InvitationPortalTest`/`InsightsServiceTest` (correct key publishes), and in `SecurityLoggingTest.deniedModerationIsLoggedWithoutTheSuppliedKeyOrFeedbackId`.
- Frontend exposure: `grep` over `frontend/src`, `frontend/.env.example`, and the production build `frontend/dist` found no `X-Moderation-Key`, `FEEDBACK_MODERATION_KEY`, `GEMINI_API_KEY` or moderation key. The live Vercel bundle (`assets/index-BrAGrV69.js`) also has 0 occurrences. `frontend/.env.example` contains only the public `VITE_API_BASE_URL`. The key is not in sessionStorage/localStorage/URLs/frontend API code/logs. Production response with no key: 403 `{"error":{"code":"FORBIDDEN","message":"Moderation access was denied."}}`.
- CORS permission for `X-Moderation-Key` is not treated as authorization: the key check is server-side and runs for every call regardless of origin.
- Conclusion: no critical moderation-key flaw found. The feature does not depend on putting the key in public frontend code. No admin dashboard or new UI was created.

## 5. Findings and changes

### Findings fixed on `security-hardening` (commit `4c50ccf`)

| ID | Severity | Finding | Impact | Fix |
|---|---|---|---|---|
| F-1 | HIGH (object/data exposure, constrained) | In an **open** published client portal round, `ClientPortalService.questionsFor` returned every question id in the round regardless of its current `approved` flag. If a freelancer later unapproved a question before client submission, the client portal still exposed its text/options and accepted answers for it. Draft answers for that question were also returned. | Limited disclosure of a question the freelancer had withdrawn; no freelancer-only fields (reason, requirement links) or another session's data were exposed. | `ClientPortalService`: open rounds now filter `q.approved()` for current round, round views and draft/submission validation. Already-submitted/answered rounds keep their history (needed for existing multi-round workflow and tests). Regression tests: `PortalRound3Test.unapprovedQuestionIsHiddenFromPortalEvenAfterPublishing` (also checks draft answer hidden, draft save/submit rejected, re-approval restores), existing `PortalRound3Test.multiRoundInvitationPreservesEarlierAnswersAndPublishesApprovedFollowUp` still passes. |
| F-2 | MEDIUM (resource exhaustion) | `RateLimiter` key map (`ConcurrentHashMap`) had time-based cleanup only and no hard bound; a flood of unique client or session keys could grow memory without limit. | Per-process memory exhaustion / degraded rate limiting. | `RateLimiter`: hard cap `MAX_BUCKETS = 20_000`, stale cleanup, oldest-tenth eviction before adding a new key; package-private test constructor and `trackedKeys()` for bound test. Test: `RateLimiterTest.trackedKeysAreBoundedUnderAFloodOfUniqueKeys` (2,000 unique keys stay <= 100 in a 100-key limiter; new key still limited). Existing limiter tests pass. |
| F-3 | LOW/MEDIUM (external AI response memory) | `GeminiAiProvider` read the whole Gemini HTTP response with `readAllBytes()` without a size limit. | A malformed/compromised upstream response (or prompt-inflated output) could allocate large memory per request. | `GeminiAiProvider.readBounded`: maximum `MAX_RESPONSE_BYTES = 1_000_000`; oversized response returns `AiInvalidOutputException` immediately without retry; closing-tag regex also matches whitespace variants (`</ client_request >`, `</reconciliation_input >`). Tests: `GeminiAiProviderTest.oversizedResponseIsRejectedWithoutBufferingOrRetry` (1 hit, no retry), `GeminiWrapperEscapeTest.closingTagWithExtraSpacesIsAlsoEscaped`. |
| F-4 | MEDIUM (monitoring/observability) | Denied session access, moderation denial and rate-limit rejections produced no application security log. | Failed access/key guessing could not be observed in backend logs. | Generic `log.warn` events without session id, token, supplied key, feedback id, IP or path: `SessionAccessInterceptor`, `FeedbackService.moderate`, `RateLimitInterceptor` (bucket type only). Tests: `SecurityLoggingTest` (3 tests with Logback `ListAppender`, asserting messages present and secrets/ids/IP absent). Existing `GeminiAiProviderTest` still asserts no API key/request text in logs. |

### Coverage added without code change (tests only)

- `SecurityHttpTest` (full Spring Boot application, in-memory store, mock AI, real HTTP, 8 tests): public endpoints minimal data; all 23 `/api/analyses/**` routes reject missing/wrong token; cross-session/cross-invitation isolation; portal field scrubbing; draft isolation; revocation immediate; moderation key matrix; CORS hostile/allowed preflight and actual requests; form/text-plain CSRF attempts leave scope unchanged; 413 declared and chunked; 400/415; SQL/path/SQLi/XSS/CRLF header-injection inputs; admin/diagnostic route exposure; method tampering and HEAD read-only.
- `RateLimitInterceptorTest.portalWritesAndModerationAttemptsHaveDedicatedBuckets`: 30/min/IP portal write bucket and 10/min/IP moderation-guessing bucket, independent per client address. Existing tests cover analysis 5/min, general 120/min, session-write 40/min, forwarded-header trust.

### Issues found but not changed (risk documented, no workflow/API change made)

- Invitation token is carried in the portal URL path (`/client/{token}`, `/api/client/{token}`) and returned in the portal API path by existing product design. The app does not log request URLs, API responses are `no-store`, and frontend sends `Referrer-Policy: no-referrer`. Hosting-edge/proxy access logs at Render/Vercel and browser history can still record the path; removing this needs a contract change (e.g. header-based token) and was not made to preserve existing invitation URLs.
- Production PostgreSQL role/network/backup/at-rest/SSL settings and hosting-account permissions cannot be inspected from this repository without production access; documented as NOT VERIFIED.
- Export GET recalculates cached brief metadata (`exportedAt`) by design; it does not change scope requirements, questions, responses or versions.
- Parallel/duplicate request races use `synchronized` plus DB optimistic lock in single instance; horizontal scaling relies on DB optimistic lock for sessions/drafts and would need shared rate-limit storage (residual, documented).
- Free-tier Render cold start and 30–60 s wake, free Render PostgreSQL expiry (22 Jan 2027) with no managed backup, per-instance rate limits, no central monitoring/WAF remain operational residuals.

## 6. Complete 150-item checklist

Status meanings: PASS = verified in code with test/evidence; PARTIAL = protection exists but coverage or verification is incomplete; FAIL = missing/broken applicable control (0 found after fixes); NOT VERIFIED = evidence insufficient (mostly production-console only); NOT APPLICABLE = no such capability exists.

| # | Control | Status | Evidence |
|---|---|---|---|
| 1 | Inventory routes/controllers | PASS | Route table above; `web/*Controller.java`; `SecurityHttpTest`; `docs/02-api-and-data-model.md`. |
| 2 | Endpoint methods and access | PASS | Table above; `WebConfig.addInterceptors`; `SessionAccessInterceptor`; `ClientPortalService.resolve`; `FeedbackService.moderate`; `SecurityHttpTest.everyPrivateEndpointRejectsMissingAndWrongSessionTokens`. |
| 3 | Sensitive data identified | PASS | Models (`SessionState`, `Invitation`, `Feedback`, `ScopeVersion`, `ScopeSignOff`), DTOs, migrations V1–V3; report section 3. |
| 4 | Trust boundaries | PASS | Section 3; CORS config, token headers, Gemini client, DB config; tested cross-boundary isolation in `SecurityHttpTest`. |
| 5 | Threat model | PASS | Section 3 + findings/controls in this report; negative tests in `SecurityHttpTest`, `SecurityLoggingTest`, `PortalRound3Test`. |
| 6 | Privileged operations | PASS | Only moderation (`FeedbackService.moderate`); key-only check, constant-time, rate-limited; `SecurityHttpTest.moderationEndpointRequiresTheServerOnlyKey`. |
| 7 | Exposed framework endpoints | PASS | No actuator/swagger/h2 in `pom.xml`; `spring.web.resources.add-mappings: false`; `SecurityHttpTest.adminDiagnosticAndFrameworkPathsAreNotExposed`; read-only production 404 probes. |
| 8 | Unsafe config defaults | PASS | `application.yml` (`server.error.*: never`, explicit CORS defaults, trust-forwarded false); `WebConfig` refuses wildcard origins; `render.yaml` sensitive vars `sync:false`; `WebConfigTest`-equivalent CORS assertions in `SecurityHttpTest`. |
| 9 | Third-party integrations | PASS | Gemini only external data transfer (`GeminiAiProvider`, min payload, key in header, wrapper escapes); hosting Vercel/Render; no analytics/CDN scripts in `frontend/index.html`/`vercel.json`. |
| 10 | Absent capabilities | NOT APPLICABLE | No accounts/login, payments, uploads, email delivery, webhooks or arbitrary URL fetch in code (`pom.xml`, `frontend/src/api/client.ts`, controllers); client downloads Markdown generated server-side. |
| 11 | Session id alone never grants access | PASS | `SessionAccessInterceptor.preHandle` requires `X-Session-Token`; `SessionAccessInterceptorTest.missingOrWrongTokenCannotReadOrChangeTheSession`; `SecurityHttpTest.everyPrivateEndpoint...`. |
| 12 | Token CSPRNG >=256 bits | PASS | `SessionTokens.newAccessToken` 32 bytes `SecureRandom` -> Base64URL; `SessionTokensTest`; session id UUIDv4 (122 random bits) is only an identifier. |
| 13 | Token returned only at creation | PASS | `AnalysisService.analyze` -> `CreatedAnalysis(toView, accessToken)`; `SessionView` has no token/hash; `SecurityHttpTest` creates session and checks responses; grep. |
| 14 | Only hash persisted | PASS | `SessionTokens.hashToken`; `SessionState.accessTokenHash`; `JdbcSessionRepository` stores `access_token_hash` + snapshot; `SessionTokensTest`; `PersistenceTest`/`Jdbc*` tests. |
| 15 | Constant-time comparison | PASS | `SessionTokens.constantTimeEquals` (`MessageDigest.isEqual`) used by `SessionState.accessTokenMatches`, moderation key; `SessionTokensTest`. |
| 16 | Server-side X-Session-Token required | PASS | `SessionAccessInterceptor` registered on `/api/analyses/**`; `SessionAccessInterceptorTest`; `SecurityHttpTest.everyPrivateEndpoint...` (23 routes). |
| 17 | Session expiry/idle expiry | PASS | `JdbcSessionRepository.findSession` (`updated_at > NOW() - 2 hours`), `InMemorySessionRepository.TTL` 2 h; `PersistenceTest`/`Jdbc*` tests; invitation expiry `PortalRound3Test.expiryAndRevocation...`. |
| 18 | Revocation effective immediately | PASS | Invitation revoke deletes draft + audit (`JdbcSessionRepository.revokeInvitation`, `InMemorySessionRepository.revokeInvitation`); `PortalRound3Test`; `SecurityHttpTest.crossSession...` after revoke 410 for read/draft/feedback; no logout endpoint exists. |
| 19 | Raw tokens absent from URLs/logs/bundles/DB | PASS | Session token only in request header/sessionStorage (`client.ts`), hash in DB; logs audited by `SecurityLoggingTest` and `GeminiAiProviderTest`; frontend source/dist bundle scan 0 secrets/moderation keys; `git log -p` scan only placeholder `user:pass@host` test strings. Portal invitation token URL-path residual covered in item 40. |
| 20 | Token loss/expiry/invalid fail safely | PASS | `SessionAccessInterceptor` 404/403, `ClientPortalService` 404/410/409; no cross-session fallback; `SecurityHttpTest`; `SessionAccessInterceptorTest`; `PortalRound3Test`. |
| 21 | Deny-by-default access | PASS | All private controllers under `/api/analyses/**`; interceptor on that pattern; unknown paths 404; `SecurityHttpTest.everyPrivateEndpoint...`; `adminDiagnostic...`. |
| 22 | Every protected endpoint checks auth server-side | PASS | Route table; `SecurityHttpTest.everyPrivateEndpointRejectsMissingAndWrongSessionTokens` (23 routes, no token and wrong token -> 403). |
| 23 | Interceptor/filter coverage | PASS | `WebConfig.addInterceptors` (`/api/analyses/**`, `/api/**` rate limit); route inventory all private handlers under that path; `SecurityHttpTest`; `RateLimitInterceptorTest`. |
| 24 | Unknown routes do not expose handlers | PASS | `ApiExceptionHandler.handleNotFound`; `SecurityHttpTest.publicEndpointsExposeOnlyMinimumData...`; `adminDiagnostic...`. |
| 25 | /admin, /api/admin direct access | PASS | `SecurityHttpTest.adminDiagnosticAndFrameworkPathsAreNotExposed` (GET/POST); production read-only probes 404 JSON. |
| 26 | Frontend guards not security boundary | PASS | `App.tsx` route guard is UX only; backend interceptor rejects direct calls; `SecurityHttpTest` negative auth + cross-session; client token cannot call `/api/analyses/**`. |
| 27 | HTTP method tampering | PASS | `SecurityHttpTest.unsupportedMethodsAreRejectedAndHeadIsReadOnly` (DELETE/PATCH/POST wrong path GET collection -> 405; HEAD no token 403, with token 200); Spring `HttpRequestMethodNotSupportedException` mapping. |
| 28 | Object-level authorization (id substitution) | PASS | `SecurityHttpTest.crossSessionAndInvitationAccessIsBlocked...` (other session token -> 403; other session invitation -> 404); `SessionAccessInterceptorTest.unknownOrMalformedSessionIdsAreNotFound`. |
| 29 | Child objects tied to owning session | PASS | `InvitationService.requireInvitation` session match; repository queries scoped by `session_id`/`invitation_id`; `ScopeSignOffService.requireVersion`; `JdbcRound3PersistenceTest`; `PortalRound3Test`; `SecurityHttpTest`. |
| 30 | Property-level authorization / portal DTOs | PASS | `InvitationView` no token/hash; `ClientPortalView` no session/invitation id/token/original request/reasons; `ClientQuestion` restricted; `ClientBrief` no checklist/history; `SecurityHttpTest.crossSession...` checks body; `InvitationPortalTest`/`PortalRound3Test`. |
| 31 | Invitation token CSPRNG entropy | PASS | `InvitationService.create` uses `SessionTokens.newAccessToken()` (256-bit); `SessionTokensTest`; `PortalRound3Test`. |
| 32 | Only invitation hash stored | PASS | `Invitation.tokenHash` = SHA-256; `JdbcSessionRepository.mapInvitation`; token_hash unique; tests `InvitationPortalTest`, `JdbcRound3PersistenceTest`. |
| 33 | Raw invitation token only at creation | PASS | `CreatedInvitation(view(invitation), token)`; `InvitationView` no hash; `SecurityHttpTest.createInvitation` asserts no `tokenHash`; `InvitationPortalTest`. |
| 34 | Invitation expiry enforced server-side | PASS | `InvitationService` 1–30 days, default 7; `ClientPortalService.denyIfClosed`; `PortalRound3Test.expiryAndRevocation...`; `SecurityHttpTest` revoke 410. |
| 35 | Revocation blocks access/drafts | PASS | Delete draft + audit; `PortalRound3Test.expiryAndRevocationRemoveDrafts...`; `SecurityHttpTest` after revoke read/draft/feedback 410. |
| 36 | Invitation owns one analysis/session | PASS | `Invitation.sessionId`; DB FK `invitations.session_id -> sessions(id)`; `requireInvitation` ownership check; cross-session test 404. |
| 37 | Client token accesses only own invitation data | PASS | `resolve` finds invitation by token hash; drafts/rounds keyed by `invitation.id()`; `PortalRound3Test.draftAutosaves...IsScopedToInvitation`; `SecurityHttpTest` draft isolation. |
| 38 | Unapproved questions / AI follow-ups not exposed | PASS | `InvitationService.publishRound` requires approved; `ClientPortalService.questionsFor` filters approved in open rounds (F-1 fix); AI follow-ups stored `approved=false`; `PortalRound3Test.unapprovedQuestionIsHidden...` (new), `multiRound...`; `ResponseReconciliationRound3Test`; `ResponseServiceTest`. |
| 39 | Token substitution/cross/expired/revoked/invalid tests | PASS | `SecurityHttpTest.crossSession...` (invalid/short/revoked/cross-token); `PortalRound3Test` (expiry, revoke, second invitation); `JdbcRound3PersistenceTest`; `ResponseServiceTest`/`InvitationPortalTest`. |
| 40 | Prevent invitation token leaks (referrer/logs/caches/reports) | PARTIAL | App-level: no request/token logging, `Referrer-Policy: no-referrer` frontend+API, `Cache-Control: no-store` API, no third-party scripts, no error-report SDK, CSP `connect-src` limited; but raw token is in portal URL path by existing invitation-link design, so browser history and hosting-edge access logs (Render/Vercel) can record it and cannot be verified/removed without API contract change. |
| 41 | Backend validates all input | PASS | `AnalysisService.validateRequest`, `ClientPortalService.validateAnswers`, `FeedbackService` ratings/comment, `QuestionService`, `RequirementService`, `BriefService`, `ResponseService`, `ScopeSignOffService`; tests in existing suites + `SecurityHttpTest`. |
| 42 | Body size limit Content-Length and chunked | PASS | `RequestSizeFilter` 64 KB declared + wrapped stream for chunked; `RequestSizeFilterTest`; `SecurityHttpTest.malformedOversizedAndInjectionInputs...` (both 413 + security headers). |
| 43 | String/array/nested limits | PASS | Constants in `AnalysisService` (100–20,000 chars), `ClientPortalService` (40 answers, 2,000 chars), `FeedbackService` (1,000), `QuestionService` (40 questions, 10 options), `ResponseService` (20,000/2,000/500), `BriefService` (50×500), `ScopeSignOffService` (40 items/field limits); tests in existing suites. |
| 44 | Validate UUIDs/ids/tokens before DB | PASS | `JdbcSessionRepository.uuidOrNull`/`UUID.fromString`; `InMemorySessionRepository.SESSION_ID`; `ClientPortalService.resolve` length check; `SessionAccessInterceptorTest`; `SecurityHttpTest` SQLi id/path traversal. |
| 45 | Strict allowlists for enums/states/actions | PASS | `RequirementService` ACCEPT/REJECT; `ResponseService` action list + transition checks; `parseEnum` in `AiOutputParser`; `QuestionService` origin allowlist; `ScopeSignOffService` decision allowlist; existing tests. |
| 46 | Mass assignment prevented | PASS | Explicit record DTOs; server-controlled fields (`id`, `tokenHash`, `moderated`, `approved` only via dedicated flows) not present in request records or sanitised (`QuestionService` origin allowlist, lineage preserved); `BriefUpdateRequest` excludes checklist/history/disclaimer; existing service tests. |
| 47 | Numeric/date/pagination ranges | PASS | Ratings 1–5 (`FeedbackService.rating`), invitation days 1–30, draftVersion >=0, list/array caps above, export `format` allowlist `md`, `versionId` existence; tests existing + `SecurityHttpTest`. |
| 48 | Malformed Unicode/control/null/path safely | PASS | Control-char regex in analysis/response/portal/feedback; UUID validation; `SecurityHttpTest` traversal/SQLi/malformed JSON; `SessionAccessInterceptorTest` path-like ids; no filesystem paths from user input. |
| 49 | Expected Content-Type only | PASS | `ApiExceptionHandler.handleMediaType` 415; `SecurityHttpTest` text/plain 415; form-urlencoded cross-origin attempt not 2xx. |
| 50 | Unsupported methods/malformed encoding | PASS | `ApiExceptionHandler.handleMethod` 405; malformed JSON 400; `SecurityHttpTest.unsupportedMethods...`, `malformedOversized...`. |
| 51 | Parameterised SQL | PASS | `JdbcSessionRepository`/`PersistenceConfig` use `JdbcTemplate` placeholders `?`/`PreparedStatement`; grep for concatenated SQL none; `Jdbc*` integration tests on PostgreSQL. |
| 52 | No dynamic SQL concatenation | PASS | Grep `createQuery|executeQuery|Statement` and string-concat review: only bundled migration strings executed; all runtime queries parameterised. |
| 53 | Reflected/stored/DOM XSS | PASS | React escaping; no `dangerouslySetInnerHTML`/`innerHTML`/`eval` (`frontend/src` grep); JSON API + `nosniff`; backend CSP `default-src 'none'`; frontend CSP `script-src 'self'`; `SecurityHttpTest` XSS payload stored/exported as data; frontend tests + journey 0 console errors. |
| 54 | Markdown safe rendering | PASS | No HTML markdown renderer in frontend; brief/impact exports are server-generated `text/markdown` with `Content-Disposition: attachment` and `nosniff` (`BriefController`, `ScopeVersionController`, `SecurityHttpTest`). |
| 55 | User data not executable HTML/attrs | PASS | Same as 53; React text nodes; API JSON content type; no HTML sink in codebase. |
| 56 | CRLF/header injection | PASS | Export brief filename fixed; impact filename sanitised `safe()` `[A-Za-z0-9._-]`; `SecurityHttpTest` CRLF query attempt 404/no `X-Injected`/no CRLF in headers; error messages static. |
| 57 | No shell/eval/dynamic execution | PASS | Grep no `Runtime`, `ProcessBuilder`, `ScriptEngine`, `Class.forName`, `eval`, `new Function`; only external call is fixed-host Gemini HTTPS client. |
| 58 | Path traversal / file access | PASS | No user-controlled filesystem reads/writes; ids validated; `SecurityHttpTest` `..%2F..%2Fetc%2Fpasswd` 400/404 without `root:`; `SessionAccessInterceptorTest` `../../etc/passwd` 404. |
| 59 | No arbitrary URL fetching / SSRF | PASS | No user-supplied URL fetch; Gemini base URL constant `https://generativelanguage.googleapis.com`; only user input to Gemini is prompt text (no tools). |
| 60 | Jackson deserialisation safe | PASS | No default typing/polymorphism enabled; AI parsers enable `FAIL_ON_UNKNOWN_PROPERTIES`; repository snapshot mapper disables unknown-property failure only for version-compatible server-stored data; Jackson 3.1.10; `AiOutputParserTest`/`AiReconciliationParserTest`. |
| 61 | Exact CORS origins | PASS | `WebConfig` splits/trims explicit `APP_CORS_ORIGINS`, wildcard entries ignored; local/prod preflight tests (`SecurityHttpTest` allowed origin 200 with exact ACAO; production allowed preflight 200 with exact Vercel origin). |
| 62 | No reflection/wildcard for private data | PASS | `SecurityHttpTest` hostile preflight 403/no ACAO, hostile actual read 403/no ACAO; wildcard filter in `WebConfig`; production hostile preflight 403. |
| 63 | CORS not authentication | PASS | Allowed-origin requests to private routes without token still 403 (`SecurityHttpTest.everyPrivateEndpoint...`); rate-limit/auth interceptors independent of CORS. |
| 64 | Hostile origins cannot read responses | PASS | `SecurityHttpTest.corsAndCsrfCannotForgeOrReadPrivateRequests`; production hostile preflight 403. |
| 65 | Preflight custom headers | PASS | `SecurityHttpTest` allowed preflight for `PUT` + `Content-Type,x-session-token` -> 200, `Access-Control-Allow-Headers` contains `x-session-token`; production allowed preflight returns `access-control-allow-headers: x-session-token`. |
| 66 | CSRF threat model proven | PASS | Token in custom header not auto-sent cross-origin; CORS exact-origin preflight; form-urlencoded cross-origin POST with victim token rejected and `analysis` unchanged; text/plain cross-origin POST rejected; `SecurityHttpTest.corsAndCsrf...`; no cookies. |
| 67 | GET/HEAD no state-changing business actions | PASS | Controllers expose only reads/export for GET; state changes are POST/PUT; `SecurityHttpTest.unsupportedMethods...`; export records `exportedAt` metadata only on existing export endpoint (documented, not a scope/business change). |
| 68 | Cookie security if cookies exist | NOT APPLICABLE | No cookies issued/read: grep frontend/backend, API responses have no `Set-Cookie` (`SecurityHttpTest`). Auth uses header + `sessionStorage`, not cookies; no cookie feature was added. |
| 69 | Production CSP works with real frontend | PASS | `frontend/vercel.json` CSP (`script-src 'self'`, `style-src 'self' 'unsafe-inline'`, `connect-src 'self' https://scopesignal-backend.onrender.com`); live Vercel header verified; production page/bundle loaded with 0 console errors (smoke + journey), no CSP violations observed. |
| 70 | HSTS/no-store/nosniff/Referrer/Frame/Permissions | PASS | `SecurityHeadersFilter` + tests (`SecurityHeadersFilterTest`, `SecurityHttpTest`); live backend headers: `no-store`, `nosniff`, `no-referrer`, `DENY`, CSP `default-src 'none'`, `Permissions-Policy`, HSTS; live Vercel headers: CSP, Referrer-Policy, nosniff, DENY, Permissions-Policy, HSTS preload. |
| 71 | Analysis-generation AI rate limit | PASS | `RateLimitInterceptor` POST `/api/analyses` bucket 5/min/config; `RateLimitInterceptorTest.analysisRequestsAreLimitedPerClientWith429AndRetryAfter` (429 + Retry-After). |
| 72 | General API limits | PASS | `RateLimitInterceptor` client bucket 120/min/config; `RateLimitInterceptorTest.otherApiCallsAreLimitedPerClientAndHealthIsExempt`. |
| 73 | Session-write limits | PASS | `RateLimitInterceptor` session-write bucket 40/min/config; `RateLimitInterceptorTest.sessionChangesAreLimitedPerSession`. |
| 74 | Portal draft/submission limits | PASS | `RateLimitInterceptor` portal write bucket 30/min/IP for non-GET `/api/client/**`; new `RateLimitInterceptorTest.portalWritesAndModerationAttemptsHaveDedicatedBuckets` (30 allowed, 31st 429, other IP independent). |
| 75 | Invitation/token guessing limits | PASS | General client 120/min/IP + portal writes 30/min/IP + moderation 10/min/IP; 256-bit tokens; rate-limit tests + `SecurityHttpTest` invalid token 404. No brute-force run against production. |
| 76 | High-impact invitation ops abuse resistance | PASS | Invitation create/revoke/publish/request-feedback under `SessionAccessInterceptor` and session-write limit; ownership checks; `SecurityHttpTest`; `InvitationPortalTest`; `RateLimitInterceptorTest`. |
| 77 | Duplicate submissions/idempotency | PASS | Feedback `UNIQUE(invitation_id)` + transaction (`JdbcSessionRepository.saveFeedbackAndCompleteInvitation`); round unique + OPEN guard on submission; sign-off idempotent by request UUID; `JdbcRound3PersistenceTest`, `InvitationPortalTest`, `PortalRound3Test`. |
| 78 | Limiter map bounded/cleaned | PASS | F-2 fix: `RateLimiter` cap 20,000, stale cleanup, oldest-tenth eviction; `RateLimiterTest.trackedKeysAreBoundedUnderAFloodOfUniqueKeys`. |
| 79 | AI/response/concurrency/DB pool limits | PARTIAL | Bounded request 20k chars (`AnalysisService`), body 64 KB, AI response cap 1 MB (F-3), output schema list limits, connect/read timeouts, Hikari pool max 5 (prod 3), JVM `MaxRAMPercentage=75`; no explicit per-endpoint concurrency cap or request timeout configured beyond Tomcat defaults (documented residual). |
| 80 | AI timeouts/retries/fallback/zero-cost | PASS | `GeminiAiProvider` connect 10 s/read 30 s, max 3 attempts bounded delays; deterministic `MockAiProvider` fallback and rule reconciler fallback (`ResponseReconciliationAdvisor`); no paid change; `GeminiAiProviderTest` retries/timeout/no-key-log; `ResponseReconciliationRound3Test`. |
| 81 | Minimal data collection | PASS | No name/email/phone/company fields (`Feedback`, portal, API DTOs); anonymous feedback; privacy notice in portal (`ClientPortalService.PRIVACY_NOTICE`); `docs/05` + models. |
| 82 | PII in comments/anonymisation limits | PARTIAL | `Anonymizer` removes emails, URLs, phone patterns, @handles; regex-based so unusual names/formats can pass; mitigated by explicit consent + optional moderation; `AnonymizerTest`; residual documented (no false claim of full anonymisation). |
| 83 | HTTPS browser-to-backend | PASS | Live 2026-12-27: `http://scope-signal-gray.vercel.app` -> 308 to HTTPS; `http://scopesignal-backend.onrender.com/api/health` -> 301 to HTTPS; HSTS headers live. |
| 84 | Backend-to-PostgreSQL secure mode | NOT VERIFIED | Code builds JDBC URL from `DATABASE_URL` (Render internal connection per docs); actual production TLS/SSL parameters (`sslmode`) not inspectable from repo/without production access. |
| 85 | Hosting encryption-at-rest | NOT VERIFIED | Depends on Render/Vercel provider guarantees; not independently verified from repository or accessible console; documented as relying on provider (not claimed as verified). |
| 86 | No unnecessary password storage/feature | PASS | No password/OTP/MFA/login code or models (`find`/grep/pom); auth remains token-based; no new account feature added. |
| 87 | SecureRandom for tokens/security ids | PASS | `SessionTokens.newSessionId`/`newAccessToken` use `SecureRandom`; `SessionTokensTest`; invitation/session/sign-off UUID ids not secrets. |
| 88 | No caching of sensitive responses | PASS | `SecurityHeadersFilter` sets `Cache-Control: no-store`/`Pragma: no-cache` on all `/api/**` including 413/404/403/exports; `SecurityHeadersFilterTest`; `SecurityHttpTest`; `BriefController`/`ScopeVersionController` export headers. |
| 89 | Expiry/retention behaviour | PASS | Session read TTL 2 h (`JdbcSessionRepository.findSession`, `InMemorySessionRepository`), DB purge >7 days; invitations 1–30 days; drafts deleted on revoke/expire/submit; feedback anonymous retained as documented; `PortalRound3Test`; docs `DATABASE.md`/`05`. |
| 90 | Backup/recovery procedures | NOT VERIFIED | Free Render PostgreSQL has no managed backup (documented); local pre-V3 backup existed from earlier work; restore into a disposable database was not performed in this audit; production data untouched. |
| 91 | Untrusted text/instructions as data | PASS | Extraction wraps text in `<client_request>`, reconciliation in `<reconciliation_input>` with escaped closing tags; system prompts separate; all AI output validated; tests `GeminiWrapperEscapeTest`, `GeminiAiProviderTest.reconciliationCall...`, parser tests; residual model-quality risk documented. |
| 92 | Escape prompt delimiters | PASS | `GeminiAiProvider.escapeWrapperTag` / `escapeClosingTag` escape closing tags case-insensitively including whitespace variants (F-3); tests `GeminiWrapperEscapeTest` (exact + spaces), `GeminiAiProviderTest`. |
| 93 | Model cannot execute tools/code/DB | PASS | Request body contains only `systemInstruction`, `contents`, `generationConfig` JSON schema; no function/tool declarations; `GeminiAiProvider.generateJson`; model response parsed only as text/JSON data. |
| 94 | No secrets in AI prompts | PASS | API key only `x-goog-api-key` header; prompts built from bundled resources + user/project text; `GeminiAiProviderTest` asserts request body does not contain API key and logs exclude key/request. |
| 95 | Minimum data sent to AI | PASS | Extraction sends request text only; reconciliation sends approved question fields, client response, accepted requirements, mapped rule answers (`ResponseReconciliationAdvisor.buildPayload`); no session/invitation ids/tokens/feedback/moderation key. |
| 96 | Structured output validated | PASS | `AiOutputParser`/`AiReconciliationParser` strict schema, `FAIL_ON_UNKNOWN_PROPERTIES`, `FAIL_ON_NULL_FOR_PRIMITIVES`; `AiOutputParserTest`, `AiReconciliationParserTest`. |
| 97 | Reject unexpected fields/invented ids/states | PASS | Parsers reject unknown fields, unknown/duplicate question ids, invalid states, conflicts outside accepted scope, wrong lengths; tests above; AI failures fall back to rules (`ResponseReconciliationAdvisor`). |
| 98 | Evidence quotes verified | PASS | `EvidenceValidator` + `NormalizedSource` verify quotes against original request/response; `AiReconciliationParser`/`ResponseService.updateAnswer` require verified answer text; `EvidenceValidatorTest`, `AiReconciliationParserTest`, `ResponseReconcilerTest`. |
| 99 | AI cannot approve/publish/sign/apply scope | PASS | AI output only suggestions; follow-ups stored unapproved `AI_FOLLOW_UP`; only freelancer review/apply changes requirements (`ResponseService.updateAnswer`); publish requires approved; sign-offs separate; tests `ResponseReconciliationTest`, `ResponseReconciliationRound3Test`, `ResponseServiceTest`. |
| 100 | AI timeouts/size/errors/fallback/quota | PASS | Timeouts, max 3 bounded retries, bounded response size (F-3), status-only logging, rule/mock fallback, rate limits protect expensive calls; `GeminiAiProviderTest`, `ResponseReconciliationAdvisor`, `AnalysisServiceTest`; no billing/API change. |
| 101 | Production DB role least-privileged | NOT VERIFIED | Docs state production uses `scopesignal_app` non-superuser, but production role cannot be inspected from here; local disposable test DB had no equivalent app role row to verify; not changed. |
| 102 | Production DB network exposure | NOT VERIFIED | Docs/render notes state Render internal-only connection; actual Render DB network/IP allowlist settings not accessible from repo; no production DB access attempted. |
| 103 | All SQL bound parameters | PASS | `JdbcSessionRepository`/`PersistenceConfig` all queries use `?` placeholders with `JdbcTemplate`/`PreparedStatement`; grep confirms no concatenated user values; PostgreSQL integration tests `Jdbc*`. |
| 104 | Multi-step writes transactional | PASS | `JdbcSessionRepository` `TransactionTemplate` for invitation+round+audit, publish round, submission, revoke, sign-off, feedback; `JdbcSessionRepositoryTransactionRollbackTest`, `JdbcRound3PersistenceTest`. |
| 105 | Optimistic locking | PASS | `sessions.version` guarded UPDATE and draft `version` guarded UPDATE; `JdbcSessionRepositoryOptimisticLockTest`, `ScopeVersionTest.concurrentWritersCannotRewriteHistory`, `PortalRound3Test` `DRAFT_CONFLICT`; `ApiExceptionHandler` 409 `CONCURRENT_UPDATE`. |
| 106 | Unique constraints/idempotency | PASS | `invitations.token_hash UNIQUE`, `feedback.invitation_id UNIQUE`, `invitation_rounds UNIQUE(invitation_id, round_number)`, `scope_signoffs` PK + `ON CONFLICT DO NOTHING`; `JdbcRound3PersistenceTest`, `InvitationPortalTest`, `PortalRound3Test`. |
| 107 | Reads/writes enforce owner session/invitation | PASS | Repository queries filter by `session_id`/`invitation_id`; `requireInvitation`/`requireSession`; `SecurityHttpTest.crossSession...`; `PortalRound3Test` cross-invitation draft isolation. |
| 108 | Migrations safe/additive | PASS | `V1__init.sql`, `V2__session_version.sql` (add column default), `V3__round3_portal_and_signoff.sql` (new tables only, `IF NOT EXISTS`); migration runner advisory lock + per-run transaction; no destructive migration added; existing DB untouched. |
| 109 | Audit/sign-off history protected | PASS | App has insert-only endpoints for audit/sign-off; no update/delete controller/service/repository method; session-scoped queries; `JdbcRound3PersistenceTest` append/idempotent sign-offs; `ScopeSignOffServiceTest`/`ScopeEvolutionRound3Test`. |
| 110 | Backups restore test | NOT VERIFIED | Not performed in this audit (free Render DB no managed backup; disposable restore not run); no production data changed. |
| 111 | Secret scan repo/history | PASS | Tracked files: only `backend/.env.example`, `frontend/.env.example` (no secrets); `git log --all -p` regex scan found no API key/private key/real DB URL — only placeholder `postgresql://user:pass@host/db` test strings; `.env*` ignored; gitleaks/trufflehog not installed (regex scan method recorded). |
| 112 | .env/credentials excluded from VCS | PASS | Root `.gitignore` (`node_modules`, `dist`, `target`, `.env`, `.env.*`, `!.env.example`); `frontend/.gitignore` (`.vercel`, `.env*`, `!.env.example`); `git ls-files` check; `.env.local`/`backend/.env` untracked. |
| 113 | Key rotation steps documented | PASS | Section 9 of this report (Gemini key, moderation key, DB password, tokens, hosting tokens); earlier `docs/07` also lists rotation. |
| 114 | Frontend secrets scan | PASS | `frontend/src`, `frontend/dist`, `frontend/.env.example`, live production bundle scanned: no Gemini/moderation/DB secrets; only public `VITE_API_BASE_URL`; `frontend/.env.local` not tracked; 0 occurrences in live bundle. |
| 115 | Gemini key server-side + restrictions | PARTIAL | Key server-side only (`AiProviderConfig`, env `GEMINI_API_KEY`, header only, never logged/returned, health reports mode only; tests); Google Cloud key restrictions/quota settings cannot be verified from repository. |
| 116 | Dependency vulnerability scan | PASS | 2026-12-27: OSV API `querybatch` on 54 resolved Maven compile/runtime packages -> **0 advisories**; `npm audit --json` (npm 11.11.0) in frontend -> **0 vulnerabilities** (0 all severities); scanner names/versions/date recorded. No vulnerable package upgraded; no dependency changed. |
| 117 | Lockfiles committed/reproducible | PASS | `backend/pom.xml` pinned parent 4.1.1 + `tomcat.version` 11.0.30 + `jackson-bom.version` 3.1.10; `frontend/package-lock.json` tracked (`git ls-files`), `npm ci` compatible; `frontend/node_modules` untracked. |
| 118 | Upgrade vulnerable packages narrowly | NOT APPLICABLE | No vulnerable dependency found by OSV/npm audit on current commit; no upgrade was applicable and none made. |
| 119 | Docker base image/OS scan & pinning | PARTIAL | `backend/Dockerfile` runs as non-root `scopesignal` and uses version tags (`maven:3.9.12-eclipse-temurin-21`, `eclipse-temurin:21-jre`), not digest-pinned; Docker daemon unavailable (`docker info` fails) and trivy/osv-scanner not installed, so base image OS scan was not completed. |
| 120 | CI/CD permissions/fork behavior/secrets | PASS | Only workflow `.github/workflows/keep-alive.yml`: `schedule`/`workflow_dispatch` curl health check; no PR/fork trigger, no secrets, no build artifacts; deploys are manual CLI; hosting console permissions not verifiable (see 133). |
| 121 | No secrets/tokens in logs | PASS | Logging review (`grep log.`): Gemini status/type only; AI advisor exception class only; new logs generic without token/id/key/IP; `SecurityLoggingTest`, `GeminiAiProviderTest` log capture assert no key/request/token; no request-body logging. |
| 122 | Redact invitation tokens from URLs before logging | PARTIAL | App code does not log request URLs/paths or tokens (grep + logging tests); raw token remains in path by existing invitation-link contract, so hosting-edge/proxy logs may record it; edge logs are not controllable/verifiable in this repo. |
| 123 | Security-relevant event logging | PASS | New `log.warn` on denied session access, moderation denial, rate-limit bucket (F-4) with tests `SecurityLoggingTest`; invitation audit events (created/revoked/round published/draft/submitted/expired) persisted (`InvitationService`, `ClientPortalService`, tests); sign-off creation persisted; AI failures class-only logged. |
| 124 | Protect audit logs from edits/deletion | PARTIAL | App is append-only (inserts only; no update/delete API/service/repo method for sign-offs or invitation audit events; FK/session-scoped); DB-level delete/update privilege restriction for production app role not verifiable; session purge >7 days cascades by design. |
| 125 | Consistent timestamps/correlation ids | PARTIAL | All timestamps use `Instant` UTC ISO-8601 (`SessionState`, audit events, feedback, sign-offs); no request correlation ID added (would be a new cross-cutting change; not required for workflows) — documented residual. |
| 126 | Auth failures observable without leaking to caller | PASS | Caller gets generic 403 `FORBIDDEN` / 404 `NOT_FOUND` (`SecurityHttpTest`); backend logs generic warning without id/token (`SecurityLoggingTest`); moderation denial generic 403. |
| 127 | Unusual access/failed request patterns | PARTIAL | Rate-limit bucket logs + limiter 429 + security warnings provide per-process zero-cost signal; no centralized alerting/monitoring (free-tier constraint); logs live in Render instance logs only. |
| 128 | Production errors no stack/SQL/config | PASS | `application.yml` `server.error.include-message: never`, `include-stacktrace: never`; `ApiExceptionHandler` generic `INTERNAL` and logs type only; `SecurityHttpTest` malformed/unknown responses contain no `Exception`/`java.`/SQL/stack; live `/api/health` minimal. |
| 129 | Health endpoint minimal | PASS | `HealthController` returns only `status`, `service`, `aiMode`, `persistence`; `HealthControllerTest`; `SecurityHttpTest.publicEndpointsExposeOnlyMinimumDataAndErrorsAreGeneric`; live response matches. |
| 130 | Incident-response procedure | PASS | Section 10 of this report: identify, contain, rotate credentials, preserve evidence, recover, notify; no production action taken. |
| 131 | HTTPS enforced public traffic | PASS | Live 2026-12-27: Vercel HTTP -> 308 HTTPS; Render HTTP -> 301 HTTPS; HSTS on both responses (backend `max-age=31536000; includeSubDomains`, Vercel `63072000; includeSubDomains; preload`). |
| 132 | Production DB private/network restricted | NOT VERIFIED | Not observable from repository; docs state Render internal-only; no production DB network test performed (would require console access). |
| 133 | Hosting/repository least privilege | NOT VERIFIED | GitHub/Vercel/Render account, team, token and branch-protection settings are outside repository; repository is public per prior docs; not changed/verified here. |
| 134 | Backend container non-root | PASS | `backend/Dockerfile`: `useradd --system ... scopesignal`, `USER scopesignal` before `ENTRYPOINT`; file owned by `scopesignal`; runtime code review. |
| 135 | Production secrets in server-side env only | PASS | `render.yaml`: `APP_CORS_ORIGINS`, `GEMINI_API_KEY`, `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `FEEDBACK_MODERATION_KEY` are `sync:false` (set in Render, not committed); frontend only `VITE_API_BASE_URL`; scans show no secrets in repo/bundle; `.env` ignored. |
| 136 | No unnecessary exposed ports/debug consoles | PASS | `Dockerfile` exposes 8081 only; no debug/management endpoint on classpath; `SecurityHttpTest.adminDiagnostic...`; production read-only probes 404 JSON for admin/actuator/swagger/.env. |
| 137 | Actuator/Swagger/OpenAPI/H2/env/heap/mappings disabled | PASS | `pom.xml` has only webmvc, validation, jdbc, postgresql, test starters; `application.yml` resources add-mappings false; `SecurityHttpTest` covers `/actuator*`, `/swagger-ui*`, `/v3/api-docs`, `/h2-console` -> 404; production warm probes 404 JSON. |
| 138 | Production CORS exact origins, no dev origins | PASS | Live 2026-12-27: hostile-origin preflight (`https://evil.example`) -> 403; allowed production origin preflight (`https://scope-signal-gray.vercel.app`) -> 200 with exact `access-control-allow-origin: https://scope-signal-gray.vercel.app` and `x-session-token` allowed header; local tests use exact origin; `render.yaml` uses env `APP_CORS_ORIGINS` (not committed dev values). |
| 139 | Forwarded-header trust | PASS | `RateLimitInterceptor`: forwarded headers ignored unless `trust-forwarded-headers=true`; `application.yml` default false, `render.yaml` sets `"false"`; `RateLimitInterceptorTest.forwardedHeaderIsIgnoredUntilTrusted`; `SecurityHeadersFilter.isTrustedProxy` requires private/loopback/CGNAT peer, public spoof ignored (`SecurityHeadersFilterTest`). |
| 140 | Process/memory/pool/shutdown limits | PARTIAL | Hikari pool max 5 (prod 3), connection timeout 10 s, `-XX:MaxRAMPercentage=75.0`, request body 64 KB, rate limits, migration advisory lock; no explicit graceful-shutdown configuration (`server.shutdown` not set) and no explicit request-concurrency cap (Tomcat defaults) — documented residual. |
| 141 | Preserve and rerun regression tests | PASS | Backend full suite 226 tests / 39 classes passed; frontend 88 tests / 15 files passed; frontend production build passed; baseline 210/37 + 88 preserved. |
| 142 | Negative auth tests every private API | PASS | `SecurityHttpTest.everyPrivateEndpointRejectsMissingAndWrongSessionTokens` covers all 23 `/api/analyses/**` routes with no token and wrong token; `SessionAccessInterceptorTest`; `SecurityHttpTest.moderationEndpointRequiresTheServerOnlyKey`; `adminDiagnostic...`. |
| 143 | BOLA/IDOR tests swapping ids | PASS | `SecurityHttpTest.crossSessionAndInvitationAccessIsBlocked...` (session A/B swap, invitation ownership 404, listing isolation, portal token cannot call session API); `PortalRound3Test` cross-invitation draft isolation; `JdbcRound3PersistenceTest`. |
| 144 | Direct access tests for admin/diagnostic paths | PASS | `SecurityHttpTest.adminDiagnosticAndFrameworkPathsAreNotExposed` (unauthenticated GET + POST admin); live production read-only probes; ordinary client token cannot call `/api/admin` (404) or `/api/analyses/**` (403). |
| 145 | Safe SQLi/XSS/malformed/path/header/method tests | PASS | `SecurityHttpTest.malformedOversizedAndInjectionInputsAreHandledSafely` (malformed JSON, wrong content type, declared+chunked 413, SQLi/path/SQL text, stored XSS JSON/Markdown, CRLF header attempt) and `unsupportedMethodsAreRejectedAndHeadIsReadOnly`; existing parser/service tests. |
| 146 | Dependency + secret scans recorded | PASS | Section 7 records OSV API (2026-12-27, 54 runtime Maven packages, 0 advisories), npm audit 11.11.0 (0 vulnerabilities), regex secret scan repo/history (no real secrets); limitations: no gitleaks/trufflehog, no Docker image scan. |
| 147 | Safe DAST local/staging | PARTIAL | Full-stack HTTP negative suite (`SecurityHttpTest` on real Spring server, in-memory store/mock AI) + Playwright journeys run locally with no destructive/production scans; no dedicated DAST scanner (ZAP etc.) installed/run. |
| 148 | Important user journeys rerun | PASS | Playwright `/tmp/design_task/journey_repo.js` against branch backend (repo jar, mock AI, disposable local DB) + repo frontend 5173: Chromium **19/19 steps**, Firefox **19/19 steps**, mobile portal viewport 390×844 included; 0 console errors both; Chromium only 3 expected aborted `/api/health` pre-warm calls (same as baseline), Firefox 0 failed requests. Covers analysis, reload, question approval, invitation, draft autosave/restore, client submit, multi-round, reviewer reconciliation, versions/compare, sign-off, impact report, brief. |
| 149 | Rollback preserved, no premature deploy | PASS | Branch `security-hardening` from `a14c750`; `main` untouched at `a14c750`; code commit `4c50ccf`; no push/deploy; `frontend/dist` not tracked; no production secrets/env changes. |
| 150 | Final evidence-based report | PASS | This document (150-item table, findings, changes, tests, scans, limitations, release recommendation). |

Status totals: **PASS 128, PARTIAL 11, FAIL 0, NOT VERIFIED 8, NOT APPLICABLE 3** (150 total).

PARTIAL: 40, 79, 82, 115, 119, 122, 124, 125, 127, 140, 147.
NOT VERIFIED: 84, 85, 90, 101, 102, 110, 132, 133.
NOT APPLICABLE: 10, 68, 118.

## 7. Tests, scans and records

### New tests added (all executed and passing)

| Test | What it verifies |
|---|---|
| `PortalRound3Test.unapprovedQuestionIsHiddenFromPortalEvenAfterPublishing` | F-1 fix: unapproved question removed from open portal round/questions/draft/history view; draft save & submit rejected; re-approval restores. |
| `RateLimiterTest.trackedKeysAreBoundedUnderAFloodOfUniqueKeys` | F-2 fix: key map stays bounded under key flood; new keys still rate-limited. |
| `GeminiAiProviderTest.oversizedResponseIsRejectedWithoutBufferingOrRetry` | F-3 fix: response >1 MB rejected with `AiInvalidOutputException`, single attempt, no sleep/retry. |
| `GeminiWrapperEscapeTest.closingTagWithExtraSpacesIsAlsoEscaped` | F-3 extra: whitespace closing-tag variant escaped. |
| `RateLimitInterceptorTest.portalWritesAndModerationAttemptsHaveDedicatedBuckets` | Portal 30/min bucket, moderation 10/min bucket, independent client addresses, 429 `RATE_LIMITED`. |
| `SecurityLoggingTest` (3 tests) | F-4: denied session access, denied moderation, rate-limit logs present; no token/key/feedback id/session id/IP in logs. |
| `SecurityHttpTest` (8 tests) | Full-stack HTTP checks listed in section 5 (public minimal data, 23-route auth matrix, cross-session/invitation, portal scrubbing, moderation key matrix, CORS/CSRF, 413/400/415, SQLi/path/XSS/CRLF, admin/diagnostic 404, methods/HEAD). |

### Regression totals

| Suite | Before | After |
|---|---|---|
| Backend `mvn -q test` (with disposable local PostgreSQL `postgresql://postgres@127.0.0.1:55432/scopesignal_r3task`) | 210 tests / 37 classes, 0 fail, 0 error, 0 skip | **226 tests / 39 classes, 0 fail, 0 error, 0 skip** |
| Frontend `npx vitest run --maxWorkers=2` | 88 tests / 15 files, 0 fail | **88 tests / 15 files, 0 fail** |
| Frontend `npm run build` | pass | **pass** (index `byR6tRNi.js` 243.36 kB / 76.46 kB gzip) |
| Playwright journey (Chromium) | 19/19 (baseline task) | **19/19 steps, 0 console errors** (3 expected aborted `GET /api/health` pre-warm calls) |
| Playwright journey (Firefox) | 19/19 (baseline task) | **19/19 steps, 0 console errors, 0 failed requests** |

Backend package build (`mvn -q -DskipTests package`) succeeded and the resulting jar (`target/scopesignal-backend-0.1.0.jar`) was used for the E2E run.

### Dependency scans (executed 2026-12-27 UTC)

- OSV API `https://api.osv.dev/v1/querybatch` (date 2026-12-27): 54 resolved Maven compile/runtime packages from `mvn dependency:list -DincludeScope=runtime` -> **0 advisories**.
- `npm audit --json` in `frontend` with npm 11.11.0 (Node 24.14.1) -> **0 vulnerabilities** (`info 0, low 0, moderate 0, high 0, critical 0, total 0`).
- Packages pinned: Spring Boot parent 4.1.1, Tomcat 11.0.30, Jackson BOM 3.1.10; `frontend/package-lock.json` tracked.
- Not run / not available: gitleaks, trufflehog, osv-scanner CLI, trivy (not installed); Docker daemon unavailable, so base container image scan is **not completed** and base image tags are not digest-pinned (item 119 PARTIAL).
- Secret scan method: `git log --all -p` regex for Gemini keys (`AIza...`), private keys, DB URLs with embedded passwords, Slack/OpenAI-style tokens; tracked-files list for `.env*`; scans of `frontend/src`, `frontend/dist`, and live production bundle. Only placeholder `postgresql://user:pass@host/db` strings in tests/docs and `.env.example` files found; no real secrets.

### Commands run (reproducible)

```bash
# backend baseline and final (disposable test DB on 127.0.0.1:55432)
cd backend
DATABASE_URL='postgresql://postgres@127.0.0.1:55432/scopesignal_r3task' mvn -q test
mvn -q -Dtest=SecurityHttpTest,SecurityLoggingTest,PortalRound3Test,RateLimiterTest,GeminiAiProviderTest,GeminiWrapperEscapeTest test
# frontend
cd frontend
npx vitest run --maxWorkers=2
npm run build
# local full-stack E2E (repo backend jar on 8081 with mock AI + repo frontend on 5173)
SHOT_DIR=/tmp/design_task/verify/sec_shots_chromium node /tmp/design_task/journey_repo.js
BROWSER_TYPE=firefox SHOT_DIR=/tmp/design_task/verify/sec_shots_firefox node /tmp/design_task/journey_repo.js
```

## 8. Production-only checks and what could not be verified

Read-only production checks (2026-12-27 UTC) against live endpoints:

- `http://scope-signal-gray.vercel.app/` -> 308 to `https://...`; frontend headers present: CSP, HSTS preload, Referrer-Policy, nosniff, X-Frame-Options DENY, Permissions-Policy; live bundle has no moderation/Gemini secret markers.
- `http://scopesignal-backend.onrender.com/api/health` -> 301 to HTTPS; live `/api/health` 200 returns only `status`, `aiMode`, `service`, `persistence` with backend security headers (`no-store`, CSP `default-src 'none'`, throw-away `Permissions-Policy`, `no-referrer`, HSTS, `nosniff`, `DENY`).
- Backend warm probes: `/admin`, `/api/admin`, `/actuator`, `/actuator/health`, `/actuator/env`, `/swagger-ui`, `/v3/api-docs`, `/h2-console`, `/.env` -> all 404 JSON; `/api/analyses/<random-uuid>` without token -> 404 `NOT_FOUND`; hostile-origin preflight -> 403; production-origin preflight -> 200 with exact origin and `x-session-token`; moderation endpoint POST with no key -> 403 `FORBIDDEN` (no state change). A first probe during Render cold start returned a transient 502 HTML for `/admin`; warm retry returned 404 JSON.
- Production deployment was **not** changed by this audit. The hardening commit is local-only on `security-hardening`.

Not verifiable from this environment (remain NOT VERIFIED/PARTIAL in checklist): production PostgreSQL role superuser status, network exposure/ipAllowList, SSL mode for backend-to-DB connection, at-rest encryption provider guarantees, backup/restore, hosting account least privilege, Google API key restrictions, dedicated DAST tool run, base container image OS scan, Render edge access-log configuration.

## 9. Key rotation steps (if a credential is exposed)

1. **Gemini API key:** in Google AI Studio / Google Cloud, create a new key (or rotate), restrict it to the Generative Language API and the intended project/quota; update `GEMINI_API_KEY` in Render Environment (secret, never committed), redeploy/restart backend; delete the old key; verify `/api/health` shows `aiMode: "gemini"` only and logs show no key.
2. **Moderation key (`FEEDBACK_MODERATION_KEY`):** generate a new random value (e.g. `openssl rand -hex 32`), update Render Environment, restart; old key stops working immediately. If the old key was used, audit `feedback.moderated` changes.
3. **Database credentials:** in Render PostgreSQL, rotate the app user password; update `DATABASE_PASSWORD`/`DATABASE_URL` in Render Environment; restart; old password fails; verify app starts with `persistence: "postgres"` and no credential is printed in logs.
4. **Session access tokens:** tokens are stored only as hashes in sessions; revoke by letting sessions expire (2 h idle) or rotating the affected session by deleting/expiring the session row (destructive to that session only; never run against production casually). No global session-token secret exists.
5. **Invitation tokens:** revoke the invitation via freelancer UI (`POST .../revoke`), which removes drafts and makes the link 410; create a new invitation/link.
6. **Hosting/repo tokens (GitHub, Vercel, Render):** revoke the token in the provider console, create a new least-privilege token, update local secret storage/CI, review recent deployments/commits. No such token is stored in this repository.
7. Preserve evidence (logs, timestamps, affected ids) before deleting/replacing credentials; do not paste secrets into chat, issues or commits.

## 10. Incident-response procedure (practical, zero-cost)

1. **Identify:** check Render backend logs for new security warnings (denied session access, moderation denial, rate-limit bucket), affected session/invitation ids via admin console only, and abnormal `/api/health`/deploy history. Do not log or share raw tokens.
2. **Contain:** revoke affected invitations (freelancer UI), let affected sessions expire or delete only those session rows in a controlled console; rotate exposed credentials per section 9; if abuse is active, temporarily set stricter Render env rate limits (e.g. lower analysis/client limits) or pause the service in Render dashboard.
3. **Preserve evidence:** export relevant Render logs/deploy metadata before restart (free tier logs rotate); record UTC timestamps, endpoints and status codes; do not modify production data while investigating.
4. **Recover:** restore from the last known-good deployment (Vercel/Render rollback or git commit `a14c750`/known-good), verify `/api/health`, read-only checks and a synthetic non-production journey; confirm data integrity.
5. **Notify/learn:** inform affected project owners with minimum necessary facts (no tokens/secrets); patch root cause on a branch with regression tests; rotate again if any doubt about key exposure; update this document.

## 11. Remaining risks and limitations

- Invitation token in URL path (existing design) can appear in browser history and hosting-edge/proxy logs; app does not log it and sets `no-referrer`/`no-store`. Changing to header-based tokens would break existing invitation URLs/API contract, so it was not changed.
- Free-tier operational risks: Render cold start/wake delay (30–60 s observed), free PostgreSQL expiry 22 Jan 2027 with no managed backup, no centralized monitoring/alerting/WAF, logs only in instance console.
- Rate limits and session synchronization are per backend process. Horizontal scaling needs shared limiter storage and relies on DB optimistic locking (already present for sessions/drafts) to avoid lost updates.
- Anonymiser is regex-based; unusual personal identifiers in public comments can pass. Mitigation is explicit consent + moderation; no claim of complete anonymisation.
- AI output quality/prompt-injection: delimiters are escaped, output schema/quotes/ids validated, AI cannot execute actions or apply scope changes; a model could still produce misleading interpretation text shown to the freelancer, who must review before applying. No large-scale prompt-injection benchmark was run.
- No explicit request-concurrency limit or graceful-shutdown configuration beyond Tomcat/Hikari/JVM defaults; add only if operational need arises.
- Production-only database role/network/backup/at-rest/hosting account and Google key restriction controls were not verifiable here; base container image scan not completed (Docker daemon unavailable); no dedicated DAST scanner; automated HTTP/negative tests and Playwright journeys are not a substitute for an independent penetration test.
- No real mobile device lab; Playwright mobile portal viewport 390×844 and desktop Chromium/Firefox only; WebKit not run in this pass (earlier limitation remains).
- Old failed Vercel deployment entry from the earlier frontend task (`scope-signal-phifanr5k...`) is historical; production alias was verified on the ready deployment. No Vercel/Render env or deploy was touched in this security audit.

## 12. Confirmations

- No new UI, page, navigation, modal, dashboard, login, registration, password, OTP, MFA, role-management or admin screen was added. No frontend source or UI file was changed in this audit. No feature outside the existing product was added.
- No paid service, WAF, Redis, CAPTCHA, cloud resource, billing or payment method was added. No dependency was added or upgraded. No AI provider/model/billing change and no AI usage increase.
- Existing API contracts, response shapes, invitation URLs, session access, draft restoration, multiple rounds, reviewer decisions, version history, sign-offs and exports are unchanged. The only behaviour change for the client portal is that an **open** round hides a question that is no longer approved; already-submitted rounds keep their history, and existing 88 frontend tests + 210 original backend tests still pass (plus new tests). Full Playwright journey passed on Chromium and Firefox against the hardened branch backend with the repo frontend.
- No production deployment, environment variable change, production database command, data reset/wipe, or destructive migration was performed. All database tests used the disposable local PostgreSQL on 127.0.0.1:55432. The forbidden `/media/whitedevil/storage3/docker-recovery/` path was not touched.
- No secret, token, API key or database password is included in this report, commits or logs.

## 13. Release recommendation

**READY WITH DOCUMENTED RISKS.**

The branch `security-hardening` (commit `4c50ccf`, this report in the following documentation commit) passes all backend/frontend tests, build and local full-stack journeys, fixes the verified applicable gaps, and keeps the product behaviour and UI unchanged. Merge/deploy only after review; before or after deployment, verify the production-only items in section 8 (database role/network/TLS/backups, hosting permissions, base image scan) in the Render/Vercel consoles. This is an evidence-based hardening pass, not a penetration test, and does not mean ScopeSignal is completely secure.
