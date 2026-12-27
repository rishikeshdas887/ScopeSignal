import { useEffect, useState } from 'react';
import { ApiError, approveAllQuestions, updateQuestions } from '../api/client';
import type {
  AnswerType,
  ClarificationQuestion,
  Priority,
  Requirement,
  SessionView,
} from '../api/types';

const PRIORITY_LABELS: Record<Priority, string> = {
  HIGH: 'High',
  MEDIUM: 'Medium',
  LOW: 'Low',
};

const PRIORITY_REASONS: Record<Priority, string> = {
  HIGH: 'An answer here blocks planning, pricing or the start of work.',
  MEDIUM: 'This affects effort and expectations, but does not block the start of work.',
  LOW: 'This improves clarity, but does not block the start of work.',
};

const ANSWER_TYPES: { value: AnswerType; label: string }[] = [
  { value: 'SINGLE_CHOICE', label: 'Single choice' },
  { value: 'MULTI_CHOICE', label: 'Multiple choice' },
  { value: 'DATE', label: 'Date' },
  { value: 'NUMBER', label: 'Number or quantity' },
  { value: 'YES_NO', label: 'Yes / No' },
  { value: 'FREE_TEXT', label: 'Free text' },
];

const ORIGIN_LABELS: Record<string, string> = {
  AI: 'AI draft',
  RULE: 'Rule draft',
  FOLLOW_UP: 'Follow-up draft',
  AI_FOLLOW_UP: 'AI follow-up draft',
  CUSTOM: 'Custom',
};

const MAX_OPTIONS = 10;

function isChoiceType(type: AnswerType): boolean {
  return type === 'SINGLE_CHOICE' || type === 'MULTI_CHOICE';
}

function validateDraft(draft: ClarificationQuestion[]): string | null {
  for (let i = 0; i < draft.length; i++) {
    const q = draft[i];
    const label = `Question ${i + 1}`;
    if (q.text.trim().length < 5) {
      return `${label}: add the question text (at least 5 characters).`;
    }
    if (q.reason.trim().length < 3) {
      return `${label}: explain why the question matters (at least 3 characters).`;
    }
    if (q.priorityReason.trim().length < 3) {
      return `${label}: explain why the priority was chosen (at least 3 characters).`;
    }
    if (isChoiceType(q.answerType)) {
      const filled = q.options.map((o) => o.trim()).filter((o) => o.length > 0);
      if (filled.length === 0 && !q.allowOther) {
        return `${label}: add at least one option or allow an "Other" answer.`;
      }
    }
  }
  return null;
}

interface ClarificationsTabProps {
  session: SessionView;
  onQuestionsChange: (questions: ClarificationQuestion[]) => void;
}

export default function ClarificationsTab({ session, onQuestionsChange }: ClarificationsTabProps) {
  const questions = session.analysis.questions;
  const requirements = session.analysis.requirements;

  const [draft, setDraft] = useState<ClarificationQuestion[]>(questions);
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [customCounter, setCustomCounter] = useState(1);

  useEffect(() => {
    setDraft(questions);
    setDirty(false);
  }, [questions]);

  function patch(index: number, changes: Partial<ClarificationQuestion>) {
    setDraft((prev) => prev.map((q, i) => (i === index ? { ...q, ...changes } : q)));
    setDirty(true);
    setNotice(null);
    setError(null);
  }

  function changePriority(index: number, priority: Priority) {
    const current = draft[index];
    const wasDefault = Object.values(PRIORITY_REASONS).includes(current.priorityReason);
    patch(index, {
      priority,
      priorityReason: current.priorityReason.trim() === '' || wasDefault
        ? PRIORITY_REASONS[priority]
        : current.priorityReason,
    });
  }

  function changeAnswerType(index: number, answerType: AnswerType) {
    if (isChoiceType(answerType)) {
      patch(index, { answerType });
    } else {
      patch(index, { answerType, options: [], allowOther: false });
    }
  }

  function updateOption(index: number, optionIndex: number, value: string) {
    const q = draft[index];
    patch(index, { options: q.options.map((o, i) => (i === optionIndex ? value : o)) });
  }

  function addOption(index: number) {
    const q = draft[index];
    if (q.options.length >= MAX_OPTIONS) {
      return;
    }
    patch(index, { options: [...q.options, ''] });
  }

  function removeOption(index: number, optionIndex: number) {
    const q = draft[index];
    patch(index, { options: q.options.filter((_, i) => i !== optionIndex) });
  }

  function move(index: number, delta: number) {
    const target = index + delta;
    if (target < 0 || target >= draft.length) {
      return;
    }
    const next = [...draft];
    [next[index], next[target]] = [next[target], next[index]];
    setDraft(next);
    setDirty(true);
    setNotice(null);
    setError(null);
  }

  function remove(index: number) {
    setDraft((prev) => prev.filter((_, i) => i !== index));
    setDirty(true);
    setNotice(null);
    setError(null);
  }

  function addQuestion() {
    const id = `q-custom-${Date.now()}-${customCounter}`;
    setCustomCounter((c) => c + 1);
    const fresh: ClarificationQuestion = {
      id,
      text: '',
      reason: '',
      priority: 'HIGH',
      priorityReason: PRIORITY_REASONS.HIGH,
      answerType: 'FREE_TEXT',
      options: [],
      allowOther: false,
      allowNotDecided: true,
      relatedRequirementIds: [],
      approved: false,
      origin: 'CUSTOM',
      order: draft.length,
    };
    setDraft((prev) => [...prev, fresh]);
    setDirty(true);
    setNotice(null);
    setError(null);
  }

  async function save() {
    if (busy) {
      return;
    }
    const problem = validateDraft(draft);
    if (problem) {
      setError(problem);
      setNotice(null);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const cleaned = draft.map((q, index) => ({
        ...q,
        text: q.text.trim(),
        reason: q.reason.trim(),
        priorityReason: q.priorityReason.trim(),
        options: isChoiceType(q.answerType)
          ? q.options.map((o) => o.trim()).filter((o) => o.length > 0)
          : [],
        order: index,
      }));
      const saved = await updateQuestions(session.sessionId, cleaned);
      onQuestionsChange(saved);
      setDraft(saved);
      setDirty(false);
      setNotice('Questions saved.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not save the questions. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function approveAll() {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const saved = await approveAllQuestions(session.sessionId);
      onQuestionsChange(saved);
      setDraft(saved);
      setDirty(false);
      setNotice('All questions marked as approved.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not approve the questions. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="card" aria-labelledby="questions-heading">
      <div className="section-head">
        <h2 id="questions-heading">
          Clarification questions <span className="count-pill">{draft.length}</span>
        </h2>
        <p className="panel-hint">
          Edit, approve, remove or reorder questions before you share them with the client. Every
          priority needs a reason. Approved:{' '}
          {draft.filter((q) => q.approved).length} of {draft.length}.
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

      {draft.length === 0 ? (
        <p className="empty-note">No clarification questions yet. Add a question to ask the client.</p>
      ) : (
        <ol className="question-list">
          {draft.map((q, index) => {
            const related = q.relatedRequirementIds
              .map((id) => requirements.find((r) => r.id === id))
              .filter((r): r is Requirement => Boolean(r));
            return (
              <li key={q.id} className="question-card">
                <div className="question-head">
                  <span className={`badge badge-priority-${q.priority.toLowerCase()}`}>
                    {PRIORITY_LABELS[q.priority]} priority
                  </span>
                  <span className={`chip ${q.approved ? 'chip-approved' : ''}`}>
                    {q.approved ? '✓ Approved' : 'Draft'}
                  </span>
                  <span className="req-id">
                    #{index + 1} · {ORIGIN_LABELS[q.origin] ?? q.origin}
                  </span>
                </div>

                <div className="field">
                  <label htmlFor={`${q.id}-text`} className="field-label">
                    Question text
                  </label>
                  <textarea
                    id={`${q.id}-text`}
                    className="input"
                    rows={2}
                    value={q.text}
                    onChange={(e) => patch(index, { text: e.target.value })}
                  />
                </div>

                <div className="field-grid">
                  <div className="field">
                    <label htmlFor={`${q.id}-reason`} className="field-label">
                      Why this question matters
                    </label>
                    <input
                      id={`${q.id}-reason`}
                      className="input"
                      value={q.reason}
                      onChange={(e) => patch(index, { reason: e.target.value })}
                    />
                  </div>
                  <div className="field">
                    <label htmlFor={`${q.id}-priority`} className="field-label">
                      Priority
                    </label>
                    <select
                      id={`${q.id}-priority`}
                      className="input"
                      value={q.priority}
                      onChange={(e) => changePriority(index, e.target.value as Priority)}
                    >
                      <option value="HIGH">High</option>
                      <option value="MEDIUM">Medium</option>
                      <option value="LOW">Low</option>
                    </select>
                  </div>
                </div>

                <div className="field">
                  <label htmlFor={`${q.id}-priority-reason`} className="field-label">
                    Why this priority
                  </label>
                  <input
                    id={`${q.id}-priority-reason`}
                    className="input"
                    value={q.priorityReason}
                    onChange={(e) => patch(index, { priorityReason: e.target.value })}
                  />
                </div>

                {related.length > 0 ? (
                  <p className="related-note">
                    <strong>Related requirement:</strong>{' '}
                    {related.map((r) => `${r.id}: ${r.text}`).join(' · ')}
                  </p>
                ) : (
                  <p className="related-note muted">General question: not tied to one requirement.</p>
                )}
                {q.parentQuestionId && (
                  <p className="related-note">
                    <strong>Follow-up lineage:</strong> parent {q.parentQuestionId}
                    {q.lifecycleState ? ` · lifecycle ${q.lifecycleState.replaceAll('_', ' ').toLowerCase()}` : ''}
                    {q.roundNumber && q.roundNumber > 0
                      ? ` · sent in round ${q.roundNumber}`
                      : ' · not sent to the client yet'}
                  </p>
                )}

                <div className="field-grid">
                  <div className="field">
                    <label htmlFor={`${q.id}-type`} className="field-label">
                      Answer type
                    </label>
                    <select
                      id={`${q.id}-type`}
                      className="input"
                      value={q.answerType}
                      onChange={(e) => changeAnswerType(index, e.target.value as AnswerType)}
                    >
                      {ANSWER_TYPES.map((t) => (
                        <option key={t.value} value={t.value}>
                          {t.label}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="field checkbox-stack">
                    <label className="checkbox-inline">
                      <input
                        type="checkbox"
                        checked={q.approved}
                        onChange={(e) => patch(index, { approved: e.target.checked })}
                      />
                      Approved for the client
                    </label>
                    <label className="checkbox-inline">
                      <input
                        type="checkbox"
                        checked={q.allowNotDecided}
                        onChange={(e) => patch(index, { allowNotDecided: e.target.checked })}
                      />
                      Allow “Not decided yet”
                    </label>
                  </div>
                </div>

                {isChoiceType(q.answerType) && (
                  <fieldset className="options-editor">
                    <legend>Answer options</legend>
                    {q.options.map((option, optionIndex) => (
                      <div key={optionIndex} className="option-row">
                        <input
                          className="input"
                          aria-label={`Option ${optionIndex + 1}`}
                          placeholder={`Option ${optionIndex + 1}`}
                          value={option}
                          onChange={(e) => updateOption(index, optionIndex, e.target.value)}
                        />
                        <button
                          type="button"
                          className="btn btn-small btn-ghost"
                          onClick={() => removeOption(index, optionIndex)}
                        >
                          Remove option {optionIndex + 1}
                        </button>
                      </div>
                    ))}
                    {q.options.length < MAX_OPTIONS && (
                      <button type="button" className="btn btn-small btn-ghost" onClick={() => addOption(index)}>
                        Add option
                      </button>
                    )}
                    <label className="checkbox-inline">
                      <input
                        type="checkbox"
                        checked={q.allowOther}
                        onChange={(e) => patch(index, { allowOther: e.target.checked })}
                      />
                      Allow an “Other” answer
                    </label>
                  </fieldset>
                )}

                <div className="question-actions">
                  <button
                    type="button"
                    className="btn btn-small btn-ghost"
                    onClick={() => move(index, -1)}
                    disabled={index === 0}
                  >
                    Move up
                  </button>
                  <button
                    type="button"
                    className="btn btn-small btn-ghost"
                    onClick={() => move(index, 1)}
                    disabled={index === draft.length - 1}
                  >
                    Move down
                  </button>
                  <button
                    type="button"
                    className="btn btn-small btn-danger-ghost"
                    onClick={() => remove(index)}
                  >
                    Remove question
                  </button>
                </div>
              </li>
            );
          })}
        </ol>
      )}

      <div className="form-actions">
        <button type="button" className="btn btn-ghost" onClick={addQuestion} disabled={busy}>
          Add question
        </button>
        <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !dirty}>
          {busy ? 'Saving…' : 'Save questions'}
        </button>
        <button
          type="button"
          className="btn btn-ghost"
          onClick={approveAll}
          disabled={busy || dirty || draft.length === 0}
          title={dirty ? 'Save your changes first' : undefined}
        >
          Mark all as approved
        </button>
      </div>
    </section>
  );
}
