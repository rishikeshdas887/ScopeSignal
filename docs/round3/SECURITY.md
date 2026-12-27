# ScopeSignal Round 3 security notes

## Portal security

- Invitation tokens are generated server-side and returned once.
- Tokens are stored as a SHA-256 hash, not in plain text.
- A known token is required for portal calls.
- Invitation links can expire.
- An invitation can be revoked.
- A client does not need an account.
- Only approved questions are shared with the client.
- A client can submit once per round.

## Draft security

- Draft autosave uses an optimistic version.
- A version conflict returns `409 DRAFT_CONFLICT`.
- Draft data is stored per invitation.
- Revocation or expiry removes the draft.

## Response security

- Response answers are matched to approved question ids.
- Evidence quotes must match the client response.
- Nothing enters the scope without a freelancer decision.
- Reviewer decisions have strict transitions and require a reason for
  reject, clarification request and settle actions.
- Repeated approval is idempotent.

## Version and sign-off security

- Scope version snapshots are immutable.
- Snapshot hashes are SHA-256 and checked when versions are compared.
- Version diffs include origin, source id and affected deliverables.
- Sign-offs are append-only records.
- Sign-off requests are validated.

## Network and process security

- CORS allows only the production frontend origin.
- Unknown origins receive `403`.
- Security headers are set by the backend.
- Rate limits apply to analysis and session API calls.
- A limited request returns `429 RATE_LIMITED` with a retry header.

## Secret handling

- No API keys are stored in the repository.
- `.env` is not tracked.
- A secret scan of the current diff and new files found no API keys,
  database passwords or private keys.
- The base container image OS scan was not completed.

## Data safety

- The local database backup was taken before the V3 migration.
- The V3 migration is additive.
- No existing data was lost.
- The forbidden Docker recovery path was not touched.
