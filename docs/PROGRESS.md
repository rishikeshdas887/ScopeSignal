# ScopeSignal — Development Log

## Round 3 official commitments, deployment and verification (27 December 2026)

- Commit `0d191e23ab0f0426691b587d13e43e750642cc46` (`0d191e2`) completed the three Round 3 commitments: interactive client portal with server drafts and multi-round, response reconciliation and adaptive clarification with reviewer lifecycle, and versioned scope tracking with hashed snapshots, structured diff, impact, sign-off and export.
- The same commit was pushed to `main`.
- Render and Vercel rebuilt the backend and frontend.
- Production health: `status=UP`, `aiMode=gemini`, `persistence=postgres`.
- Backend tests: **226 tests in 39 classes, 0 failures, 0 errors, 0 skipped**.
- Frontend tests: **96 tests in 17 files, 0 failures**.
- Frontend production build: passes.
- Local Playwright (real Gemini + local PostgreSQL): 19 steps passed. 0 console errors (Chromium: 3 expected aborted pre-warm health checks; Firefox: 0).
- Production Playwright (fresh browser contexts, live services): same 19 steps passed. 0 console errors (Chromium: 2 expected aborted pre-warm health checks).
- New backend tests: `PortalRound3Test` 3, `ResponseReconciliationRound3Test` 3, `ScopeEvolutionRound3Test` 4, `JdbcRound3PersistenceTest` 1.
- New frontend tests: `ClientPortalRound3.test.tsx` 2, `ResponsesTabRound3.test.tsx` 3, `SessionInsightsRound3.test.tsx` 2.
- V3 migration is additive and idempotent. The local backup was `/tmp/scopesignal_r3_pre_v3_backup.dump`.
- Docs: `docs/round3/ARCHITECTURE.md`, `DATABASE.md`, `SECURITY.md`, `TEST_REPORT.md`, `WORK_LOG.md`, `ROADMAP.md`, updated `README.md`, and regenerated `docs/round3/round3-submission.html` and `ScopeSignal_Round3_Submission_SpeedVigilant.pdf`.

## Round 2 completion, live deployment and review page fix (2026-12-24)
- Live product: https://scope-signal-gray.vercel.app (frontend) and
  https://scopesignal-backend.onrender.com (backend). Public repo:
  https://github.com/rishikeshdas887/ScopeSignal. Both auto-deploy from `main`
  (commits `47ebf0a` then `2f4fb03`).
- Persistence: Render free PostgreSQL 16.16 (`scopesignal-db`, Singapore, expires
  2027-01-22 22:09 UTC) wired through Render env `DATABASE_URL` (internal), pool 3,
  threshold 5. `/api/health` returns `persistence: postgres`, `aiMode: gemini`.
  Session, edited requirement, two client responses and follow-up draft survived a
  Render restart; migrations V1 and V2 (session version) applied.
- Client reviews restoration: the review UI (Palimpsest cards on `/insights`) existed
  locally but production was serving an older commit; after redeploying, a real bug was
  found: `InsightsService.publicReviews` also required `moderated`, which new feedback
  never sets, so consented reviews could never appear. Fixed so consented, anonymised
  reviews appear immediately while aggregate comments still need moderation. Added
  `/reviews` alias, prominent "Read client reviews" CTA under the role-gate question,
  "Read client reviews" button after client feedback, backend pre-warm on load and
  wake-time copy on the reviews page.
- Live verification (fresh private context, 24 Dec): `/` loaded in ~1.47 s, health
  pre-warm 200, **Read client reviews** at y=307 of 900 (mobile y=286, no horizontal
  overflow), click -> `/reviews` in ~1.25 s, direct reload works, honest empty review
  state with 1/5 feedback submissions, 0 console/HTTP errors. Earlier full live E2E
  (sample request, real Gemini analysis, edits, 6 questions, invitation, mobile portal,
  draft restore, submission, brief download, ledger) passed with 0 errors.
- Local end-to-end review demo (local PostgreSQL + mock AI + synthetic test data):
  client submits 5-star feedback with public consent -> "Read client reviews →" ->
  `/reviews` shows the review immediately as an anonymised Palimpsest card -> reload
  keeps it; 0 errors. No fake review was seeded in production.
- Tests: backend 179 tests / 30 classes pass (local PostgreSQL, 0 skipped); frontend
  78 tests / 11 files pass; production build passes.
- Scans: OSV querybatch on 84 Maven packages -> 0 advisories; OSV Scanner 2.8.1 on
  frontend 139 packages -> 0; `npm audit` -> 0. Base image (Trivy) scan incomplete.
- Screenshots and PDF: live screenshots in `docs/round2/screenshots/`; 12-page
  `ScopeSignal_Round2_Submission_SpeedVigilant.pdf` generated from
  `docs/round2/round2-submission.html`.
- Residual limitations: free PostgreSQL expiry 2027-01-22,
  sessions expire after 2 h idle, base image scan incomplete, Google Drive/Form upload
  needs the user's Google account.
- Backend sleep fixed: `.github/workflows/keep-alive.yml` pings the Render health
  endpoint every 5 minutes via GitHub Actions, so the free backend never spins down
  (workflow ran successfully on GitHub).


## Round 3 extension: portal, analytics, ledger, persistence (2026-12-22)
- Scope: engineering extension of the existing app. Cold-start fix kept and improved.
- Cold start: frontend now waits on `GET /api/health` with bounded retries (2s, 3s, 5s,
  8s, 12s, 15s) and shows wake/analysis states. POST `/api/analyses` is sent once and is
  never retried. GET requests retry only network failures and bare 502/503/504 gateway
  responses. JSON application errors (AI_TIMEOUT, VALIDATION_FAILED, RATE_LIMITED,
  FORBIDDEN) are never retried. Duplicate clicks are blocked; unmount aborts pending work.
  `frontend/vercel.json` adds SPA rewrites so `/analysis/<id>`, `/client/<token>` and
  `/insights` work on refresh.
- Persistence: new `SessionRepository` boundary with in-memory and PostgreSQL (JDBC +
  HikariCP) implementations. Schema migration `db/migration/V1__init.sql` creates
  `sessions`, `invitations`, `feedback` and `schema_migrations`. Sessions store a JSON
  snapshot (analysis, brief, edits, responses, scope events); tokens are stored only as
  SHA-256 hashes; feedback is unique per invitation at the database level. When
  `DATABASE_URL` is unset the app runs in memory and `/api/health` reports
  `"persistence":"memory"`. Invalid database config fails at startup with a clear error.
  PostgreSQL execution has not yet been verified against a live database (none configured).
- Client portal: freelancer creates/revokes expiring invitations per analysis and can
  publish the brief and request feedback. Public page `/client/:token` shows approved
  questions only, submits answers through the existing rule reconciler, shows the
  published brief and optional anonymous feedback. Portal tokens are 256-bit random
  values, stored hashed, scoped to one analysis, and cannot access the session API.
- Clarity and satisfaction analytics: resolution rate counts only fully answered approved
  questions. `/insights` shows anonymous aggregate ratings with a threshold of 5
  submissions, rating distribution, trend chart, and moderated consented comments.
  Comments are anonymised (email, URL, phone, handle removal). No AI-generated ratings.
- Scope ledger: every analysis records scope events (original scope/requirements,
  unresolved decisions, requirement edits, client responses/reviewed answers, brief edits).
  Clarity & ledger tab shows the timeline and reconstructs versions for comparison.
- UI: new Workspace hero copy, top navigation, client portal, share tab, clarity/ledger
  tab, public insights dashboard with custom SVG chart, responsive rules and reduced-motion
  support. Existing visual identity (warm off-white, deep teal, white cards) is kept.
- Tests: backend 158 tests pass; frontend 63 tests pass; production build passes.
- Not deployed in this pass. PostgreSQL persistence awaits a free database configuration.
- Not committed or pushed.

## Production hardening (Phase 2) (2026-12-20)
- Scope: 10-item hardening pass. No Round 3 features. No commit or push.
- Session security: `SessionTokens` generates UUIDv4 session ids and 256-bit
  access tokens from `SecureRandom`; only the SHA-256 hash is stored on the
  session. `POST /api/analyses` returns `{ session, accessToken }` once.
  `SessionAccessInterceptor` requires `X-Session-Token` on all session routes
  (404 for malformed/unknown id, 403 `FORBIDDEN` for missing/wrong token).
  `SecurityHeadersFilter` adds no-store, no-cache, nosniff, no-referrer and
  frame-deny headers on `/api/**`. The frontend stores the token in
  `sessionStorage` per tab, so the no-login judge flow is preserved.
- Rate limiting: in-memory token bucket `RateLimiter` + `RateLimitInterceptor`
  (5 analyses/60 s per IP, 120 other API calls/60 s per IP, 40 non-GET session
  calls/60 s per session; `/api/health` and `OPTIONS` exempt;
  `X-Forwarded-For` only when `RATE_LIMIT_TRUST_FORWARDED_HEADERS=true`).
  Denied calls return 429 `RATE_LIMITED` with `Retry-After` and no-store.
- Brief accuracy: `DesignReferences.looksLike` now gates DESIGN_REFERENCE
  coverage in `MissingDecisionAnalyzer` and client-answer resolution in
  `BriefService`; budget or unrelated constraints no longer settle it.
- Client response reconciliation: new optional explicit mapping
  (`answers: [{ questionId, answerText }]`, stable ids, text must exist in the
  source) and a strict numbered-list parser for the fallback. Unnumbered,
  wrong-start, duplicate or out-of-range input returns 400 with a clear message
  and creates no round. Ambiguity fixes: single choice matching several options
  -> AMBIGUOUS; multi choice matching several options -> FULLY_ANSWERED; yes/no
  mixing both -> AMBIGUOUS. Engine id `rule-reconciler-v2`. ResponsesTab has
  per-question mapping fields.
- Manual brief edits: `BriefEdits` stores only changed fields per section;
  `BriefService.update` diffs against a freshly composed brief; `getBrief`
  applies the edits on top of fresh data; regenerate clears them. `ScopeBrief`
  drops `sessionId` and adds `manualSections`. BriefTab shows a manual-edit
  warning and a two-step regenerate confirmation; export filename is now
  `scopesignal-scope-brief.md`. Covered by `BriefServiceTest` (edits survive
  requirement update, question update and response changes; regenerate clears
  them).
- Gemini provider tests: `GeminiAiProviderTest` (13 tests) uses a local
  `com.sun.net.httpserver.HttpServer`: valid response, malformed JSON, empty
  responses, 400 (no retry), 429 then success, 503 retries, connection timeout
  (no retry), exhausted retries, base URL override, and a Logback appender
  check that the key and request text are not logged.
- Accessibility: analysis tab list supports ArrowLeft/ArrowRight/Home/End with
  roving tabindex and moves focus with selection.
- Test report correction: the earlier report said "23 new regression tests:
  22 backend + 4 frontend". The real change was +23 backend (77 -> 100) and
  +4 frontend (34 -> 38), 27 in total. Phase 2 adds +44 backend (100 -> 144)
  and +7 frontend (38 -> 45).
- Final checks: backend `mvn test` 144 tests, 0 failures, 0 errors,
  0 skipped (BUILD SUCCESS); frontend `npm test` 45 passed in 7 files;
  `npm run build` passes. Live API smoke test with real Gemini passed
  (`gemini-3.5-flash-lite`): security headers, 404/403 access control, token
  response shape, manual edit preserved then cleared on regenerate, 400 for
  unnumbered/invented answers, explicit mapping 201, export filename, 429 with
  `Retry-After`; log checks found 0 occurrences of key, token, session id and
  request phrase. Real browser workflow passed on desktop (requirements,
  clarifications, approve all, unnumbered 400, explicit mapping for 4 questions,
  review + apply to brief, manual brief edit preserved after requirement edit,
  regenerate cancel/confirm, copy Markdown). Console had only the intentional
  400 and no JS errors.
- Visual and accessibility review at 1280x900 and 390x844 on requirements,
  clarifications, responses and brief screens: no horizontal page overflow, no
  contrast failures in the checked text elements, all form controls labelled,
  tab keyboard navigation works, visible focus style present. No UI redesign.
- Git inspection: 135 untracked candidate files (76 backend main, 21 backend
  test, 23 frontend src, 15 root/config/docs) plus ignored `backend/.env`
  (mode 600; key scanned: not present in any candidate file), `backend/target/`,
  `frontend/dist/`, `frontend/node_modules/`. Branch `main` has zero commits.
- Remaining limitations: in-memory sessions and rate limits (per process,
  cleared on restart); no user login; duplicate/contradiction checks not
  implemented; no persistent storage; real Gemini 503 bursts still possible;
  key rotation before public deploy is still required.

## Engineering review and hardening (2026-12-20)
- Reviewed all backend and frontend source, tests, Git state, env handling, API
  validation/errors, Gemini call and parsing, evidence rules, classification,
  question rules, response reconciliation, requirement approval, brief, export
  and UI editing. No Round 3 features added; no commit made.
- Fixed defects (each has a regression test):
  1. Unknown API paths returned 500. Now 404 `NOT_FOUND`.
  2. Chunked bodies without Content-Length bypassed the 64 KB limit. The filter
     now limits the read stream and the error maps to 413 `PAYLOAD_TOO_LARGE`.
  3. Documented requirement endpoints were missing. Added
     `PUT /api/analyses/{id}/requirements/{reqId}` and
     `POST /api/analyses/{id}/requirements/{reqId}/review` (`RequirementService`,
     DTOs, `AnalysisController`) and Accept / Reject / Edit controls on
     requirement cards. Items from reviewed client answers are locked to the
     Client responses tab.
  4. A cached brief was kept after questions were edited or approved, so round 1
     history could stay DRAFT. `SessionState.withAnalysis` now clears the cache.
  5. AI ambiguities were shown without checking the request. The term must now
     occur in the source; the quote is replaced by the exact source text.
  6. AI missing-decision candidates were kept even when a confirmed accepted
     requirement already covered the topic. They are now dropped.
  7. Question priority matched "date" inside words like "validate". Whole-word
     matching is used now.
  8. Option matching used substrings, so option "No" matched "not". Whole-word
     matching is used now.
  9. The Requirements tab did not show a requirement added by a reviewed client
     answer until reload. The analysis page now reloads the session after a
     response or answer save.
  10. A malformed % escape in `/analysis/:id` crashed the app. It now shows the
      normal load error.
  11. Conflict checks flagged a numeric answer against a linked confirmed
      requirement with no numbers (seen with real Gemini output). A requirement
      must state numbers to conflict.
  12. Gemini returned short 503 errors during testing. Retries went from 1 to 2
      (3 attempts, 400 ms and 1200 ms delays).
- New tests: `RequirementServiceTest` (10), `RequestSizeFilterTest` (3),
  `ApiExceptionHandlerTest` (3); extra cases in `AmbiguityDetectorTest` (2),
  `MissingDecisionAnalyzerTest`, `QuestionBuilderTest`, `ResponseReconcilerTest`
  (2), `QuestionServiceTest`, `AnalysisPage.test.tsx` (3), `App.test.tsx`.
- Checks: backend `mvn test` 100/100 pass; frontend `npm test` 38/38 pass;
  `npm run build` passes. Live API checks: 404 and 413 paths, real Gemini
  analysis, brief cache refresh, requirement edit -> NEEDS_REVIEW -> accept ->
  reject, validation errors, client-answer lock, answer apply, export.
- Browser workflow with real Gemini passed: sample -> analyse -> edit / reject /
  accept requirement (earlier run) -> approve all -> reconcile 9 answers (7 fully
  answered, 2 ambiguous, no false conflict) -> review + apply date answer ->
  Requirements shows req-7 -> brief shows date and 18 history rows -> copy
  Markdown. Console had only the two 502 responses from the Gemini 503 bursts.
- Docs corrected: removed false claims (rate limiting, duplicate/contradiction
  checks) and marked them as not implemented.
- Outstanding: no rate limiting; no auth on session ids; in-memory sessions;
  duplicate/contradiction checks; positional answer matching; Gemini 503 bursts.

## Real Gemini API check (2026-12-20)
- `GEMINI_API_KEY` set in `backend/.env` (file mode 600, ignored by git).
  Backend restarted with `AI_PROVIDER=auto`; `/api/health` reports `aiMode: gemini`.
- Real analysis of the sample request: 201 in 3.9 s with model
  `gemini-3.5-flash-lite`. A model quote that used "..." failed the quote check
  and was marked "Needs review" in place of being used.
- Full flow on a fresh Gemini analysis passed: approve 7 questions, reconcile 7
  answers (5 fully answered, 2 ambiguous), apply the deadline answer as req-9,
  brief shows the date and history rounds 1 and 2, Markdown export 200.
- Browser run: workspace -> Analyse request -> analysis page shows source
  `gemini-3.5-flash-lite`, 3 confirmed / 3 unclear / 3 missing, no alerts,
  console clean. Backend logs had no errors and no request text.

## Phase 6 — Client responses and reconciliation (2026-12-20)
- Backend: `ResponseAnswerState` enum, `ClientResponse` and `ResponseAnswer`
  records, `ResponseReconciler` (fixed rules: numbered or paragraph answers,
  state checks for date/number/yes-no/options/vague words/conflicts, exact
  client text from the response), `ResponseService` (add response, review one
  answer, human review gate, apply to scope or remove), `ResponseController`
  (`POST /responses`, `PUT /responses/{rid}/answers/{aid}`). `SessionState` and
  `SessionView` now carry `responses`; adding a response or saving a review
  clears the cached brief. `BriefService` adds client-response rounds to the
  clarification history and removes missing topics settled by confirmed client
  answers. `NormalizedSource` made public for quote checks.
- Frontend: `ResponsesTab` (approved question list, response textarea,
  reconcile, answer cards with state badge, rule note, editable state, client
  answer, interpretation, "use in scope brief" checkbox, Save answer review);
  Client responses tab enabled; API types and client calls added.
- Checks: backend `mvn test` 77/77 pass; frontend `npm test` 34/34 pass;
  `npm run build` passes. Live API check and real browser check passed
  (approve questions, reconcile 10 answers, edit + apply deadline answer,
  brief tab shows date and round 2 history, console clean).

## Phase 5 — Scope brief (2026-12-20)
- Backend: `ScopeBrief`, `ChecklistItem`, `HistoryEntry` records; `BriefService`
  (compose from accepted data only, update, regenerate, export); `BriefMarkdown`
  renderer; `BriefController` with GET/PUT brief, regenerate, export?format=md.
  Checklist, history and disclaimer are server-controlled; list is deliverables only.
- Frontend: `BriefTab` (document layout, editable title/objective/sections,
  add/remove items, confirmed-only checklist with local ticks, clarification
  history table, disclaimer, Save, Regenerate, Copy as Markdown, Download .md);
  Scope brief tab enabled on the analysis page.
- Checks: backend `mvn test` 60/60 pass; frontend `npm test` 26/26 pass;
  `npm run build` passes. Live API check (brief, edit, validation, export headers,
  regenerate) and real browser check (load, edit+save, copy, download) passed.

## Phase 4 — Intelligence and clarification (2026-12-20)
- Backend: `AmbiguityDetector` (lexicon merge), `MissingDecisionAnalyzer`
  (coverage rules), `QuestionBuilder` (rule questions, dedupe, fixed priority
  rules, HIGH first), `QuestionService` (edit, approve, remove, reorder with
  validation), new endpoints `PUT /questions` and `POST /questions/accept-unreviewed`.
- Frontend: tabs on the analysis page; `ClarificationsTab` question cards with
  edit, priority + reason, answer type, options editor, Other / Not decided,
  approve, move up/down, remove, add custom question, save and approve-all.
- Checks: backend `mvn test` 52/52 pass; frontend `npm test` 19/19 pass;
  `npm run build` passes. Live API check and real browser check on the
  Clarifications tab passed (edit saved, approve all persisted, request log clean).

## Phase 3 — First vertical slice (2026-12-20)
- Backend: strict AI schema parser, Gemini REST provider (structured output,
  timeouts, one retry on 429/5xx), heuristic mock provider, evidence validator,
  analysis service, session store, REST endpoints, error handler, CORS, 64 KB body limit.
- Frontend: API client, workspace page (input, validation, loading, error, privacy
  notice, sample request), analysis page (original request panel, Confirmed /
  Unclear / Missing groups, evidence quotes, review flags, ambiguities, missing decisions).
- Checks: backend `mvn test` 33/33 pass; frontend `npm test` 12/12 pass;
  `npm run build` passes; live E2E run against mock mode checked via curl.
- README added. Separate git repository initialised in `scopesignal/` (no commit yet).
- Browser check (preview): found CORS blocked `http://127.0.0.1:5173` (only `localhost` was
  allowed). Default origins now include both. After the fix the real browser completed the
  journey: sample request -> Analysis page with 2 confirmed, 4 unclear, 3 missing,
  verified quotes shown. Vite proxy to 8081 works.

## Phase 2 — Project foundation (2026-12-20)
- Backend: Spring Boot 4.1.1 (cached on storage disk), Java 21, port 8081 via `APP_PORT`.
  Found that this shell presets `PORT=0`, which broke the port; renamed the variable.
- Frontend: React 19 + TypeScript + Vite 8 + Vitest 5.
- Checks: `mvn test` 4/4 pass; `npm test` 2/2 pass; `npm run build` passes;
  `java -jar` + `GET /api/health` returned `{"status":"UP","aiMode":"mock"}`.
- Root disk stayed at 1.6 GB free; all deps live on the storage disk.

## Phase 1 — Architecture and UI design (2026-12-19)
- Read official Gemini API docs (models, structured output, generateContent REST).
  Chose `generateContent` with `responseJsonSchema`; default model
  `gemini-3.5-flash-lite`, configurable via `GEMINI_MODEL`.
- Project location: `/media/whitedevil/storage3/scopesignal`, linked into the
  workspace as `scopesignal/` (root disk had only 1.6 GB free).
- Wrote docs: `01-architecture.md`, `02-api-and-data-model.md`,
  `03-ai-schema-and-evidence-rules.md`, `04-ui-flow.md`.
- Stitch MCP and CodeRabbit MCP: not connected; not used.

## Phase 0 — Workspace and environment audit (2026-12-19)
- Workspace was a portfolio site, not ScopeSignal. Left untouched.
- Java 21.0.13.1, Maven 3.9.12, Node 24.14.1, npm 11.11.0 present.
- Ports 8080 and 5432 in use; plan backend on 8081, frontend on 5173.
- No Gemini key in environment yet. No ~/.m2 cache.
- Confirmed: Round 2 qualification, new folder `scopesignal/`, storage disk.
