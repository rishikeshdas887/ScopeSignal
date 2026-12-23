import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { createPortal } from 'react-dom';

export type VaseStage = 'connecting' | 'analysing' | 'complete';

export interface VaseResult {
  requirements: number;
  questions: number;
}

interface VaseBloomProps {
  stage: VaseStage;
  result: VaseResult | null;
  onCancel: () => void;
  onDone: () => void;
}

const STATUS_TEXT: Record<VaseStage, string> = {
  connecting: 'Connecting to ScopeSignal… The analysis engine may need a moment to wake up.',
  analysing: 'ScopeSignal is ready. Analysing your request…',
  complete: 'Analysis ready. Opening your workspace…',
};

function useCountUp(target: number, active: boolean): number {
  const [value, setValue] = useState(0);

  useEffect(() => {
    if (!active) {
      setValue(0);
      return;
    }
    if (target <= 0) {
      setValue(0);
      return;
    }
    const reduce =
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (reduce || typeof requestAnimationFrame !== 'function') {
      setValue(target);
      return;
    }
    let frame = 0;
    const start = performance.now();
    const duration = 950;
    const tick = (now: number) => {
      const progress = Math.max(0, Math.min(1, (now - start) / duration));
      const eased = 1 - Math.pow(1 - progress, 3);
      setValue(Math.round(target * eased));
      if (progress < 1) {
        frame = requestAnimationFrame(tick);
      }
    };
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [target, active]);

  return value;
}

export default function VaseBloom({ stage, result, onCancel, onDone }: VaseBloomProps) {
  const clipId = useId().replace(/:/g, '');
  const primaryRef = useRef<HTMLButtonElement | null>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);
  const requirements = result?.requirements ?? 0;
  const questions = result?.questions ?? 0;
  const count = useCountUp(requirements, stage === 'complete');

  useEffect(() => {
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    previousFocusRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    return () => {
      document.body.style.overflow = previousOverflow;
      previousFocusRef.current?.focus?.();
    };
  }, []);

  useEffect(() => {
    primaryRef.current?.focus();
  }, [stage]);

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === 'Escape') {
      event.preventDefault();
      if (stage === 'complete') {
        onDone();
      } else {
        onCancel();
      }
    }
    if (event.key === 'Tab') {
      // The dialog has one action at a time. Keep focus inside the dialog.
      event.preventDefault();
      primaryRef.current?.focus();
    }
  }

  return createPortal(
    <div className="vase-overlay">
      <div
        className={`vase-card vase-stage-${stage}`}
        role="dialog"
        aria-modal="true"
        aria-labelledby="vase-title"
        aria-describedby="vase-desc"
        aria-busy={stage !== 'complete'}
        onKeyDown={handleKeyDown}
      >
        <div className="vase-wash" aria-hidden="true" />
        <div className="vase-card-inner">
          <div className="vase-art" aria-hidden="true">
            <span className="vase-art-halo" />
            <svg className="vase-svg" viewBox="0 0 120 120" focusable="false">
              <defs>
                <clipPath id={`${clipId}-jar`}>
                  <path d="M39 66 C33 76 32 93 43 102 C51 108 69 108 77 102 C88 93 87 76 81 66 C77 60 73 58 69 58 L51 58 C47 58 43 60 39 66 Z" />
                </clipPath>
                <linearGradient id={`${clipId}-water`} x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor="#8fd3c8" />
                  <stop offset="100%" stopColor="#3a9a8f" />
                </linearGradient>
                <linearGradient id={`${clipId}-petal`} x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stopColor="#f8c95a" />
                  <stop offset="100%" stopColor="#e98a3d" />
                </linearGradient>
                <linearGradient id={`${clipId}-petal-pink`} x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stopColor="#f3a6a0" />
                  <stop offset="100%" stopColor="#dd6f7d" />
                </linearGradient>
              </defs>

              <path
                className="vase-stem"
                d="M58 84 C57 70 55 58 52 46"
                fill="none"
                stroke="#5d8b6d"
                strokeWidth="2.4"
                strokeLinecap="round"
              />
              <path
                className="vase-stem vase-stem-two"
                d="M62 84 C64 72 68 62 73 52"
                fill="none"
                stroke="#6b9a7b"
                strokeWidth="2"
                strokeLinecap="round"
              />

              <g className="vase-leaf">
                <path d="M56 72 C49 69 45 64 45 59 C51 59 56 63 58 69 Z" fill="#7fae8a" />
              </g>
              <g className="vase-leaf vase-leaf-two">
                <path d="M64 74 C71 70 75 65 76 60 C69 60 65 64 62 70 Z" fill="#72a17f" />
              </g>

              <g className="vase-flower">
                <circle cx="52" cy="37" r="4.6" fill={`url(#${clipId}-petal)`} />
                <circle cx="46" cy="43" r="4.6" fill={`url(#${clipId}-petal)`} />
                <circle cx="58" cy="43" r="4.6" fill={`url(#${clipId}-petal)`} />
                <circle cx="49" cy="49" r="4.3" fill={`url(#${clipId}-petal)`} />
                <circle cx="56" cy="49" r="4.3" fill={`url(#${clipId}-petal)`} />
                <circle cx="52" cy="43.5" r="3.4" fill="#a95d25" />
              </g>
              <g className="vase-flower vase-flower-two">
                <circle cx="73" cy="45" r="3.8" fill={`url(#${clipId}-petal-pink)`} />
                <circle cx="68" cy="50" r="3.8" fill={`url(#${clipId}-petal-pink)`} />
                <circle cx="78" cy="50" r="3.8" fill={`url(#${clipId}-petal-pink)`} />
                <circle cx="70" cy="55" r="3.4" fill={`url(#${clipId}-petal-pink)`} />
                <circle cx="76" cy="55" r="3.4" fill={`url(#${clipId}-petal-pink)`} />
                <circle cx="73" cy="50.5" r="2.7" fill="#9f3d55" />
              </g>
              <g className="vase-flower vase-flower-three">
                <circle cx="62" cy="32" r="3.3" fill={`url(#${clipId}-petal)`} />
                <circle cx="58" cy="36" r="3.3" fill={`url(#${clipId}-petal)`} />
                <circle cx="66" cy="36" r="3.3" fill={`url(#${clipId}-petal)`} />
                <circle cx="62" cy="36" r="2.3" fill="#a95d25" />
              </g>

              <path
                d="M39 66 C33 76 32 93 43 102 C51 108 69 108 77 102 C88 93 87 76 81 66 C77 60 73 58 69 58 L51 58 C47 58 43 60 39 66 Z"
                fill="#f3fbf8"
                stroke="#7fb4aa"
                strokeWidth="2.8"
              />
              <g clipPath={`url(#${clipId}-jar)`}>
                <g className="vase-water">
                  <rect x="30" y="70" width="60" height="45" fill={`url(#${clipId}-water)`} />
                  <path
                    d="M30 73 C38 69 46 77 54 73 C62 69 70 77 78 73 C84 70 88 72 90 73 L90 80 L30 80 Z"
                    fill="#c6eee6"
                    opacity="0.85"
                  />
                </g>
              </g>
              <path
                d="M45 74 C41 82 42 93 49 99"
                fill="none"
                stroke="#ffffff"
                strokeWidth="2.4"
                strokeLinecap="round"
                opacity="0.7"
              />
              <rect x="47" y="54" width="26" height="5" rx="2.5" fill="#bfe4dd" stroke="#7fb4aa" strokeWidth="1.6" />
            </svg>
          </div>

          <p className="vase-kicker">New analysis</p>
          <h2 id="vase-title" className="vase-title">
            {stage === 'complete' ? 'Scope ready' : stage === 'connecting' ? 'Waking ScopeSignal' : 'Reading your request'}
          </h2>
          <p id="vase-desc" className="vase-sub">
            {stage === 'complete' ? (
              <>
                Found <strong>{requirements}</strong> requirements and <strong>{questions}</strong> clarification
                questions.
              </>
            ) : stage === 'connecting' ? (
              'Connecting to the analysis service.'
            ) : (
              'Mapping evidence and preparing focused questions.'
            )}
          </p>

          <div className="vase-meter" aria-hidden="true">
            <span className="vase-meter-label">
              {stage === 'complete' ? 'Requirements found' : stage === 'connecting' ? 'Waiting for the server' : 'Analysing'}
            </span>
            <span className="vase-meter-count" data-testid="vase-count">
              {stage === 'complete' ? count : '···'}
            </span>
          </div>

          <ul className="vase-checklist" aria-hidden="true">
            <li>
              <span className="vase-check">✓</span>
              Requirements mapped
            </li>
            <li>
              <span className="vase-check">✓</span>
              Clarification questions prepared
            </li>
            <li>
              <span className="vase-check">✓</span>
              Evidence kept with its source
            </li>
          </ul>

          {stage === 'complete' ? (
            <button ref={primaryRef} type="button" className="vase-done" onClick={onDone}>
              Done
            </button>
          ) : (
            <button ref={primaryRef} type="button" className="vase-cancel" onClick={onCancel}>
              Cancel
            </button>
          )}

          <p role="status" aria-live="polite" className="vase-live">
            {STATUS_TEXT[stage]}
          </p>
        </div>
      </div>
    </div>,
    document.body,
  );
}
