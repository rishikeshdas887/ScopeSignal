import { useEffect, useMemo, useState } from 'react';
import {
  ApiError,
  getClientPortal,
  submitClientAnswers,
  submitClientFeedback,
} from '../api/client';
import type { ClientBrief, ClientPortalView, ClientQuestion } from '../api/types';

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
const DRAFT_PREFIX = 'scopesignal.clientDraft.';

interface PortalDraft {
  answers: Record<string, string>;
  multi: Record<string, string[]>;
  otherText: Record<string, string>;
}

/** Restores answers saved in this browser tab before the client submits. */
function loadDraft(token: string): PortalDraft {
  try {
    const raw = sessionStorage.getItem(DRAFT_PREFIX + token);
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<PortalDraft>;
      return {
        answers: parsed.answers && typeof parsed.answers === 'object' ? parsed.answers : {},
        multi: parsed.multi && typeof parsed.multi === 'object' ? parsed.multi : {},
        otherText: parsed.otherText && typeof parsed.otherText === 'object' ? parsed.otherText : {},
      };
    }
  } catch {
    // Keep the form usable when storage is blocked or the saved draft is corrupt.
  }
  return { answers: {}, multi: {}, otherText: {} };
}

function clearDraft(token: string): void {
  try {
    sessionStorage.removeItem(DRAFT_PREFIX + token);
  } catch {
    // Nothing to clear when storage is blocked.
  }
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

  const [answers, setAnswers] = useState<Record<string, string>>(() => loadDraft(token).answers);
  const [multi, setMulti] = useState<Record<string, string[]>>(() => loadDraft(token).multi);
  const [otherText, setOtherText] = useState<Record<string, string>>(() => loadDraft(token).otherText);
  const [answerError, setAnswerError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [ack, setAck] = useState<string | null>(null);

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
    getClientPortal(token)
      .then((data) => {
        if (active) {
          setView(data);
          setFeedbackDone(data.feedbackSubmitted);
        }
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

  useEffect(() => {
    if (loading || !view || view.alreadyResponded) {
      return;
    }
    try {
      sessionStorage.setItem(
        DRAFT_PREFIX + token,
        JSON.stringify({ answers, multi, otherText } satisfies PortalDraft),
      );
    } catch {
      // Draft saving is a convenience; submission still works without storage.
    }
  }, [loading, view, token, answers, multi, otherText]);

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

  async function sendAnswers() {
    if (submitting) return;
    const payload = questions
      .map((q) => ({ questionId: q.id, answerText: finalAnswer(q) }))
      .filter((a) => a.answerText.length > 0);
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
      const result = await submitClientAnswers(token, payload);
      clearDraft(token);
      setAck(result.message);
      setView((prev) => (prev ? { ...prev, alreadyResponded: true, status: 'COMPLETED' } : prev));
    } catch (e) {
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
              <h2 id="questions-heading">Clarification questions</h2>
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
              Your answers are saved as a draft in this browser tab until you send them. You can send one
              response with this link.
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
