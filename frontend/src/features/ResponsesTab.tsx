import { useEffect, useState } from 'react';
import { ApiError, addClientResponse, updateResponseAnswer } from '../api/client';
import type {
  AnswerReview,
  ClientResponse,
  ResponseAnswer,
  ResponseAnswerInput,
  ResponseAnswerState,
  SessionView,
} from '../api/types';

const MAX_RESPONSE = 20000;

const STATE_META: Record<ResponseAnswerState, { label: string; symbol: string; modifier: string }> = {
  FULLY_ANSWERED: { label: 'Fully answered', symbol: '✓', modifier: 'fully' },
  PARTIALLY_ANSWERED: { label: 'Partially answered', symbol: '½', modifier: 'partial' },
  AMBIGUOUS: { label: 'Ambiguous', symbol: '?', modifier: 'ambiguous' },
  CONFLICTING: { label: 'Conflicting', symbol: '!', modifier: 'conflicting' },
  UNANSWERED: { label: 'Unanswered', symbol: '○', modifier: 'unanswered' },
};

const STATE_ORDER: ResponseAnswerState[] = [
  'FULLY_ANSWERED',
  'PARTIALLY_ANSWERED',
  'AMBIGUOUS',
  'CONFLICTING',
  'UNANSWERED',
];

const DECISION_LABEL: Record<string, string> = {
  DRAFT: 'Draft review',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  CLARIFICATION_REQUESTED: 'Clarification requested',
  SETTLED: 'Settled',
};

type ReviewAction = 'APPROVE' | 'REJECT' | 'REQUEST_CLARIFICATION' | 'SETTLE';

interface AnswerCardProps {
  sessionId: string;
  responseId: string;
  answer: ResponseAnswer;
  engine: string;
  onSaved: (responses: ClientResponse[]) => void;
}

function AnswerCard({ sessionId, responseId, answer, engine, onSaved }: AnswerCardProps) {
  const [state, setState] = useState<ResponseAnswerState>(answer.state);
  const [answerText, setAnswerText] = useState(answer.answerText);
  const [interpretation, setInterpretation] = useState(answer.interpretation);
  const [applyToScope, setApplyToScope] = useState(Boolean(answer.appliedRequirementId));
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    setState(answer.state);
    setAnswerText(answer.answerText);
    setInterpretation(answer.interpretation);
    setApplyToScope(Boolean(answer.appliedRequirementId));
  }, [answer]);

  const dirty =
    state !== answer.state ||
    answerText !== answer.answerText ||
    interpretation !== answer.interpretation ||
    applyToScope !== Boolean(answer.appliedRequirementId);

  const meta = STATE_META[answer.state];
  const aiAssisted = engine.startsWith('ai-') || engine.startsWith('ai+');

  function changeState(next: ResponseAnswerState) {
    setState(next);
    if (next === 'UNANSWERED') {
      setApplyToScope(false);
    }
    setNotice(null);
    setError(null);
  }

  async function save() {
    if (busy) {
      return;
    }
    const cleanInterpretation = interpretation.trim();
    const cleanAnswer = answerText.trim();
    if (cleanInterpretation.length < 3) {
      setError('Add a short interpretation of the answer (at least 3 characters).');
      setNotice(null);
      return;
    }
    if (state !== 'UNANSWERED' && cleanAnswer.length === 0) {
      setError("Add the client's answer text, copied from the client response.");
      setNotice(null);
      return;
    }
    if (state === 'UNANSWERED' && applyToScope) {
      setError('An unanswered question cannot be added to the scope brief.');
      setNotice(null);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const review: AnswerReview = {
        state,
        answerText: state === 'UNANSWERED' ? '' : cleanAnswer,
        interpretation: cleanInterpretation,
        applyToScope,
      };
      const updated = await updateResponseAnswer(sessionId, responseId, answer.id, review);
      onSaved(updated);
      setNotice(
        applyToScope
          ? 'Answer review saved and added to the scope brief.'
          : 'Answer review saved.',
      );
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not save the answer review. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function runAction(action: ReviewAction) {
    if (busy) {
      return;
    }
    const cleanInterpretation = interpretation.trim();
    const cleanAnswer = answerText.trim();
    const cleanReason = reason.trim();
    if (cleanInterpretation.length < 3) {
      setError('Add a short interpretation of the answer (at least 3 characters).');
      setNotice(null);
      return;
    }
    if (state !== 'UNANSWERED' && cleanAnswer.length === 0) {
      setError("Add the client's answer text, copied from the client response.");
      setNotice(null);
      return;
    }
    if (action === 'REJECT' || action === 'REQUEST_CLARIFICATION' || action === 'SETTLE') {
      if (cleanReason.length < 3) {
        setError('Add a reason of at least 3 characters for this decision.');
        setNotice(null);
        return;
      }
    }
    const apply = action === 'REJECT' || action === 'REQUEST_CLARIFICATION' ? false : applyToScope;
    if (state === 'UNANSWERED' && apply) {
      setError('An unanswered question cannot be added to the scope brief.');
      setNotice(null);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const review: AnswerReview = {
        state,
        answerText: state === 'UNANSWERED' ? '' : cleanAnswer,
        interpretation: cleanInterpretation,
        applyToScope: apply,
        action,
        reason: cleanReason.length > 0 ? cleanReason : undefined,
      };
      const updated = await updateResponseAnswer(sessionId, responseId, answer.id, review);
      onSaved(updated);
      setReason('');
      setNotice(
        action === 'REJECT'
          ? 'Answer rejected. It was not added to the scope.'
          : action === 'REQUEST_CLARIFICATION'
            ? 'Clarification requested. A draft follow-up question is ready in Clarifications.'
            : action === 'SETTLE'
              ? 'Answer marked settled with a recorded reason.'
              : apply
                ? 'Answer approved and added to the scope brief.'
                : 'Answer approved.',
      );
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not save the review decision. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <article className="answer-card" aria-labelledby={`${answer.id}-question`}>
      <div className="answer-head">
        <span className={`badge badge-state-${meta.modifier}`}>
          <span aria-hidden="true" className="badge-symbol">
            {meta.symbol}
          </span>
          {meta.label}
        </span>
        {answer.suggestedState !== answer.state && (
          <span className="chip">
            {aiAssisted ? 'AI suggestion' : 'Rule suggestion'}: {STATE_META[answer.suggestedState].label}
          </span>
        )}
        {answer.appliedRequirementId && (
          <span className="chip chip-approved">✓ In scope brief ({answer.appliedRequirementId})</span>
        )}
        <span className="chip">{DECISION_LABEL[answer.decisionState ?? 'DRAFT'] ?? 'Draft review'}</span>
        <span className="req-id">{answer.questionId}</span>
      </div>

      <p id={`${answer.id}-question`} className="answer-question">
        {answer.questionText}
      </p>
      {answer.note && <p className="answer-note">{answer.note}</p>}
      {answer.decisionReason && (
        <p className="answer-note">Decision reason: {answer.decisionReason}</p>
      )}

      <div className="field-grid">
        <div className="field">
          <label htmlFor={`${answer.id}-state`} className="field-label">
            Answer state
          </label>
          <select
            id={`${answer.id}-state`}
            className="input"
            value={state}
            onChange={(e) => changeState(e.target.value as ResponseAnswerState)}
          >
            {STATE_ORDER.map((value) => (
              <option key={value} value={value}>
                {STATE_META[value].label}
              </option>
            ))}
          </select>
        </div>
        <div className="field checkbox-stack">
          <label className="checkbox-inline">
            <input
              type="checkbox"
              checked={applyToScope}
              disabled={state === 'UNANSWERED'}
              onChange={(e) => {
                setApplyToScope(e.target.checked);
                setNotice(null);
                setError(null);
              }}
            />
            Use this answer in the scope brief
          </label>
          <p className="panel-hint">
            Fully answered adds a confirmed item. Other states add an open item.
          </p>
        </div>
      </div>

      <div className="field">
        <label htmlFor={`${answer.id}-answer`} className="field-label">
          Client answer
        </label>
        <textarea
          id={`${answer.id}-answer`}
          className="input"
          rows={2}
          value={answerText}
          disabled={state === 'UNANSWERED'}
          placeholder="No answer yet. Choose a state and copy the client's words to add one."
          onChange={(e) => {
            setAnswerText(e.target.value);
            setNotice(null);
            setError(null);
          }}
        />
      </div>

      <div className="field">
        <label htmlFor={`${answer.id}-interpretation`} className="field-label">
          Interpretation
        </label>
        <textarea
          id={`${answer.id}-interpretation`}
          className="input"
          rows={2}
          value={interpretation}
          onChange={(e) => {
            setInterpretation(e.target.value);
            setNotice(null);
            setError(null);
          }}
        />
      </div>

      <div className="field">
        <label htmlFor={`${answer.id}-reason`} className="field-label">
          Decision reason
        </label>
        <textarea
          id={`${answer.id}-reason`}
          className="input"
          rows={2}
          maxLength={500}
          value={reason}
          placeholder="Required to reject, request clarification or mark settled."
          onChange={(e) => {
            setReason(e.target.value);
            setNotice(null);
            setError(null);
          }}
        />
        <p className="field-help">
          The reason is stored in the decision history. Reject and clarification actions do not add the answer
          to the scope.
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
      {dirty && !error && <p className="dirty-note">You have unsaved changes to this answer.</p>}

      {state !== 'FULLY_ANSWERED' && (
        <p className="field-help">
          Saving this answer creates a draft follow-up question in Clarifications. Approving an unsettled
          answer also creates the draft. You decide whether to approve it before the client sees it.
        </p>
      )}
      <div className="answer-actions">
        <button type="button" className="btn btn-small" onClick={save} disabled={busy || !dirty}>
          {busy ? 'Saving…' : 'Save answer review'}
        </button>
        <button
          type="button"
          className="btn btn-small btn-primary"
          onClick={() => runAction('APPROVE')}
          disabled={busy}
        >
          Approve answer
        </button>
        <button
          type="button"
          className="btn btn-small"
          onClick={() => runAction('REJECT')}
          disabled={busy}
        >
          Reject
        </button>
        <button
          type="button"
          className="btn btn-small"
          onClick={() => runAction('REQUEST_CLARIFICATION')}
          disabled={busy}
        >
          Request clarification
        </button>
        <button
          type="button"
          className="btn btn-small"
          onClick={() => runAction('SETTLE')}
          disabled={busy}
        >
          Mark settled
        </button>
      </div>
    </article>
  );
}

interface ResponsesTabProps {
  session: SessionView;
  onResponsesChange: (responses: ClientResponse[]) => void;
}

export default function ResponsesTab({ session, onResponsesChange }: ResponsesTabProps) {
  const approved = session.analysis.questions.filter((q) => q.approved);
  const responses = session.responses ?? [];

  const [responseText, setResponseText] = useState('');
  const [answerDrafts, setAnswerDrafts] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function reconcile() {
    if (busy) {
      return;
    }
    const text = responseText.trim();
    if (approved.length === 0) {
      setError('Approve at least one question first. The client can only answer questions you approved.');
      setNotice(null);
      return;
    }
    if (!text) {
      setError('Paste the client response before reconciling.');
      setNotice(null);
      return;
    }
    if (text.length > MAX_RESPONSE) {
      setError('The response is too long. The limit is 20,000 characters.');
      setNotice(null);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      // Explicit mapping by stable question id. Only filled answers are sent.
      const mapped: ResponseAnswerInput[] = approved
        .map((q) => ({ questionId: q.id, answerText: (answerDrafts[q.id] ?? '').trim() }))
        .filter((a) => a.answerText.length > 0);
      const updated = await addClientResponse(session.sessionId, text, mapped);
      onResponsesChange(updated);
      setResponseText('');
      setAnswerDrafts({});
      setNotice('Client response reconciled. Review each answer below.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not reconcile the client response. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="card" aria-labelledby="responses-heading">
      <div className="section-head">
        <h2 id="responses-heading">
          Client responses <span className="count-pill">{responses.length}</span>
        </h2>
        <p className="panel-hint">
          Paste the client's answers exactly as you received them. Map each answer to its question below,
          or number the answers 1., 2., … in approved question order. Answers that cannot be matched with
          confidence are not guessed. When AI is configured it suggests interpretations, conflicts and
          follow-up questions; deterministic rules check its evidence and nothing enters the scope without
          your review.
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

      <div className="response-form">
        <h3>Record a client response</h3>
        {approved.length === 0 ? (
          <p className="alert alert-warning">
            No questions are approved yet. Approve questions in the Clarifications tab before you record
            the client response.
          </p>
        ) : (
          <>
            <p className="panel-hint">
              The client answered these {approved.length} approved questions, in this order:
            </p>
            <ol className="approved-list">
              {approved.map((q) => (
                <li key={q.id}>{q.text}</li>
              ))}
            </ol>
          </>
        )}
        <div className="field">
          <label htmlFor="response-text" className="field-label">
            Client response text
          </label>
          <textarea
            id="response-text"
            className="input"
            rows={5}
            value={responseText}
            onChange={(e) => {
              setResponseText(e.target.value);
              setNotice(null);
              setError(null);
            }}
            placeholder="Paste the client's full reply here. Number the answers 1., 2., 3. in question order, or fill the answer fields below."
          />
          <p className="meta">{responseText.trim().length.toLocaleString()} / 20,000 characters</p>
        </div>
        {approved.length > 0 && (
          <div className="mapping-block">
            <h4 className="mapping-heading">Answer each question directly (optional)</h4>
            <p className="panel-hint">
              Paste the client's answer under its question. Each text must also appear in the client response
              text above. Unfilled questions stay unanswered. When you fill these fields, the numbered order
              is not used.
            </p>
            <div className="mapping-list">
              {approved.map((q, index) => (
                <div key={q.id} className="field">
                  <label htmlFor={`map-${q.id}`} className="field-label">
                    Answer to question {index + 1}: {q.text}
                  </label>
                  <textarea
                    id={`map-${q.id}`}
                    className="input"
                    rows={2}
                    value={answerDrafts[q.id] ?? ''}
                    placeholder="Paste the client's words for this question, or leave empty."
                    onChange={(e) => {
                      const value = e.target.value;
                      setAnswerDrafts((prev) => ({ ...prev, [q.id]: value }));
                      setNotice(null);
                      setError(null);
                    }}
                  />
                </div>
              ))}
            </div>
          </div>
        )}
        <button
          type="button"
          className="btn btn-primary"
          onClick={reconcile}
          disabled={busy || approved.length === 0}
        >
          {busy ? 'Reconciling…' : 'Reconcile response'}
        </button>
      </div>

      {responses.length === 0 ? (
        <p className="empty-note">No client responses recorded yet.</p>
      ) : (
        responses.map((response) => (
          <section
            key={response.id}
            className="response-round"
            aria-labelledby={`${response.id}-heading`}
          >
            <div className="response-round-head">
              <h3 id={`${response.id}-heading`}>
                Round {response.round} · {new Date(response.receivedAt).toLocaleString()}
              </h3>
              <span className={`chip ${response.engine.startsWith('ai-') || response.engine.startsWith('ai+') ? 'chip-approved' : ''}`}>
                {response.engine.startsWith('ai-') || response.engine.startsWith('ai+')
                  ? 'AI-assisted + deterministic rules'
                  : 'Deterministic rules'}
              </span>
            </div>
            <details className="response-raw">
              <summary>Show pasted client response</summary>
              <p className="request-text">{response.rawText}</p>
            </details>
            <ul className="answer-list">
              {response.answers.map((answer) => (
                <li key={answer.id}>
                  <AnswerCard
                    sessionId={session.sessionId}
                    responseId={response.id}
                    answer={answer}
                    engine={response.engine}
                    onSaved={onResponsesChange}
                  />
                </li>
              ))}
            </ul>
          </section>
        ))
      )}
    </section>
  );
}
