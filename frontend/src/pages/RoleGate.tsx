import { useState, type FocusEvent, type PointerEvent } from 'react';
import MerciWordmark from '../components/MerciWordmark';
import ThemeToggle from '../theme/ThemeToggle';

export type UserRole = 'freelancer' | 'client';

interface RoleGateProps {
  onChoose: (role: UserRole) => void;
  onOpenReviews?: () => void;
}

/**
 * First screen for a fresh visit: asks whether the visitor is a freelancer or a client.
 * The visitor selects a role card with hover, keyboard focus or a click on the card.
 * The "Continue as ..." button keeps the one-click path into the chosen screen.
 */
export default function RoleGate({ onChoose, onOpenReviews }: RoleGateProps) {
  const [hovered, setHovered] = useState<UserRole | null>(null);
  const [focused, setFocused] = useState<UserRole | null>(null);
  const [selected, setSelected] = useState<UserRole | null>(null);
  const active: UserRole | null = hovered ?? focused ?? selected;

  function tiltCard(event: PointerEvent<HTMLDivElement>) {
    if (event.pointerType === 'touch') {
      return;
    }
    const card = event.currentTarget;
    const rect = card.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0) {
      return;
    }
    const px = (event.clientX - rect.left) / rect.width - 0.5;
    const py = (event.clientY - rect.top) / rect.height - 0.5;
    card.style.setProperty('--tilt-x', `${(-py * 5).toFixed(2)}deg`);
    card.style.setProperty('--tilt-y', `${(px * 6).toFixed(2)}deg`);
    card.style.setProperty('--glow-x', `${((px + 0.5) * 100).toFixed(1)}%`);
    card.style.setProperty('--glow-y', `${((py + 0.5) * 100).toFixed(1)}%`);
  }

  function resetTilt(event: PointerEvent<HTMLDivElement>) {
    const card = event.currentTarget;
    card.style.removeProperty('--tilt-x');
    card.style.removeProperty('--tilt-y');
    card.style.removeProperty('--glow-x');
    card.style.removeProperty('--glow-y');
  }

  function cardPointerEnter(role: UserRole, event: PointerEvent<HTMLDivElement>) {
    if (event.pointerType !== 'touch') {
      setHovered(role);
    }
  }

  function cardPointerLeave(role: UserRole, event: PointerEvent<HTMLDivElement>) {
    resetTilt(event);
    setHovered((current) => (current === role ? null : current));
  }

  function cardFocus(role: UserRole) {
    setFocused(role);
  }

  function cardBlur(role: UserRole, event: FocusEvent<HTMLDivElement>) {
    if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
      setFocused((current) => (current === role ? null : current));
    }
  }

  const cardClass = (role: UserRole) => `role-card role-card-${role}${active === role ? ' is-active' : ''}`;

  return (
    <main className="role-gate">
      <div className="role-gate-inner">
        <div className="role-gate-toolbar">
          <ThemeToggle />
        </div>
        <div className="role-gate-top">
          <span className="role-brand">
            <span className="brand-mark" aria-hidden="true">
              ◇
            </span>
            <MerciWordmark />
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
          <div
            className={cardClass('freelancer')}
            onPointerEnter={(event) => cardPointerEnter('freelancer', event)}
            onPointerLeave={(event) => cardPointerLeave('freelancer', event)}
            onPointerMove={tiltCard}
            onFocus={() => cardFocus('freelancer')}
            onBlur={(event) => cardBlur('freelancer', event)}
            onClick={() => setSelected('freelancer')}
          >
            <span className="role-ghost" aria-hidden="true">
              01
            </span>
            <span className="role-sheen" aria-hidden="true" />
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
            <button
              type="button"
              className="role-action"
              onClick={(event) => {
                event.stopPropagation();
                onChoose('freelancer');
              }}
            >
              Continue as freelancer <span aria-hidden="true">→</span>
            </button>
          </div>

          <div
            className={cardClass('client')}
            onPointerEnter={(event) => cardPointerEnter('client', event)}
            onPointerLeave={(event) => cardPointerLeave('client', event)}
            onPointerMove={tiltCard}
            onFocus={() => cardFocus('client')}
            onBlur={(event) => cardBlur('client', event)}
            onClick={() => setSelected('client')}
          >
            <span className="role-ghost" aria-hidden="true">
              02
            </span>
            <span className="role-sheen" aria-hidden="true" />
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
            <button
              type="button"
              className="role-action"
              onClick={(event) => {
                event.stopPropagation();
                onChoose('client');
              }}
            >
              Continue as client <span aria-hidden="true">→</span>
            </button>
          </div>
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
