import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ThemeToggle from './ThemeToggle';
import { initTheme, THEME_STORAGE_KEY } from './themeStore';

function stubMotion(reduceMotion: boolean) {
  vi.stubGlobal(
    'matchMedia',
    vi.fn((query: string) => ({
      matches: query.includes('prefers-reduced-motion') ? reduceMotion : false,
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  );
}

beforeEach(() => {
  window.localStorage.clear();
  document.documentElement.removeAttribute('data-theme');
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  window.localStorage.clear();
  document.documentElement.removeAttribute('data-theme');
  document.documentElement.style.colorScheme = '';
  initTheme();
});

describe('ThemeToggle', () => {
  it('switches instantly with reduced motion and saves the choice', () => {
    stubMotion(true);
    initTheme();
    render(<ThemeToggle />);

    const toggle = screen.getByRole('switch', { name: 'Dark mode' });
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    expect(document.documentElement.dataset.theme).toBe('light');

    fireEvent.click(toggle);

    expect(toggle).toHaveAttribute('aria-checked', 'true');
    expect(toggle).toHaveAttribute('title', 'Switch to light mode');
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');
    expect(document.querySelector('.ferrofluid-flood')).toBeNull();

    fireEvent.click(toggle);

    expect(toggle).toHaveAttribute('aria-checked', 'false');
    expect(document.documentElement.dataset.theme).toBe('light');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('light');
  });

  it('runs the ferrofluid flood, switches theme at full cover, then cleans up', () => {
    stubMotion(false);
    initTheme();
    vi.spyOn(performance, 'now').mockReturnValue(0);

    let nextId = 1;
    const frames = new Map<number, FrameRequestCallback>();
    vi.stubGlobal(
      'requestAnimationFrame',
      vi.fn((callback: FrameRequestCallback) => {
        const id = nextId;
        nextId += 1;
        frames.set(id, callback);
        return id;
      }),
    );
    vi.stubGlobal(
      'cancelAnimationFrame',
      vi.fn((id: number) => {
        frames.delete(id);
      }),
    );

    const gradient = { addColorStop: vi.fn() };
    const ctx = {
      globalAlpha: 1,
      fillStyle: '',
      strokeStyle: '',
      lineWidth: 1,
      setTransform: vi.fn(),
      clearRect: vi.fn(),
      fillRect: vi.fn(),
      beginPath: vi.fn(),
      moveTo: vi.fn(),
      lineTo: vi.fn(),
      closePath: vi.fn(),
      createRadialGradient: vi.fn(() => gradient),
      fill: vi.fn(),
      stroke: vi.fn(),
      save: vi.fn(),
      restore: vi.fn(),
      clip: vi.fn(),
      arc: vi.fn(),
    };
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(
      ctx as unknown as CanvasRenderingContext2D,
    );

    render(<ThemeToggle />);
    const toggle = screen.getByRole('switch', { name: 'Dark mode' });
    fireEvent.click(toggle);

    // The page must stay light while the drop is pulled and the fluid grows.
    expect(toggle).toHaveAttribute('aria-busy', 'true');
    expect(toggle).toHaveAttribute('data-target', 'dark');
    expect(document.querySelector('.ferrofluid-flood')).not.toBeNull();
    expect(document.documentElement.dataset.theme).toBe('light');

    const step = (time: number) => {
      const pending = [...frames.values()];
      frames.clear();
      act(() => {
        pending.forEach((callback) => callback(time));
      });
    };

    step(0);
    step(200);
    expect(document.documentElement.dataset.theme).toBe('light');

    step(720);
    expect(document.documentElement.dataset.theme).toBe('light');
    expect(ctx.fill).toHaveBeenCalled();
    expect(ctx.stroke).toHaveBeenCalled();

    // At 320ms + 700ms the flood is solid. The theme switches behind it.
    step(1060);
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(toggle).toHaveAttribute('aria-checked', 'true');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');
    expect(document.querySelector('.ferrofluid-flood')).not.toBeNull();

    // After the fade the overlay is removed.
    step(1550);
    expect(document.querySelector('.ferrofluid-flood')).toBeNull();
    expect(toggle).toHaveAttribute('aria-busy', 'false');
  });
});
