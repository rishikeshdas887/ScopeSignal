import { useSyncExternalStore } from 'react';

export type Theme = 'light' | 'dark';

export const THEME_STORAGE_KEY = 'scopesignal-theme';
const DARK_QUERY = '(prefers-color-scheme: dark)';
const THEME_COLORS: Record<Theme, string> = {
  light: '#f7f4ee',
  dark: '#080c13',
};

let currentTheme: Theme = 'light';
let storageListenerAttached = false;
let systemListenerCleanup: (() => void) | null = null;
const listeners = new Set<() => void>();

function isTheme(value: unknown): value is Theme {
  return value === 'light' || value === 'dark';
}

function readStoredTheme(): Theme | null {
  if (typeof window === 'undefined') {
    return null;
  }
  try {
    const value = window.localStorage.getItem(THEME_STORAGE_KEY);
    return isTheme(value) ? value : null;
  } catch {
    return null;
  }
}

function writeStoredTheme(theme: Theme): void {
  if (typeof window === 'undefined') {
    return;
  }
  try {
    window.localStorage.setItem(THEME_STORAGE_KEY, theme);
  } catch {
    // Private browsing can block storage. The theme still applies for this visit.
  }
}

function systemTheme(): Theme {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
    return 'light';
  }
  return window.matchMedia(DARK_QUERY).matches ? 'dark' : 'light';
}

function applyTheme(theme: Theme): void {
  if (typeof document === 'undefined') {
    return;
  }
  const root = document.documentElement;
  root.dataset.theme = theme;
  root.style.colorScheme = theme;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) {
    meta.setAttribute('content', THEME_COLORS[theme]);
  }
}

function emit(): void {
  listeners.forEach((listener) => listener());
}

function attachListeners(): void {
  if (typeof window === 'undefined') {
    return;
  }
  if (!storageListenerAttached) {
    storageListenerAttached = true;
    window.addEventListener('storage', (event) => {
      if (event.key !== THEME_STORAGE_KEY) {
        return;
      }
      const next = isTheme(event.newValue) ? event.newValue : systemTheme();
      setTheme(next, { persist: false });
    });
  }

  systemListenerCleanup?.();
  systemListenerCleanup = null;
  if (typeof window.matchMedia === 'function') {
    const query = window.matchMedia(DARK_QUERY);
    const onChange = (event: { matches: boolean }) => {
      // A saved choice wins over the operating-system setting.
      if (readStoredTheme() === null) {
        setTheme(event.matches ? 'dark' : 'light', { persist: false });
      }
    };
    query.addEventListener?.('change', onChange);
    systemListenerCleanup = () => query.removeEventListener?.('change', onChange);
  }
}

/** Reads the saved or system theme and applies it to the document root. */
export function initTheme(): Theme {
  const theme = readStoredTheme() ?? systemTheme();
  currentTheme = theme;
  applyTheme(theme);
  attachListeners();
  emit();
  return theme;
}

export function setTheme(theme: Theme, options: { persist?: boolean } = {}): void {
  const persist = options.persist ?? true;
  const changed = currentTheme !== theme;
  currentTheme = theme;
  // Apply to the DOM first so the background switches before React re-renders.
  applyTheme(theme);
  if (persist) {
    writeStoredTheme(theme);
  }
  if (changed) {
    emit();
  }
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function getSnapshot(): Theme {
  return currentTheme;
}

function getServerSnapshot(): Theme {
  return 'light';
}

export function useTheme(): Theme {
  return useSyncExternalStore(subscribe, getSnapshot, getServerSnapshot);
}
