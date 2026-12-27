# ScopeSignal Round 3 roadmap

## Status legend

- **Done** means implemented and verified by code, tests, local E2E or
  production E2E.
- **Partial** means implemented and tested, but not verified end to end.
- **Not done** means not implemented or not verified.

## Phases

| Phase | Content | Status |
|---|---|---|
| 1. Workspace and analysis | Role gate, request input, Gemini analysis, requirements and clarification drafts | Done |
| 2. Controlled data model | Session storage, optimistic locking, security headers, rate limits, evidence rules | Done |
| 3. Brief and scope | Editable brief, confirmed-only checklist, regenerate, copy and download | Done |
| 4. Client responses | Answer matching, deterministic states, AI reconciliation suggestions, follow-ups | Done |
| 5. Versioned scope | Immutable snapshots, version history, compare, impact, sign-offs | Done in Round 3 |
| 6. Portal and rounds | Secure invitation link, no account, drafts, multiple rounds | Done in Round 3 |
| 7. Reviewer lifecycle | Reviewer decision states and strict transitions | Done in Round 3 |
| 8. Production deployment | Vercel frontend, Render backend, Render PostgreSQL, pre-warm flow | Done |
| 9. Documentation and submission | Architecture, database, security, test report, work log, roadmap, HTML/PDF | Done |

## Round 3 commitments

| Commitment | Status |
|---|---|
| Interactive client response portal with server drafts and multi-round | Done |
| Response reconciliation and adaptive clarification with richer conflicts, reviewer lifecycle and cross-round handling | Done |
| Scope evolution ledger and impact comparison with hashed snapshots, structured diff, impact, sign-off and export | Done |

## Residual items

- Base container image OS scan not completed.
- Load, soak and multi-instance behaviour not tested.
- Full cross-browser matrix not tested.
- Real mobile device test not done.
- Google Drive/Form upload not done.
- Free PostgreSQL expires on 22 January 2027 at 22:09 UTC.
