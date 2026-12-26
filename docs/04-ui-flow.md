# ScopeSignal — UI Flow and Visual Direction (Phase 1)

Stitch MCP is not connected in this workspace, so the design direction is set
here and built directly in React with hand-written CSS (no UI framework) to keep
the bundle and disk footprint small.

## 1. Visual direction

- **Mood**: calm, editorial workbench. Light paper background, dark ink text,
  one signal colour (deep teal) and one warning colour (amber) plus red for
  conflicts.
- **Type**: system font stack (UI) with a serif accent only for the product
  wordmark and brief headings. No web font downloads.
- **Layout**: top bar with wordmark "ScopeSignal" and tagline, phase stepper on
  analysis pages, content max-width 1120 px, clear 8 px spacing scale.
- **No** glass effects, no animated gradients, no decorative motion. Only short
  (150 ms) state transitions.
- **Status never by colour alone**: each status has an icon/letter mark and a
  text label (CONFIRMED / UNCLEAR / MISSING / NEEDS REVIEW).
- **Accessibility**: WCAG AA contrast, visible focus rings, semantic landmarks,
  labelled form controls, `aria-live` for async status and errors, full keyboard
  operation, arrow-key tab navigation.

### Colour tokens
```
--bg: #f6f5f1   --surface: #ffffff  --ink: #14181c   --muted: #5b6670
--line: #d9d6cf  --signal: #0f6b63   --signal-ink: #ffffff
--confirm: #1c6b3a  --unclear: #8a5a00  --missing: #5b6670  --danger: #a3241d
```

## 2. Screens

### S1 — Workspace (route `/`)
- Header: product identity + tagline "From vague requests to clear expectations."
- Empty state: short explanation of the three-step workflow and a "Paste a
  client request" action with a sample request button ("Use sample request").
- Request input: large textarea, live character counter (100..20,000 limit),
  inline validation messages, "Analyse request" primary button, privacy notice
  ("Your request text is sent to Google Gemini for analysis.").
- Loading state: button disabled + "Analysing... this usually takes 5-20 s".
- Error state: clear message per error code, request text is kept.

### S2 — Analysis workspace (route `/analysis/:sessionId`)
Persistent left/top context: the original request in a read-only panel (toggle
"Show original request" on mobile). Phase tabs:
`1 Requirements` · `2 Clarifications` · `3 Client responses` (Phase 6) · `4 Scope brief`.
The tab list follows the WAI-ARIA tabs pattern with a roving `tabIndex`: Left
and Right arrows move between tabs, Home and End jump to the first and last tab.

**1 Requirements**
- Summary card (AI summary + counts per status).
- Three sections: Confirmed, Unclear, Missing — each requirement card shows:
  category chip, statement, status badge, evidence quote with source label
  ("From original request" / "AI suggestion"), and review state.
- A warning banner counts `NEEDS_REVIEW` items.
- Each requirement card shows Accept and Reject when it is marked
  `NEEDS_REVIEW` (a rejected card shows Accept). Editing opens an inline form
  for the statement and the classification (Confirmed / Unclear / Missing).
- Requirements created from a reviewed client answer show no review or edit
  actions; they are changed in the Client responses tab.
- Ambiguities list: term, why it is unclear, link to the question.
- Missing decisions list.

**2 Clarifications**
- Question cards in order: priority badge + priority reason, question text
  (editable), reason for asking, related requirement, answer-type selector,
  option chips (for choice types), "Other" / "Not decided yet" toggles,
  Approve toggle, edit / remove / move up / move down controls.
- "Mark all as approved" action.
- Add custom question.

**3 Client responses**
- Approved questions in order, response textarea, "Reconcile response" action.
- Optional "Answer each question directly" fields, one per approved question
  ("Answer to question N: ..."). Each filled field sends an explicit answer
  keyed by question id. Its text must also appear in the response text above.
  Unfilled questions stay unanswered. When any explicit field is filled, the
  numbered order is not used. Without explicit fields, only a strict numbered
  list (`1.`, `2.`, ... from 1) is accepted; unnumbered or ambiguous text shows
  an inline error and creates no round.
- Per round: answer cards with state badge (Fully answered / Partially answered /
  Ambiguous / Conflicting / Unanswered), rule note, editable state, client
  answer text, interpretation, "Use this answer in the scope brief" checkbox,
  "Save answer review".

**4 Scope brief**
- Document-style page: title, objective, sections, confirmed-only checklist
  (checkboxes), unresolved decisions, "To be confirmed" fields, clarification
  history, disclaimer.
- Inline editing of every field. After a save, a notice says manual edits are
  kept when accepted data changes. A warning lists the manual sections
  ("Your manual edits are kept in: ...").
- Actions: Copy as Markdown, Download `.md` (filename
  `scopesignal-scope-brief.md`), Regenerate from accepted data. Regenerate is
  two-step: the first click opens a confirmation group that names the manual
  sections to be removed; "Confirm regenerate" calls the API and "Cancel" keeps
  the edits.

## 3. State handling
- `sessionStorage`: the session access token under
  `scopesignal.sessionToken.<sessionId>` for this browser tab. The API client
  adds `X-Session-Token` only for the matching session path. The token is never
  shown on screen and is not put in the URL.
- API client in `src/api/` with typed request/response models and a shared
  error mapper.
- After every mutation the relevant slice of `SessionView` replaces local state.
  After an answer review is saved, the analysis page reloads the session so a
  requirement added to the scope appears in the Requirements tab.
- Routes: `/` and `/analysis/:sessionId`. Unknown id -> friendly not-found page.

## 4. Components (planned)
```
App.tsx, routes
components/  TopBar, Stepper, StatusBadge, Chip, Button, TextArea, Notice
pages/       WorkspacePage, AnalysisPage, NotFoundPage
features/    RequestInput, RequirementsTab, ReviewArea, RequirementCard,
             AmbiguityList, ClarificationsTab, QuestionCard, BriefTab
api/         client.ts, types.ts
styles/      tokens.css, base.css
```

## 5. Responsive behaviour
- >= 1024 px: original request panel pinned on the left (36%), workspace right.
- < 1024 px: single column, original request in a collapsible panel at the top.
- Question cards and requirement cards stack to full width on small screens.


## Round 3 routes and states

- Role gate (`/` on a fresh visit): asks "Are you a freelancer or a client?". The
  Freelancer card uses the copy "Create a clear project scope from your client's request and
  invite them to resolve missing details." and lists the steps: analyse the request, review
  requirements and approve questions, create and share the link in the Client portal tab,
  then review client responses before applying them. The Client card uses the copy "Open the
  invitation shared by your freelancer, answer clarification questions and review the agreed
  scope." It opens `/client`, where the invitation link or code can be pasted. Invitation
  links (`/client/:token`) load the portal at once and skip the role gate. Clients cannot
  open analysis pages or create invitation links: a client who opens another address is sent
  back to `/client`. The role gate's prominent **Read client reviews →** button sits under the
  question, above the role cards; it does not choose a role. It opens `/reviews`, and `/`
  asks the role question again after the visitor clicks "New analysis". The app pre-warms
  `/api/health` on load so a sleeping free backend starts during the first screen.
- Workspace (`/` after choosing Freelancer): hero copy "Turn vague requests into clear scope."
  Submit flow shows "Connecting to ScopeSignal… The analysis engine may need a moment to wake
  up." then "ScopeSignal is ready. Analysing your request…". The analysis POST is sent once.
  The Vase dialog opens as soon as Analyse request is clicked.
- Analysis workspace (`/analysis/:sessionId`): adds tabs "5 · Client portal" and
  "6 · Clarity & ledger". Share tab previews approved questions, creates expiring links,
  revokes links, and can publish the brief and request feedback. Clarity & ledger shows
  resolution rate, answer status bars, remaining decisions, event timeline and version diff.
- Client portal (`/client/:token`): no account, registration or login. Guided cards, progress
  bar, accessible answer controls, acknowledgement, published brief with "Still open" items,
  optional four-part star feedback with an unchecked public-comment consent checkbox and
  privacy notice. Only approved questions and the published brief are shown. A missing link
  shows "This invitation cannot be opened", an expired link shows "This invitation has
  expired", and a revoked link shows "This invitation was revoked". Each closed state offers
  "Open another invitation" and does not show the question form.
- Client reviews and insights (`/reviews`, alias `/insights`): first shows the **Client
  reviews** section with consented anonymous reviews as Palimpsest cards (a watercolour wash
  sweeps across and the next review appears behind it), even below the statistics threshold.
  Below it, the page shows the honest threshold message (under 5 submissions) or aggregate
  KPIs, rating distribution and an accessible SVG trend chart with table fallback. While the
  free backend wakes, the page says loading can take 30–60 seconds and retries GET requests
  by itself. After a client sends feedback, the portal shows a **Read client reviews →**
  button. No placeholder reviews are shown.


## Round 3 final user journey (26–27 December 2026)

1. Freelancer chooses the Freelancer role, pastes the request and opens the analysis.
2. Requirements show evidence; Clarifications lets the freelancer edit/approve questions.
3. Client portal tab: choose link expiry and generate a one-time link (shown once, copied to the client).
4. Client opens `/client/:token` in a private browser without an account, answers with the control for each question type (single choice, multiple choice, yes/no, date, number, free text, Other / Not decided), sees a draft hint, and sends once. A clear thank-you state replaces the form; a second submission is blocked and the API returns 409.
5. Returning to the freelancer's existing tab, opening **Client responses** refreshes server state automatically. The submitted round appears with the engine chip (`AI-assisted + deterministic rules` or `Deterministic rules`), answer-state badges, AI notes/evidence when available, and review controls.
6. Freelancer reviews each answer, edits interpretation/state if needed, and ticks "Use this answer in the scope brief" to apply it. Unsettled answers explain that a draft follow-up question is placed in Clarifications and requires approval.
7. **Clarity & ledger** -> **Scope versions** shows every stored version with number, timestamp, origin, requirement count, open decision count and reason. Selecting Version A and Version B loads `/versions/compare` and lists Added / Removed / Modified chips, before/after text, the explanation, origin chip, source id and affected deliverable.
8. **Scope brief** stays editable; save, copy and Markdown download continue to work from the same accepted data.
9. Client portal link expired/revoked/invalid states show dedicated messages and hide the answer form.
