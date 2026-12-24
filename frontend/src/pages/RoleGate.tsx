export type UserRole = 'freelancer' | 'client';

interface RoleGateProps {
  onChoose: (role: UserRole) => void;
  onOpenReviews?: () => void;
}

/** First screen for a fresh visit: asks whether the visitor is a freelancer or a client. */
export default function RoleGate({ onChoose, onOpenReviews }: RoleGateProps) {
  return (
    <main className="role-gate">
      <div className="role-gate-inner">
        <div className="role-gate-top">
          <span className="role-brand">
            <span className="brand-mark" aria-hidden="true">
              ◇
            </span>
            <span className="wordmark">ScopeSignal</span>
          </span>
          <span className="role-eyebrow">Scope clarification workspace</span>
          <h1>Are you a freelancer or a client?</h1>
          <p className="lede">Choose the side that matches you to open the right screen.</p>
          {onOpenReviews && (
            <button type="button" className="role-reviews-cta" onClick={onOpenReviews}>
              Read client reviews <span aria-hidden="true">→</span>
            </button>
          )}
        </div>

        <div className="role-grid" role="group" aria-label="Choose your role">
          <button
            type="button"
            className="role-card role-card-freelancer"
            onClick={() => onChoose('freelancer')}
          >
            <span className="role-icon" aria-hidden="true">
              <svg viewBox="0 0 32 32" focusable="false">
                <path
                  d="M8 6h11l6 6v14H8z"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="1.8"
                  strokeLinejoin="round"
                />
                <path d="M19 6v6h6" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" />
                <path d="M12 17h9M12 21h6" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
              </svg>
            </span>
            <span className="role-kicker">For freelancers</span>
            <span className="role-title">Freelancer</span>
            <span className="role-text">
              Create a clear project scope from your client's request and invite them to resolve missing
              details.
            </span>
            <span className="role-steps">
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  1
                </span>
                Paste the client request and analyse it.
              </span>
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  2
                </span>
                Review requirements and approve clarification questions.
              </span>
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  3
                </span>
                Create an expiring link in the Client portal tab and share it with your client.
              </span>
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  4
                </span>
                Review the client responses before you apply them to the scope.
              </span>
            </span>
            <span className="role-action">
              Continue as freelancer <span aria-hidden="true">→</span>
            </span>
          </button>

          <button type="button" className="role-card role-card-client" onClick={() => onChoose('client')}>
            <span className="role-icon" aria-hidden="true">
              <svg viewBox="0 0 32 32" focusable="false">
                <path
                  d="M5 9h22v14H18l-5 4v-4H5z"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="1.8"
                  strokeLinejoin="round"
                />
                <path d="M11 15h10M11 18.5h6" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
              </svg>
            </span>
            <span className="role-kicker">For clients</span>
            <span className="role-title">Client</span>
            <span className="role-text">
              Open the invitation shared by your freelancer, answer clarification questions and review the
              agreed scope.
            </span>
            <span className="role-steps">
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  1
                </span>
                Open the invitation link. No account or login is needed.
              </span>
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  2
                </span>
                Answer only the approved clarification questions.
              </span>
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  3
                </span>
                Review the published scope information.
              </span>
              <span className="role-step">
                <span className="role-step-num" aria-hidden="true">
                  4
                </span>
                Leave optional feedback after the clarification process.
              </span>
            </span>
            <span className="role-action">
              Continue as client <span aria-hidden="true">→</span>
            </span>
          </button>
        </div>

        <div className="role-gate-foot">
          <p className="role-note">
            Received an invitation link? Open it directly, or choose Client to paste it. Clients cannot
            create analyses or invitation links.
          </p>
        </div>
      </div>
    </main>
  );
}
