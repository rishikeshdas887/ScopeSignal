import { useEffect, useState, type FormEvent } from 'react';
import {
  ApiError,
  LAST_SESSION_KEY,
  REQUEST_MAX_CHARS,
  REQUEST_MIN_CHARS,
  analyzeRequest,
  rememberSessionToken,
} from '../api/client';
import { SAMPLE_REQUEST } from '../sampleRequest';

interface WorkspacePageProps {
  navigate: (to: string) => void;
}

export default function WorkspacePage({ navigate }: WorkspacePageProps) {
  const [text, setText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [lastSessionId, setLastSessionId] = useState<string | null>(null);

  useEffect(() => {
    setLastSessionId(sessionStorage.getItem(LAST_SESSION_KEY));
  }, []);

  const trimmedLength = text.trim().length;
  const tooShort = trimmedLength > 0 && trimmedLength < REQUEST_MIN_CHARS;
  const tooLong = text.length > REQUEST_MAX_CHARS;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (loading) {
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

    setError(null);
    setLoading(true);
    try {
      const created = await analyzeRequest(text);
      const sessionId = created.session.sessionId;
      // The access token is returned only here. Keep it in this tab; the URL has only the id.
      rememberSessionToken(sessionId, created.accessToken);
      sessionStorage.setItem(LAST_SESSION_KEY, sessionId);
      navigate(`/analysis/${sessionId}`);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Something went wrong. Please try again.');
    } finally {
      setLoading(false);
    }
  }

  return (
    <main className="page workspace">
      <section className="hero">
        <h1>Turn a vague request into a clear scope.</h1>
        <p className="lede">
          ScopeSignal separates what the client stated, what is unclear and what is missing. Every claim
          keeps a link to the original text, and nothing becomes a confirmed requirement without review.
        </p>
        <ol className="steps">
          <li>
            <strong>Paste</strong> the client request exactly as you received it.
          </li>
          <li>
            <strong>Review</strong> the confirmed, unclear and missing items with their evidence.
          </li>
          <li>
            <strong>Clarify</strong> with focused questions and build an evidence-backed brief.
          </li>
        </ol>
      </section>

      <section className="card request-card" aria-labelledby="request-heading">
        <div className="card-head">
          <h2 id="request-heading">Client project request</h2>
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
              {loading ? 'Analysing…' : 'Analyse request'}
            </button>
            {loading && (
              <span role="status" aria-live="polite" className="loading-note">
                Reading the request and checking each claim against the source…
              </span>
            )}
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
    </main>
  );
}
