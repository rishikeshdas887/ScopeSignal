# ScopeSignal Round 3 work log

All times below are IST. The commit list is taken from `git log main`.
The history covered ends at commit
`0c98a4b047800a5427c1ce79e52696e7a0e4d416` (the reliability-report
correction). This file was rewritten afterwards in a later documentation
commit.

## Commit history

| Date | Time (IST) | Commit | Subject |
|---|---|---|---|
| 2026-12-20 | 14:25:40 | `3cb73ab` | Initial commit: ScopeSignal Phase 2 production-hardened app |
| 2026-12-20 | 20:19:50 | `951b9e9` | Add production deployment files and premium frontend design pass |
| 2026-12-20 | 21:01:01 | `11ef14d` | Add zero-cost Render and Cloudflare deployment configuration |
| 2026-12-23 | 22:09:34 | `20d9c0d` | Add ScopeSignal client portal, PostgreSQL persistence, and security hardening |
| 2026-12-23 | 22:12:04 | `16c0696` | Harden rate-limit path normalization and session write atomicity |
| 2026-12-24 | 03:43:26 | `47ebf0a` | Complete persistence reliability, proxy-trust hardening and follow-up drafts |
| 2026-12-24 | 09:08:36 | `2f4fb03` | Fix public client reviews and make the review page one click away |
| 2026-12-24 | 10:20:09 | `0664598` | Add Round 2 documentation, deployment details, security audit and final PDF |
| 2026-12-24 | 10:38:27 | `a3c853b` | Split frontend bundle with lazy-loaded routes for faster initial load |
| 2026-12-24 | 22:30:02 | `5c5e250` | Add GitHub Actions keep-alive workflow for Render backend |
| 2026-12-24 | 22:40:30 | `fcf9db3` | Shorten keep-alive interval to every 5 minutes |
| 2026-12-24 | 23:10:20 | `8e1d765` | Document the backend keep-alive workflow |
| 2026-12-27 | 02:08:56 | `5115cee` | Add Round 3 client portal, AI reconciliation and versioned scope tracking |
| 2026-12-27 | 02:27:18 | `f42fa5e` | Document Round 3 verification and add submission report |
| 2026-12-27 | 11:59:06 | `52314e3` | Complete Round 3 portal drafts, adaptive reconciliation and evolution ledger |
| 2026-12-27 | 12:32:34 | `1c54b4d` | Document Round 3 architecture, database, security, tests, work log, roadmap and submission |
| 2026-12-27 | 12:36:04 | `0085553` | Add Round 3 acceptance checklist and regenerate submission |
| 2026-12-27 | 14:50:03 | `e08f5e1` | Fix stale test totals, remove laptop paths from README, redact invitation token from submission screenshot, regenerate PDF |
| 2026-12-27 | 15:01:58 | `d350336` | Do not quote removed stale test totals in work log |
| 2026-12-27 | 17:39:51 | `b13fd49` | Record technical-only verification pass in README and test report |
| 2026-12-27 | 17:41:23 | `b696cbf` | Clarify documentation commit attribution in test report |
| 2026-12-27 | 18:02:05 | `005cc6a` | Correct frontend npm install note in test report |
| 2026-12-27 | 18:03:02 | `ce02a5d` | Simplify commit attribution in test report |
| 2026-12-28 | 00:35:43 | `a14c750` | Add Merci logo motion and role-card selection motion |
| 2026-12-28 | 01:23:56 | `4c50ccf` | Harden portal question visibility, rate limiter bounds, AI response size and security logging |
| 2026-12-28 | 01:30:45 | `e395647` | Document 150-control security hardening audit report |
| 2026-12-28 | 02:51:27 | `0d191e2` | Add persistent dark mode with ferrofluid toggle |
| 2026-12-28 | 07:53:00 | `e12db8e` | Update submission docs, add final report and regenerate PDF |
| 2026-12-28 | 09:58:39 | `0c98a4b` | Correct reliability matrix bad-input and duplicate entries in final report |

## Round 3 commitments

The three official Round 3 commitments are listed in `README.md`
("Round 3 official commitments") and verified in `FINAL_REPORT.md`
section C.

### Commitment 1: Interactive client response portal

Implementation:

- One-time hashed invitation token; invitation expiry and revoke; no client account.
- Only approved questions are shared in an open client portal round (security hardening).
- Duplicate client submission is processed only once.
- Server-side drafts with optimistic version; a stale save is rejected with `409 DRAFT_CONFLICT`; the draft is restored in a new browser context.
- Multi-round follow-up publication; each round has its own submission.

Evidence (tests):

- Backend: `InvitationPortalTest`, `PortalRound3Test`.
- Frontend: `ClientPortalRound3.test.tsx`, `ShareTab.test.tsx`, `ClientPortalPage` flows.

### Commitment 2: Response reconciliation and adaptive clarification

Implementation:

- Deterministic answer states (Fully Answered, Partially Answered, Ambiguous, Conflicting, Unanswered) with rule checks; answers that are not clear dates, numbers or yes/no are marked PARTIALLY_ANSWERED.
- Optional Gemini advisor with strict schema; evidence quotes are checked against the original request; question ids are validated; unsupported enum values and unknown AI output fields are rejected; deterministic fallback when the advisor fails.
- Unapproved follow-up drafts are hidden from the portal and cannot apply scope changes without review.
- Reviewer decision lifecycle (`DRAFT`, `APPROVED`, `REJECTED`, `CLARIFICATION_REQUESTED`, `SETTLED`) with required reasons for reject, clarification request and settle; repeated decisions are idempotent.

Evidence (tests):

- Backend: `ResponseReconcilerTest`, `ResponseReconciliationTest`, `ResponseReconciliationRound3Test`, `AiOutputParserTest`, `AiReconciliationParserTest`, `AmbiguityDetectorTest`, `MissingDecisionAnalyzerTest`, `EvidenceValidatorTest`.
- Frontend: `ResponsesTab.test.tsx`, `ResponsesTabRound3.test.tsx`.

### Commitment 3: Scope evolution ledger and impact comparison

Implementation:

- Immutable scope version snapshots with SHA-256 snapshot hashes; tamper detection.
- Structured version diff (added/removed/modified, origin, source id, affected deliverables); no invented budget or schedule impacts.
- Impact summary; append-only sign-offs (decision, reviewer, reason, source evidence); repeated sign-offs are idempotent.
- Markdown impact export.

Evidence (tests):

- Backend: `ScopeVersionTest`, `ScopeEvolutionRound3Test`, `RequirementServiceTest`.
- Frontend: `SessionInsightsRound3.test.tsx`, `PortalInsights.test.tsx`.

## Security hardening commit 4c50ccf

- Time: 28 December 2026, 01:23:56 IST.
- Subject: "Harden portal question visibility, rate limiter bounds, AI response size and security logging".
- Exact changes (backend):

  - `GeminiAiProvider.java`: added `MAX_RESPONSE_BYTES = 1_000_000`; provider responses larger than 1 MB are rejected without being buffered (new `readBounded`); an oversized response results in `AiInvalidOutputException`; the wrapper-tag matching regex was hardened to allow whitespace inside `</tag>`.
  - `ClientPortalService.java`: client portal questions for a round are filtered with `approvedOnly = (round status is OPEN)`; unapproved questions are hidden from open client portal rounds; already-submitted rounds keep their question history.
  - `FeedbackService.java`: denied moderation access logs a warning; the supplied key and feedback id are not logged.
  - `RateLimiter.java`: added `MAX_BUCKETS = 20_000`; when the tracked-key map reaches the cap, the oldest tenth of buckets is evicted.
  - `RateLimitInterceptor.java`: on rate-limit rejection, logs a warning with only the bucket type (analysis, client, portal, moderation, session; or `api`).
  - `SessionAccessInterceptor.java`: on unknown/expired/malformed session id and on missing/invalid session token, logs a warning; the id, path and token are not logged.
- Tests added in the same commit: `GeminiAiProviderTest`, `GeminiWrapperEscapeTest`, `PortalRound3Test`, `RateLimiterTest`, `RateLimitInterceptorTest`, `SecurityHttpTest`, `SecurityLoggingTest`.

## Dark mode commit 0d191e2

- Time: 28 December 2026, 02:51:27 IST.
- Subject: "Add persistent dark mode with ferrofluid toggle".
- Exact changes (frontend):

  - `frontend/index.html`: added `color-scheme` meta, `theme-color` meta and a `<script src="/theme-init.js">` tag.
  - `frontend/public/theme-init.js` (new): applies the saved theme (storage key `scopesignal-theme`) or the system `prefers-color-scheme` before the first paint, so a reload does not flash the light background.
  - `frontend/src/main.tsx`: calls `initTheme()` and imports `theme-toggle.css` and `dark.css`.
  - `frontend/src/theme/themeStore.ts` (new): saved choice, system preference, cross-tab sync via the `storage` event, storage errors handled; a saved choice wins over the system setting.
  - `frontend/src/theme/ThemeToggle.tsx` (new): ferrofluid flood canvas toggle; keyboard accessible; reduced-motion instant switch.
  - `frontend/src/styles/dark.css` (new) and `frontend/src/styles/theme-toggle.css` (new); `frontend/src/styles/tokens.css`: added `--border` and `--teal` aliases.
  - `frontend/src/components/TopBar.tsx`: `ThemeToggle` added in the minimal (client portal) header and in the normal header.
  - `frontend/src/pages/RoleGate.tsx`: theme toggle added in a toolbar.
  - `frontend/vercel.json`: the SPA rewrite now excludes `theme-init.js`, so it is served instead of rewritten.
- Tests: `frontend/src/theme/themeStore.test.ts`, `frontend/src/theme/ThemeToggle.test.tsx`.

## Testing, local and production E2E and clean-clone verification

Automated totals (verified by reruns):

- Backend: **226 tests, 39 classes, 0 failures, 0 errors, 0 skipped**.
- Frontend: **96 tests, 17 files, 0 failures**.
- Frontend production build: passes.
- New backend tests for the Round 3 features: 3 in `PortalRound3Test`, 3 in
  `ResponseReconciliationRound3Test`, 4 in `ScopeEvolutionRound3Test`, and 1
  real PostgreSQL test in `JdbcRound3PersistenceTest` (total 11).
- New frontend tests: 2 in `ClientPortalRound3.test.tsx`, 3 in
  `ResponsesTabRound3.test.tsx`, 2 in `SessionInsightsRound3.test.tsx`
  (total 7).
- Targeted reliability tests: **17 tests, 0 failures**.
- Local judge journey (mock AI): all 19 records pass, 0 console errors.
- Cross-browser judge journey (mock AI): Chromium (headless Chrome 159) and
  Firefox: all 19 records pass, 0 console errors. WebKit was not run (the
  WebKit build downloaded, but the host is missing required libraries).

Local Playwright E2E (real Gemini, local PostgreSQL, fresh browser contexts):

- 19 steps, 0 console errors in Chromium and Firefox.
- Expected aborted pre-warm health checks at browser close: local Chromium 3,
  local Firefox 0.

Production Playwright E2E (real Gemini, production services, Chromium):

- 19 steps, 0 console errors.
- 2 expected aborted pre-warm health checks.

Dark mode/theme verification:

- 28 steps per browser (Chromium and Firefox), locally and on production.

Production smoke:

- Frontend `https://scope-signal-gray.vercel.app`: HTTP 200 on `/`,
  `/client/test-token`, `/insights` and `/reviews`.
- Backend health `https://scopesignal-backend.onrender.com/api/health`:
  HTTP 200 with `aiMode=gemini` and `persistence=postgres`.

Scans:

- OSV querybatch over 55 backend runtime Maven packages: 0 advisories.
- npm audit: 0 vulnerabilities.
- Secret scan of tracked files, dist bundle and source: no API keys,
  database passwords or private keys.

Clean-clone verification:

- Fresh clone from GitHub. The clone had no `.env` and no database files.
- Prerequisites: Java 21, Maven 3.9.12, Node 24, npm 11.
- Frontend `npm install`: pass, 0 vulnerabilities (npm audit).
- Backend `mvn compile`: pass.
- Frontend build: pass.
- Backend tests with `DATABASE_URL` on a disposable PostgreSQL: 226 tests,
  39 classes, 0 failures, 0 errors, 0 skipped.
- Frontend tests: 96 tests, 17 files, 0 failures (run with limited workers
  in this environment).
- The clean-clone local run (backend with mock AI mode + frontend dev
  server) was not repeated from the clean clone.

Database:

- Local PostgreSQL is `127.0.0.1:5434`.
- The V3 migration was applied additively.
- The backup was `/tmp/scopesignal_r3_pre_v3_backup.dump`.
- A disposable schema test failed because the app user has only `CREATE` on
  `public`; the production-equivalent schema was then created additively in
  `public`.
- Local table counts after integration tests: sessions 86, invitations 31,
  drafts 0, rounds 10, audit 30, signoffs 5.

## Documentation and PDF commit e12db8e

- Time: 28 December 2026, 07:53:00 IST.
- Subject: "Update submission docs, add final report and regenerate PDF".
- Changes:

  - Added the structured final report (sections A-M) at `FINAL_REPORT.md`.
  - Rewrote `docs/round3/round3-submission.html` with the required sections
    (final links, feature list, workflow, judge access, three commitments,
    baseline vs Round 3, architecture, security, dark mode, reliability,
    desktop/mobility, known limitations, judge runbook, clean-clone notes,
    dev tools and AI disclosure, commit hashes).
  - Regenerated `ScopeSignal_Round3_Submission_SpeedVigilant.pdf`
    (62 pages; later replaced by the 15-page downloaded final PDF,
    see "PDF replacement" below).
  - Fixed stale test totals, step counts and aborted pre-warm health notes
    in `README.md`, `docs/PROGRESS.md`, `docs/07-security-audit.md`,
    `docs/08-security-hardening-2026-12-27.md`, `docs/round3/TEST_REPORT.md`,
    `docs/round3/WORK_LOG.md` and `docs/round3/round3-submission.html`.
  - Verification: `git diff --check` clean; secret pattern scan clean;
    frontend build and tests pass (96 tests, 17 files, 0 failures).

## Reliability-report correction commit 0c98a4b

- Time: 28 December 2026, 09:58:39 IST.
- Subject: "Correct reliability matrix bad-input and duplicate entries in
  final report".
- Changes to `FINAL_REPORT.md` section F:
  - Corrected the "Bad inputs" row: it wrongly claimed that every bad
    input is rejected with 400 `VALIDATION_FAILED`.
  - Rewrote the "Repeated actions" row to attribute each behavior to its
    actual test.
  - Added a "Bad-input and duplicate notes (verified by tests)" block.

## PDF replacement (root PDF is now 15 pages)

- The root PDF `ScopeSignal_Round3_Submission_SpeedVigilant.pdf` was
  replaced. The previous version had 62 pages (letter size) and was
  regenerated from `docs/round3/round3-submission.html` with
  headless Chrome (Google Chrome 159) on 28 December 2026 (commit
  `e12db8e`).
- The replacement is the downloaded 15-page final judge-facing PDF
  (15 pages, A4).
- `docs/round3/round3-submission.html` is unchanged and remains the
  expanded supporting document. No application code or production
  data was changed.

Verification of the replacement:

- `pdfinfo`: 15 pages, A4 (595.3 x 841.9 pt).
- All 15 pages rendered with `pdftoppm` (headless poppler) without
  errors; a page image was produced for each page and each page has
  extractable text.
- No `file://` paths in the PDF.
- Link check: 33 link annotations with 27 unique targets; each
  target returned HTTP 200 (the backend health link needed about 13
  seconds to answer).
- Screenshot provenance: the PDF links to the 16 files
  `docs/round3/screenshots/r3-prod-01-analysis.png` through
  `docs/round3/screenshots/r3-prod-16-brief.png`. It also embeds 5
  images (on pages 3, 6, 7, 8 and 9).
- Linked repo files: `docs/round2/round2-submission.html`,
  `docs/round3/ARCHITECTURE.md`, `docs/round3/CHECKLIST.md`,
  `docs/round3/DATABASE.md`, `docs/round3/ROADMAP.md`,
  `docs/round3/SECURITY.md`, `docs/round3/TEST_REPORT.md` and
  `docs/round3/WORK_LOG.md`.
- Links also present: live product, source repository and backend
  health.
- Test suites were not rerun (documentation/PDF-only change).

## PDF status

- Path: `ScopeSignal_Round3_Submission_SpeedVigilant.pdf` (repository root).
- The current PDF has 15 pages (A4). It is not the 62-page version.
- The PDF is tracked in the repository. It is not attached as a GitHub
  release asset or uploaded to Google Drive/Form.
- The current PDF was replaced by the downloaded 15-page final
  judge-facing PDF (see "PDF replacement" above). The previous 62-page
  version was regenerated from `docs/round3/round3-submission.html`
  with headless Chrome (Google Chrome 159) on 28 December 2026.

## Timestamps

- Commit timestamps are in the commit history table above (all IST).
- Exact deployment (Render backend, Vercel frontend) timestamps are not
  recorded in the repository. Deployments are tied to pushes to `main`.
- `FINAL_REPORT.md` records that the production deployment was redeployed
  from `main` at commit `0d191e2` (dark mode).

## Remaining limitations and tests not performed

- WebKit browser run: not done (host missing required libraries).
- Real mobile device test: not done.
- Load, soak or multi-instance behaviour: not tested.
- Base container image OS scan: not completed (no Docker daemon/scanner).
- 8 security audit items NOT VERIFIED (production DB/hosting settings,
  backup, Docker base image).
- Full manual matrix for bad inputs, empty states, refreshes and duplicate
  actions: not run.
- Clean-clone local run (backend with mock AI mode + frontend dev server)
  not repeated from the clean clone.
- Production Firefox journey not run (the production E2E was Chromium
  only).
- The free PostgreSQL expires on 22 January 2027, 22:09 UTC.
- Approve/revoke/publish/export repeated actions are not individually
  covered by tests.
- Google Drive/Form submission of the PDF: not done.
