import { useEffect, useMemo, useState } from 'react';
import {
  ApiError,
  createInvitation,
  listInvitations,
  requestFeedback,
  revokeInvitation,
} from '../api/client';
import type { InvitationStatus, InvitationView, SessionView } from '../api/types';

const STATUS_LABEL: Record<InvitationStatus, string> = {
  ACTIVE: 'Active',
  COMPLETED: 'Completed',
  EXPIRED: 'Expired',
  REVOKED: 'Revoked',
};

const EXPIRY_OPTIONS = [1, 7, 14, 30];

interface ShareTabProps {
  session: SessionView;
}

export default function ShareTab({ session }: ShareTabProps) {
  const [invitations, setInvitations] = useState<InvitationView[]>([]);
  const [expiresInDays, setExpiresInDays] = useState(7);
  const [link, setLink] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const approvedQuestions = useMemo(
    () =>
      session.analysis.questions
        .filter((q) => q.approved)
        .slice()
        .sort((a, b) => a.order - b.order),
    [session.analysis.questions],
  );

  useEffect(() => {
    let active = true;
    const sessionId = session.sessionId;
    listInvitations(sessionId)
      .then((data) => {
        if (active) {
          setInvitations(data);
        }
      })
      .catch((e) => {
        if (active) {
          setError(e instanceof ApiError ? e.message : 'Could not load invitations.');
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
  }, [session.sessionId]);

  async function create() {
    if (busy) {
      return;
    }
    if (approvedQuestions.length === 0) {
      setError('Approve at least one question in the Clarifications tab first.');
      setNotice(null);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const created = await createInvitation(session.sessionId, expiresInDays);
      setLink(`${window.location.origin}/client/${created.token}`);
      setInvitations(await listInvitations(session.sessionId));
      setNotice('Invitation link created. Copy it now: the full link is shown only once.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not create the invitation. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function revoke(invitationId: string) {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await revokeInvitation(session.sessionId, invitationId);
      setInvitations(await listInvitations(session.sessionId));
      setNotice('Invitation revoked. The link no longer works.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not revoke the invitation. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function askForFeedback(invitationId: string) {
    if (busy) {
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await requestFeedback(session.sessionId, invitationId);
      setInvitations(await listInvitations(session.sessionId));
      setNotice('Brief published to the client and feedback requested. Unresolved items stay visible.');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not request feedback. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function copyLink() {
    if (!link) {
      return;
    }
    try {
      await navigator.clipboard.writeText(link);
      setNotice('Invitation link copied.');
    } catch {
      setNotice('Copy did not work in this browser. Select the link and copy it manually.');
    }
  }

  return (
    <div className="share-layout">
      <section className="card" aria-labelledby="share-create-heading">
        <div className="card-head">
          <div>
            <h2 id="share-create-heading">Client response portal</h2>
            <p className="panel-hint">
              Send approved questions to your client. They do not need an account. Their answers come back
              here for your review before they change the scope.
            </p>
          </div>
        </div>

        <div className="share-grid">
          <div className="field">
            <label htmlFor="invite-expiry" className="field-label">
              Link expiry
            </label>
            <select
              id="invite-expiry"
              className="input"
              value={expiresInDays}
              onChange={(e) => setExpiresInDays(Number(e.target.value))}
              disabled={busy}
            >
              {EXPIRY_OPTIONS.map((days) => (
                <option key={days} value={days}>
                  {days} {days === 1 ? 'day' : 'days'}
                </option>
              ))}
            </select>
          </div>
          <div className="share-action">
            <button type="button" className="btn btn-primary" onClick={create} disabled={busy || loading}>
              {busy ? 'Working…' : 'Generate secure invitation link'}
            </button>
          </div>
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

        {link && (
          <div className="invite-link-box">
            <label htmlFor="invite-link" className="field-label">
              Invitation link (shown once)
            </label>
            <div className="invite-link-row">
              <input id="invite-link" className="input" readOnly value={link} onFocus={(e) => e.target.select()} />
              <button type="button" className="btn btn-small" onClick={copyLink}>
                Copy link
              </button>
            </div>
            <p className="field-help">
              Anyone with this link can read the approved questions and send one response. Share it only with
              your client.
            </p>
          </div>
        )}
      </section>

      <section className="card" aria-labelledby="share-preview-heading">
        <h2 id="share-preview-heading">Questions shared with the client</h2>
        <p className="panel-hint">
          Only approved questions are shared. Internal reasons, evidence, requirements and review notes stay
          private.
        </p>
        {approvedQuestions.length === 0 ? (
          <p className="empty-state">No approved questions yet. Approve questions in the Clarifications tab.</p>
        ) : (
          <ol className="preview-list">
            {approvedQuestions.map((q) => (
              <li key={q.id}>
                <span className={`badge badge-${q.priority.toLowerCase()}`}>{q.priority}</span>
                <span>{q.text}</span>
              </li>
            ))}
          </ol>
        )}
      </section>

      <section className="card" aria-labelledby="share-status-heading">
        <h2 id="share-status-heading">Invitation status</h2>
        {loading ? (
          <p role="status" className="loading-note">
            Loading invitations…
          </p>
        ) : invitations.length === 0 ? (
          <p className="empty-state">No invitations yet. Generate a link to invite your client.</p>
        ) : (
          <div className="invite-table-wrap">
            <table className="invite-table">
              <thead>
                <tr>
                  <th scope="col">Created</th>
                  <th scope="col">Status</th>
                  <th scope="col">Expires</th>
                  <th scope="col">Client response</th>
                  <th scope="col">Feedback</th>
                  <th scope="col">Actions</th>
                </tr>
              </thead>
              <tbody>
                {invitations.map((inv) => {
                  const canRevoke = inv.status === 'ACTIVE' || inv.status === 'COMPLETED';
                  const canRequest = inv.respondedAt !== null && !inv.feedbackRequested
                    && inv.status !== 'REVOKED' && inv.status !== 'EXPIRED';
                  return (
                    <tr key={inv.id}>
                      <td>{new Date(inv.createdAt).toLocaleString()}</td>
                      <td>
                        <span className={`status-chip status-${inv.status.toLowerCase()}`}>
                          {STATUS_LABEL[inv.status]}
                        </span>
                      </td>
                      <td>{new Date(inv.expiresAt).toLocaleDateString()}</td>
                      <td>{inv.respondedAt ? 'Received' : 'Waiting'}</td>
                      <td>
                        {inv.feedbackSubmitted
                          ? 'Received'
                          : inv.feedbackRequested
                            ? 'Requested'
                            : 'Not requested'}
                      </td>
                      <td>
                        <div className="row-actions">
                          {canRequest && (
                            <button
                              type="button"
                              className="btn btn-small btn-primary"
                              onClick={() => askForFeedback(inv.id)}
                              disabled={busy}
                            >
                              Publish brief and request feedback
                            </button>
                          )}
                          {canRevoke && (
                            <button
                              type="button"
                              className="btn btn-small btn-danger-ghost"
                              onClick={() => revoke(inv.id)}
                              disabled={busy}
                            >
                              Revoke
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
