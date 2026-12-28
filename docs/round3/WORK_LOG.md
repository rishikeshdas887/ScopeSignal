# ScopeSignal Round 3 work log

All times below are IST. Commit `0d191e23ab0f0426691b587d13e43e750642cc46`
(`0d191e2`) is the code commit for the three Round 3 commitments. The docs
commit follows this log.

## 27 December 2026

### Code commit and deployment

- **11:59:06 IST** — Commit `0d191e2` completed the code work:
  server-side portal drafts, optimistic draft versions, multi-round follow-up
  publication, reviewer decision lifecycle, conflict analysis fixes,
  hashed scope snapshots, structured version comparison, impact summary,
  sign-offs and impact report export.
- The same commit was pushed to `main`.
- Render and Vercel rebuilt the backend and frontend.
- Production health returned `UP`, `aiMode=gemini`, `persistence=postgres`.
- The production frontend bundle contains the new portal and ledger strings.

### Local verification

- Backend `mvn -q clean test`: **226 tests, 39 classes, 0 failures,
  0 errors, 0 skipped**.
- Frontend `npx vitest run --maxWorkers=2`: **96 tests, 17 files, 0
  failures**.
- Frontend `npm run build`: passes.
- New backend tests: 3 in `PortalRound3Test`, 3 in
  `ResponseReconciliationRound3Test`, 4 in `ScopeEvolutionRound3Test`, and 1
  real PostgreSQL test in `JdbcRound3PersistenceTest`.
- New frontend tests: 2 in `ClientPortalRound3.test.tsx`, 3 in
  `ResponsesTabRound3.test.tsx`, and 2 in `SessionInsightsRound3.test.tsx`.
- Local Playwright E2E with real Gemini and local PostgreSQL passed all 19
  steps.
- Screenshots from the local run are `r3-01` through `r3-16`.

### Production E2E

- Production frontend: `https://scope-signal-gray.vercel.app`.
- Production backend health: `https://scopesignal-backend.onrender.com/api/health`.
- Production Playwright used fresh browser contexts on the live services.
- The same 19-step flow passed with real Gemini and production PostgreSQL.
- Screenshots from the production run are `r3-prod-01` through
  `r3-prod-16`.
- Both local and production runs had **0 console errors**. Expected
  aborted pre-warm health checks were recorded separately (local Chromium:
  3, local Firefox: 0; production Chromium: 2).

### Database

- Local PostgreSQL is `127.0.0.1:5434`.
- The V3 migration was applied additively.
- The backup was
  `/tmp/scopesignal_r3_pre_v3_backup.dump`.
- A disposable schema test failed because the app user has only `CREATE` on
  `public`; the production-equivalent schema was then created additively in
  `public`.
- No existing data was lost.
- The local table counts after integration tests: sessions 86, invitations
  31, drafts 0, rounds 10, audit 30, signoffs 5.

### Documentation

- Created `docs/round3/ARCHITECTURE.md`, `DATABASE.md`, `SECURITY.md`,
  `TEST_REPORT.md`, `WORK_LOG.md` and `ROADMAP.md`.
- Updated `README.md` and `docs/PROGRESS.md`.
- Regenerated `docs/round3/round3-submission.html` and
  `ScopeSignal_Round3_Submission_SpeedVigilant.pdf` with real screenshots,
  test totals, roadmap and judge instructions.

### Documentation corrections

- Corrected stale current-status test totals in `README.md`: the old
  incorrect current-status paragraph was replaced with the verified
  rerun totals: backend 226 tests in 39 classes (0 failures, 0
  errors, 0 skipped) and frontend 96 tests in 17 files (0 failures).
- Reran the backend suite on a disposable PostgreSQL instance
  (`127.0.0.1:55432`, database `scopesignal_test`) and the frontend suite
  plus `npm run build`. Backend: 226 tests, 39 classes, 0 failures,
  0 errors, 0 skipped. Frontend: 96 tests in 17 files, 0 failures.
  Frontend build passes.
- Updated the "Round 3 re-verification" numbers and scope commit in
  `docs/07-security-audit.md` (backend 226/39, frontend 96/17, scope
  commit `0d191e2`).
- Removed the laptop-specific storage paths from the README setup notes.
  The README now says Maven uses `~/.m2` and npm uses `~/.npm` by
  default.
- Redacted the one-time invitation link (token) from
  `docs/round3/screenshots/r3-prod-02-invitation.png` in the submission
  package, because submission screenshots must not expose invitation
  tokens.
- Regenerated `ScopeSignal_Round3_Submission_SpeedVigilant.pdf` from
  `docs/round3/round3-submission.html` with headless Chrome (Google
  Chrome 159). The PDF has 62 pages and contains the redacted
  screenshot.
