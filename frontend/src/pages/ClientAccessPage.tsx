import { useState, type FormEvent } from 'react';

interface ClientAccessPageProps {
  navigate: (to: string) => void;
  onBack?: () => void;
}

/** Accepts a full invitation URL or a bare invitation code and returns the token. */
export function invitationTokenFromInput(raw: string): string | null {
  let value = raw.trim();
  const marker = value.indexOf('/client/');
  if (marker >= 0) {
    value = value.slice(marker + '/client/'.length);
  }
  value = value.split(/[?#]/)[0].replace(/\/+$/, '');
  try {
    value = decodeURIComponent(value);
  } catch {
    // Keep the raw value; the server will reject a malformed token.
  }
  return value.length >= 20 && !/\s/.test(value) ? value : null;
}

/** Client entry screen: paste the invitation link, then open the client portal. */
export default function ClientAccessPage({ navigate, onBack }: ClientAccessPageProps) {
  const [value, setValue] = useState('');
  const [error, setError] = useState<string | null>(null);

  function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (!value.trim()) {
      setError('Paste the invitation link from your project team.');
      return;
    }
    const token = invitationTokenFromInput(value);
    if (!token) {
      setError('That is not a valid invitation link or code. Paste the whole link from your project team.');
      return;
    }
    setError(null);
    navigate(`/client/${encodeURIComponent(token)}`);
  }

  return (
    <main className="page client-access-page">
      <section className="card client-access-card" aria-labelledby="client-access-heading">
        <span className="eyebrow">Client portal</span>
        <h1 id="client-access-heading">Open your invitation</h1>
        <p className="lede">
          Your project team sent you a private link to answer clarification questions and read the scope
          brief. You do not need an account.
        </p>
        <form onSubmit={handleSubmit} noValidate>
          <label htmlFor="invite-link-input" className="field-label">
            Invitation link or code
          </label>
          <input
            id="invite-link-input"
            type="text"
            className="input client-access-input"
            value={value}
            onChange={(event) => {
              setValue(event.target.value);
              setError(null);
            }}
            placeholder="http://…/client/…"
            autoComplete="off"
            autoCapitalize="off"
            spellCheck={false}
            aria-describedby="invite-link-help"
            aria-invalid={error !== null}
          />
          <p id="invite-link-help" className="field-help">
            Paste the whole link from the message you received. It looks like the address of this page,
            followed by /client/ and a long code.
          </p>

          {error && (
            <p role="alert" className="alert alert-danger">
              {error}
            </p>
          )}

          <div className="form-actions">
            <button type="submit" className="btn btn-primary">
              Open client portal
            </button>
            {onBack && (
              <button type="button" className="btn btn-ghost" onClick={onBack}>
                Back to start
              </button>
            )}
          </div>
        </form>
        <p className="privacy-note">
          This link works only for the project it was created for. Do not share it with anyone else.
        </p>
      </section>
    </main>
  );
}
