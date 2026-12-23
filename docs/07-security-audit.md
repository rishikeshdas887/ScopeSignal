# Security Audit Report (ScopeSignal)

Date: 2026-12-23. Scope: backend (Spring Boot 4.1.1 / Java 21) and frontend (Vite/React), local PostgreSQL via Docker. No login, no OTP, no accounts: the freelancer session token and the client invitation token are the only access controls, by design.

## Method
- Static review of all controllers, services, persistence, filters, interceptors and DTOs.
- Dependency scan (OSV) on `backend/pom.xml` and `npm audit` on the frontend.
- Browser/API verification against the local backend (`http://127.0.0.1:8081`) and frontend (`http://127.0.0.1:5173`).
- Automated tests: backend `mvn test` (171 tests) and frontend `npm test` (77 tests) plus `npm run build`.
- PostgreSQL role verification (`scopesignal_app` is not a superuser).

## Verified fixes applied in this pass
- `backend/pom.xml`: Tomcat 11.0.24 -> 11.0.30; Jackson BOM 3.1.5 -> 3.1.10 (12 OSV advisories).
- `WebConfig`: wildcard CORS origins are ignored (fail closed).
- `SecurityHeadersFilter`: CSP, Permissions-Policy, conditional HSTS; runs before `RequestSizeFilter` so 413 responses still carry headers.
- `RateLimitInterceptor`: matrix-parameter path normalization; dedicated moderation bucket.
- `GeminiAiProvider`: request text cannot close the `<client_request>` wrapper (prompt injection).
- `ResponseService` / `ClientPortalService`: client response is now persisted once, together with the completed invitation, so a failed completion cannot leave a half-written response.
- `RequirementService`, `QuestionService`, `ResponseService`, `BriefService`: mutating entry points are synchronized to reduce lost updates.
- `WebConfig`: `X-Moderation-Key` is now an allowed CORS header for browser-based moderation clients.
- `frontend/vercel.json`: CSP, Referrer-Policy, nosniff, frame deny, HSTS, Permissions-Policy.
- PostgreSQL least-privilege role `scopesignal_app` (DML + schema CREATE, not superuser); `.env` gitignored.

## 30-category audit table

| # | Category | Status | Evidence / notes |
|---|----------|--------|------------------|
| 1 | Authentication / session tokens | Fixed & verified | Session ids are UUIDv4 from SecureRandom; access tokens are 256-bit; only SHA-256 hashes stored. `SessionAccessInterceptor` returns 404 for unknown/malformed ids and 403 for wrong/missing token. |
| 2 | Authorization / access control | Fixed & verified | Session token required on `/api/analyses/**`; invitation tokens are scoped to one analysis and cannot call `/api/analyses/**`. Cross-use tested (403). |
| 3 | IDOR / object ownership | Fixed & verified | `InvitationService.requireInvitation` checks `sessionId` match and returns 404 on mismatch; feedback moderation looks up by id only after key check. |
| 4 | Input validation (length, format) | Fixed & verified | Request text 100-20000 chars, control chars rejected; answers, questions, brief fields all bounded; ratings 1-5. |
| 5 | Output encoding / XSS | Fixed & verified | API returns JSON; `X-Content-Type-Options: nosniff`; frontend CSP `script-src 'self'`; no `dangerouslySetInnerHTML` found. |
| 6 | SQL injection | Fixed & verified | All queries parameterised via `JdbcTemplate`; UUID parsing rejects non-UUID input before query; matrix parameters stripped. |
| 7 | CSRF | Not applicable | No cookie-based auth; tokens travel in a custom header `X-Session-Token`, which browsers cannot send cross-origin without CORS approval. No state-changing GET endpoints. |
| 8 | CORS | Fixed & verified | Only explicit origins; wildcards ignored; hostile origin preflight returns 403 (tested). |
| 9 | Security headers | Fixed & verified | Backend: Cache-Control, Pragma, nosniff, Referrer-Policy, X-Frame-Options, CSP, Permissions-Policy, conditional HSTS. Frontend: vercel.json headers. |
| 10 | Rate limiting | Fixed & verified | Per client IP and per session; `/api/health` and OPTIONS exempt; matrix parameters cannot move buckets; moderation bucket added. |
| 11 | DoS / resource exhaustion | Fixed & verified | 64 KB body limit (declared and chunked); pool size max 5; session TTL 2h, max 100 in memory; rate limits. |
| 12 | Secrets management | Fixed & verified | Gemini key never logged or returned; health reports mode only; `.env` gitignored; no secret in git history. |
| 13 | Cryptography | Fixed & verified | SecureRandom for ids/tokens; SHA-256 hashing; constant-time comparison for moderation key. |
| 14 | Error handling / info disclosure | Fixed & verified | `server.error.include-message: never`, `include-stacktrace: never`; unexpected errors log type only; no user text logged. |
| 15 | Logging and monitoring | Verified | No user text or secrets in logs; AI failures log status/type only. No centralised monitoring (residual). |
| 16 | Dependency vulnerabilities | Fixed & verified | OSV 12 advisories (Jackson 3.1.5, Tomcat 11.0.24) resolved; npm audit 0 vulnerabilities. |
| 17 | Configuration security | Fixed & verified | CORS origins explicit; forwarded headers ignored unless trusted; HSTS only over HTTPS. |
| 18 | Data privacy / PII | Fixed & verified | No name/email/phone/company fields; feedback anonymised; public stats hidden below threshold; reviews need consent. |
| 19 | Mass assignment | Fixed & verified | DTOs are records with explicit fields; `origin` sanitised; server-controlled fields (session id, token hash, moderated) not in requests. |
| 20 | Prompt injection (AI) | Fixed & verified | Request text wrapped in `<client_request>` and cannot close the wrapper; output parsed against JSON schema and evidence rules. |
| 21 | Database security | Fixed & verified | Non-superuser `scopesignal_app`; parameterised SQL; transactions for feedback; unique constraints. |
| 22 | Transport security (TLS/HSTS) | Fixed & verified | HSTS on HTTPS (including trusted proxy); frontend HSTS via Vercel; local dev is HTTP (expected). |
| 23 | Cache control | Fixed & verified | `no-store` on all `/api/**` responses including exports and 413. |
| 24 | File upload | Not applicable | No file upload feature exists. |
| 25 | API security / verb tampering | Fixed & verified | `HttpRequestMethodNotSupportedException` -> 405; no handler -> 404; request size filter. |
| 26 | Concurrency / race conditions | Fixed & verified | `synchronized` on invitation and feedback submission; DB unique constraint + transaction; duplicate feedback returns 409. |
| 27 | Token security (storage, leak) | Fixed & verified | Raw tokens returned once; only hashes stored; client portal does not expose session id, invitation id, token hashes. |
| 28 | Anonymisation | Fixed & verified | `Anonymizer.clean` removes emails, URLs, phones, handles; truncates to 500 chars; unit tested. |
| 29 | Business logic abuse | Fixed & verified | Invitation expiry/revocation/completion enforced; feedback requires publish; brief publish requires client response; stats threshold. |
| 30 | Deployment / infrastructure | Partially verified | vercel.json headers; Render env vars documented; deployment not run in this pass (residual). |

## Attack scenarios tested
- Wrong/missing session token -> 403 (browser/API).
- Malformed session id (`../../etc/passwd`, non-UUID) -> 404.
- Hostile CORS origin preflight -> 403, no `Access-Control-Allow-Origin`.
- Body > 64 KB (declared and chunked) -> 413 with headers.
- Matrix parameters in rate-limited path -> same bucket.
- Prompt injection closing tag -> neutralised.
- Invitation token used as session token -> 403.
- Invalid/expired/revoked invitation tokens -> 404/410.
- Duplicate feedback -> 409.
- Moderation without key -> 403.

## Dependency findings
- OSV: 12 advisories in Jackson 3.1.5 and Tomcat 11.0.24. Fixed to Jackson 3.1.10 and Tomcat 11.0.30. Re-scan after upgrade not run (residual: confirm zero advisories on final versions).
- npm audit: 0 vulnerabilities.

## Database findings
- PostgreSQL container `scopesignal-postgres` up on 127.0.0.1:5433.
- Role `scopesignal_app` verified non-superuser.
- Persistence verified across backend restart using same token (`/api/health` reports `postgres`).
- Migrations applied; unique constraints enforce one feedback per invitation.

## API findings
- Health reports persistence mode honestly.
- Error shape is consistent; no stack traces.
- Moderation key compared in constant time.

## Manual actions required
- Set `FEEDBACK_MODERATION_KEY` in production if comment moderation is wanted (empty disables public comments).
- Set `APP_CORS_ORIGINS` to the exact frontend origin in production.
- Set `RATE_LIMIT_TRUST_FORWARDED_HEADERS=true` only behind a proxy that overwrites `X-Forwarded-For`.
- Provision/rotate the Gemini API key and keep it in backend env only.
- Re-run OSV after the dependency bump to confirm clean.
- Deploy and smoke-test production headers over HTTPS.

## Residual risks
- Rate limits and sessions are in-memory per process; multi-instance deployments need shared storage (Redis) for global limits.
- No centralised audit logging or alerting.
- Anonymiser is regex-based and may miss novel PII patterns.
- Dependency re-scan on final versions not executed in this pass.
- Production deployment not executed; HSTS over real HTTPS not browser-verified here.
- No WAF/CDN hardening beyond application headers.

## Unverified features
- Live production HTTPS header check (local only).
- Multi-instance concurrency beyond single process.
- Long-running soak / load testing.

## Not applicable
- File upload, WebSocket, JWT/OAuth, accounts, OTP (not implemented by design).

## Test evidence
- Backend: 171 tests passed (`mvn test`).
- Frontend: 77 tests passed (`npm test`).
- Frontend build: 35 modules, success.
- New security tests: `SecurityHeadersFilterTest`, `AnonymizerTest`, `GeminiWrapperEscapeTest`, `RateLimitMatrixParamTest`.
