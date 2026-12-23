import { useEffect, useRef, useState, type FormEvent } from 'react';
import {
  ApiError,
  REQUEST_MAX_CHARS,
  REQUEST_MIN_CHARS,
  analyzeRequest,
  getLastSessionId,
  rememberLastSessionId,
  rememberSessionToken,
  waitForBackend,
} from '../api/client';
import { SAMPLE_REQUEST } from '../sampleRequest';
import VaseBloom, { type VaseResult } from '../components/VaseBloom';

interface WorkspacePageProps {
  navigate: (to: string) => void;
}

type Phase = 'idle' | 'connecting' | 'analysing' | 'complete';

const COMPLETE_DELAY_MS = 2400;

export default function WorkspacePage({ navigate }: WorkspacePageProps) {
  const [text, setText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [phase, setPhase] = useState<Phase>('idle');
  const [vaseResult, setVaseResult] = useState<VaseResult | null>(null);
  const [completedSessionId, setCompletedSessionId] = useState<string | null>(null);
  const [lastSessionId, setLastSessionId] = useState<string | null>(null);
  const submittingRef = useRef(false);
  const controllerRef = useRef<AbortController | null>(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    setLastSessionId(getLastSessionId());
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      controllerRef.current?.abort();
    };
  }, []);

  useEffect(() => {
    if (phase !== 'complete' || !completedSessionId) {
      return;
    }
    // Let the Vase bloom finish before opening the created analysis.
    const timer = window.setTimeout(() => {
      if (mountedRef.current) {
        navigate(`/analysis/${completedSessionId}`);
      }
    }, COMPLETE_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, [phase, completedSessionId, navigate]);

  const loading = phase !== 'idle';
  const trimmedLength = text.trim().length;
  const tooShort = trimmedLength > 0 && trimmedLength < REQUEST_MIN_CHARS;
  const tooLong = text.length > REQUEST_MAX_CHARS;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (submittingRef.current) {
      return;
    }
    if (trimmedLength === 0) {
      setError('Paste the client request before analysing.');
      return;
    }
    if (tooShort) {
      setError(`The request is too short. Add at least ${REQUEST_MIN_CHARS} characters so the analysis has enough detail.`);
      return;
    }
    if (tooLong) {
      setError(`The request is too long. The limit is ${REQUEST_MAX_CHARS.toLocaleString()} characters.`);
      return;
    }

    submittingRef.current = true;
    setError(null);
    setVaseResult(null);
    setCompletedSessionId(null);
    setPhase('connecting');
    const controller = new AbortController();
    controllerRef.current = controller;
    try {
      // Safe GET retries wake a sleeping server before the single POST is sent.
      await waitForBackend(controller.signal);
      if (controller.signal.aborted || !mountedRef.current) {
        return;
      }
      setPhase('analysing');
      const created = await analyzeRequest(text, controller.signal);
      if (controller.signal.aborted || !mountedRef.current) {
        return;
      }
      const sessionId = created.session.sessionId;
      // The access token is returned only here. Keep it in this tab; the URL has only the id.
      rememberSessionToken(sessionId, created.accessToken);
      rememberLastSessionId(sessionId);
      setVaseResult({
        requirements: created.session.analysis.requirements.length,
        questions: created.session.analysis.questions.length,
      });
      setCompletedSessionId(sessionId);
      setPhase('complete');
      controllerRef.current = null;
      submittingRef.current = false;
    } catch (e) {
      // Cancel and unmount abort the request without changing state.
      if (controller.signal.aborted || !mountedRef.current || (e instanceof ApiError && e.code === 'ABORTED')) {
        return;
      }
      setError(e instanceof ApiError ? e.message : 'Something went wrong. Please try again.');
      setPhase('idle');
    } finally {
      if (controllerRef.current === controller) {
        controllerRef.current = null;
        submittingRef.current = false;
      }
    }
  }

  function cancelAnalysis() {
    controllerRef.current?.abort();
    controllerRef.current = null;
    submittingRef.current = false;
    if (mountedRef.current) {
      setPhase('idle');
    }
  }

  function openCompletedAnalysis() {
    if (completedSessionId && mountedRef.current) {
      navigate(`/analysis/${completedSessionId}`);
    }
  }

  return (
    <main className="page workspace">
      <section className="hero">
        <span className="eyebrow">Scope clarification workspace</span>
        <h1>Turn vague requests into clear scope.</h1>
        <p className="lede">
          Understand what is confirmed, uncover what is missing, and resolve uncertainty before development
          begins. Every claim keeps a link to the original text, and nothing becomes a confirmed requirement
          without review.
        </p>
        <ol className="steps">
          <li>
            <span className="step-num">1</span>
            <span>
              <strong>Paste</strong> the client request exactly as you received it.
            </span>
          </li>
          <li>
            <span className="step-num">2</span>
            <span>
              <strong>Review</strong> confirmed, unclear and missing items with their evidence.
            </span>
          </li>
          <li>
            <span className="step-num">3</span>
            <span>
              <strong>Clarify</strong> with focused questions, a client portal and an evidence-backed brief.
            </span>
          </li>
        </ol>
      </section>

      <section className="card request-card" aria-labelledby="request-heading">
        <div className="card-head">
          <div>
            <h2 id="request-heading">Client project request</h2>
            <p className="panel-hint">The original request stays unchanged as the source of evidence.</p>
          </div>
          <button
            type="button"
            className="btn btn-ghost"
            onClick={() => {
              setText(SAMPLE_REQUEST);
              setError(null);
            }}
            disabled={loading}
          >
            Use sample request
          </button>
        </div>

        <form onSubmit={handleSubmit} noValidate>
          <label htmlFor="request-text" className="field-label">
            Original request text
          </label>
          <textarea
            id="request-text"
            className="request-input"
            value={text}
            onChange={(e) => setText(e.target.value)}
            rows={12}
            placeholder="Paste the message from your client here..."
            aria-describedby="request-help request-count"
            aria-invalid={error !== null || tooShort || tooLong}
            disabled={loading}
          />
          <div className="field-row">
            <span id="request-help" className="field-help">
              The text is sent unchanged for analysis. Keep it as the client wrote it.
            </span>
            <span
              id="request-count"
              className={`char-count ${tooLong ? 'char-over' : tooShort ? 'char-under' : ''}`}
            >
              {text.length.toLocaleString()} / {REQUEST_MAX_CHARS.toLocaleString()} characters
              {tooShort ? ` · at least ${REQUEST_MIN_CHARS} needed` : ''}
            </span>
          </div>

          {error && (
            <p role="alert" className="alert alert-danger">
              {error}
            </p>
          )}

          <div className="form-actions">
            <button type="submit" className="btn btn-primary" disabled={loading}>
              {phase === 'idle' ? 'Analyse request' : 'Please wait…'}
            </button>
            {lastSessionId && !loading && (
              <button
                type="button"
                className="btn btn-ghost"
                onClick={() => navigate(`/analysis/${lastSessionId}`)}
              >
                Resume last analysis
              </button>
            )}
          </div>
        </form>

        <p className="privacy-note">
          Privacy: the request text is sent to Google Gemini for analysis when the server has an API key
          configured. Do not paste secrets or passwords.
        </p>
      </section>

      {phase !== 'idle' && (
        <VaseBloom
          stage={phase}
          result={vaseResult}
          onCancel={cancelAnalysis}
          onDone={openCompletedAnalysis}
        />
      )}
    </main>
  );
}
