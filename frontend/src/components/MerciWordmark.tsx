import { useEffect, useState, type CSSProperties } from 'react';

const WORD = 'ScopeSignal';

/** Letter effects based on the Merci rotating headline: blur, rise, flip, wave, typewriter, scramble. */
const EFFECTS = ['blur', 'rise', 'flip', 'wave', 'typewriter', 'scramble'] as const;
type MerciEffect = (typeof EFFECTS)[number];

const CYCLE_MS = 4400;
const SCRAMBLE_MS = 720;
const SCRAMBLE_POOL = 'SCOPEscopesignalIGNAL';

function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

function randomGlyph(): string {
  return SCRAMBLE_POOL[Math.floor(Math.random() * SCRAMBLE_POOL.length)];
}

interface MerciWordmarkProps {
  className?: string;
}

/**
 * ScopeSignal wordmark with the Merci style letter motion.
 *
 * The readable text stays "ScopeSignal". Every few seconds the wordmark replays
 * one letter effect (blur, rise, flip, wave, typewriter or scramble) and then
 * rests in its normal state. The static screen-reader text never changes.
 */
export default function MerciWordmark({ className = '' }: MerciWordmarkProps) {
  const isTest = import.meta.env.MODE === 'test';
  const [effectIndex, setEffectIndex] = useState(0);
  const [cycle, setCycle] = useState(0);
  const [scrambled, setScrambled] = useState<string[] | null>(null);

  useEffect(() => {
    if (isTest || prefersReducedMotion()) {
      return;
    }
    const timer = window.setInterval(() => {
      setEffectIndex((index) => (index + 1) % EFFECTS.length);
      setCycle((value) => value + 1);
    }, CYCLE_MS);
    return () => window.clearInterval(timer);
  }, [isTest]);

  const effect: MerciEffect = EFFECTS[effectIndex];

  useEffect(() => {
    if (effect !== 'scramble' || isTest || prefersReducedMotion()) {
      setScrambled(null);
      return;
    }
    const start = performance.now();
    let frame = 0;
    const tick = (now: number) => {
      const elapsed = now - start;
      if (elapsed >= SCRAMBLE_MS) {
        setScrambled(null);
        return;
      }
      const resolved = Math.floor((elapsed / SCRAMBLE_MS) * WORD.length);
      setScrambled(WORD.split('').map((letter, index) => (index < resolved ? letter : randomGlyph())));
      frame = requestAnimationFrame(tick);
    };
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [effect, cycle, isTest]);

  const letters = WORD.split('');

  return (
    <span
      className={`wordmark merci-wordmark ${className}`.trim()}
      data-effect={isTest ? 'still' : effect}
      data-cycle={cycle}
    >
      <span className="sr-only">{WORD}</span>
      <span className="merci-letters" aria-hidden="true">
        {letters.map((letter, index) => (
          <span
            key={`${cycle}-${index}`}
            className="merci-letter"
            style={{ '--i': index } as CSSProperties}
          >
            {scrambled ? scrambled[index] : letter}
          </span>
        ))}
      </span>
    </span>
  );
}
