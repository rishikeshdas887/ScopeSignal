import { afterEach, describe, expect, it, vi } from 'vitest';
import { initTheme, setTheme, THEME_STORAGE_KEY } from './themeStore';

function stubMatchMedia(options: { dark?: boolean; changeListener?: (event: { matches: boolean }) => void } = {}) {
  const listeners = new Set<(event: { matches: boolean }) => void>();
  const query = {
    matches: options.dark ?? false,
    media: '',
    addEventListener: vi.fn((_type: string, listener: (event: { matches: boolean }) => void) => {
      listeners.add(listener);
      options.changeListener = listener;
    }),
    removeEventListener: vi.fn(),
  };
  vi.stubGlobal(
    'matchMedia',
    vi.fn((media: string) => {
      query.media = media;
      return query;
    }),
  );
  return { query, listeners };
}

afterEach(() => {
  vi.unstubAllGlobals();
  window.localStorage.clear();
  document.documentElement.removeAttribute('data-theme');
  document.documentElement.style.colorScheme = '';
  document.querySelector('meta[name="theme-color"]')?.remove();
  setTheme('light', { persist: false });
});

describe('theme store', () => {
  it('uses a saved dark preference and updates the document root', () => {
    window.localStorage.setItem(THEME_STORAGE_KEY, 'dark');
    stubMatchMedia({ dark: false });
    const meta = document.createElement('meta');
    meta.setAttribute('name', 'theme-color');
    document.head.appendChild(meta);

    expect(initTheme()).toBe('dark');
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(document.documentElement.style.colorScheme).toBe('dark');
    expect(meta.getAttribute('content')).toBe('#080c13');
  });

  it('follows the system dark preference when no choice is saved', () => {
    stubMatchMedia({ dark: true });

    expect(initTheme()).toBe('dark');
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBeNull();
  });

  it('ignores an invalid saved value and uses the fallback', () => {
    window.localStorage.setItem(THEME_STORAGE_KEY, 'purple');
    stubMatchMedia({ dark: false });

    expect(initTheme()).toBe('light');
    expect(document.documentElement.dataset.theme).toBe('light');
  });

  it('applies and saves a chosen theme synchronously', () => {
    stubMatchMedia({ dark: true });
    initTheme();

    setTheme('light');
    expect(document.documentElement.dataset.theme).toBe('light');
    expect(document.documentElement.style.colorScheme).toBe('light');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('light');

    setTheme('dark');
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');
  });

  it('syncs a theme change from another browser tab', () => {
    stubMatchMedia({ dark: false });
    initTheme();
    expect(document.documentElement.dataset.theme).toBe('light');

    window.dispatchEvent(
      new StorageEvent('storage', { key: THEME_STORAGE_KEY, newValue: 'dark' }),
    );
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBeNull();
  });

  it('follows a system change only while no choice is saved', () => {
    const { query, listeners } = stubMatchMedia({ dark: false });
    initTheme();
    const listener = [...listeners][0];
    expect(listener).toBeDefined();

    query.matches = true;
    listener?.({ matches: true });
    expect(document.documentElement.dataset.theme).toBe('dark');

    window.localStorage.setItem(THEME_STORAGE_KEY, 'light');
    listener?.({ matches: true });
    expect(document.documentElement.dataset.theme).toBe('dark');

    query.matches = false;
    listener?.({ matches: false });
    expect(document.documentElement.dataset.theme).toBe('dark');
  });
});
