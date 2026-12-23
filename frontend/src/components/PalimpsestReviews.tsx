import { useEffect, useRef, useState } from 'react';
import type { ReviewSummary } from '../api/types';

interface PalimpsestReviewsProps {
  reviews: ReviewSummary[];
}

const ROTATE_MS = 7500;
const WASH_MS = 1150;

function formatReviewDate(value: string): string {
  if (!value) {
    return '';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '';
  }
  return date.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

function ReviewFace({ review }: { review: ReviewSummary }) {
  const date = formatReviewDate(review.createdAt);
  return (
    <>
      <div className="palimpsest-head">
        <span className="palimpsest-icon" aria-hidden="true">
          <svg viewBox="0 0 24 24" focusable="false">
            <path
              d="M5 4.5h9.5L19 9v10.5H5z"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.7"
              strokeLinejoin="round"
            />
            <path d="M14.5 4.5V9H19" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinejoin="round" />
            <path d="M8 13h8M8 16h5" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" />
          </svg>
        </span>
        <div className="palimpsest-meta">
          <p className="palimpsest-title">Client review</p>
          <p className="palimpsest-sub">Anonymous client{date ? ` · ${date}` : ''}</p>
        </div>
        <span className="palimpsest-stars" role="img" aria-label={`Rated ${review.overallRating} out of 5`}>
          {[1, 2, 3, 4, 5].map((n) => (
            <span key={n} aria-hidden="true" className={n <= review.overallRating ? 'star-on' : 'star-off'}>
              ★
            </span>
          ))}
        </span>
      </div>
      <blockquote className="palimpsest-quote">“{review.comment}”</blockquote>
    </>
  );
}

/**
 * Client reviews shown as Palimpsest cards. A watercolour wash sweeps across the
 * card and the next review appears behind its ragged wet front.
 */
export default function PalimpsestReviews({ reviews }: PalimpsestReviewsProps) {
  const count = reviews.length;
  const [index, setIndex] = useState(0);
  const [outgoing, setOutgoing] = useState<number | null>(null);
  const [animationId, setAnimationId] = useState(0);
  const [paused, setPaused] = useState(false);
  const [hovered, setHovered] = useState(false);
  const [focused, setFocused] = useState(false);
  const [reduceMotion, setReduceMotion] = useState(false);
  const outgoingTimerRef = useRef<number | null>(null);

  useEffect(() => {
    if (typeof window.matchMedia !== 'function') {
      return;
    }
    const query = window.matchMedia('(prefers-reduced-motion: reduce)');
    const update = () => setReduceMotion(query.matches);
    update();
    query.addEventListener?.('change', update);
    return () => query.removeEventListener?.('change', update);
  }, []);

  useEffect(() => {
    setIndex((current) => (count === 0 ? 0 : Math.min(current, count - 1)));
  }, [count]);

  useEffect(
    () => () => {
      if (outgoingTimerRef.current !== null) {
        window.clearTimeout(outgoingTimerRef.current);
      }
    },
    [],
  );

  function goTo(next: number) {
    if (count <= 1) {
      return;
    }
    const target = ((next % count) + count) % count;
    if (target === index) {
      return;
    }
    setOutgoing(index);
    setIndex(target);
    setAnimationId((id) => id + 1);
    if (outgoingTimerRef.current !== null) {
      window.clearTimeout(outgoingTimerRef.current);
    }
    outgoingTimerRef.current = window.setTimeout(
      () => setOutgoing(null),
      reduceMotion ? 0 : WASH_MS,
    );
  }

  useEffect(() => {
    if (count <= 1 || paused || hovered || focused || reduceMotion) {
      return;
    }
    const timer = window.setTimeout(() => goTo(index + 1), ROTATE_MS);
    return () => window.clearTimeout(timer);
    // goTo is recreated on each render; the listed values are what restart the timer.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [index, count, paused, hovered, focused, reduceMotion, animationId]);

  if (count === 0) {
    return (
      <div className="palimpsest-card palimpsest-card-empty">
        <div className="palimpsest-empty-icon" aria-hidden="true">
          <svg viewBox="0 0 24 24" focusable="false">
            <path
              d="M5 4.5h9.5L19 9v10.5H5z"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.6"
              strokeLinejoin="round"
            />
            <path d="M8 13h8M8 16h5" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
          </svg>
        </div>
        <p className="palimpsest-title">No client reviews yet</p>
        <p className="palimpsest-empty-text">
          When a client sends feedback and agrees to share the comment, the review appears here.
        </p>
      </div>
    );
  }

  const safeIndex = Math.min(index, count - 1);
  const current = reviews[safeIndex];
  const previous = outgoing !== null ? reviews[outgoing] : null;
  const showMotion = !reduceMotion;

  return (
    <div
      className="palimpsest-card"
      role="group"
      aria-roledescription="carousel"
      aria-label="Client reviews"
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      onFocus={() => setFocused(true)}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
          setFocused(false);
        }
      }}
    >
      <div className="palimpsest-stage">
        {previous && (
          <div
            key={`prev-${animationId}`}
            className={`palimpsest-layer palimpsest-outgoing ${showMotion ? '' : 'palimpsest-still'}`}
            aria-hidden="true"
          >
            <ReviewFace review={previous} />
          </div>
        )}
        <div
          key={`cur-${safeIndex}-${animationId}`}
          className={`palimpsest-layer palimpsest-incoming ${showMotion ? '' : 'palimpsest-still'}`}
        >
          <ReviewFace review={current} />
        </div>
        {showMotion && (
          <div key={`wash-${safeIndex}-${animationId}`} className="palimpsest-wash" aria-hidden="true">
            <span className="palimpsest-wash-blob palimpsest-wash-blob-a" />
            <span className="palimpsest-wash-blob palimpsest-wash-blob-b" />
          </div>
        )}
      </div>

      <div className="palimpsest-foot">
        <div className="palimpsest-dots">
          {reviews.map((_, i) => (
            <button
              key={i}
              type="button"
              className={`palimpsest-dot ${i === safeIndex ? 'palimpsest-dot-active' : ''}`}
              aria-label={`Show review ${i + 1} of ${count}`}
              aria-current={i === safeIndex ? 'true' : undefined}
              onClick={() => goTo(i)}
            >
              <span aria-hidden="true" />
            </button>
          ))}
        </div>
        <span className="palimpsest-count" aria-hidden="true">
          {safeIndex + 1} / {count}
        </span>
        {count > 1 && (
          <button
            type="button"
            className="palimpsest-pause"
            onClick={() => setPaused((value) => !value)}
          >
            {paused ? 'Play' : 'Pause'}
          </button>
        )}
        <span className="palimpsest-sign" aria-hidden="true">
          — Anonymous client
        </span>
      </div>
    </div>
  );
}
