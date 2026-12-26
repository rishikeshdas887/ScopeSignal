import { useEffect, useMemo, useState } from 'react';
import { ApiError, compareScopeVersions, getSessionInsights } from '../api/client';
import type {
  ScopeChange,
  ScopeVersion,
  ScopeVersionComparison,
  ScopeVersionItem,
  SessionInsights,
} from '../api/types';

const EVENT_LABEL: Record<string, string> = {
  ORIGINAL_SCOPE: 'Original scope',
  ORIGINAL_REQUIREMENT: 'Original requirement',
  REQUIREMENT_MODIFIED: 'Requirement modified',
  REQUIREMENT_ADDED: 'Requirement added',
  REQUIREMENT_REMOVED: 'Requirement removed',
  CLIENT_ANSWER: 'Client answer reviewed',
  CLIENT_RESPONSE: 'Client response',
  FREELANCER_EDIT: 'Freelancer edit',
  CLARIFICATION_ACCEPTED: 'Clarification accepted',
  REQUIREMENT_REJECTED: 'Requirement rejected',
  UNRESOLVED_DECISION: 'Unresolved decision',
  BRIEF_EDITED: 'Brief edited',
  CLIENT_FEEDBACK: 'Client feedback',
};

const ORIGIN_LABEL: Record<string, string> = {
  ORIGINAL_REQUEST: 'Original request',
  FREELANCER_EDIT: 'Freelancer edit',
  CLIENT_ANSWER: 'Client answer',
  BRIEF_EDIT: 'Brief edit',
  COMPARE: 'Comparison',
};

const CHANGE_LABEL: Record<string, string> = {
  ADDED: 'Added',
  REMOVED: 'Removed',
  MODIFIED: 'Modified',
  CLASSIFICATION_CHANGED: 'Classification changed',
  ACCEPTANCE_CRITERIA_UPDATED: 'Acceptance criteria updated',
  DEADLINE_UPDATED: 'Deadline updated',
  DELIVERABLE_UPDATED: 'Deliverable updated',
  BRIEF_EDITED: 'Brief edited',
  RESOLVED_DECISION: 'Decision resolved',
  UNRESOLVED_DECISION: 'New open decision',
};

interface DiffRow {
  id: string;
  textA: string | null;
  textB: string | null;
  state: 'same' | 'modified' | 'added' | 'removed';
}

function diffVersions(a: ScopeVersion, b: ScopeVersion): DiffRow[] {
  const mapA = new Map<string, ScopeVersionItem>(a.items.map((i) => [i.id, i]));
  const mapB = new Map<string, ScopeVersionItem>(b.items.map((i) => [i.id, i]));
  const ids: string[] = [];
  for (const id of mapA.keys()) ids.push(id);
  for (const id of mapB.keys()) if (!mapA.has(id)) ids.push(id);
  return ids.map((id) => {
    const itemA = mapA.get(id);
    const itemB = mapB.get(id);
    if (!itemA && itemB) return { id, textA: null, textB: itemB.text, state: 'added' as const };
    if (itemA && !itemB) return { id, textA: itemA.text, textB: null, state: 'removed' as const };
    if (itemA && itemB && itemA.text !== itemB.text) {
      return { id, textA: itemA.text, textB: itemB.text, state: 'modified' as const };
    }
    return { id, textA: itemA?.text ?? null, textB: itemB?.text ?? null, state: 'same' as const };
  });
}

function changeModifier(type: string): 'added' | 'removed' | 'modified' {
  if (type === 'ADDED') return 'added';
  if (type === 'REMOVED') return 'removed';
  return 'modified';
}

function ChangeRow({ change }: { change: ScopeChange }) {
  return (
    <li className={`diff-row diff-${changeModifier(change.type)}`}>
      <div className="change-head">
        <span className="diff-tag">{CHANGE_LABEL[change.type] ?? change.type}</span>
        {change.requirementId && <span className="req-id">{change.requirementId}</span>}
        {change.origin && (
          <span className="chip">{ORIGIN_LABEL[change.origin] ?? change.origin}</span>
        )}
      </div>
      {(change.before || change.after) && (
        <div className="diff-values">
          {change.before && (
            <span className="diff-old">
              <span className="sr-only">Before: </span>− {change.before}
            </span>
          )}
          {change.after && (
            <span className="diff-new">
              <span className="sr-only">After: </span>+ {change.after}
            </span>
          )}
        </div>
      )}
      {change.explanation && <p className="change-explain">{change.explanation}</p>}
      <p className="change-meta">
        {change.sourceId && <span>Source: {change.sourceId}</span>}
        {change.affectedDeliverable && (
          <span>Affected deliverable: {change.affectedDeliverable}</span>
        )}
      </p>
    </li>
  );
}

function VersionMeta({ version, current }: { version: ScopeVersion; current: boolean }) {
  return (
    <div className="version-meta">
      <div className="version-meta-head">
        <strong>
          {version.number ? `Version ${version.number}` : version.id}
          {current ? ' · Current version' : ''}
        </strong>
        <time dateTime={version.timestamp}>{new Date(version.timestamp).toLocaleString()}</time>
      </div>
      <p className="change-meta">
        {version.origin && <span className="chip">{ORIGIN_LABEL[version.origin] ?? version.origin}</span>}
        <span>{version.items.length} requirements</span>
        {version.changes && version.changes.length > 0 && (
          <span>{version.changes.length} changes</span>
        )}
        {version.unresolvedDecisions && (
          <span>{version.unresolvedDecisions.length} open decisions</span>
        )}
      </p>
      {version.reason && <p className="panel-hint">{version.reason}</p>}
    </div>
  );
}

interface SessionInsightsTabProps {
  sessionId: string;
}

export default function SessionInsightsTab({ sessionId }: SessionInsightsTabProps) {
  const [data, setData] = useState<SessionInsights | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [versionA, setVersionA] = useState<string>('');
  const [versionB, setVersionB] = useState<string>('');
  const [comparison, setComparison] = useState<ScopeVersionComparison | null>(null);
  const [compareLoading, setCompareLoading] = useState(false);
  const [compareError, setCompareError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    getSessionInsights(sessionId)
      .then((insights) => {
        if (!active) return;
        setData(insights);
        const versions = insights.versions;
        if (versions.length > 0) {
          setVersionA(versions[0].id);
          setVersionB(versions[versions.length - 1].id);
        }
      })
      .catch((e) => {
        if (active) {
          setError(e instanceof ApiError ? e.message : 'Could not load clarity insights.');
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [sessionId, reloadKey]);

  useEffect(() => {
    if (!versionA || !versionB) {
      setComparison(null);
      return;
    }
    let active = true;
    setCompareLoading(true);
    setCompareError(null);
    compareScopeVersions(sessionId, versionA, versionB)
      .then((result) => {
        if (active) setComparison(result);
      })
      .catch((e) => {
        if (active) {
          setComparison(null);
          setCompareError(
            e instanceof ApiError ? e.message : 'Could not compare the selected versions.',
          );
        }
      })
      .finally(() => {
        if (active) setCompareLoading(false);
      });
    return () => {
      active = false;
    };
  }, [sessionId, versionA, versionB, data]);

  const selectedA = useMemo(() => data?.versions.find((v) => v.id === versionA) ?? null, [data, versionA]);
  const selectedB = useMemo(() => data?.versions.find((v) => v.id === versionB) ?? null, [data, versionB]);
  const diff = useMemo(
    () => (selectedA && selectedB ? diffVersions(selectedA, selectedB) : []),
    [selectedA, selectedB],
  );

  if (loading) {
    return (
      <p role="status" aria-live="polite" className="loading-note">
        Loading clarity progress…
      </p>
    );
  }

  if (error || !data) {
    return (
      <div className="card">
        <p role="alert" className="alert alert-danger">
          {error ?? 'Could not load clarity insights.'}
        </p>
        <button type="button" className="btn btn-small" onClick={() => setReloadKey((k) => k + 1)}>
          Try again
        </button>
      </div>
    );
  }

  const resolved = data.fullyAnswered;
  const unresolved = data.totalApprovedQuestions - data.fullyAnswered;
  const statusRows: { label: string; value: number; modifier: string }[] = [
    { label: 'Fully answered', value: data.fullyAnswered, modifier: 'fully' },
    { label: 'Partially answered', value: data.partiallyAnswered, modifier: 'partial' },
    { label: 'Ambiguous', value: data.ambiguous, modifier: 'ambiguous' },
    { label: 'Conflicting', value: data.conflicting, modifier: 'conflicting' },
    { label: 'Unanswered', value: data.unanswered, modifier: 'unanswered' },
  ];
  const maxStatus = Math.max(1, ...statusRows.map((r) => r.value));
  const localChangedCount = diff.filter((r) => r.state !== 'same').length;
  const changedCount = comparison ? comparison.changes.length : localChangedCount;
  const versions = data.versions;
  const latestId = versions.length > 0 ? versions[versions.length - 1].id : '';

  return (
    <div className="insights-layout">
      <section className="card clarity-hero" aria-labelledby="clarity-heading">
        <div className="card-head">
          <div>
            <h2 id="clarity-heading">Clarity progress</h2>
            <p className="panel-hint">{data.label}</p>
          </div>
          <span className="kpi-big">{data.resolutionRate}%</span>
        </div>
        <div
          className="progress-track"
          role="progressbar"
          aria-label="Resolution rate"
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={data.resolutionRate}
        >
          <span className="progress-fill" style={{ width: `${Math.min(100, data.resolutionRate)}%` }} />
        </div>
        <dl className="kpi-grid">
          <div className="kpi-card">
            <dt>Approved questions</dt>
            <dd>{data.totalApprovedQuestions}</dd>
          </div>
          <div className="kpi-card">
            <dt>Fully resolved</dt>
            <dd>{resolved}</dd>
          </div>
          <div className="kpi-card">
            <dt>Still unresolved</dt>
            <dd>{unresolved}</dd>
          </div>
          <div className="kpi-card">
            <dt>Remaining decisions</dt>
            <dd>{data.remainingUnresolvedDecisions}</dd>
          </div>
        </dl>
        <p className="field-help">
          Resolution rate counts only fully answered approved questions. Unresolved items stay visible in
          the brief instead of being guessed.
        </p>
      </section>

      <div className="insights-grid">
        <section className="card" aria-labelledby="status-dist-heading">
          <h2 id="status-dist-heading">Answer status</h2>
          <ul className="bar-list" aria-label="Answer status distribution">
            {statusRows.map((row) => (
              <li key={row.label} className="bar-row">
                <span className="bar-label">{row.label}</span>
                <span className="bar-track">
                  <span
                    className={`bar-fill bar-${row.modifier}`}
                    style={{ width: `${(row.value / maxStatus) * 100}%` }}
                  />
                </span>
                <span className="bar-value">{row.value}</span>
              </li>
            ))}
          </ul>
        </section>

        <section className="card" aria-labelledby="compare-heading">
          <h2 id="compare-heading">Resolved versus unresolved</h2>
          {data.totalApprovedQuestions === 0 ? (
            <p className="empty-state">Approve questions to see the comparison.</p>
          ) : (
            <>
              <div className="compare-bar" role="img" aria-label={`${resolved} resolved and ${unresolved} unresolved approved questions`}>
                <span
                  className="compare-resolved"
                  style={{ width: `${(resolved / data.totalApprovedQuestions) * 100}%` }}
                />
              </div>
              <ul className="legend-list">
                <li>
                  <span className="legend-dot legend-resolved" /> Resolved: <strong>{resolved}</strong>
                </li>
                <li>
                  <span className="legend-dot legend-unresolved" /> Unresolved: <strong>{unresolved}</strong>
                </li>
              </ul>
            </>
          )}
          <h3>Remaining decisions</h3>
          {data.remainingDecisions.length === 0 ? (
            <p className="empty-state">No unresolved decisions recorded.</p>
          ) : (
            <ul className="plain-list compact-list">
              {data.remainingDecisions.map((text, i) => (
                <li key={`${i}-${text}`}>{text}</li>
              ))}
            </ul>
          )}
        </section>
      </div>

      <section className="card" aria-labelledby="ledger-heading">
        <h2 id="ledger-heading">Scope evolution ledger</h2>
        <p className="panel-hint">
          A chronological record from the original request to the current scope. The original request is
          never rewritten.
        </p>
        {data.timeline.length === 0 ? (
          <p className="empty-state">No scope events yet.</p>
        ) : (
          <ol className="timeline">
            {data.timeline.map((event) => (
              <li key={event.id} className={`timeline-item timeline-${event.type.toLowerCase()}`}>
                <div className="timeline-head">
                  <span className="chip">{EVENT_LABEL[event.type] ?? event.type}</span>
                  <time dateTime={event.timestamp}>{new Date(event.timestamp).toLocaleString()}</time>
                </div>
                <p>{event.description}</p>
                {(event.previousValue || event.newValue) && event.previousValue !== event.newValue && (
                  <div className="ledger-change">
                    {event.previousValue && (
                      <span className="diff-old">
                        <span className="sr-only">Previous: </span>− {event.previousValue}
                      </span>
                    )}
                    {event.newValue && (
                      <span className="diff-new">
                        <span className="sr-only">New: </span>+ {event.newValue}
                      </span>
                    )}
                  </div>
                )}
              </li>
            ))}
          </ol>
        )}
      </section>

      <section className="card" aria-labelledby="versions-heading">
        <h2 id="versions-heading">Scope versions</h2>
        <p className="panel-hint">
          Every approved scope change creates an immutable numbered version. Choose any earlier version
          and the current version to compare them.
        </p>
        {versions.length > 0 && (
          <ol className="version-history" aria-label="Scope version history">
            {versions.map((v) => (
              <li key={v.id} className={v.id === latestId ? 'version-current' : ''}>
                <VersionMeta version={v} current={v.id === latestId} />
              </li>
            ))}
          </ol>
        )}
        <div className="version-selects">
          <div className="field">
            <label htmlFor="version-a" className="field-label">
              Version A
            </label>
            <select id="version-a" className="input" value={versionA} onChange={(e) => setVersionA(e.target.value)}>
              {data.versions.map((v) => (
                <option key={v.id} value={v.id}>
                  {v.number ? `v${v.number} · ` : ''}
                  {v.label}
                </option>
              ))}
            </select>
          </div>
          <div className="field">
            <label htmlFor="version-b" className="field-label">
              Version B
            </label>
            <select id="version-b" className="input" value={versionB} onChange={(e) => setVersionB(e.target.value)}>
              {data.versions.map((v) => (
                <option key={v.id} value={v.id}>
                  {v.number ? `v${v.number} · ` : ''}
                  {v.label}
                </option>
              ))}
            </select>
          </div>
        </div>

        {selectedA && selectedB && (
          <div className="version-compare-meta">
            <VersionMeta version={selectedA} current={selectedA.id === latestId} />
            <VersionMeta version={selectedB} current={selectedB.id === latestId} />
          </div>
        )}

        {compareLoading && (
          <p role="status" aria-live="polite" className="loading-note">
            Comparing versions…
          </p>
        )}
        {compareError && (
          <p role="alert" className="alert alert-danger">
            {compareError}
          </p>
        )}

        {comparison && !compareError ? (
          comparison.changes.length === 0 ? (
            <p className="empty-state">No differences between the selected versions.</p>
          ) : (
            <>
              <div className="change-summary">
                <span className="chip">Added: {comparison.added}</span>
                <span className="chip">Removed: {comparison.removed}</span>
                <span className="chip">Modified: {comparison.modified}</span>
              </div>
              <ul className="diff-list" aria-label="Scope version differences">
                {comparison.changes.map((change, index) => (
                  <ChangeRow key={`${change.type}-${change.requirementId ?? index}-${index}`} change={change} />
                ))}
              </ul>
            </>
          )
        ) : changedCount === 0 && !compareLoading ? (
          <p className="empty-state">No differences between the selected versions.</p>
        ) : (
          <ul className="diff-list" aria-label="Scope version differences">
            {diff
              .filter((row) => row.state !== 'same')
              .map((row) => (
                <li key={row.id} className={`diff-row diff-${row.state}`}>
                  <span className="diff-tag">
                    {row.state === 'added' ? 'Added' : row.state === 'removed' ? 'Removed' : 'Changed'}
                  </span>
                  {row.state === 'modified' ? (
                    <div className="diff-values">
                      <span className="diff-old">{row.textA}</span>
                      <span className="diff-new">{row.textB}</span>
                    </div>
                  ) : (
                    <span>{row.textA ?? row.textB}</span>
                  )}
                </li>
              ))}
          </ul>
        )}
      </section>
    </div>
  );
}
