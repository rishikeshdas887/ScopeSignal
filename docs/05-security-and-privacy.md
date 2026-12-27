# Security and Privacy

## Existing controls (preserved)
- Session ids are random UUIDv4 values. Session access tokens are 256-bit random values from `SecureRandom`.
- Only the SHA-256 hash of a session token is stored. Every `/api/analyses/**` call requires `X-Session-Token`.
- CORS allows only `APP_CORS_ORIGINS`; the Gemini key stays on the backend.
- `/api/**` responses use `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`,
  `Referrer-Policy: no-referrer` and `X-Frame-Options: DENY`.
- Request body limit is 64 KB. Rate limits apply per client IP and per session.
- Application errors never log user text.

## Client invitations and portal
- Invitation tokens are 256-bit random values (`SessionTokens.newAccessToken()`), URL-safe.
- Only the SHA-256 token hash is stored. The raw token is returned once to the freelancer.
- Tokens are scoped to one analysis and cannot call `/api/analyses/**`.
- Invitations expire (1-30 days), can be revoked, and complete after one response.
- The portal exposes only approved questions and, after publishing, the brief. It does not
  expose the original request, evidence, requirements, internal question reasons, review
  notes, session id, invitation id or access token hashes.
- Portal write calls are rate limited (30 per IP per 60 s) in addition to the general API limit.
- Invalid tokens return 404. Expired/revoked tokens return 410. Completed invitations reject
  a second submission with 409.

## Feedback
- No name, email, phone or company fields exist in the feedback model or API.
- Ratings are 1-5 integers for clarity, question usefulness, brief accuracy and overall
  satisfaction. The comment is optional.
- One feedback row per invitation, enforced by `UNIQUE(invitation_id)` in PostgreSQL and by
  the in-memory repository. Repeats return 409 `DUPLICATE_FEEDBACK`.
- The feedback insert and invitation update run in one database transaction.
- Client reviews (`reviews` in the satisfaction summary) are comments with explicit client
  consent (`consentPublic`). They appear at once, without waiting for moderation or the
  statistics threshold (fixed 24 Dec 2026: previously `reviews` also required `moderated`,
  which new feedback never set). Moderated aggregate `comments` still require `moderated`
  set with `X-Moderation-Key`.
- The public reviews page is available at `/reviews` and `/insights`. It exposes no session
  ids, invitation ids, feedback ids or access tokens, and shows an honest empty state until
  a real consenting review exists.
- Public comments and reviews are passed through `Anonymizer` (emails, URLs, phone patterns
  and @handles become `[removed]`) and truncated.
- Public satisfaction statistics stay hidden below `FEEDBACK_PUBLIC_THRESHOLD` (default 5).
  Public responses contain only aggregate numbers and anonymised comments: no session ids,
  invitation ids or feedback ids. Client reviews contain only the cleaned comment, overall
  rating and date.
- Ratings are never produced or inferred by Gemini.

## Hardening pass (27 December 2026)
- Open client portal rounds expose only questions that are currently approved, as well as draft and submit validation. Rounds the client already submitted keep their question history for existing multi-round workflows.
- The in-memory rate limiter key map has a hard cap (20,000 buckets) with stale cleanup and oldest-entry eviction.
- Gemini responses larger than 1 MB are rejected without retry; prompt closing-tag escaping also covers whitespace variants.
- Denied session access, denied moderation and rate-limit rejections are logged without tokens, ids, keys or client addresses. See [08-security-hardening-2026-12-27.md](08-security-hardening-2026-12-27.md).

## Persistence
- `DATABASE_URL`, `DATABASE_USERNAME` and `DATABASE_PASSWORD` come from environment variables
  and are never committed. Secrets stay out of frontend builds.
- Connection pool size is limited (default 3, maximum 5) for free-tier databases.
- Invalid database settings fail at startup with a clear error; credentials are not logged.
- When no database is configured, `/api/health` reports `"persistence":"memory"` so the UI
  and operators do not treat the data as permanent.
- Production uses Render PostgreSQL 16.16 (free, internal connection only). Sessions expire
  after 2 hours without updates (`JdbcSessionRepository.findSession`), and invitations keep
  their own 1–30 day expiry. The free Render database expires on 22 January 2027, 22:09 UTC.


## Round 3 additions (26–27 December 2026)
- Scope versions are freelancer-only data under `/api/analyses/{id}/versions`; no-token access returns 403 (verified locally and in production). Versions and change explanations are stored inside the session snapshot, so they are protected by the same session token.
- AI reconciliation sends client response text and approved questions to Gemini only when a Gemini key is configured. The payload is treated as untrusted data inside `<reconciliation_input>` and closing tags are escaped. The parser rejects invented question ids, non-exact quotes, unknown fields and conflicts outside accepted requirements; failures fall back to deterministic rules.
- AI follow-up questions have origin `AI_FOLLOW_UP`, default `approved=false`, and are not shown in the client portal until a freelancer approves them. AI suggestions never apply a scope change without the review/`applyToScope` gate.
- No new public endpoint, migration, secret or third-party service was added in Round 3.
