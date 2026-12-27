import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import {
  ApiError,
  compareScopeVersions,
  createScopeVersionSignOff,
  getImpactReportMarkdown,
  getScopeVersionSignOffs,
  getSessionInsights,
} from '../api/client';
import type {
  ScopeChange,
  ScopeSignOff,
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
  ANSWER_DECISION: 'Reviewer decision',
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
          <span className="diff-old">
            <span className="diff-side-label">Before</span>
            <span className="sr-only">Before: </span>− {change.before ?? 'Not present'}
          </span>
          <span className="diff-new">
            <span className="diff-side-label">After</span>
            <span className="sr-only">After: </span>+ {change.after ?? 'Not present'}
          </span>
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
      {version.sourceId && <p className="change-meta">Related decision or response: {version.sourceId}</p>}
      {version.snapshotHash && (
        <p className="change-meta hash-line">
          Snapshot SHA-256: <code>{version.snapshotHash}</code>
        </p>
      )}
    </div>
  );
}

function ImpactList({ title, items, empty }: { title: string; items: string[]; empty: string }) {
  return (
    <div className="impact-block">
      <h4>{title}</h4>
      {items.length === 0 ? (
        <p className="empty-state">{empty}</p>
      ) : (
        <ul className="plain-list compact-list">
          {items.map((item, i) => (
            <li key={`${i}-${item}`}>{item}</li>
          ))}
        </ul>
      )}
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
  const [detailVersionId, setDetailVersionId] = useState<string>('');

  const [signOffs, setSignOffs] = useState<ScopeSignOff[]>([]);
  const [signOffsLoading, setSignOffsLoading] = useState(false);
  const [signOffError, setSignOffError] = useState<string | null>(null);
  const [signOffNotice, setSignOffNotice] = useState<string | null>(null);
  const [signOffBusy, setSignOffBusy] = useState(false);
  const [proposedChange, setProposedChange] = useState('');
  const [reviewer, setReviewer] = useState('');
  const [decision, setDecision] = useState<ScopeSignOff['decision']>('APPROVED');
  const [signOffReason, setSignOffReason] = useState('');
  const [sourceEvidence, setSourceEvidence] = useState('');
  const [clientResponseId, setClientResponseId] = useState('');
  const [affectedRequirements, setAffectedRequirements] = useState('');
  const [affectedDeliverables, setAffectedDeliverables] = useState('');
  const [signOffReloadKey, setSignOffReloadKey] = useState(0);
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<string | null>(null);
  const [exportNotice, setExportNotice] = useState<string | null>(null);
  const signOffRequestId = useRef<string>('');
  const compareSeq = useRef(0);

  async function runCompare(a: string, b: string) {
    if (!a || !b) {
      setComparison(null);
      return;
    }
    const seq = ++compareSeq.current;
    setCompareLoading(true);
    setCompareError(null);
    try {
      const result = await compareScopeVersions(sessionId, a, b);
      if (seq === compareSeq.current) {
        setComparison(result);
      }
    } catch (e) {
      if (seq === compareSeq.current) {
        setComparison(null);
        setCompareError(e instanceof ApiError ? e.message : 'Could not compare the selected versions.');
      }
    } finally {
      if (seq === compareSeq.current) {
        setCompareLoading(false);
      }
    }
  }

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
          const firstId = versions[0].id;
          const lastId = versions[versions.length - 1].id;
          setVersionA(firstId);
          setVersionB(lastId);
          void runCompare(firstId, lastId);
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
    const versionId = comparison?.to?.id;
    if (!versionId) {
      setSignOffs((prev) => (prev.length === 0 ? prev : []));
      return;
    }
    let active = true;
    setSignOffsLoading(true);
    setSignOffError(null);
    getScopeVersionSignOffs(sessionId, versionId)
      .then((list) => {
        if (active) {
          setSignOffs(Array.isArray(list) ? list : []);
        }
      })
      .catch((e) => {
        if (active) {
          setSignOffs([]);
          setSignOffError(e instanceof ApiError ? e.message : 'Could not load sign-off history.');
        }
      })
      .finally(() => {
        if (active) setSignOffsLoading(false);
      });
    return () => {
      active = false;
    };
  }, [sessionId, comparison?.to?.id, signOffReloadKey]);

  useEffect(() => {
    if (!comparison?.impact) return;
    setAffectedRequirements(
      Array.from(
        new Set(comparison.changes.map((change) => change.requirementId).filter((id): id is string => Boolean(id))),
      ).join(', '),
    );
    setAffectedDeliverables(comparison.impact.affectedDeliverables.join('; '));
  }, [comparison]);

  async function submitSignOff(event: FormEvent) {
    event.preventDefault();
    if (signOffBusy || !comparison?.to?.id) return;
    if (proposedChange.trim().length < 5) {
      setSignOffError('Describe the proposed change (at least 5 characters).');
      setSignOffNotice(null);
      return;
    }
    if (reviewer.trim().length < 2) {
      setSignOffError('Add the reviewer name (at least 2 characters).');
      setSignOffNotice(null);
      return;
    }
    if (signOffReason.trim().length < 3) {
      setSignOffError('Add a reason of at least 3 characters for this decision.');
      setSignOffNotice(null);
      return;
    }
    if (!signOffRequestId.current) {
      signOffRequestId.current =
        typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
          ? crypto.randomUUID()
          : `req-${Date.now()}-${Math.random().toString(16).slice(2)}`;
    }
    setSignOffBusy(true);
    setSignOffError(null);
    setSignOffNotice(null);
    try {
      const saved = await createScopeVersionSignOff(sessionId, comparison.to.id, {
        requestId: signOffRequestId.current,
        previousVersionId: comparison.from?.id ?? null,
        proposedChange: proposedChange.trim(),
        reviewer: reviewer.trim(),
        decision,
        reason: signOffReason.trim(),
        sourceEvidence: sourceEvidence.trim() || undefined,
        clientResponseId: clientResponseId.trim() || undefined,
        affectedRequirements: affectedRequirements
          .split(',')
          .map((v) => v.trim())
          .filter((v) => v.length > 0),
        affectedDeliverables: affectedDeliverables
          .split(';')
          .map((v) => v.trim())
          .filter((v) => v.length > 0),
      });
      signOffRequestId.current = '';
      setSignOffNotice(`Sign-off recorded: ${saved.decision} by ${saved.reviewer}.`);
      setProposedChange('');
      setSignOffReason('');
      setSourceEvidence('');
      setClientResponseId('');
      setSignOffReloadKey((k) => k + 1);
    } catch (e) {
      setSignOffError(e instanceof ApiError ? e.message : 'Could not save the sign-off. Please try again.');
    } finally {
      setSignOffBusy(false);
    }
  }

  async function downloadImpactReport() {
    if (exporting || !versionA || !versionB) return;
    setExporting(true);
    setExportError(null);
    setExportNotice(null);
    try {
      const markdown = await getImpactReportMarkdown(sessionId, versionA, versionB);
      const blob = new Blob([markdown], { type: 'text/markdown;charset=utf-8' });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `scopesignal-impact-report-${versionA}-to-${versionB}.md`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      setExportNotice('Impact report downloaded.');
    } catch (e) {
      setExportError(e instanceof ApiError ? e.message : 'Could not export the impact report. Please try again.');
    } finally {
      setExporting(false);
    }
  }

  const selectedA = useMemo(() => data?.versions.find((v) => v.id === versionA) ?? null, [data, versionA]);
  const selectedB = useMemo(() => data?.versions.find((v) => v.id === versionB) ?? null, [data, versionB]);
  const detailVersion = useMemo(
    () => data?.versions.find((v) => v.id === detailVersionId) ?? null,
    [data, detailVersionId],
  );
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
                <button
                  type="button"
                  className="btn btn-small"
                  aria-pressed={detailVersionId === v.id}
                  onClick={() => setDetailVersionId(v.id)}
                >
                  {detailVersionId === v.id ? 'Showing version detail' : 'View version detail'}
                </button>
              </li>
            ))}
          </ol>
        )}

        {detailVersion && (
          <article className="version-detail" aria-labelledby="version-detail-heading">
            <div className="card-head">
              <h3 id="version-detail-heading">
                Version detail: {detailVersion.number ? `v${detailVersion.number}` : detailVersion.id}
              </h3>
              {detailVersion.snapshotHash && (
                <span className="chip">
                  SHA-256: {detailVersion.snapshotHash.slice(0, 12)}…
                </span>
              )}
            </div>
            <VersionMeta version={detailVersion} current={detailVersion.id === latestId} />
            <div className="version-detail-grid">
              <div>
                <h4>Requirements in this snapshot ({detailVersion.items.length})</h4>
                {detailVersion.items.length === 0 ? (
                  <p className="empty-state">This snapshot has no requirements.</p>
                ) : (
                  <ul className="plain-list compact-list">
                    {detailVersion.items.map((item) => (
                      <li key={item.id}>
                        <span className="req-id">{item.id}</span> {item.text}
                        {item.status && <span className="chip">{item.status}</span>}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
              <div>
                <h4>Open decisions ({detailVersion.unresolvedDecisions?.length ?? 0})</h4>
                {detailVersion.unresolvedDecisions && detailVersion.unresolvedDecisions.length > 0 ? (
                  <ul className="plain-list compact-list">
                    {detailVersion.unresolvedDecisions.map((text, i) => (
                      <li key={`${i}-${text}`}>{text}</li>
                    ))}
                  </ul>
                ) : (
                  <p className="empty-state">No open decisions are listed in this snapshot.</p>
                )}
              </div>
            </div>
          </article>
        )}
        <div className="version-selects">
          <div className="field">
            <label htmlFor="version-a" className="field-label">
              Version A
            </label>
            <select
              id="version-a"
              className="input"
              value={versionA}
              onChange={(e) => {
                const next = e.target.value;
                setVersionA(next);
                void runCompare(next, versionB);
              }}
            >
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
            <select
              id="version-b"
              className="input"
              value={versionB}
              onChange={(e) => {
                const next = e.target.value;
                setVersionB(next);
                void runCompare(versionA, next);
              }}
            >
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

        <div className="form-actions impact-export">
          <button
            type="button"
            className="btn btn-small"
            onClick={downloadImpactReport}
            disabled={exporting || !versionA || !versionB}
          >
            {exporting ? 'Preparing report…' : 'Download impact report (.md)'}
          </button>
          {exportNotice && (
            <span role="status" aria-live="polite" className="field-help">
              {exportNotice}
            </span>
          )}
          {exportError && (
            <span role="alert" className="alert alert-danger">
              {exportError}
            </span>
          )}
        </div>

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
                {comparison.fromHashValid === false || comparison.toHashValid === false ? (
                  <span role="alert" className="chip chip-danger">
                    Snapshot hash check failed
                  </span>
                ) : comparison.fromHashValid && comparison.toHashValid ? (
                  <span className="chip chip-approved">Snapshot hashes verified</span>
                ) : null}
              </div>
              <ul className="diff-list" aria-label="Scope version differences">
                {comparison.changes.map((change, index) => (
                  <ChangeRow key={`${change.type}-${change.requirementId ?? index}-${index}`} change={change} />
                ))}
              </ul>
              {comparison.impact && (
                <section className="impact-panel" aria-labelledby="impact-heading">
                  <h3 id="impact-heading">Impact summary</h3>
                  <p className="panel-hint">{comparison.impact.disclaimer}</p>
                  <div className="impact-grid">
                    <ImpactList
                      title="Deliverables affected"
                      items={comparison.impact.affectedDeliverables}
                      empty="No deliverables are identified by this change from structured data."
                    />
                    <ImpactList
                      title="Checklist changes"
                      items={comparison.impact.checklistChanges}
                      empty={comparison.impact.checklistNote}
                    />
                    <ImpactList
                      title="Open decisions"
                      items={comparison.impact.openDecisions}
                      empty="No newly open decisions in this comparison."
                    />
                    <ImpactList
                      title="Resolved decisions"
                      items={comparison.impact.resolvedDecisions}
                      empty="No decisions resolved in this comparison."
                    />
                    <ImpactList
                      title="Deadline changes"
                      items={comparison.impact.deadlineChanges}
                      empty="No deadline change is identified from the structured requirements."
                    />
                    <ImpactList
                      title="Brief sections affected"
                      items={comparison.impact.briefSectionsAffected}
                      empty="No brief section mapping is available for these changes."
                    />
                  </div>
                  <div className="impact-notes">
                    <p>
                      <strong>Budget:</strong> {comparison.impact.budgetNote}{' '}
                      {comparison.impact.budgetCalculable ? '' : 'Impact cannot yet be calculated.'}
                    </p>
                    <p>
                      <strong>Dependencies:</strong> {comparison.impact.dependencyNote}
                    </p>
                    {comparison.impact.dependencyChanges.length > 0 && (
                      <ul className="plain-list compact-list">
                        {comparison.impact.dependencyChanges.map((item, i) => (
                          <li key={`${i}-${item}`}>{item}</li>
                        ))}
                      </ul>
                    )}
                    <p>
                      <strong>Priority:</strong> {comparison.impact.priorityNote}
                    </p>
                    {comparison.impact.priorityChanges.length > 0 && (
                      <ul className="plain-list compact-list">
                        {comparison.impact.priorityChanges.map((item, i) => (
                          <li key={`${i}-${item}`}>{item}</li>
                        ))}
                      </ul>
                    )}
                  </div>
                </section>
              )}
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

      <section className="card" aria-labelledby="signoff-heading">
        <h2 id="signoff-heading">Version sign-off and approval history</h2>
        <p className="panel-hint">
          Record a review decision for the selected Version B. A sign-off is an audit record of a review
          decision. It is not a legal acceptance or a signed contract.
        </p>
        {!comparison?.to ? (
          <p className="empty-state">Select two versions to record a sign-off for Version B.</p>
        ) : (
          <>
            <p className="related-note">
              <strong>Target version:</strong>{' '}
              {comparison.to.number ? `Version ${comparison.to.number}` : comparison.to.id}
              {comparison.from ? ` · compared with ${comparison.from.number ? `Version ${comparison.from.number}` : comparison.from.id}` : ''}
            </p>
            {signOffNotice && (
              <p role="status" aria-live="polite" className="alert alert-success">
                {signOffNotice}
              </p>
            )}
            {signOffError && (
              <p role="alert" className="alert alert-danger">
                {signOffError}
              </p>
            )}
            <form className="signoff-form" onSubmit={submitSignOff}>
              <div className="field">
                <label htmlFor="signoff-proposed-change" className="field-label">
                  Proposed change
                </label>
                <textarea
                  id="signoff-proposed-change"
                  className="input"
                  rows={2}
                  value={proposedChange}
                  onChange={(e) => setProposedChange(e.target.value)}
                  placeholder="Describe the scope change that this version records."
                />
              </div>
              <div className="field-grid">
                <div className="field">
                  <label htmlFor="signoff-reviewer" className="field-label">
                    Reviewer
                  </label>
                  <input
                    id="signoff-reviewer"
                    className="input"
                    value={reviewer}
                    onChange={(e) => setReviewer(e.target.value)}
                    placeholder="Name of the reviewer"
                  />
                </div>
                <div className="field">
                  <label htmlFor="signoff-decision" className="field-label">
                    Decision
                  </label>
                  <select
                    id="signoff-decision"
                    className="input"
                    value={decision}
                    onChange={(e) => setDecision(e.target.value as ScopeSignOff['decision'])}
                  >
                    <option value="APPROVED">Approved</option>
                    <option value="REJECTED">Rejected</option>
                    <option value="CHANGES_REQUESTED">Changes requested</option>
                  </select>
                </div>
              </div>
              <div className="field">
                <label htmlFor="signoff-reason" className="field-label">
                  Reason for decision
                </label>
                <textarea
                  id="signoff-reason"
                  className="input"
                  rows={2}
                  value={signOffReason}
                  onChange={(e) => setSignOffReason(e.target.value)}
                  placeholder="Explain why this version is approved, rejected or needs changes."
                />
              </div>
              <div className="field-grid">
                <div className="field">
                  <label htmlFor="signoff-evidence" className="field-label">
                    Source evidence (optional)
                  </label>
                  <input
                    id="signoff-evidence"
                    className="input"
                    value={sourceEvidence}
                    onChange={(e) => setSourceEvidence(e.target.value)}
                    placeholder="For example: client email dated 27 Dec, q-4"
                  />
                </div>
                <div className="field">
                  <label htmlFor="signoff-response" className="field-label">
                    Related client response ID (optional)
                  </label>
                  <input
                    id="signoff-response"
                    className="input"
                    value={clientResponseId}
                    onChange={(e) => setClientResponseId(e.target.value)}
                    placeholder="For example: resp-1"
                  />
                </div>
              </div>
              <div className="field-grid">
                <div className="field">
                  <label htmlFor="signoff-requirements" className="field-label">
                    Affected requirement IDs (comma separated)
                  </label>
                  <input
                    id="signoff-requirements"
                    className="input"
                    value={affectedRequirements}
                    onChange={(e) => setAffectedRequirements(e.target.value)}
                    placeholder="req-3, req-4"
                  />
                </div>
                <div className="field">
                  <label htmlFor="signoff-deliverables" className="field-label">
                    Affected deliverables (semicolon separated)
                  </label>
                  <input
                    id="signoff-deliverables"
                    className="input"
                    value={affectedDeliverables}
                    onChange={(e) => setAffectedDeliverables(e.target.value)}
                    placeholder="Home page; Contact form"
                  />
                </div>
              </div>
              <button type="submit" className="btn btn-primary" disabled={signOffBusy}>
                {signOffBusy ? 'Recording sign-off…' : 'Record sign-off'}
              </button>
            </form>
            <h3>Approval history</h3>
            {signOffsLoading ? (
              <p role="status" className="loading-note">
                Loading sign-off history…
              </p>
            ) : signOffs.length === 0 ? (
              <p className="empty-state">No sign-offs recorded for this version yet.</p>
            ) : (
              <ol className="signoff-history">
                {signOffs.map((item) => (
                  <li key={item.id}>
                    <div className="change-head">
                      <span
                        className={`chip ${
                          item.decision === 'APPROVED'
                            ? 'chip-approved'
                            : item.decision === 'REJECTED'
                              ? 'chip-danger'
                              : ''
                        }`}
                      >
                        {item.decision.replaceAll('_', ' ')}
                      </span>
                      <strong>{item.reviewer}</strong>
                      <time dateTime={item.createdAt}>{new Date(item.createdAt).toLocaleString()}</time>
                    </div>
                    <p>{item.proposedChange}</p>
                    <p className="change-explain">Reason: {item.reason}</p>
                    <p className="change-meta">
                      {item.sourceEvidence && <span>Evidence: {item.sourceEvidence}</span>}
                      {item.clientResponseId && <span>Client response: {item.clientResponseId}</span>}
                      {item.affectedRequirements.length > 0 && (
                        <span>Requirements: {item.affectedRequirements.join(', ')}</span>
                      )}
                      {item.affectedDeliverables.length > 0 && (
                        <span>Deliverables: {item.affectedDeliverables.join('; ')}</span>
                      )}
                    </p>
                  </li>
                ))}
              </ol>
            )}
          </>
        )}
      </section>
    </div>
  );
}
