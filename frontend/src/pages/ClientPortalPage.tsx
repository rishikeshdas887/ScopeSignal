import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ApiError,
  getClientPortal,
  saveClientDraft,
  submitClientAnswers,
  submitClientFeedback,
} from '../api/client';
import type { ClientBrief, ClientPortalView, ClientQuestion, ClientRoundView } from '../api/types';

interface ClientPortalPageProps {
  token: string;
  navigate: (to: string) => void;
}

function StarInput(props: {
  id: string;
  label: string;
  value: number;
  onChange: (value: number) => void;
}) {
  const { id, label, value, onChange } = props;
  return (
    <div className="rating-row">
      <span id={id} className="rating-label">
        {label}
      </span>
      <div role="radiogroup" aria-labelledby={id} className="star-group">
        {[1, 2, 3, 4, 5].map((n) => (
          <button
            key={n}
            type="button"
            role="radio"
            aria-checked={value === n}
            aria-label={`${n} out of 5`}
            className={`star-btn ${value >= n ? 'star-active' : ''}`}
            onClick={() => onChange(n)}
          >
            <span aria-hidden="true">★</span>
          </button>
        ))}
      </div>
      <span className="rating-value">{value > 0 ? `${value} / 5` : 'Not rated'}</span>
    </div>
  );
}

function BriefSection({ title, items }: { title: string; items: string[] }) {
  if (items.length === 0) {
    return null;
  }
  return (
    <div className="brief-block">
      <h4>{title}</h4>
      <ul>
        {items.map((item, i) => (
          <li key={`${i}-${item}`}>{item}</li>
        ))}
      </ul>
    </div>
  );
}

function ClientBriefView({ brief }: { brief: ClientBrief }) {
  return (
    <section className="card portal-brief" aria-labelledby="published-brief-heading">
      <span className="eyebrow">Published final scope</span>
      <h2 id="published-brief-heading">{brief.projectTitle}</h2>
      {brief.objective && brief.objective !== 'To be confirmed' && (
        <p className="brief-objective">{brief.objective}</p>
      )}
      <div className="brief-grid">
        <BriefSection title="Deliverables" items={brief.deliverables} />
        <BriefSection title="Features" items={brief.features} />
        <BriefSection title="Constraints" items={brief.constraints} />
        <BriefSection title="Dates and milestones" items={brief.datesAndMilestones} />
        <BriefSection title="Your responsibilities" items={brief.clientResponsibilities} />
        <BriefSection title="Our responsibilities" items={brief.developerResponsibilities} />
        <BriefSection title="Acceptance criteria" items={brief.acceptanceCriteria} />
        <BriefSection title="Items to be confirmed" items={brief.toBeConfirmed} />
      </div>
      {brief.unresolvedDecisions.length > 0 && (
        <div className="brief-unresolved">
          <h3>Still open</h3>
          <p className="panel-hint">
            We do not claim that every item is resolved. These points still need a decision:
          </p>
          <ul>
            {brief.unresolvedDecisions.map((item, i) => (
              <li key={`${i}-${item}`}>{item}</li>
            ))}
          </ul>
        </div>
      )}
      <p className="privacy-note">{brief.disclaimer}</p>
    </section>
  );
}

const FALLBACK_ERROR = 'Could not open this invitation link.';
const DRAFT_DEBOUNCE_MS = 700;
const ROUND_STATUS_LABEL: Record<ClientRoundView['status'], string> = {
  OPEN: 'Open now',
  ANSWERED: 'Answers received',
  CLOSED: 'Closed',
};

interface DraftState {
  answers: Record<string, string>;
  multi: Record<string, string[]>;
  otherText: Record<string, string>;
}

function containsOption(answer: string, option: string): boolean {
  const a = answer.toLowerCase().replace(/\s+/g, ' ');
  const o = option.toLowerCase().replace(/\s+/g, ' ').trim();
  if (!o) return false;
  const escaped = o.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return new RegExp(`(^|[^a-z0-9])${escaped}($|[^a-z0-9])`).test(a);
}

/** Rebuilds the form controls from server-saved answer text. */
function restoreDraft(questions: ClientQuestion[], saved: Record<string, string>): DraftState {
  const answers: Record<string, string> = {};
  const multi: Record<string, string[]> = {};
  const otherText: Record<string, string> = {};
  for (const q of questions) {
    const raw = saved[q.id];
    if (!raw) continue;
    if (q.answerType === 'MULTI_CHOICE') {
      const selected = q.options.filter((option) => containsOption(raw, option));
      if (q.allowNotDecided && containsOption(raw, 'Not decided yet')) {
        selected.push('Not decided yet');
      }
      multi[q.id] = selected.length > 0 ? selected : [raw];
    } else if (q.answerType === 'SINGLE_CHOICE' || q.answerType === 'YES_NO') {
      const options = q.answerType === 'YES_NO' ? ['Yes', 'No'] : q.options;
      const match = options.find((option) => option.toLowerCase() === raw.toLowerCase() || containsOption(raw, option));
      if (match) {
        answers[q.id] = match;
      } else if (q.allowOther) {
        answers[q.id] = '__other__';
        otherText[q.id] = raw;
      } else {
        answers[q.id] = raw;
      }
    } else {
      answers[q.id] = raw;
    }
  }
  return { answers, multi, otherText };
}

function errorCopy(code: string | null): { heading: string; hint: string } {
  if (code === 'INVITATION_EXPIRED') {
    return {
      heading: 'This invitation has expired',
      hint: 'Ask your freelancer to send a new invitation link.',
    };
  }
  if (code === 'INVITATION_REVOKED') {
    return {
      heading: 'This invitation was revoked',
      hint: 'The project team closed this link. Ask your freelancer for a new invitation.',
    };
  }
  return {
    heading: 'This invitation cannot be opened',
    hint: 'Check that you pasted the full link, or ask your freelancer for a new invitation.',
  };
}

export default function ClientPortalPage({ token, navigate }: ClientPortalPageProps) {
  const [view, setView] = useState<ClientPortalView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [errorCode, setErrorCode] = useState<string | null>(null);

  const [answers, setAnswers] = useState<Record<string, string>>({});
  const [multi, setMulti] = useState<Record<string, string[]>>({});
  const [otherText, setOtherText] = useState<Record<string, string>>({});
  const [answerError, setAnswerError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [ack, setAck] = useState<string | null>(null);
  const [draftRestored, setDraftRestored] = useState(false);
  const [saveState, setSaveState] = useState<'idle' | 'saving' | 'saved' | 'failed'>('idle');
  const [saveMessage, setSaveMessage] = useState<string | null>(null);
  const [reloadRequired, setReloadRequired] = useState(false);

  const draftVersionRef = useRef(0);
  const lastSavedRef = useRef('[]');
  const skipSaveRef = useRef(false);
  const savingRef = useRef(false);
  const blockedRef = useRef(false);
  const saveTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pendingRef = useRef<{
    payload: { questionId: string; answerText: string }[];
    serialized: string;
    round: number;
  } | null>(null);

  const [ratings, setRatings] = useState({ clarity: 0, usefulness: 0, accuracy: 0, overall: 0 });
  const [comment, setComment] = useState('');
  const [consent, setConsent] = useState(false);
  const [feedbackError, setFeedbackError] = useState<string | null>(null);
  const [feedbackBusy, setFeedbackBusy] = useState(false);
  const [feedbackAck, setFeedbackAck] = useState<string | null>(null);
  const [feedbackDone, setFeedbackDone] = useState(false);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    setErrorCode(null);
    setAnswerError(null);
    setAck(null);
    setFeedbackAck(null);
    getClientPortal(token)
      .then((data) => {
        if (!active) return;
        const ordered = data.questions.slice().sort((a, b) => a.order - b.order);
        const restored = restoreDraft(ordered, data.draftAnswers ?? {});
        setAnswers(restored.answers);
        setMulti(restored.multi);
        setOtherText(restored.otherText);
        draftVersionRef.current = data.draftVersion ?? 0;
        setDraftRestored(Boolean(data.draftRestored));
        setSaveState('idle');
        setSaveMessage(null);
        setReloadRequired(false);
        blockedRef.current = false;
        pendingRef.current = null;
        const restoredPayload = ordered
          .map((q) => ({ questionId: q.id, answerText: (data.draftAnswers ?? {})[q.id] ?? '' }))
          .filter((a) => a.answerText.length > 0);
        lastSavedRef.current = JSON.stringify(restoredPayload);
        skipSaveRef.current = true;
        setView(data);
        setFeedbackDone(data.feedbackSubmitted);
      })
      .catch((e) => {
        if (active) {
          setError(e instanceof ApiError ? e.message : FALLBACK_ERROR);
          setErrorCode(e instanceof ApiError ? e.code : null);
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [token]);

  const questions = useMemo<ClientQuestion[]>(
    () => (view ? view.questions.slice().sort((a, b) => a.order - b.order) : []),
    [view],
  );

  function finalAnswer(q: ClientQuestion): string {
    const raw = answers[q.id] ?? '';
    if (q.answerType === 'MULTI_CHOICE') {
      const selected = multi[q.id] ?? [];
      const parts = selected.filter((s) => s !== '__other__');
      if (selected.includes('__other__')) {
        const other = (otherText[q.id] ?? '').trim();
        if (other) parts.push(other);
      }
      return parts.join(', ').trim();
    }
    if (raw === '__other__') {
      return (otherText[q.id] ?? '').trim();
    }
    return raw.trim();
  }

  const answeredCount = questions.filter((q) => finalAnswer(q).length > 0).length;

  function currentPayload(): { questionId: string; answerText: string }[] {
    return questions
      .map((q) => ({ questionId: q.id, answerText: finalAnswer(q) }))
      .filter((a) => a.answerText.length > 0);
  }

  async function persistDraft(
    payload: { questionId: string; answerText: string }[],
    serialized: string,
    roundNumber: number,
  ) {
    if (savingRef.current) {
      pendingRef.current = { payload, serialized, round: roundNumber };
      return;
    }
    savingRef.current = true;
    setSaveState('saving');
    setSaveMessage(null);
    try {
      const result = await saveClientDraft(token, {
        roundNumber,
        answers: payload,
        draftVersion: draftVersionRef.current,
      });
      if (result && typeof result.version === 'number') {
        draftVersionRef.current = result.version;
      }
      lastSavedRef.current = serialized;
      blockedRef.current = false;
      setReloadRequired(false);
      setDraftRestored(false);
      setSaveState('saved');
      setSaveMessage(null);
    } catch (e) {
      const apiError = e instanceof ApiError ? e : null;
      const blocked =
        apiError?.code === 'DRAFT_CONFLICT' ||
        apiError?.code === 'ROUND_CHANGED' ||
        apiError?.code === 'INVITATION_COMPLETED' ||
        apiError?.code === 'INVITATION_EXPIRED' ||
        apiError?.code === 'INVITATION_REVOKED';
      if (blocked) {
        blockedRef.current = true;
        pendingRef.current = null;
        setReloadRequired(true);
        setSaveState('failed');
        setSaveMessage(apiError?.message ?? 'This round changed. Reload the page to continue.');
      } else {
        setSaveState('failed');
        setSaveMessage('Could not save your draft. Check your connection and try again.');
      }
    } finally {
      savingRef.current = false;
      const pending = pendingRef.current;
      pendingRef.current = null;
      if (pending && !blockedRef.current && pending.serialized !== lastSavedRef.current) {
        setTimeout(() => void persistDraft(pending.payload, pending.serialized, pending.round), 0);
      }
    }
  }

  useEffect(() => {
    if (loading || !view || view.alreadyResponded || questions.length === 0) {
      return;
    }
    const payload = currentPayload();
    const serialized = JSON.stringify(payload);
    if (skipSaveRef.current) {
      skipSaveRef.current = false;
      lastSavedRef.current = serialized;
      return;
    }
    if (serialized === lastSavedRef.current || blockedRef.current) {
      return;
    }
    setSaveState('saving');
    setDraftRestored(false);
    setSaveMessage(null);
    if (saveTimerRef.current) {
      clearTimeout(saveTimerRef.current);
    }
    const roundNumber = view.currentRound ?? 1;
    saveTimerRef.current = setTimeout(() => {
      void persistDraft(payload, serialized, roundNumber);
    }, DRAFT_DEBOUNCE_MS);
    return () => {
      if (saveTimerRef.current) {
        clearTimeout(saveTimerRef.current);
      }
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [loading, view, questions, answers, multi, otherText]);

  useEffect(() => {
    function onOnline() {
      if (view && !view.alreadyResponded && saveState === 'failed' && !reloadRequired && !blockedRef.current) {
        const payload = currentPayload();
        void persistDraft(payload, JSON.stringify(payload), view.currentRound ?? 1);
      }
    }
    window.addEventListener('online', onOnline);
    return () => window.removeEventListener('online', onOnline);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [view, answers, multi, otherText, saveState, reloadRequired]);

  useEffect(() => {
    function onPageHide() {
      if (!view || view.alreadyResponded || blockedRef.current || questions.length === 0) {
        return;
      }
      const payload = currentPayload();
      const serialized = JSON.stringify(payload);
      if (serialized === lastSavedRef.current) {
        return;
      }
      void saveClientDraft(
        token,
        { roundNumber: view.currentRound ?? 1, answers: payload, draftVersion: draftVersionRef.current },
        true,
      ).catch(() => {
        // The normal retry path handles a failed save when the client returns.
      });
    }
    window.addEventListener('pagehide', onPageHide);
    return () => window.removeEventListener('pagehide', onPageHide);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token, view, questions, answers, multi, otherText]);

  function toggleMulti(qid: string, option: string) {
    setAnswerError(null);
    setMulti((prev) => {
      const current = prev[qid] ?? [];
      return {
        ...prev,
        [qid]: current.includes(option) ? current.filter((v) => v !== option) : [...current, option],
      };
    });
  }

  function retrySave() {
    if (!view) return;
    blockedRef.current = false;
    const payload = currentPayload();
    void persistDraft(payload, JSON.stringify(payload), view.currentRound ?? 1);
  }

  async function sendAnswers() {
    if (submitting) return;
    const payload = currentPayload();
    if (payload.length === 0) {
      setAnswerError('Answer at least one question before you submit.');
      return;
    }
    if (payload.some((a) => a.answerText.length > 2000)) {
      setAnswerError('An answer is too long. The limit is 2000 characters.');
      return;
    }
    setSubmitting(true);
    setAnswerError(null);
    try {
      const roundNumber = view?.currentRound ?? 1;
      const result = await submitClientAnswers(
        token,
        payload,
        view?.currentRound === undefined ? undefined : roundNumber,
      );
      if (saveTimerRef.current) {
        clearTimeout(saveTimerRef.current);
      }
      blockedRef.current = true;
      lastSavedRef.current = JSON.stringify(payload);
      setAck(result.message);
      setSaveState('idle');
      setSaveMessage(null);
      setDraftRestored(false);
      setView((prev) => {
        if (!prev) return prev;
        const answerMap = Object.fromEntries(payload.map((a) => [a.questionId, a.answerText]));
        const rounds = prev.rounds?.map((round) =>
          round.roundNumber === roundNumber
            ? {
                ...round,
                status: 'ANSWERED' as const,
                answers: answerMap,
                answeredCount: payload.length,
                submittedAt: result.submittedAt ?? new Date().toISOString(),
              }
            : round,
        );
        return {
          ...prev,
          alreadyResponded: true,
          status: 'COMPLETED' as const,
          draftAnswers: {},
          draftVersion: 0,
          answeredCount: payload.length,
          rounds,
        };
      });
    } catch (e) {
      if (e instanceof ApiError && (e.code === 'INVITATION_EXPIRED' || e.code === 'INVITATION_REVOKED')) {
        setView(null);
        setError(e.message);
        setErrorCode(e.code);
        return;
      }
      if (e instanceof ApiError && e.code === 'INVITATION_COMPLETED') {
        setAck('The answers for this round were already submitted.');
        setView((prev) => (prev ? { ...prev, alreadyResponded: true, status: 'COMPLETED' } : prev));
        return;
      }
      setAnswerError(e instanceof ApiError ? e.message : 'Could not send your answers. Please try again.');
    } finally {
      setSubmitting(false);
    }
  }

  async function sendFeedback() {
    if (feedbackBusy) return;
    if (!ratings.clarity || !ratings.usefulness || !ratings.accuracy || !ratings.overall) {
      setFeedbackError('Choose a star rating for each question.');
      return;
    }
    setFeedbackBusy(true);
    setFeedbackError(null);
    try {
      const trimmed = comment.trim();
      const result = await submitClientFeedback(token, {
        ...ratings,
        comment: trimmed.length > 0 ? trimmed : undefined,
        consentPublic: consent && trimmed.length > 0,
      });
      setFeedbackAck(result.message);
      setFeedbackDone(true);
    } catch (e) {
      setFeedbackError(e instanceof ApiError ? e.message : 'Could not send your feedback. Please try again.');
    } finally {
      setFeedbackBusy(false);
    }
  }

  if (loading) {
    return (
      <main className="page client-page">
        <p role="status" aria-live="polite" className="loading-note">
          Opening your invitation…
        </p>
      </main>
    );
  }

  if (error || !view) {
    const copy = errorCopy(errorCode);
    return (
      <main className="page client-page">
        <section className="card portal-intro">
          <span className="eyebrow">Client portal</span>
          <h1>{copy.heading}</h1>
          <p role="alert" className="alert alert-danger">
            {error ?? FALLBACK_ERROR}
          </p>
          <p className="panel-hint">{copy.hint}</p>
          <div className="form-actions">
            <button type="button" className="btn btn-primary" onClick={() => navigate('/client')}>
              Open another invitation
            </button>
          </div>
        </section>
      </main>
    );
  }

  const showFeedbackForm = view.feedbackRequested && !feedbackDone && !view.feedbackSubmitted;
  const showQuestions = !view.alreadyResponded && questions.length > 0;

  return (
    <main className="page client-page">
      <section className="card portal-intro">
        <span className="eyebrow">Client portal · no account needed</span>
        <h1>{view.projectTitle}</h1>
        <p className="lede">{view.introduction}</p>
        <p className="privacy-note">{view.privacyNotice}</p>
        <p className="field-help">
          This link expires on {new Date(view.expiresAt).toLocaleDateString()}. Answer only what you can.
        </p>
      </section>

      {view.rounds && view.rounds.length > 0 && (
        <section className="card portal-rounds" aria-labelledby="rounds-heading">
          <span className="eyebrow">Invitation progress</span>
          <h2 id="rounds-heading">Rounds for this invitation</h2>
          <ol className="round-timeline">
            {view.rounds
              .slice()
              .sort((a, b) => a.roundNumber - b.roundNumber)
              .map((round) => (
                <li key={round.roundNumber} className={`round-item round-${round.status.toLowerCase()}`}>
                  <div className="round-item-head">
                    <strong>Round {round.roundNumber}</strong>
                    <span
                      className={`status-chip status-${
                        round.status === 'ANSWERED'
                          ? 'completed'
                          : round.status === 'OPEN'
                            ? 'active'
                            : 'expired'
                      }`}
                    >
                      {ROUND_STATUS_LABEL[round.status]}
                    </span>
                    <span className="field-help">
                      {round.answeredCount} of {round.questionCount} answered
                    </span>
                  </div>
                  {round.status !== 'OPEN' &&
                    round.questions.some((q) => round.answers[q.id]) && (
                      <details className="round-answers">
                        <summary>View your answers from round {round.roundNumber}</summary>
                        <ul>
                          {round.questions
                            .filter((q) => round.answers[q.id])
                            .map((q) => (
                              <li key={q.id}>
                                <strong>{q.text}</strong>
                                <span>{round.answers[q.id]}</span>
                              </li>
                            ))}
                        </ul>
                      </details>
                    )}
                </li>
              ))}
          </ol>
        </section>
      )}

      {ack && (
        <p role="status" aria-live="polite" className="alert alert-success">
          {ack}
        </p>
      )}

      {view.alreadyResponded && !ack && (
        <p role="status" className="alert alert-info">
          Your answers were sent to the project team. They will review them before the scope changes.
        </p>
      )}

      {showQuestions && (
        <section aria-labelledby="questions-heading">
          <div className="portal-progress">
            <div className="card-head">
              <h2 id="questions-heading">
                Clarification questions · round {view.currentRound ?? 1}
                {view.totalRounds && view.totalRounds > 1 ? ` of ${view.totalRounds}` : ''}
              </h2>
              <span className="field-help">
                {answeredCount} of {questions.length} answered
              </span>
            </div>
            <div
              className="progress-track"
              role="progressbar"
              aria-label="Questions answered"
              aria-valuemin={0}
              aria-valuemax={questions.length}
              aria-valuenow={answeredCount}
            >
              <span
                className="progress-fill"
                style={{ width: `${questions.length === 0 ? 0 : (answeredCount / questions.length) * 100}%` }}
              />
            </div>
            <div className="draft-status-row">
              {saveState === 'saving' && (
                <span role="status" aria-live="polite" className="draft-status draft-saving">
                  Saving draft…
                </span>
              )}
              {saveState === 'saved' && (
                <span role="status" aria-live="polite" className="draft-status draft-saved">
                  Saved on server
                </span>
              )}
              {saveState === 'failed' && (
                <span role="status" aria-live="polite" className="draft-status draft-failed">
                  Save failed
                </span>
              )}
              {saveState === 'idle' && draftRestored && (
                <span role="status" aria-live="polite" className="draft-status draft-saved">
                  Draft restored from server
                </span>
              )}
              {saveMessage && (
                <div role="alert" className="alert alert-danger draft-alert">
                  <span>{saveMessage}</span>{' '}
                  {reloadRequired ? (
                    <button type="button" className="btn btn-small" onClick={() => window.location.reload()}>
                      Reload invitation
                    </button>
                  ) : (
                    <button type="button" className="btn btn-small" onClick={retrySave}>
                      Retry save
                    </button>
                  )}
                </div>
              )}
            </div>
          </div>

          <ol className="portal-questions">
            {questions.map((q, index) => {
              const qLabelId = `portal-q-${q.id}`;
              const isChoice = q.answerType === 'SINGLE_CHOICE' || q.answerType === 'YES_NO';
              const isMulti = q.answerType === 'MULTI_CHOICE';
              const options = q.answerType === 'YES_NO' ? ['Yes', 'No'] : q.options;
              const current = answers[q.id] ?? '';
              return (
                <li key={q.id} className="card portal-question">
                  <div className="question-top">
                    <span className="question-number">Question {index + 1}</span>
                    <span className={`badge badge-${q.priority.toLowerCase()}`}>{q.priority} priority</span>
                  </div>
                  <p id={qLabelId} className="portal-question-text">
                    {q.text}
                  </p>
                  {q.whyAsked && <p className="answer-note">Why we ask: {q.whyAsked}</p>}

                  {isChoice && (
                    <div role="radiogroup" aria-labelledby={qLabelId} className="choice-list">
                      {options.map((option) => (
                        <label key={option} className="choice-option">
                          <input
                            type="radio"
                            name={`q-${q.id}`}
                            value={option}
                            checked={current === option}
                            onChange={() => {
                              setAnswerError(null);
                              setAnswers((prev) => ({ ...prev, [q.id]: option }));
                            }}
                          />
                          <span>{option}</span>
                        </label>
                      ))}
                      {q.allowNotDecided && (
                        <label className="choice-option">
                          <input
                            type="radio"
                            name={`q-${q.id}`}
                            value="Not decided yet"
                            checked={current === 'Not decided yet'}
                            onChange={() => {
                              setAnswerError(null);
                              setAnswers((prev) => ({ ...prev, [q.id]: 'Not decided yet' }));
                            }}
                          />
                          <span>Not decided yet</span>
                        </label>
                      )}
                      {q.allowOther && (
                        <label className="choice-option">
                          <input
                            type="radio"
                            name={`q-${q.id}`}
                            value="__other__"
                            checked={current === '__other__'}
                            onChange={() => {
                              setAnswerError(null);
                              setAnswers((prev) => ({ ...prev, [q.id]: '__other__' }));
                            }}
                          />
                          <span>Other</span>
                        </label>
                      )}
                      {q.allowOther && current === '__other__' && (
                        <input
                          type="text"
                          className="input"
                          aria-label={`Other answer for question ${index + 1}`}
                          placeholder="Write your answer"
                          maxLength={2000}
                          value={otherText[q.id] ?? ''}
                          onChange={(e) => {
                            setAnswerError(null);
                            setOtherText((prev) => ({ ...prev, [q.id]: e.target.value }));
                          }}
                        />
                      )}
                    </div>
                  )}

                  {isMulti && (
                    <div className="choice-list">
                      {options.map((option) => (
                        <label key={option} className="choice-option">
                          <input
                            type="checkbox"
                            checked={(multi[q.id] ?? []).includes(option)}
                            onChange={() => toggleMulti(q.id, option)}
                          />
                          <span>{option}</span>
                        </label>
                      ))}
                      {q.allowNotDecided && (
                        <label className="choice-option">
                          <input
                            type="checkbox"
                            checked={(multi[q.id] ?? []).includes('Not decided yet')}
                            onChange={() => toggleMulti(q.id, 'Not decided yet')}
                          />
                          <span>Not decided yet</span>
                        </label>
                      )}
                      {q.allowOther && (
                        <label className="choice-option">
                          <input
                            type="checkbox"
                            checked={(multi[q.id] ?? []).includes('__other__')}
                            onChange={() => toggleMulti(q.id, '__other__')}
                          />
                          <span>Other</span>
                        </label>
                      )}
                      {q.allowOther && (multi[q.id] ?? []).includes('__other__') && (
                        <input
                          type="text"
                          className="input"
                          aria-label={`Other answer for question ${index + 1}`}
                          placeholder="Write your answer"
                          maxLength={2000}
                          value={otherText[q.id] ?? ''}
                          onChange={(e) => {
                            setAnswerError(null);
                            setOtherText((prev) => ({ ...prev, [q.id]: e.target.value }));
                          }}
                        />
                      )}
                    </div>
                  )}

                  {!isChoice && !isMulti && (
                    <>
                      <label htmlFor={`input-${q.id}`} className="sr-only">
                        Answer for question {index + 1}
                      </label>
                      {q.answerType === 'FREE_TEXT' ? (
                        <textarea
                          id={`input-${q.id}`}
                          className="input"
                          rows={3}
                          maxLength={2000}
                          placeholder="Write your answer"
                          value={current}
                          onChange={(e) => {
                            setAnswerError(null);
                            setAnswers((prev) => ({ ...prev, [q.id]: e.target.value }));
                          }}
                        />
                      ) : (
                        <input
                          id={`input-${q.id}`}
                          type="text"
                          className="input"
                          maxLength={2000}
                          placeholder={
                            q.answerType === 'DATE'
                              ? 'For example: 15 March 2027'
                              : q.answerType === 'NUMBER'
                                ? 'Enter a number'
                                : 'Write your answer'
                          }
                          value={current}
                          onChange={(e) => {
                            setAnswerError(null);
                            setAnswers((prev) => ({ ...prev, [q.id]: e.target.value }));
                          }}
                        />
                      )}
                    </>
                  )}
                </li>
              );
            })}
          </ol>

          {answerError && (
            <p role="alert" className="alert alert-danger">
              {answerError}
            </p>
          )}

          <div className="form-actions">
            <button type="button" className="btn btn-primary" onClick={sendAnswers} disabled={submitting}>
              {submitting ? 'Sending…' : 'Send answers'}
            </button>
            <span className="field-help">
              Your answers save automatically on the server as a draft. You can close this page and reopen the
              same link on another browser or device to continue. You can send one response per round.
            </span>
          </div>
        </section>
      )}

      {view.brief && <ClientBriefView brief={view.brief} />}

      {showFeedbackForm && (
        <section className="card portal-feedback" aria-labelledby="feedback-heading">
          <span className="eyebrow">Optional review</span>
          <h2 id="feedback-heading">Leave a review</h2>
          <p className="panel-hint">
            This form is optional and anonymous. We do not ask for your name, email, phone number or company.
            Your ratings help improve ScopeSignal. If you tick the consent box below, your comment can appear
            in the client reviews section.
          </p>

          <StarInput
            id="rate-clarity"
            label="How much clearer are the project requirements now?"
            value={ratings.clarity}
            onChange={(v) => setRatings((r) => ({ ...r, clarity: v }))}
          />
          <StarInput
            id="rate-usefulness"
            label="Were the clarification questions relevant and useful?"
            value={ratings.usefulness}
            onChange={(v) => setRatings((r) => ({ ...r, usefulness: v }))}
          />
          <StarInput
            id="rate-accuracy"
            label="Does the resulting brief reflect the expectations discussed?"
            value={ratings.accuracy}
            onChange={(v) => setRatings((r) => ({ ...r, accuracy: v }))}
          />
          <StarInput
            id="rate-overall"
            label="How satisfied are you with the overall ScopeSignal experience?"
            value={ratings.overall}
            onChange={(v) => setRatings((r) => ({ ...r, overall: v }))}
          />

          <div className="field">
            <label htmlFor="feedback-comment" className="field-label">
              Optional comment
            </label>
            <textarea
              id="feedback-comment"
              className="input"
              rows={3}
              maxLength={1000}
              value={comment}
              onChange={(e) => setComment(e.target.value)}
              placeholder="Tell us what helped or what could be better."
            />
          </div>
          <label className="checkbox-inline">
            <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} />
            <span>
              I agree that my anonymous comment may be shown publicly in the client reviews section. My
              ratings are still counted if I leave this unchecked.
            </span>
          </label>
          <p className="privacy-note">
            Privacy: your feedback is not linked to your identity. This link can submit feedback only once.
          </p>

          {feedbackError && (
            <p role="alert" className="alert alert-danger">
              {feedbackError}
            </p>
          )}

          <div className="form-actions">
            <button type="button" className="btn btn-primary" onClick={sendFeedback} disabled={feedbackBusy}>
              {feedbackBusy ? 'Sending…' : 'Send feedback'}
            </button>
            <span className="field-help">You can skip this step.</span>
          </div>
        </section>
      )}

      {feedbackAck && (
        <p role="status" aria-live="polite" className="alert alert-success">
          {feedbackAck}
        </p>
      )}
      {view.feedbackRequested && feedbackDone && !feedbackAck && (
        <p role="status" className="alert alert-info">
          Thank you. Your feedback was received.
        </p>
      )}
      {(feedbackAck || (view.feedbackRequested && feedbackDone)) && (
        <div className="form-actions portal-reviews-actions">
          <button type="button" className="btn btn-small" onClick={() => navigate('/reviews')}>
            Read client reviews <span aria-hidden="true">→</span>
          </button>
        </div>
      )}
    </main>
  );
}
