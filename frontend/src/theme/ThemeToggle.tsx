import { useEffect, useRef, useState, type PointerEvent } from 'react';
import { createPortal } from 'react-dom';
import { setTheme, useTheme, type Theme } from './themeStore';

const PULL_MS = 320;
const FLOOD_MS = 700;
// Long enough to cover the slowest theme colour transition (the role cards, 450ms).
const FADE_MS = 460;
const TAU = Math.PI * 2;

interface FloodRun {
  target: Theme;
  originX: number;
  originY: number;
}

interface FloodPalette {
  core: string;
  mid: string;
  edge: string;
  glow: string;
  rim: string;
  sheen: string;
}

const FLOOD_PALETTES: Record<Theme, FloodPalette> = {
  dark: {
    core: '#172435',
    mid: '#080c13',
    edge: '#04070c',
    glow: 'rgba(61, 200, 186, 0.78)',
    rim: 'rgba(165, 232, 242, 0.4)',
    sheen: 'rgba(120, 200, 230, 0.16)',
  },
  light: {
    core: '#fffefb',
    mid: '#f7f4ee',
    edge: '#e6dfd1',
    glow: 'rgba(15, 107, 99, 0.42)',
    rim: 'rgba(255, 255, 255, 0.72)',
    sheen: 'rgba(255, 255, 255, 0.5)',
  },
};

function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

function easeOutCubic(value: number): number {
  return 1 - Math.pow(1 - value, 3);
}

function drawFullCover(ctx: CanvasRenderingContext2D, w: number, h: number, target: Theme, alpha: number): void {
  ctx.globalAlpha = alpha;
  ctx.fillStyle = FLOOD_PALETTES[target].mid;
  ctx.fillRect(0, 0, w, h);
  ctx.globalAlpha = 1;
}

/**
 * Draws the magnetic ferrofluid flood. The blob grows from the switch with
 * spiked lobes, glossy highlights and a teal rim, then settles into a solid
 * film that fades away once the page has switched theme behind it.
 */
function drawFlood(
  ctx: CanvasRenderingContext2D,
  w: number,
  h: number,
  run: FloodRun,
  progress: number,
  timeMs: number,
): void {
  const palette = FLOOD_PALETTES[run.target];
  const t = timeMs / 1000;
  const cx = run.originX;
  const cy = run.originY;
  const maxRadius = Math.hypot(Math.max(cx, w - cx), Math.max(cy, h - cy));
  const eased = 1 - Math.pow(1 - progress, 2.4);
  const radius = Math.max(12, maxRadius * (0.035 + 0.98 * eased));
  const spikeEnvelope = Math.pow(Math.max(0, 1 - progress), 1.2) * Math.min(1, progress * 8);
  const spikeAmplitude = Math.min(radius * 0.58, 170) * spikeEnvelope;
  const wobbleAmplitude = Math.min(1, progress * 10);

  const points = 220;
  ctx.beginPath();
  for (let i = 0; i < points; i += 1) {
    const theta = (i / points) * TAU;
    const wobble =
      1 +
      wobbleAmplitude *
        (0.055 * Math.sin(3 * theta + t * 1.7) +
          0.038 * Math.sin(5 * theta - t * 2.3) +
          0.024 * Math.sin(8 * theta + t * 3.1));
    const spikeWave =
      Math.pow(Math.max(0, Math.sin(theta * 11 + t * 3.4 + 0.7)), 12) * 0.72 +
      Math.pow(Math.max(0, Math.sin(theta * 17 - t * 2.6)), 16) * 0.38;
    const r = radius * wobble + spikeAmplitude * spikeWave;
    const x = cx + Math.cos(theta) * r;
    const y = cy + Math.sin(theta) * r;
    if (i === 0) {
      ctx.moveTo(x, y);
    } else {
      ctx.lineTo(x, y);
    }
  }
  ctx.closePath();

  const gradient = ctx.createRadialGradient(cx, cy, 0, cx, cy, Math.max(radius * 1.15, 48));
  gradient.addColorStop(0, palette.core);
  gradient.addColorStop(0.52, palette.mid);
  gradient.addColorStop(1, palette.edge);
  ctx.fillStyle = gradient;
  ctx.fill();

  // A soft outer halo makes the flood edge look magnetic.
  ctx.save();
  ctx.globalAlpha = 0.32 * (1 - progress * 0.7);
  ctx.lineWidth = 12;
  ctx.strokeStyle = palette.glow;
  ctx.stroke();
  ctx.restore();

  ctx.save();
  ctx.globalAlpha = Math.min(1, progress * 5) * (1 - progress * 0.45);
  ctx.lineWidth = 2;
  ctx.strokeStyle = palette.rim;
  ctx.stroke();
  ctx.restore();

  // Glossy highlights stay inside the liquid shape.
  ctx.save();
  ctx.clip();
  const sheen = ctx.createRadialGradient(
    cx - radius * 0.18,
    cy - radius * 0.24,
    0,
    cx - radius * 0.18,
    cy - radius * 0.24,
    Math.max(70, radius * 0.55),
  );
  sheen.addColorStop(0, palette.sheen);
  sheen.addColorStop(1, 'rgba(0, 0, 0, 0)');
  ctx.fillStyle = sheen;
  ctx.fillRect(0, 0, w, h);

  ctx.globalAlpha = spikeEnvelope * 0.5;
  ctx.lineWidth = 1.2;
  ctx.strokeStyle = palette.glow;
  for (let ring = 0; ring < 3; ring += 1) {
    ctx.beginPath();
    ctx.arc(cx, cy, radius * (0.34 + ring * 0.18), 0.35 + t * 0.9, 0.95 + t * 0.9);
    ctx.stroke();
  }
  ctx.restore();

  // Tiny detached droplets fly ahead of the leading edge.
  const dropletAlpha = Math.max(0, 1 - progress * 1.25);
  if (dropletAlpha > 0) {
    ctx.save();
    ctx.globalAlpha = dropletAlpha;
    ctx.fillStyle = palette.edge;
    for (let i = 0; i < 9; i += 1) {
      const angle = i * 2.399 + t * 0.35;
      const distance = radius * (1.08 + 0.1 * Math.sin(t * 2 + i));
      const size = Math.max(1.5, (1 - progress) * Math.min(maxRadius * 0.018, 12));
      ctx.beginPath();
      ctx.arc(cx + Math.cos(angle) * distance, cy + Math.sin(angle) * distance, size, 0, TAU);
      ctx.fill();
    }
    ctx.restore();
  }

  // Settle into one solid film so the corners are fully covered.
  const settle = Math.max(0, (progress - 0.8) / 0.2);
  if (settle > 0) {
    drawFullCover(ctx, w, h, run.target, Math.min(1, settle));
  }
}

function SunIcon() {
  return (
    <svg className="theme-toggle-icon" viewBox="0 0 16 16" aria-hidden="true" focusable="false">
      <circle cx="8" cy="8" r="3.1" fill="currentColor" />
      <path
        d="M8 1.2v1.7M8 13.1v1.7M1.2 8h1.7M13.1 8h1.7M3.2 3.2l1.2 1.2M11.6 11.6l1.2 1.2M12.8 3.2l-1.2 1.2M4.4 11.6l-1.2 1.2"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.4"
        strokeLinecap="round"
      />
    </svg>
  );
}

function MoonIcon() {
  return (
    <svg className="theme-toggle-icon" viewBox="0 0 16 16" aria-hidden="true" focusable="false">
      <path
        d="M12.9 10.3A5.6 5.6 0 0 1 5.7 3.1a.6.6 0 0 0-.8-.7 6.4 6.4 0 1 0 8.7 8.7.6.6 0 0 0-.7-.8Z"
        fill="currentColor"
      />
    </svg>
  );
}

/**
 * Ferrofluid dark mode switch inspired by the Lodestone component.
 *
 * The glossy black drop is pulled along its channel by the pointer. Pressing
 * the switch drags the drop to the other side, erupts into spikes, and floods
 * the whole viewport with the new background before the theme switches.
 */
export default function ThemeToggle() {
  const theme = useTheme();
  const buttonRef = useRef<HTMLButtonElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [run, setRun] = useState<FloodRun | null>(null);
  const busy = run !== null;
  const displayedTheme: Theme = run?.target ?? theme;

  useEffect(() => {
    if (!run) {
      return;
    }
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext('2d');
    if (!canvas || !ctx) {
      // Canvas is unavailable (old browser or test DOM): switch immediately.
      setTheme(run.target);
      setRun(null);
      return;
    }

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const w = window.innerWidth;
    const h = window.innerHeight;
    canvas.width = Math.max(1, Math.round(w * dpr));
    canvas.height = Math.max(1, Math.round(h * dpr));
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    // Snap theme colours while the flood covers the page, so its fade reveals
    // the finished dark or light UI instead of half-finished transitions.
    document.documentElement.classList.add('ff-flooding');

    const start = performance.now();
    let committed = false;
    let frameId = 0;

    const commit = () => {
      if (!committed) {
        committed = true;
        setTheme(run.target);
      }
    };

    const frame = (now: number) => {
      const elapsed = now - start;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);

      if (elapsed < PULL_MS) {
        frameId = requestAnimationFrame(frame);
        return;
      }

      const floodElapsed = elapsed - PULL_MS;
      if (floodElapsed < FLOOD_MS) {
        drawFlood(ctx, w, h, run, floodElapsed / FLOOD_MS, floodElapsed);
        frameId = requestAnimationFrame(frame);
        return;
      }

      // The film is now solid. Switch the page behind it, then fade the film out.
      commit();
      const fadeElapsed = floodElapsed - FLOOD_MS;
      if (fadeElapsed >= FADE_MS) {
        ctx.clearRect(0, 0, w, h);
        document.documentElement.classList.remove('ff-flooding');
        setRun(null);
        return;
      }
      drawFullCover(ctx, w, h, run.target, 1 - easeOutCubic(fadeElapsed / FADE_MS));
      frameId = requestAnimationFrame(frame);
    };

    frameId = requestAnimationFrame(frame);
    return () => {
      cancelAnimationFrame(frameId);
      document.documentElement.classList.remove('ff-flooding');
      // Navigating away mid-animation must still apply the chosen theme.
      if (!committed) {
        commit();
      }
    };
  }, [run]);

  function handleClick() {
    if (run) {
      return;
    }
    const next: Theme = theme === 'dark' ? 'light' : 'dark';
    if (prefersReducedMotion() || typeof requestAnimationFrame !== 'function') {
      setTheme(next);
      return;
    }
    const rect = buttonRef.current?.getBoundingClientRect();
    setRun({
      target: next,
      originX: rect ? rect.left + rect.width / 2 : window.innerWidth - 48,
      originY: rect ? rect.top + rect.height / 2 : 24,
    });
  }

  function handlePointerMove(event: PointerEvent<HTMLButtonElement>) {
    if (event.pointerType === 'touch' || run) {
      return;
    }
    const button = event.currentTarget;
    const rect = button.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0) {
      return;
    }
    const dx = (event.clientX - (rect.left + rect.width / 2)) / (rect.width / 2);
    const dy = (event.clientY - (rect.top + rect.height / 2)) / (rect.height / 2);
    button.style.setProperty('--mag-x', `${(Math.max(-1, Math.min(1, dx)) * 2.4).toFixed(2)}px`);
    button.style.setProperty('--mag-y', `${(Math.max(-1, Math.min(1, dy)) * 1.8).toFixed(2)}px`);
  }

  function resetMagnet(event: PointerEvent<HTMLButtonElement>) {
    if (run) {
      return;
    }
    event.currentTarget.style.removeProperty('--mag-x');
    event.currentTarget.style.removeProperty('--mag-y');
  }

  const label = displayedTheme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode';

  return (
    <>
      <button
        ref={buttonRef}
        type="button"
        role="switch"
        aria-checked={theme === 'dark'}
        aria-label="Dark mode"
        aria-busy={busy}
        title={label}
        className={`theme-toggle${theme === 'dark' ? ' is-dark' : ''}${run ? ' is-animating' : ''}`}
        data-target={run?.target}
        onClick={handleClick}
        onPointerMove={handlePointerMove}
        onPointerLeave={resetMagnet}
        onPointerCancel={resetMagnet}
      >
        <span className="theme-toggle-channel" aria-hidden="true" />
        <span className="theme-toggle-drop" aria-hidden="true">
          <span className="theme-toggle-spike theme-toggle-spike-1" />
          <span className="theme-toggle-spike theme-toggle-spike-2" />
          <span className="theme-toggle-spike theme-toggle-spike-3" />
          <span className="theme-toggle-spike theme-toggle-spike-4" />
          <span className="theme-toggle-spike theme-toggle-spike-5" />
          <span className="theme-toggle-spike theme-toggle-spike-6" />
          <span className="theme-toggle-drop-body">
            <span className="theme-toggle-drop-shine" />
            {displayedTheme === 'dark' ? <MoonIcon /> : <SunIcon />}
          </span>
        </span>
      </button>
      {run &&
        createPortal(
          <canvas ref={canvasRef} className="ferrofluid-flood" aria-hidden="true" />,
          document.body,
        )}
    </>
  );
}
