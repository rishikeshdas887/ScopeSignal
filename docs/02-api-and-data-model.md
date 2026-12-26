# ScopeSignal — Data Model and REST Contract (Phase 1, updated for Phase 2 hardening)

## 1. Enums

| Enum | Values |
|---|---|
| `SourceType` | `ORIGINAL_REQUEST`, `CLIENT_RESPONSE`, `FREELANCER_EDIT`, `AI_SUGGESTION` |
| `RequirementStatus` | `CONFIRMED`, `UNCLEAR`, `MISSING` |
| `ReviewState` | `ACCEPTED`, `NEEDS_REVIEW`, `EDITED_BY_FREELANCER`, `REJECTED` |
| `RequirementCategory` | `OBJECTIVE`, `DELIVERABLE`, `FEATURE`, `PAGE_COMPONENT`, `CONTENT_ASSET`, `CONSTRAINT`, `DATE_MILESTONE`, `RESPONSIBILITY`, `ACCEPTANCE_CRITERIA` |
| `Priority` | `HIGH`, `MEDIUM`, `LOW` |
| `AnswerType` | `SINGLE_CHOICE`, `MULTI_CHOICE`, `DATE`, `NUMBER`, `YES_NO`, `FREE_TEXT` |
| `MissingTopic` | `PAGES`, `FEATURES`, `CONTENT_ASSETS`, `DEADLINE`, `DESIGN_REFERENCE`, `ACCEPTANCE_CRITERIA`, `CLIENT_RESPONSIBILITIES`, `DEVELOPER_RESPONSIBILITIES` |
| `ResponseAnswerState` | `FULLY_ANSWERED`, `PARTIALLY_ANSWERED`, `AMBIGUOUS`, `CONFLICTING`, `UNANSWERED` |

## 2. Core records

### Evidence
```
quote            string   exact text from a source; empty for MISSING
sourceType       SourceType
sourceId         string   "original" | "response-<n>" | "freelancer-edit-<n>" | "ai-suggestion-<n>"
verified         boolean  true only when backend found the quote in the source
verificationNote string   why it failed or what was checked (short, no source text)
```

### Requirement
```
id               string   req-1, req-2 ...
category         RequirementCategory
text             string   the requirement statement (AI candidate or freelancer edit)
status           RequirementStatus
evidence         Evidence
reviewState      ReviewState
reviewNote       string   optional note shown in the review area
duplicateOf      string?  id of the kept requirement when a duplicate was flagged
contradicts      string[] ids of requirements with conflicting details
```

### Ambiguity
```
id           string
term         string   the vague word or phrase found in the source
quote        string   sentence or fragment containing the term
whyUnclear   string   plain-language reason
relatedRequirementIds string[]
source       AI | LEXICON
```

### MissingDecision
```
id           string
topic        MissingTopic
description  string   what is missing
relatedRequirementIds string[]
```

### ClarificationQuestion
```
id                 string   q-1 ...
text               string
reason             string   why this question matters
priority           Priority
priorityReason     string
answerType         AnswerType
options            string[] optional choices (without "Other")
allowOther         boolean
allowNotDecided    boolean
relatedRequirementIds string[]
approved           boolean
origin             AI | RULE
order              int
```

### ClientResponse (Phase 6)
```
id          string   "resp-1", "resp-2" ...
round       int      1-based response round
receivedAt  string   ISO-8601
rawText     string   exact text pasted by the freelancer
engine      string   "rule-reconciler-v2" or "ai-reconciler-v1+rule-reconciler-v2"
answers     ResponseAnswer[] one per approved question (question order)
```

### ResponseAnswer (Phase 6)
```
id                 string   "a-<round>-<n>"
questionId         string
questionText       string   question text at reconciliation time
answerText         string   exact text from the client response; empty when UNANSWERED
state              ResponseAnswerState reviewed state
suggestedState     ResponseAnswerState state found by the rules at reconciliation
interpretation     string   draft brief wording, editable by the freelancer
note               string   why the state was chosen
relatedRequirementIds string[]
appliedRequirementId string? id of the requirement created or updated in the scope
```

### AnalysisResult
```
summary          string
requirements     Requirement[]
ambiguities      Ambiguity[]
missingDecisions MissingDecision[]
questions        ClarificationQuestion[]
model            string
generatedAt      string (ISO-8601)
```

### ScopeBrief
```
projectTitle       string
objective          string
deliverables       string[]
features           string[]
constraints        string[]
datesAndMilestones string[]
clientResponsibilities    string[]
developerResponsibilities string[]
acceptanceCriteria string[]
unresolvedDecisions string[]
toBeConfirmed      string[]
manualSections     string[] section keys edited by hand (for example "projectTitle", "deliverables")
confirmedChecklist { id, label, requirementId }[]
clarificationHistory { round, source, question, answer, state, note }[]
                   round "1" = freelancer question list; each client response round adds the next round
disclaimer         string   "Scope clarification record, not a legal contract."
exportedAt         string (ISO-8601, set on export)
```
The session id is not part of the brief or the export.

### Session (aggregate)
```
id               UUID v4 from SecureRandom
accessTokenHash  string   SHA-256 hex of the 256-bit access token; the raw token is never stored
createdAt        Instant
updatedAt        Instant
originalRequest  string   never modified
analysis         AnalysisResult
brief            ScopeBrief cached draft
briefEdits       BriefEdits manual section values kept across accepted-data changes
responses        ClientResponse[]
```

## 3. REST API

Base path `/api`. JSON in and out. Errors use one shape:
`{ "error": { "code": "...", "message": "...", "fields": { "field": "msg" } } }`

Every `/api/analyses/{id}` and `/api/analyses/{id}/**` request needs the header
`X-Session-Token: <accessToken>` from the `POST /api/analyses` response.
Unknown or malformed session id -> 404 `NOT_FOUND`; known id with a missing or
wrong token -> 403 `FORBIDDEN`. API responses also include
`Cache-Control: no-store`, `Pragma: no-cache`, `X-Content-Type-Options: nosniff`,
`Referrer-Policy: no-referrer` and `X-Frame-Options: DENY`.

| Method | Path | Body | Returns |
|---|---|---|---|
| GET | `/api/health` | – | `{ status: "UP", service: "scopesignal-backend", persistence: "postgres" \| "memory", aiMode: "gemini" \| "mock" }` |
| POST | `/api/analyses` | `{ requestText }` | 201 `{ session: SessionView, accessToken }`; the token appears only here |
| GET | `/api/analyses/{id}` | – | `SessionView` (needs `X-Session-Token`) |
| PUT | `/api/analyses/{id}/requirements/{reqId}` | `{ text, status?, category? }` | updated `Requirement` (evidence keeps the quote, sourceType becomes `FREELANCER_EDIT`, rules re-run: `EDITED_BY_FREELANCER` or `NEEDS_REVIEW`) |
| POST | `/api/analyses/{id}/requirements/{reqId}/review` | `{ decision: "ACCEPT" \| "REJECT" }` | updated `Requirement`; items created from reviewed client answers return 400 and are changed in the Client responses tab |
| PUT | `/api/analyses/{id}/questions` | `{ questions: ClarificationQuestion[] }` | reordered/edited list |
| POST | `/api/analyses/{id}/questions/accept-unreviewed` | – | marks all non-rejected questions approved |
| GET | `/api/analyses/{id}/brief` | – | `ScopeBrief` (composed by backend from accepted data, merged with manual edits; `manualSections` lists edited fields) |
| PUT | `/api/analyses/{id}/brief` | `ScopeBrief` fields | saved `ScopeBrief`; the backend stores only fields that differ from the composed brief |
| POST | `/api/analyses/{id}/brief/regenerate` | – | fresh `ScopeBrief` from current accepted requirements; clears all manual edits |
| GET | `/api/analyses/{id}/export?format=md` | – | `text/markdown` attachment, filename `scopesignal-scope-brief.md` (manual edits preserved) |
| POST | `/api/analyses/{id}/responses` | `{ responseText, answers?: [{ questionId, answerText }] }` | 201 `{ responses: [...] }`; needs at least one approved question. With `answers`, only those question ids are mapped and each answer text must occur in `responseText` (else 400 on field `answers`). Without `answers`, only a strict numbered list from `1.` is accepted (else 400 on field `responseText`). |
| PUT | `/api/analyses/{id}/responses/{responseId}/answers/{answerId}` | `{ state, answerText, interpretation, applyToScope }` | `{ responses: [...] }`; applies or removes the reviewed answer in scope |

### Error codes
`VALIDATION_FAILED` 400, `FORBIDDEN` 403, `NOT_FOUND` 404, `METHOD_NOT_ALLOWED` 405,
`PAYLOAD_TOO_LARGE` 413, `UNSUPPORTED_MEDIA_TYPE` 415 (code `VALIDATION_FAILED`),
`RATE_LIMITED` 429 (header `Retry-After: <seconds>`, `Cache-Control: no-store`),
`AI_UNAVAILABLE` 502, `AI_INVALID_OUTPUT` 502, `AI_TIMEOUT` 504, `INTERNAL` 500.

## 4. SessionView
```
sessionId, createdAt, updatedAt, originalRequest,
analysis (AnalysisResult), responses (ClientResponse[])
```


## Round 3 additions (2026-12-22)

### Invitation
```
id                UUID string
sessionId         analysis session id
tokenHash         SHA-256 of the 256-bit invitation token (raw token is never stored)
createdAt, expiresAt
status            ACTIVE | COMPLETED (stored) ; EXPIRED is derived from expiresAt
respondedAt       timestamp or null
feedbackRequested, feedbackSubmittedAt, briefPublishedAt
```

### ScopeEvent
```
id, type, timestamp, sourceCategory, requirementId, questionId,
previousValue, newValue, description
```
Types: `ORIGINAL_SCOPE`, `ORIGINAL_REQUIREMENT`, `REQUIREMENT_MODIFIED`, `REQUIREMENT_ADDED`,
`REQUIREMENT_REMOVED`, `CLIENT_RESPONSE`, `CLIENT_ANSWER`, `FREELANCER_EDIT`,
`CLARIFICATION_ACCEPTED`, `REQUIREMENT_REJECTED`, `UNRESOLVED_DECISION`, `BRIEF_EDITED`.

### Feedback
```
id, invitationId (unique), sessionId,
clarityRating, usefulnessRating, accuracyRating, overallRating (1-5),
comment (optional), consentPublic, moderated, createdAt
```
No identity fields exist.

### Client portal view
`GET /api/client/{token}` returns status, expiresAt, introduction, projectTitle,
approved `questions` (id, text, priority, answerType, options, allowOther, allowNotDecided, order),
alreadyResponded, published `brief` (or null), feedbackRequested, feedbackSubmitted, privacyNotice.
`GET /api/analyses/{id}/insights` returns counts per answer state, resolution rate,
remaining decisions, timeline events and reconstructed scope versions.

### Satisfaction summary
`GET /api/insights/satisfaction` returns `sufficient`, `submissionCount`, `threshold`,
`message`, `label`, and only when sufficient: `overallAverage`, per-dimension `averages`,
`distribution` (1-5), `trend` by UTC date, and anonymised moderated `comments`.
`reviews` (`comment`, `overallRating`, `createdAt`) lists anonymised comments from clients who
gave consent to public display. Reviews appear at once, without waiting for the statistics
threshold or moderation, and contain no ids.


## Round 3 final additions (26–27 December 2026)

### Persisted scope version
Stored inside the session snapshot (`sessions.data`), so a version and the scope state it describes commit atomically with the session optimistic lock. No new SQL migration was needed.

```
ScopeVersion
  id                  "v1", "v2", ... (stable id; number is the monotonic ordinal)
  number              1-based integer, increments by 1 per meaningful version
  label               short human label (reason, max 110 chars) or "Original scope"
  timestamp           ISO-8601
  origin              ORIGINAL_REQUEST | CLIENT_ANSWER | FREELANCER_EDIT | BRIEF_EDIT
  reason              why this version exists (for example "Client answer added requirement req-7.")
  sourceId            requirement or question id that caused the change (or "brief")
  items               ScopeVersionItem[] (id, text, status, category, reviewState)
  changes             ScopeChange[] (type, requirementId, before, after, explanation, origin, sourceId, affectedDeliverable)
  unresolvedDecisions string[] snapshot of open decisions at this version
```

`ScopeChange.type` values: `ADDED`, `REMOVED`, `MODIFIED`, `CLASSIFICATION_CHANGED`, `ACCEPTANCE_CRITERIA_UPDATED`, `DEADLINE_UPDATED`, `DELIVERABLE_UPDATED`, `BRIEF_EDITED`, `RESOLVED_DECISION`, `UNRESOLVED_DECISION`.

Version rules:
- Version 1 is created with the initial analysis (`Original scope`).
- A new version is appended only when requirements or unresolved decisions actually change; saving identical data again adds no version.
- Brief edits create a version with `BRIEF_EDITED` changes for each edited section.
- Reviewing/applying a client answer records a `CLIENT_ANSWER` version with the question id as `sourceId`; freelancer requirement edits record `FREELANCER_EDIT`.
- Historical versions are immutable. Concurrent writers use the existing session optimistic lock (`sessions.version`); the losing writer gets the normal conflict response and cannot rewrite history.

### Scope version endpoints (freelancer session token required)

| Method | Path | Returns |
|---|---|---|
| GET | `/api/analyses/{id}/versions` | Stored `ScopeVersion[]` in order; falls back to event reconstruction only for legacy sessions without stored versions |
| GET | `/api/analyses/{id}/versions/compare?from=v1&to=v6` | `ScopeVersionComparison { from, to, changes, added, removed, modified }`; defaults to first vs latest when parameters are omitted; unknown version id -> 404 `NOT_FOUND` |

For a comparison across non-adjacent versions, each reported change is attributed to the stored version change that produced it: explanation, origin, source id and affected deliverable come from that original transition. Missing/unprotected calls to `/api/analyses/**` remain 403/404 through `SessionAccessInterceptor`.

### AI reconciliation fields
- `ClientResponse.engine` is `ai-reconciler-v1+rule-reconciler-v2` when Gemini was called and its output was accepted, otherwise `rule-reconciler-v2`.
- `ResponseAnswer.suggestedState` stays the state proposed by the merged reconciliation; `state` is the freelancer-reviewed state. AI notes start with `AI review:` and include the evidence excerpt; malformed/unverified AI output is discarded before merging.
- A follow-up question proposed for an unsettled answer is stored as a `ClarificationQuestion` with `origin = "AI_FOLLOW_UP"`, `approved = false`, id `q-followup-<answerId>`. It is excluded from the portal until the freelancer approves it; approving a fully answered review removes its unapproved follow-up.
- Portal submission (`POST /api/client/{token}/responses`) automatically creates the client response round using the same reconciliation path; duplicate submission returns 409 `INVITATION_COMPLETED`.
