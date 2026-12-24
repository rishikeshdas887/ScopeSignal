# Security Audit Report (ScopeSignal)

Date: 2026-12-24 (first pass 2026-12-23; re-verified after live deployment). Scope: backend (Spring Boot 4.1.1 / Java 21), frontend (Vite/React), local PostgreSQL on 127.0.0.1:5434 and production on Vercel + Render. No login, no OTP, no accounts: the freelancer session token and the client invitation token are the only access controls, by design.

## Method
- Static review of all controllers, services, persistence, filters, interceptors and DTOs.
- Dependency scans: OSV API querybatch on resolved Maven packages (84 packages, 55 compile/runtime) and frontend `npm audit`; plus OSV Scanner 2.8.1 on frontend and `npm audit` all severities.
- Browser/API verification against local backend/frontend and against production over HTTPS (`https://scope-signal-gray.vercel.app`, `https://scopesignal-backend.onrender.com`).
- Automated tests: backend `mvn test` with local PostgreSQL (**179 tests in 30 classes, 0 failures, 0 errors, 0 skipped**) and frontend `npx vitest run` (**78 tests in 11 files**) plus `npm run build`.
- PostgreSQL role verification (`scopesignal_app` is not a superuser) and production persistence check.

## Verified fixes applied in this pass
- `backend/pom.xml`: Tomcat 11.0.24 -> 11.0.30; Jackson BOM 3.1.5 -> 3.1.10 (12 OSV advisories).
- `WebConfig`: wildcard CORS origins are ignored (fail closed).
- `SecurityHeadersFilter`: CSP, Permissions-Policy, conditional HSTS; runs before `RequestSizeFilter` so 413 responses still carry headers.
- `RateLimitInterceptor`: matrix-parameter path normalization; dedicated moderation bucket.
- `GeminiAiProvider`: request text cannot close the `<client_request>` wrapper (prompt injection).
- `ResponseService` / `ClientPortalService`: client response is persisted once, together with the completed invitation, so a failed completion cannot leave a half-written response.
- `RequirementService`, `QuestionService`, `ResponseService`, `BriefService`: mutating entry points are synchronized to reduce lost updates; PostgreSQL adds optimistic locking on `sessions.version`.
- `WebConfig`: `X-Moderation-Key` allowed for browser-based moderation clients.
- `frontend/vercel.json`: CSP, Referrer-Policy, nosniff, frame deny, HSTS, Permissions-Policy.
- PostgreSQL least-privilege role `scopesignal_app` (DML + schema CREATE, not superuser); `.env` gitignored.
- `InsightsService.publicReviews` (24 Dec 2026): removed the extra `!moderated` condition so consented, anonymised reviews appear immediately as documented; aggregate comments still require `moderated` via `X-Moderation-Key`. Added `/reviews` route, prominent role-gate review link and pre-warm of `/api/health`.

## 30-category audit table

| # | Category | Status | Evidence / notes |
|---|----------|--------|------------------|
| 1 | Authentication / session tokens | Fixed & verified | Session ids are UUIDv4 from SecureRandom; access tokens are 256-bit; only SHA-256 hashes stored. `SessionAccessInterceptor` returns 404 for unknown/malformed ids and 403 for wrong/missing token (verified live: no/wrong token -> 403). |
| 2 | Authorization / access control | Fixed & verified | Session token required on `/api/analyses/**`; invitation tokens are scoped to one analysis and cannot call `/api/analyses/**`. Cross-use tested (403). |
| 3 | IDOR / object ownership | Fixed & verified | `InvitationService.requireInvitation` checks `sessionId` match and returns 404 on mismatch; feedback moderation looks up by id only after key check. Invalid portal token -> 404 (live). |
| 4 | Input validation (length, format) | Fixed & verified | Request text 100-20000 chars, control chars rejected; answers, questions, brief fields all bounded; ratings 1-5. |
| 5 | Output encoding / XSS | Fixed & verified | API returns JSON; `X-Content-Type-Options: nosniff`; frontend CSP `script-src 'self'`; no `dangerouslySetInnerHTML` found. |
| 6 | SQL injection | Fixed & verified | All queries parameterised via `JdbcTemplate`; UUID parsing rejects non-UUID input before query; matrix parameters stripped. |
| 7 | CSRF | Not applicable | No cookie-based auth; tokens travel in a custom header `X-Session-Token`, which browsers cannot send cross-origin without CORS approval. No state-changing GET endpoints. |
| 8 | CORS | Fixed & verified | Only explicit origins; wildcards ignored; hostile origin preflight returns 403; allowed origin preflight returns 200 with matching ACAO (both verified live). |
| 9 | Security headers | Fixed & verified | Live backend: CSP default-src 'none', HSTS 31536000 includeSubDomains, no-store, no-referrer, X-Frame-Options DENY, nosniff, Permissions-Policy. Live frontend: CSP script-src 'self', connect-src backend, HSTS 63072000 preload, Referrer-Policy, nosniff, frame deny, Permissions-Policy. |
| 10 | Rate limiting | Fixed & verified | Per client IP and per session; `/api/health` and OPTIONS exempt; matrix parameters cannot move buckets; moderation bucket added. |
| 11 | DoS / resource exhaustion | Fixed & verified | 64 KB body limit (declared and chunked); pool size max 5 (production 3); session TTL 2 h, max 100 in memory; rate limits. |
| 12 | Secrets management | Fixed & verified | Gemini key never logged or returned; health reports mode only; `.env` and platform tokens gitignored; staged diff scanned before each push; no secret in git history. |
| 13 | Cryptography | Fixed & verified | SecureRandom for ids/tokens; SHA-256 hashing; constant-time comparison for moderation key. |
| 14 | Error handling / info disclosure | Fixed & verified | `server.error.include-message: never`, `include-stacktrace: never`; unexpected errors log type only; no user text logged. |
| 15 | Logging and monitoring | Verified | No user text or secrets in logs; AI failures log status/type only. No centralised monitoring or uptime alerting (residual). |
| 16 | Dependency vulnerabilities | Fixed & verified (base image residual) | OSV 12 advisories (Jackson 3.1.5, Tomcat 11.0.24) fixed in 3.1.10 / 11.0.30. Final OSV querybatch on 84 resolved Maven packages: 0 advisories. OSV Scanner 2.8.1 frontend (139 packages): 0. `npm audit` all severities: 0. Base container image OS-package scan incomplete (residual). |
| 17 | Configuration security | Fixed & verified | CORS origins explicit; forwarded headers ignored unless trusted; HSTS only over HTTPS. |
| 18 | Data privacy / PII | Fixed & verified | No name/email/phone/company fields; feedback anonymised; public aggregate stats hidden below threshold; public reviews need explicit consent and show only cleaned comment, overall rating and date; public reviews expose no ids. |
| 19 | Mass assignment | Fixed & verified | DTOs are records with explicit fields; `origin` sanitised; server-controlled fields (session id, token hash, moderated) not in requests. |
| 20 | Prompt injection (AI) | Fixed & verified | Request text wrapped in `<client_request>` and cannot close the wrapper; output parsed against JSON schema and evidence rules. |
| 21 | Database security | Fixed & verified | Non-superuser `scopesignal_app`; parameterised SQL; transactions for feedback; unique constraints; production Render DB internal-only with empty `ipAllowList`. |
| 22 | Transport security (TLS/HSTS) | Fixed & verified | HSTS on HTTPS (including trusted proxy); frontend HSTS via Vercel; both verified live over HTTPS. Local dev is HTTP (expected). |
| 23 | Cache control | Fixed & verified | `no-store` on all `/api/**` responses including exports and 413. |
| 24 | File upload | Not applicable | No file upload feature exists. PDF upload to Google Drive is handled manually by the submitter. |
| 25 | API security / verb tampering | Fixed & verified | `HttpRequestMethodNotSupportedException` -> 405; no handler -> 404; request size filter. |
| 26 | Concurrency / race conditions | Fixed & verified | `synchronized` on invitation and feedback submission; DB unique constraint + transaction; duplicate feedback returns 409; optimistic lock on session version tested against real PostgreSQL (0 skipped). |
| 27 | Token security (storage, leak) | Fixed & verified | Raw tokens returned once; only hashes stored; client portal does no session calls; invitation tokens are redacted in screenshots. |
| 28 | Supply chain | Partially verified | Versions pinned in `pom.xml`/`package-lock.json`; Docker base images `eclipse-temurin:21-jre` and `node`/`nginx` tags are not digest-pinned; base image OS scan incomplete. |
| 29 | Backup / recovery | Partially verified | Local PostgreSQL backups exist from recovery work; free Render PostgreSQL has no managed backup and expires 22 Jan 2027. Session data expires after 2 h idle TTL. |
| 30 | Deployment / infrastructure | Fixed & verified (with residuals) | Live Vercel + Render + Render PostgreSQL; auto-deploy from public `main`; HTTPS headers checked live; public repo `private:false`; 0 client errors in live browser runs. Residuals: cold starts, free DB expiry, no central monitoring. |

## Attack scenarios tested
- No/wrong session token -> 403; invalid/unknown portal token -> 404 (local and live).
- Evil-origin CORS preflight -> 403; allowed origin -> 200 with matching ACAO (live).
- XSS payload in pasted request: treated as data; React escapes output.
- SQL metacharacters and matrix parameters in ids/paths: rejected or parameterised.
- Duplicate feedback -> 409; duplicate client response prevented by invitation completion; oversized JSON -> 413; wrong method -> 405; missing paths -> 404.
- Prompt injection text in client request: cannot close `<client_request>` wrapper; output schema enforced.
- Rate limit buckets tested in backend tests; cross-bucket bypass attempts covered.
- Request-smuggling/desync: platform proxies terminate HTTP; app sees normalised requests.
- Live fresh private browser check: role gate -> **Read client reviews** -> `/reviews` -> reload; 0 console/page/HTTP errors.
- Public review privacy: `/api/insights/satisfaction` returns only cleaned comment, overall rating and date; no ids; aggregate threshold 5; moderation key absent in production so aggregate comments empty.

## Dependency findings
- OSV: 12 advisories in Jackson 3.1.5 and Tomcat 11.0.24; fixed to Jackson 3.1.10 / Tomcat 11.0.30.
- Re-scan after upgrade: OSV querybatch on 84 resolved Maven packages (55 compile/runtime) returned 0 advisories. OSV Scanner 2.8.1 on frontend (139 packages) returned 0; `npm audit` returned 0 all severities.
- Not completed: Trivy/OSV scan of the `eclipse-temurin:21-jre` base image (first attempt failed on Java DB init, second timed out and was killed). Base image packages remain a residual risk.

## Database findings
- Production: Render PostgreSQL 16.16 (`scopesignal-db`), `scopesignal_app` role, internal connection only, pool size 3, migrations V1 and V2 applied.
- Persistence verified live: session, edited requirement, two client responses and follow-up draft survived a Render restart; PostgreSQL constraints and optimistic locking tested locally against real PostgreSQL 13/18-compatible server on port 5434 (JDBC tests 0 skipped).
- Sessions expire 2 hours after last update; the earlier live test session returned 404 after >5 h, as designed.
- Residual: free tier has no managed backups and expires 22 Jan 2027; local `.env` is not modified by tests (runtime `DATABASE_URL` override only).

## API findings
- Error envelopes consistent (`{ error: { code, message, fields? } }`); no stack traces; 404 vs 403 preserves token model without leaking session existence to wrong-token callers.
- Public review endpoint `/api/insights/satisfaction` verified live: `sufficient:false`, `submissionCount:1`, threshold 5, `reviews:[]` (the one feedback did not consent), honest threshold message.

## Manual actions required
- Set `FEEDBACK_MODERATION_KEY` in production only if moderated aggregate comments are wanted (empty disables them; consented reviews work without it).
- Keep `APP_CORS_ORIGINS` set to the exact frontend origin in production (done).
- Rotate any key or token that was ever pasted in chat or a screenshot.
- Re-scan the Docker base image and pin digests when a scanner environment is available.
- Monitor the Render database expiry (22 Jan 2027); export or recreate before then if needed.
- Optional: add uptime monitoring; add a persistent backup for Render DB if the project continues past free expiry.

## Residual risks
- Free Render cold start (30–60 s) can still lose an impatient first-time visitor despite pre-warm and wake copy.
- Render free PostgreSQL expires 22 Jan 2027 and has no managed backups.
- Server-side sessions expire after 2 h without updates; drafts are tab-local.
- Rate limiting and session synchronization are per instance; horizontal scaling would need shared rate-limit storage and the DB optimistic lock path (already in place for sessions).
- No centralised monitoring/alerting or WAF; relies on platform edge.
- Anonymisation is regex-based; unusual personal formats can pass through, so public comments still rely on consent and optional moderation.
- Base container image OS packages were not scanned; unpinned base image tags.
- Live production review card currently shows an honest empty state (no consenting real client). Consenting review display was verified end to end against a local PostgreSQL + mock AI server with synthetic test data; no fake review was seeded in production.
- The Google Drive PDF link and Google Form submission require the user's Google account and were not performed by the agent.

## Unverified features
- Trivy/OSV base container image scan (incomplete).
- Real mobile device lab and cross-browser matrix (only headless Chromium desktop 1440×900, 1280×900 and mobile viewport 390×844 checked).
- Load/soak testing and multi-instance rate-limit behaviour.
- Real email delivery (no email feature exists).
- Live production cold-start duration from fully asleep state after pre-warm change (earlier cold start was observed at >20 s; retry logic is unit/integration tested and warm live loads were ~1.25–1.5 s).

## Not applicable
- File upload scanning (no uploads), payment/PCI (no payments), user password storage (no accounts), CSRF cookies (no cookies).
- Live Gemini billing/cost controls beyond the free API key quota.

## Test evidence
- Backend: `mvn test` (local PostgreSQL via runtime override) -> 179 tests, 30 classes, 0 failures, 0 errors, 0 skipped.
- Frontend: `npx vitest run` -> 78 tests, 11 files, 0 failures; `npm run build` passes (330.80 kB JS / 96.99 kB gzip; 49.60 kB CSS / 10.86 kB gzip).
- Live E2E (24 Dec 2026, production): role gate -> sample request -> real Gemini analysis (3 confirmed, 3 unclear, 2 missing, 4 vague terms) -> edit requirement persisted -> approve 6/6 questions -> invitation -> mobile portal 390×844 -> sessionStorage draft restore -> submit answers -> responses persisted after reload -> Markdown brief download (3,699 chars) -> ledger tab -> 0 errors.
- Live review-page check (24 Dec 2026, fresh private context): pre-warm health 200; `/` loaded ~1.47 s; CTA at y=307 (desktop) / y=286 (mobile); click -> `/reviews` ~1.25 s; reload works; mobile scrollWidth 390 (no overflow); 0 errors.
- Local review E2E (24 Dec 2026, mock AI + local PostgreSQL + synthetic test data): client sends feedback with consent -> acknowledgement -> Read client reviews -> `/reviews` shows anonymised 5-star Palimpsest card -> reload keeps it; 0 errors.
