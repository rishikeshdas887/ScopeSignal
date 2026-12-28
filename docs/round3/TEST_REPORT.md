# ScopeSignal Round 3 test report

## Automated test totals

Backend:

- **226 tests**
- **39 test classes**
- **0 failures**
- **0 errors**
- **0 skipped**

Frontend:

- **96 tests**
- **17 test files**
- **0 failures**

Frontend production build: passes.

## New backend tests

- `PortalRound3Test`: 3 tests
- `ResponseReconciliationRound3Test`: 3 tests
- `ScopeEvolutionRound3Test`: 4 tests
- `JdbcRound3PersistenceTest`: 1 test

Total new backend tests (Round 3 feature tests): **11**. Additional security-hardening and dark-mode tests are included in the total suite counts above.

## New frontend tests

- `ClientPortalRound3.test.tsx`: 2 tests
- `ResponsesTabRound3.test.tsx`: 3 tests
- `SessionInsightsRound3.test.tsx`: 2 tests

Total new frontend tests (Round 3 feature tests): **7**. Additional security-hardening and dark-mode tests are included in the total suite counts above.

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

Both runs recorded **0 console errors**. Expected aborted pre-warm health checks were recorded separately: local Chromium 3, local Firefox 0; production Chromium 2 (production Firefox journey not run).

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


## Technical-only verification pass (27 December 2026)

This pass added new local verification. It did not change the application code.

### Clean clone

- Cloned the repository into a disposable folder.
- The clone had no `.env` and no database files.
- Prerequisites: Java 21, Maven 3.9.12, Node 24, npm 11.
- Frontend `npm install`: completed; 0 vulnerabilities (npm audit).
- Backend `mvn compile`: pass.
- Frontend build: pass.
- Backend tests with `DATABASE_URL` on a disposable PostgreSQL: 226 tests, 39 classes, 0 failures, 0 errors, 0 skipped.
- Frontend tests: 96 tests, 17 files, 0 failures (run with limited workers in this environment).

### Local run

- Backend from the clean clone: `.env` from `.env.example`, mock AI mode, health 200.
- Frontend dev server on `127.0.0.1:5173`: HTTP 200. The `/api` proxy to the backend works.

### Local judge journey (mock AI)

- Re-ran the full workflow on a local stack with a disposable PostgreSQL. Backend health: 200, aiMode=Mock, persistence=postgres.
- All 19 records pass: role selection and workspace, main analysis, question approval, invitation, draft autosave and restore in a new browser context, client submission round 1, freelancer response review, follow-up question edit and approval, round 2 publication, client submission round 2, decision approval and settle, version comparison and impact, sign-off, reload persistence, impact report download, scope brief.
- 0 console errors. The Chromium run had 3 expected aborted health checks at browser close; the Firefox run had 0.

### Targeted reliability tests

- 17 tests, 0 failures. Covers optimistic locking (stale save rejected, two independent instances cannot overwrite each other, concurrent writers have exactly one winner), duplicate client submissions (only once), duplicate feedback (`DUPLICATE_FEEDBACK`), duplicate scope-version creation (no duplicate on the same save), transaction rollback on invitation failure, and invitation scoping to one session.

### Cross-browser

- Chromium (headless Chrome 159): all 19 records pass, 0 console errors.
- Firefox (Playwright Firefox build): all 19 records pass, 0 console errors.
- WebKit: untested. The WebKit build downloaded, but the host is missing required libraries.

### PDF audit

- 15 pages, A4 size; each page has extractable text (no blank page found).
- The invitation screenshot was redacted to remove the one-time invitation token.
- 16 screenshots linked (files `docs/round3/screenshots/r3-prod-01-analysis.png` through `docs/round3/screenshots/r3-prod-16-brief.png`); sizes match the source screenshots.
- Test totals correct: 226 tests in 39 classes; 96 tests in 17 files.
- All three commitment explanations present.
- The roadmap shows the Round 2 baseline (Done) and the Round 3 phases (Done in Round 3).
- Residual items remain: base image scan, load/soak, full cross-browser matrix, real mobile device test, and Google Drive/Form submission.

### Production smoke

- Frontend `https://scope-signal-gray.vercel.app`: HTTP 200 on `/`, `/client/test-token`, `/insights`, `/reviews`.
- Backend health: HTTP 200 with `aiMode=gemini` and `persistence=postgres`.

### OS image scan

- Not done. No OS scanner is installed and the Docker daemon is not running.

### Commit attribution

- Application code commit: `0d191e2`.
- Latest documentation commit (at the time of the technical pass): `d350336`.
- Production is deployed from `main`.
