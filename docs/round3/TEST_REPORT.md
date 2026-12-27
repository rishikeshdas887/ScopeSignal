# ScopeSignal Round 3 test report

## Automated test totals

Backend:

- **210 tests**
- **37 test classes**
- **0 failures**
- **0 errors**
- **0 skipped**

Frontend:

- **88 tests**
- **15 test files**
- **0 failures**

Frontend production build: passes.

## New backend tests

- `PortalRound3Test`: 3 tests
- `ResponseReconciliationRound3Test`: 3 tests
- `ScopeEvolutionRound3Test`: 4 tests
- `JdbcRound3PersistenceTest`: 1 test

Total new backend tests: **11**

## New frontend tests

- `ClientPortalRound3.test.tsx`: 2 tests
- `ResponsesTabRound3.test.tsx`: 3 tests
- `SessionInsightsRound3.test.tsx`: 2 tests

Total new frontend tests: **7**

## JDBC integration test

`JdbcRound3PersistenceTest` uses a real PostgreSQL database and checks
restart-safe persistence, drafts, invitation rounds, audit events and
sign-offs.

## Local and production E2E

Local Playwright used real Gemini and local PostgreSQL with fresh browser
contexts.

Production Playwright used the production frontend and backend with fresh
browser contexts.

Both runs covered:

- analysis with real Gemini
- approval of original questions
- invitation creation
- draft autosave
- draft restore in a new browser context
- one client submission in round 1
- a follow-up question draft
- freelancer edit and approval of that draft
- follow-up round publication
- client submission in round 2
- reviewer approval and settle decision for the follow-up answer
- version comparison and impact
- version sign-off
- impact report download
- scope brief load
- reload persistence check

Both runs recorded **0 console errors** and **0 failed network requests**.

## Scans

- Secret scan of the current diff and new source files: no API keys,
  database passwords or private keys.
- OSV querybatch over 55 backend runtime Maven packages: 0 advisories.
- `npm audit`: 0 vulnerabilities.
- Base container image OS scan: not completed.

## Not claimed

- Load, soak or multi-instance behaviour.
- A full cross-browser matrix.
- A real mobile device test.
- Base image OS scanning.
- A production cold start measured from a fully asleep service without the
  pre-warm flow.
