import { useEffect, useState } from 'react';
import {
  ApiError,
  getBrief,
  getBriefMarkdown,
  regenerateBrief,
  updateBrief,
} from '../api/client';
import type { BriefUpdate, ScopeBrief } from '../api/types';

type ListKey =
  | 'deliverables'
  | 'features'
  | 'constraints'
  | 'datesAndMilestones'
  | 'clientResponsibilities'
  | 'developerResponsibilities'
  | 'acceptanceCriteria'
  | 'unresolvedDecisions'
  | 'toBeConfirmed';

const LIST_SECTIONS: { key: ListKey; label: string; hint: string }[] = [
  {
    key: 'deliverables',
    label: 'Confirmed deliverables',
    hint: 'Only accepted CONFIRMED requirements appear here, plus anything you add yourself.',
  },
  { key: 'features', label: 'Confirmed features', hint: 'Accepted CONFIRMED features.' },
  { key: 'constraints', label: 'Stated constraints', hint: 'Limits the client stated, for example budget or technology.' },
  { key: 'datesAndMilestones', label: 'Dates and milestones', hint: 'Only dates the client stated appear here.' },
  { key: 'clientResponsibilities', label: 'Client responsibilities', hint: 'What the client agreed to supply or decide.' },
  { key: 'developerResponsibilities', label: 'Developer responsibilities', hint: 'What the developer agreed to deliver.' },
  { key: 'acceptanceCriteria', label: 'Acceptance criteria', hint: 'What must be true for the client to accept the work.' },
  {
    key: 'unresolvedDecisions',
    label: 'Unresolved decisions',
    hint: 'Unclear points and missing decisions that still need an answer.',
  },
  { key: 'toBeConfirmed', label: 'To be confirmed', hint: 'Fields that are still open.' },
];

const MANUAL_SECTION_LABELS: Record<string, string> = {
  projectTitle: 'Project title',
  objective: 'Objective',
  deliverables: 'Confirmed deliverables',
  features: 'Confirmed features',
  constraints: 'Stated constraints',
  datesAndMilestones: 'Dates and milestones',
  clientResponsibilities: 'Client responsibilities',
  developerResponsibilities: 'Developer responsibilities',
  acceptanceCriteria: 'Acceptance criteria',
  unresolvedDecisions: 'Unresolved decisions',
  toBeConfirmed: 'To be confirmed',
};

function manualSectionNames(sections: string[]): string {
  return sections.map((key) => MANUAL_SECTION_LABELS[key] ?? key).join(', ');
}

const STATE_LABELS: Record<string, string> = {
  DRAFT: 'Draft',
  UNANSWERED: 'Unanswered',
  ANSWERED: 'Answered',
  PARTIAL: 'Partially answered',
  AMBIGUOUS: 'Ambiguous',
  CONFLICTING: 'Conflicting',
};

function trimmedItems(items: string[]): string[] {
  return items.map((item) => item.trim()).filter((item) => item.length > 0);
}

export default function BriefTab({ sessionId }: { sessionId: string }) {
  const [brief, setBrief] = useState<ScopeBrief | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [confirmingRegenerate, setConfirmingRegenerate] = useState(false);
  const [checked, setChecked] = useState<Record<string, boolean>>({});
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setLoadError(null);
    setDirty(false);
    setConfirmingRegenerate(false);
    setNotice(null);
    setError(null);
    getBrief(sessionId)
      .then((data) => {
        if (active) {
          setBrief(data);
        }
      })
      .catch((e) => {
        if (active) {
          setLoadError(e instanceof ApiError ? e.message : 'Could not load the scope brief.');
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
  }, [sessionId, reloadKey]);

  function patchField<K extends keyof BriefUpdate>(key: K, value: BriefUpdate[K]) {
    setBrief((prev) => (prev ? { ...prev, [key]: value } : prev));
    setDirty(true);
    setNotice(null);
    setError(null);
  }

  function updateItem(key: ListKey, index: number, value: string) {
    if (!brief) {
      return;
    }
    const next = [...brief[key]];
    next[index] = value;
    patchField(key, next);
  }

  function addItem(key: ListKey) {
    if (!brief) {
      return;
    }
    patchField(key, [...brief[key], '']);
  }

  function removeItem(key: ListKey, index: number) {
    if (!brief) {
      return;
    }
    patchField(key, brief[key].filter((_, i) => i !== index));
  }

  async function save() {
    if (!brief || busy) {
      return;
    }
    const title = brief.projectTitle.trim();
    if (title.length === 0) {
      setError('Add a project title for the brief.');
      setNotice(null);
      return;
    }
    if (brief.objective.length > 2000) {
      setError('The objective is too long. The limit is 2,000 characters.');
      setNotice(null);
      return;
    }
    const payload: BriefUpdate = {
      projectTitle: title,
      objective: brief.objective.trim(),
      deliverables: trimmedItems(brief.deliverables),
      features: trimmedItems(brief.features),
      constraints: trimmedItems(brief.constraints),
      datesAndMilestones: trimmedItems(brief.datesAndMilestones),
      clientResponsibilities: trimmedItems(brief.clientResponsibilities),
      developerResponsibilities: trimmedItems(brief.developerResponsibilities),
      acceptanceCriteria: trimmedItems(brief.acceptanceCriteria),
      unresolvedDecisions: trimmedItems(brief.unresolvedDecisions),
      toBeConfirmed: trimmedItems(brief.toBeConfirmed),
    };
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const saved = await updateBrief(sessionId, payload);
      setBrief(saved);
      setDirty(false);
      setConfirmingRegenerate(false);
      setNotice('Brief saved. Manual edits are kept when accepted data changes.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not save the brief. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function regenerate() {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const fresh = await regenerateBrief(sessionId);
      setBrief(fresh);
      setDirty(false);
      setConfirmingRegenerate(false);
      setNotice('Brief regenerated from accepted data. Manual edits were replaced.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not regenerate the brief. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function copyMarkdown() {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const markdown = await getBriefMarkdown(sessionId);
      if (!navigator.clipboard || typeof navigator.clipboard.writeText !== 'function') {
        setError('Clipboard access is not available in this browser. Use Download .md instead.');
        return;
      }
      await navigator.clipboard.writeText(markdown);
      setNotice('Brief copied as Markdown.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not copy the brief. Use Download .md instead.');
    } finally {
      setBusy(false);
    }
  }

  async function downloadMarkdown() {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const markdown = await getBriefMarkdown(sessionId);
      const blob = new Blob([markdown], { type: 'text/markdown;charset=utf-8' });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      // The download name does not include the session id.
      link.download = 'scopesignal-scope-brief.md';
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      setNotice('Brief downloaded as Markdown.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not download the brief. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  if (loading) {
    return (
      <section className="card">
        <p role="status" aria-live="polite" className="loading-note">
          Loading scope brief…
        </p>
      </section>
    );
  }

  if (loadError || !brief) {
    return (
      <section className="card">
        <p role="alert" className="alert alert-danger">
          {loadError ?? 'Could not load the scope brief.'}
        </p>
        <button type="button" className="btn btn-primary" onClick={() => setReloadKey((k) => k + 1)}>
          Try again
        </button>
      </section>
    );
  }

  const manualSections = brief.manualSections ?? [];

  return (
    <section className="card brief-card" aria-labelledby="brief-heading">
      <div className="section-head">
        <h2 id="brief-heading">Scope brief</h2>
        <p className="panel-hint">
          A project scope clarification record, not a legal contract. Confirmed sections use accepted
          requirements only. Edit any field, then save, copy or download.
        </p>
      </div>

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
      {dirty && !error && <p className="dirty-note">You have unsaved changes.</p>}
      {manualSections.length > 0 && (
        <p className="alert alert-warning">
          Your manual edits are kept in: {manualSectionNames(manualSections)}. New accepted items
          appear in the sections you did not edit. Use “Regenerate from accepted data” to rebuild every
          section; this replaces your manual edits.
        </p>
      )}

      <div className="brief-doc">
        <div className="field">
          <label htmlFor="brief-title" className="field-label">
            Project title
          </label>
          <input
            id="brief-title"
            className="input brief-title-input"
            value={brief.projectTitle}
            onChange={(e) => patchField('projectTitle', e.target.value)}
          />
        </div>

        <div className="field">
          <label htmlFor="brief-objective" className="field-label">
            Objective
          </label>
          <textarea
            id="brief-objective"
            className="input"
            rows={3}
            value={brief.objective}
            onChange={(e) => patchField('objective', e.target.value)}
          />
        </div>

        {LIST_SECTIONS.map((section) => (
          <section key={section.key} className="brief-section" aria-labelledby={`${section.key}-heading`}>
            <h3 id={`${section.key}-heading`}>{section.label}</h3>
            <p className="panel-hint">{section.hint}</p>
            {brief[section.key].length === 0 ? (
              <p className="empty-note">None recorded yet.</p>
            ) : (
              <div className="list-editor">
                {brief[section.key].map((item, index) => (
                  <div key={index} className="list-row">
                    <input
                      className="input"
                      aria-label={`${section.label} item ${index + 1}`}
                      value={item}
                      onChange={(e) => updateItem(section.key, index, e.target.value)}
                    />
                    <button
                      type="button"
                      className="btn btn-small btn-ghost"
                      aria-label={`Remove ${section.label} item ${index + 1}`}
                      onClick={() => removeItem(section.key, index)}
                    >
                      Remove
                    </button>
                  </div>
                ))}
              </div>
            )}
            <button
              type="button"
              className="btn btn-small btn-ghost"
              aria-label={`Add ${section.label} item`}
              onClick={() => addItem(section.key)}
            >
              Add item
            </button>
          </section>
        ))}

        <section className="brief-section" aria-labelledby="checklist-heading">
          <h3 id="checklist-heading">Confirmed-only checklist</h3>
          <p className="panel-hint">
            Only accepted CONFIRMED deliverables appear in this checklist. Ticks are a review aid and
            are not saved.
          </p>
          {brief.confirmedChecklist.length === 0 ? (
            <p className="empty-note">No confirmed deliverables yet. Accept confirmed requirements first.</p>
          ) : (
            <ul className="checklist">
              {brief.confirmedChecklist.map((item) => (
                <li key={item.id}>
                  <label className="checkbox-inline">
                    <input
                      type="checkbox"
                      checked={Boolean(checked[item.id])}
                      onChange={(e) => setChecked((prev) => ({ ...prev, [item.id]: e.target.checked }))}
                    />
                    <span>{item.label}</span>
                  </label>
                </li>
              ))}
            </ul>
          )}
        </section>

        <section className="brief-section" aria-labelledby="history-heading">
          <h3 id="history-heading">Clarification history</h3>
          <p className="panel-hint">Questions from this session and their current state.</p>
          {brief.clarificationHistory.length === 0 ? (
            <p className="empty-note">No questions recorded yet.</p>
          ) : (
            <div className="table-wrap">
              <table className="history-table">
                <thead>
                  <tr>
                    <th scope="col">Round</th>
                    <th scope="col">Question</th>
                    <th scope="col">Answer</th>
                    <th scope="col">State</th>
                    <th scope="col">Note</th>
                  </tr>
                </thead>
                <tbody>
                  {brief.clarificationHistory.map((h, index) => (
                    <tr key={index}>
                      <td>{h.round}</td>
                      <td>{h.question}</td>
                      <td>{h.answer.trim() ? h.answer : 'No answer yet'}</td>
                      <td>{STATE_LABELS[h.state] ?? h.state}</td>
                      <td>{h.note}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>

        <p className="brief-disclaimer">{brief.disclaimer}</p>
      </div>

      {confirmingRegenerate && (
        <div className="confirm-box" role="group" aria-label="Confirm regenerate">
          <p>
            Regenerate rebuilds every section from accepted data and removes your manual edits
            {manualSections.length > 0 ? ` in: ${manualSectionNames(manualSections)}` : ''}
            {dirty ? '. Your unsaved changes are also lost' : ''}. This cannot be undone.
          </p>
          <div className="brief-actions">
            <button
              type="button"
              className="btn btn-small btn-danger-ghost"
              onClick={regenerate}
              disabled={busy}
            >
              {busy ? 'Working…' : 'Confirm regenerate'}
            </button>
            <button
              type="button"
              className="btn btn-small btn-ghost"
              onClick={() => setConfirmingRegenerate(false)}
              disabled={busy}
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      <div className="brief-actions">
        <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !dirty}>
          {busy ? 'Working…' : 'Save brief'}
        </button>
        <button
          type="button"
          className="btn btn-ghost"
          onClick={() => {
            setConfirmingRegenerate(true);
            setNotice(null);
            setError(null);
          }}
          disabled={busy || confirmingRegenerate}
          title="Rebuild the brief from accepted requirements. Your manual edits are replaced."
        >
          Regenerate from accepted data
        </button>
        <button type="button" className="btn btn-ghost" onClick={copyMarkdown} disabled={busy}>
          Copy as Markdown
        </button>
        <button type="button" className="btn btn-ghost" onClick={downloadMarkdown} disabled={busy}>
          Download .md
        </button>
      </div>
    </section>
  );
}
