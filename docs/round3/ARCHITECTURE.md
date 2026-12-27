# ScopeSignal Round 3 architecture

ScopeSignal is a React 19 + Vite frontend and a Spring Boot 4 backend. The
backend uses Google Gemini only when a real API key is configured. Without a
key it uses a local heuristic mock. The default local test setup uses the
mock so tests never call external AI services.

## Layers

- **Frontend** (`frontend/src`): role gate, workspace with tabs, client
  portal page, feature components for requirements, clarifications, client
  responses, scope brief, client portal, share/invitation and clarity ledger.
- **Backend web layer** (`backend/src/main/java/com/scopesignal/web`):
  controllers and request/response DTOs.
- **Backend service layer** (`backend/src/main/java/com/scopesignal/service`):
  analysis, reconciliation, scope version, sign-off, invitation, portal and
  client response services.
- **Persistence layer** (`backend/src/main/java/com/scopesignal/persistence`):
  session storage abstraction and JDBC implementation, plus migration
  registration.
- **Models** (`backend/src/main/java/com/scopesignal/model`): analysis
  results, requirements, questions, responses, scope versions, scope changes,
  sign-offs and audit events.

## Main request flow

1. A freelancer starts a new analysis from the workspace.
2. The backend calls Gemini (or the local mock) to produce an analysis result.
3. The freelancer reviews and approves requirements and clarification
   questions. Approved questions are the only ones shared with the client.
4. The freelancer creates a secure invitation link. The link contains one
   invitation token.
5. The client opens the portal link, sees only approved questions, drafts
   answers, and submits once per round.
6. Drafts autosave with an optimistic version. A conflict returns
   `409 DRAFT_CONFLICT`. Drafts are restored if the client reopens the link.
7. The freelancer sees the client responses in the Client responses tab.
   Deterministic rules produce answer states. An optional Gemini advisor can
   add suggestions. Nothing enters the scope without a freelancer decision.
8. Reviewer decisions are stored on each response answer: `DRAFT`,
   `APPROVED`, `REJECTED`, `CLARIFICATION_REQUESTED` or `SETTLED`.
9. Accepted scope changes create immutable scope version snapshots.
10. Version history, structured diff, impact summary and sign-off records are
    available in the Clarity & ledger tab and through version API endpoints.

## Round 3 additions

- Server-side invitation drafts and multiple invitation rounds.
- Deterministic follow-up draft creation for unsettled answers.
- Reviewer decision lifecycle with strict transitions.
- Hashed scope snapshots and structured version comparison.
- Impact summary derived from structured scope data.
- Append-only sign-off records.

## Data ownership

The backend keeps session data in PostgreSQL when `DATABASE_URL` is set. The
V1, V2 and V3 migrations create the tables and the Flyway-style migration
records. Scope version snapshots are stored in the session snapshot and are
versioned atomically with the existing session optimistic lock.

## Frontend mapping

- `ClientPortalPage` handles invitation loading, draft save/restore, rounds
  and client submission.
- `ShareTab` handles invitation creation, rounds, history and revocation.
- `ResponsesTab` handles reconciliation, reviewer decisions and answer
  application.
- `SessionInsightsTab` handles version history, compare, impact, sign-offs and
  impact report export.
- `ClarificationsTab` handles question editing and approval.
