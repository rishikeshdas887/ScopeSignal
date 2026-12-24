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
engine      string   "rule-reconciler-v2"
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
