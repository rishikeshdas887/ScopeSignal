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
  statistics threshold. Moderated `comments` still require `moderated` set with
  `X-Moderation-Key`.
- Public comments and reviews are passed through `Anonymizer` (emails, URLs, phone patterns
  and @handles become `[removed]`) and truncated.
- Public satisfaction statistics stay hidden below `FEEDBACK_PUBLIC_THRESHOLD` (default 5).
  Public responses contain only aggregate numbers and anonymised comments: no session ids,
  invitation ids or feedback ids. Client reviews contain only the cleaned comment, overall
  rating and date.
- Ratings are never produced or inferred by Gemini.

## Persistence
- `DATABASE_URL`, `DATABASE_USERNAME` and `DATABASE_PASSWORD` come from environment variables
  and are never committed. Secrets stay out of frontend builds.
- Connection pool size is limited (default 3, maximum 5) for free-tier databases.
- Invalid database settings fail at startup with a clear error; credentials are not logged.
- When no database is configured, `/api/health` reports `"persistence":"memory"` so the UI
  and operators do not treat the data as permanent.
