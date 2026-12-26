import { useEffect, useState, type KeyboardEvent } from 'react';
import { ApiError, getAnalysis, reviewRequirement, updateRequirement } from '../api/client';
import type {
  ClarificationQuestion,
  ClientResponse,
  MissingTopic,
  Requirement,
  RequirementCategory,
  RequirementReviewDecision,
  RequirementStatus,
  SessionView,
  SourceType,
} from '../api/types';
import StatusBadge from '../components/StatusBadge';
import BriefTab from '../features/BriefTab';
import ClarificationsTab from '../features/ClarificationsTab';
import ResponsesTab from '../features/ResponsesTab';
import SessionInsightsTab from '../features/SessionInsightsTab';
import ShareTab from '../features/ShareTab';

interface AnalysisPageProps {
  sessionId: string;
  navigate: (to: string) => void;
}

type TabKey = 'requirements' | 'clarifications' | 'responses' | 'brief' | 'share' | 'insights';

const TAB_KEYS: TabKey[] = ['requirements', 'clarifications', 'responses', 'brief', 'share', 'insights'];
const TAB_IDS: Record<TabKey, string> = {
  requirements: 'tab-requirements',
  clarifications: 'tab-clarifications',
  responses: 'tab-responses',
  brief: 'tab-brief',
  share: 'tab-share',
  insights: 'tab-insights',
};

const STATUS_SECTIONS: { status: RequirementStatus; heading: string; hint: string }[] = [
  {
    status: 'CONFIRMED',
    heading: 'Confirmed',
    hint: 'Stated in the original request and supported by a verified quotation.',
  },
  {
    status: 'UNCLEAR',
    heading: 'Unclear',
    hint: 'Something is stated, but the meaning needs the client to confirm it.',
  },
  {
    status: 'MISSING',
    heading: 'Missing',
    hint: 'Important information that the request does not contain.',
  },
];

const CATEGORY_LABELS: Record<RequirementCategory, string> = {
  OBJECTIVE: 'Objective',
  DELIVERABLE: 'Deliverable',
  FEATURE: 'Feature',
  PAGE_COMPONENT: 'Page or component',
  CONTENT_ASSET: 'Content or asset',
  CONSTRAINT: 'Constraint',
  DATE_MILESTONE: 'Date or milestone',
  RESPONSIBILITY: 'Responsibility',
  ACCEPTANCE_CRITERIA: 'Acceptance criteria',
};

const TOPIC_LABELS: Record<MissingTopic, string> = {
  PAGES: 'Pages',
  FEATURES: 'Features',
  CONTENT_ASSETS: 'Content and assets',
  DEADLINE: 'Deadline',
  DESIGN_REFERENCE: 'Design reference',
  ACCEPTANCE_CRITERIA: 'Acceptance criteria',
  CLIENT_RESPONSIBILITIES: 'Client responsibilities',
  DEVELOPER_RESPONSIBILITIES: 'Developer responsibilities',
};

const SOURCE_LABELS: Record<SourceType, string> = {
  ORIGINAL_REQUEST: 'Original client request',
  CLIENT_RESPONSE: 'Client response',
  FREELANCER_EDIT: 'Freelancer edit',
  AI_SUGGESTION: 'AI suggestion (not client text)',
};

interface RequirementCardProps {
  sessionId: string;
  requirement: Requirement;
  onUpdated: (requirement: Requirement) => void;
}

function RequirementCard({ sessionId, requirement, onUpdated }: RequirementCardProps) {
  const { evidence } = requirement;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [draftText, setDraftText] = useState(requirement.text);
  const [draftStatus, setDraftStatus] = useState<RequirementStatus>(requirement.status);

  const sourceLabel = SOURCE_LABELS[evidence.sourceType] ?? evidence.sourceType;
  const fromClientAnswer = evidence.sourceType === 'CLIENT_RESPONSE';
  const canReview = !fromClientAnswer;
  const needsReview = requirement.reviewState === 'NEEDS_REVIEW';
  const rejected = requirement.reviewState === 'REJECTED';

  function startEdit() {
    setDraftText(requirement.text);
    setDraftStatus(requirement.status);
    setEditing(true);
    setError(null);
    setNotice(null);
  }

  async function review(decision: RequirementReviewDecision) {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await reviewRequirement(sessionId, requirement.id, decision);
      onUpdated(updated);
      setNotice(decision === 'ACCEPT' ? 'Requirement accepted.' : 'Requirement rejected.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not save the review. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function saveEdit() {
    if (busy) {
      return;
    }
    const text = draftText.trim();
    if (text.length < 3) {
      setError('Add the requirement text (at least 3 characters).');
      setNotice(null);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await updateRequirement(sessionId, requirement.id, { text, status: draftStatus });
      onUpdated(updated);
      setEditing(false);
      setNotice('Requirement updated.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not save the requirement. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <article className="req-card" aria-labelledby={`${requirement.id}-title`}>
      <div className="req-head">
        <StatusBadge status={requirement.status} />
        <span className="chip">{CATEGORY_LABELS[requirement.category] ?? requirement.category}</span>
        <span className="req-id">{requirement.id}</span>
      </div>
      <p id={`${requirement.id}-title`} className="req-text">
        {requirement.text}
      </p>
      {evidence.quote && (
        <blockquote className={`quote ${evidence.verified ? '' : 'quote-unverified'}`}>
          “{evidence.quote}”
        </blockquote>
      )}
      <p className="evidence-meta">
        <span className="evidence-source">Source: {sourceLabel}</span>
        <span className={evidence.verified ? 'verified-flag' : 'unverified-flag'}>
          {evidence.verified ? '✓ verified in source' : '! not verified'}
        </span>
      </p>
      {needsReview && (
        <p className="review-flag">
          <strong>Needs review:</strong> {requirement.reviewNote || 'Check this item before using it.'}
        </p>
      )}
      {rejected && (
        <p className="review-flag review-flag-rejected">
          <strong>Rejected:</strong> This item is not used in the scope brief.
        </p>
      )}

      {canReview && (
        <div className="req-actions">
          {needsReview && (
            <>
              <button
                type="button"
                className="btn btn-small btn-primary"
                onClick={() => review('ACCEPT')}
                disabled={busy}
              >
                Accept requirement
              </button>
              <button
                type="button"
                className="btn btn-small btn-danger-ghost"
                onClick={() => review('REJECT')}
                disabled={busy}
              >
                Reject requirement
              </button>
            </>
          )}
          {rejected && (
            <button
              type="button"
              className="btn btn-small btn-ghost"
              onClick={() => review('ACCEPT')}
              disabled={busy}
            >
              Accept requirement
            </button>
          )}
          {!editing && (
            <button type="button" className="btn btn-small btn-ghost" onClick={startEdit} disabled={busy}>
              Edit requirement
            </button>
          )}
        </div>
      )}

      {canReview && editing && (
        <div className="req-editor">
          <div className="field">
            <label htmlFor={`${requirement.id}-edit-text`} className="field-label">
              Requirement text
            </label>
            <textarea
              id={`${requirement.id}-edit-text`}
              className="input"
              rows={2}
              value={draftText}
              onChange={(e) => setDraftText(e.target.value)}
            />
          </div>
          <div className="field">
            <label htmlFor={`${requirement.id}-edit-status`} className="field-label">
              Classification
            </label>
            <select
              id={`${requirement.id}-edit-status`}
              className="input"
              value={draftStatus}
              onChange={(e) => setDraftStatus(e.target.value as RequirementStatus)}
            >
              <option value="CONFIRMED">Confirmed</option>
              <option value="UNCLEAR">Unclear</option>
              <option value="MISSING">Missing</option>
            </select>
          </div>
          <p className="panel-hint">
            Saving replaces the AI wording with your wording. The quotation stays for traceability and the
            evidence rules run again.
          </p>
          <div className="req-actions">
            <button type="button" className="btn btn-small btn-primary" onClick={saveEdit} disabled={busy}>
              Save requirement
            </button>
            <button
              type="button"
              className="btn btn-small btn-ghost"
              onClick={() => {
                setEditing(false);
                setError(null);
              }}
              disabled={busy}
            >
              Cancel edit
            </button>
          </div>
        </div>
      )}

      {error && (
        <p role="alert" className="alert alert-danger">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" aria-live="polite" className="alert alert-success">
          {notice}
        </p>
      )}
    </article>
  );
}

export default function AnalysisPage({ sessionId, navigate }: AnalysisPageProps) {
  const [session, setSession] = useState<SessionView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [tab, setTab] = useState<TabKey>('requirements');

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    setTab('requirements');
    getAnalysis(sessionId)
      .then((data) => {
        if (active) {
          setSession(data);
        }
      })
      .catch((e) => {
        if (active) {
          setError(e instanceof ApiError ? e.message : 'Could not load this analysis.');
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [sessionId]);

  // Refresh server state when the freelancer opens a tab that receives client or history data,
  // so a response submitted through the portal appears without a full page reload.
  useEffect(() => {
    if (tab !== 'responses' && tab !== 'share' && tab !== 'insights') {
      return;
    }
    let active = true;
    getAnalysis(sessionId)
      .then((data) => {
        if (active) setSession(data);
      })
      .catch(() => undefined);
    return () => {
      active = false;
    };
  }, [tab, sessionId]);

  if (loading) {
    return (
      <main className="page">
        <p role="status" aria-live="polite" className="loading-note">
          Loading analysis…
        </p>
      </main>
    );
  }

  if (error || !session) {
    return (
      <main className="page">
        <p role="alert" className="alert alert-danger">
          {error ?? 'Could not load this analysis.'}
        </p>
        <button type="button" className="btn btn-primary" onClick={() => navigate('/')}>
          Back to workspace
        </button>
      </main>
    );
  }

  const { analysis, originalRequest } = session;
  const reviewCount = analysis.requirements.filter((r) => r.reviewState === 'NEEDS_REVIEW').length;
  const approvedCount = analysis.questions.filter((q) => q.approved).length;

  function selectTab(next: TabKey) {
    setTab(next);
    document.getElementById(TAB_IDS[next])?.focus();
  }

  function onTabListKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    const index = TAB_KEYS.indexOf(tab);
    let next: TabKey | null = null;
    if (event.key === 'ArrowRight') {
      next = TAB_KEYS[(index + 1) % TAB_KEYS.length];
    } else if (event.key === 'ArrowLeft') {
      next = TAB_KEYS[(index - 1 + TAB_KEYS.length) % TAB_KEYS.length];
    } else if (event.key === 'Home') {
      next = TAB_KEYS[0];
    } else if (event.key === 'End') {
      next = TAB_KEYS[TAB_KEYS.length - 1];
    }
    if (next) {
      event.preventDefault();
      selectTab(next);
    }
  }

  function handleQuestionsChange(questions: ClarificationQuestion[]) {
    setSession((prev) =>
      prev ? { ...prev, analysis: { ...prev.analysis, questions } } : prev,
    );
  }

  function handleRequirementUpdated(updated: Requirement) {
    setSession((prev) =>
      prev
        ? {
            ...prev,
            analysis: {
              ...prev.analysis,
              requirements: prev.analysis.requirements.map((r) => (r.id === updated.id ? updated : r)),
            },
          }
        : prev,
    );
  }

  function handleResponsesChange(responses: ClientResponse[]) {
    setSession((prev) => (prev ? { ...prev, responses } : prev));
    // A reviewed answer can add or remove a scope requirement. Reload the session so the
    // Requirements tab matches the server, without overwriting newer local state.
    getAnalysis(sessionId)
      .then((fresh) => {
        setSession((prev) => {
          if (!prev || fresh.updatedAt < prev.updatedAt) {
            return prev;
          }
          return {
            ...prev,
            updatedAt: fresh.updatedAt,
            analysis: fresh.analysis,
            responses: fresh.responses,
          };
        });
      })
      .catch(() => {
        // Keep the saved responses already shown; the next full load will refresh.
      });
  }

  const responses = session.responses ?? [];

  return (
    <main className="page analysis-page">
      <div className="analysis-layout">
        <aside className="card request-panel" aria-labelledby="original-request-heading">
          <h2 id="original-request-heading">Original request</h2>
          <p className="panel-hint">Kept unchanged from what you pasted.</p>
          <p className="request-text">{originalRequest}</p>
        </aside>

        <div className="analysis-main">
          <header className="analysis-head">
            <div>
              <p className="eyebrow">
                {tab === 'requirements' && 'Requirements'}
                {tab === 'clarifications' && 'Clarifications'}
                {tab === 'responses' && 'Client responses'}
                {tab === 'brief' && 'Scope brief'}
                {tab === 'share' && 'Client portal · Share questions and collect feedback'}
                {tab === 'insights' && 'Clarity & ledger · Progress and scope history'}
              </p>
              <h1>Analysis</h1>
            </div>
            <button type="button" className="btn btn-ghost" onClick={() => navigate('/')}>
              New request
            </button>
          </header>

          <section className="card summary-card" aria-labelledby="summary-heading">
            <h2 id="summary-heading">Summary</h2>
            <p>{analysis.summary}</p>
            <ul className="count-list" aria-label="Requirement counts">
              <li>
                <strong>{analysis.requirements.filter((r) => r.status === 'CONFIRMED').length}</strong> confirmed
              </li>
              <li>
                <strong>{analysis.requirements.filter((r) => r.status === 'UNCLEAR').length}</strong> unclear
              </li>
              <li>
                <strong>{analysis.requirements.filter((r) => r.status === 'MISSING').length}</strong> missing
              </li>
              <li>
                <strong>{analysis.ambiguities.length}</strong> vague terms
              </li>
            </ul>
            <p className="meta">
              Analysis source: {analysis.model} · {new Date(analysis.generatedAt).toLocaleString()}
            </p>
          </section>

          {reviewCount > 0 && (
            <p role="status" className="alert alert-warning">
              <strong>{reviewCount}</strong>{' '}
              {reviewCount === 1 ? 'item needs' : 'items need'} your review before {reviewCount === 1 ? 'it' : 'they'} can be used.
              Look for the “Needs review” mark below.
            </p>
          )}

          <div className="tabs" role="tablist" aria-label="Analysis sections" onKeyDown={onTabListKeyDown}>
            <button
              type="button"
              role="tab"
              id="tab-requirements"
              aria-selected={tab === 'requirements'}
              aria-controls="panel-requirements"
              tabIndex={tab === 'requirements' ? 0 : -1}
              className={`tab ${tab === 'requirements' ? 'tab-active' : ''}`}
              onClick={() => setTab('requirements')}
            >
              Requirements
            </button>
            <button
              type="button"
              role="tab"
              id="tab-clarifications"
              aria-selected={tab === 'clarifications'}
              aria-controls="panel-clarifications"
              tabIndex={tab === 'clarifications' ? 0 : -1}
              className={`tab ${tab === 'clarifications' ? 'tab-active' : ''}`}
              onClick={() => setTab('clarifications')}
            >
              Clarifications <span className="count-pill">{approvedCount}/{analysis.questions.length}</span>
            </button>
            <button
              type="button"
              role="tab"
              id="tab-responses"
              aria-selected={tab === 'responses'}
              aria-controls="panel-responses"
              tabIndex={tab === 'responses' ? 0 : -1}
              className={`tab ${tab === 'responses' ? 'tab-active' : ''}`}
              onClick={() => setTab('responses')}
            >
              Client responses{' '}
              {responses.length > 0 && <span className="count-pill">{responses.length}</span>}
            </button>
            <button
              type="button"
              role="tab"
              id="tab-brief"
              aria-selected={tab === 'brief'}
              aria-controls="panel-brief"
              tabIndex={tab === 'brief' ? 0 : -1}
              className={`tab ${tab === 'brief' ? 'tab-active' : ''}`}
              onClick={() => setTab('brief')}
            >
              Scope brief
            </button>
            <button
              type="button"
              role="tab"
              id="tab-share"
              aria-selected={tab === 'share'}
              aria-controls="panel-share"
              tabIndex={tab === 'share' ? 0 : -1}
              className={`tab ${tab === 'share' ? 'tab-active' : ''}`}
              onClick={() => setTab('share')}
            >
              Client portal
            </button>
            <button
              type="button"
              role="tab"
              id="tab-insights"
              aria-selected={tab === 'insights'}
              aria-controls="panel-insights"
              tabIndex={tab === 'insights' ? 0 : -1}
              className={`tab ${tab === 'insights' ? 'tab-active' : ''}`}
              onClick={() => setTab('insights')}
            >
              Clarity &amp; ledger
            </button>
          </div>

          {tab === 'requirements' && (
            <div role="tabpanel" id="panel-requirements" aria-labelledby="tab-requirements">
          {STATUS_SECTIONS.map(({ status, heading, hint }) => {
            const items = analysis.requirements.filter((r) => r.status === status);
            return (
              <section key={status} className="card status-section" aria-labelledby={`section-${status}`}>
                <div className="section-head">
                  <h2 id={`section-${status}`}>
                    {heading} <span className="count-pill">{items.length}</span>
                  </h2>
                  <p className="panel-hint">{hint}</p>
                </div>
                {items.length === 0 ? (
                  <p className="empty-note">No items in this group.</p>
                ) : (
                  <div className="req-list">
                    {items.map((r) => (
                      <RequirementCard
                        key={r.id}
                        sessionId={session.sessionId}
                        requirement={r}
                        onUpdated={handleRequirementUpdated}
                      />
                    ))}
                  </div>
                )}
              </section>
            );
          })}

          {analysis.ambiguities.length > 0 && (
            <section className="card" aria-labelledby="ambiguities-heading">
              <h2 id="ambiguities-heading">Vague words that need clarification</h2>
              <ul className="plain-list">
                {analysis.ambiguities.map((a) => (
                  <li key={a.id} className="ambiguity-item">
                    <span className="chip chip-term">{a.term}</span>
                    <span>{a.whyUnclear}</span>
                    {a.quote && <span className="ambiguity-quote">In the request: “{a.quote}”</span>}
                  </li>
                ))}
              </ul>
            </section>
          )}

          {analysis.missingDecisions.length > 0 && (
            <section className="card" aria-labelledby="missing-heading">
              <h2 id="missing-heading">Decisions still missing</h2>
              <ul className="plain-list">
                {analysis.missingDecisions.map((m) => (
                  <li key={m.id} className="decision-item">
                    <span className="chip">{TOPIC_LABELS[m.topic] ?? m.topic}</span>
                    <span>{m.description}</span>
                  </li>
                ))}
              </ul>
            </section>
          )}

          <p className="next-step-note">
            Next steps: accept, reject or edit flagged requirements above, then edit and approve questions in
            the Clarifications tab, record the client's answers in the Client responses tab, and review and
            export the scope brief.
          </p>
            </div>
          )}

          {tab === 'clarifications' && (
            <div role="tabpanel" id="panel-clarifications" aria-labelledby="tab-clarifications">
              <ClarificationsTab session={session} onQuestionsChange={handleQuestionsChange} />
            </div>
          )}

          {tab === 'responses' && (
            <div role="tabpanel" id="panel-responses" aria-labelledby="tab-responses">
              <ResponsesTab session={session} onResponsesChange={handleResponsesChange} />
            </div>
          )}

          {tab === 'brief' && (
            <div role="tabpanel" id="panel-brief" aria-labelledby="tab-brief">
              <BriefTab sessionId={session.sessionId} />
            </div>
          )}

          {tab === 'share' && (
            <div role="tabpanel" id="panel-share" aria-labelledby="tab-share">
              <ShareTab session={session} />
            </div>
          )}

          {tab === 'insights' && (
            <div role="tabpanel" id="panel-insights" aria-labelledby="tab-insights">
              <SessionInsightsTab sessionId={session.sessionId} />
            </div>
          )}
        </div>
      </div>
    </main>
  );
}
