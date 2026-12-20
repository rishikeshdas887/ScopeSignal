import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import App from './App';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
  window.history.replaceState({}, '', '/');
});

describe('App routing', () => {
  it('renders the workspace at the root path', () => {
    render(<App />);
    expect(screen.getByRole('heading', { name: 'Turn a vague request into a clear scope.' })).toBeInTheDocument();
    expect(screen.getByText('ScopeSignal')).toBeInTheDocument();
  });

  it('shows a not-found page for unknown paths and returns to the workspace', async () => {
    window.history.replaceState({}, '', '/does-not-exist');
    const user = userEvent.setup();
    render(<App />);

    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Back to workspace' }));
    expect(screen.getByRole('heading', { name: 'Turn a vague request into a clear scope.' })).toBeInTheDocument();
  });

  it('renders the analysis page for an analysis path', async () => {
    window.history.replaceState({}, '', '/analysis/abc-123');
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => {
          const { sampleSession } = await import('./test/fixtures');
          return sampleSession();
        },
      }),
    );
    render(<App />);

    expect(await screen.findByRole('heading', { name: 'Analysis' })).toBeInTheDocument();
  });

  it('does not crash on a malformed analysis id in the URL', async () => {
    window.history.replaceState({}, '', '/analysis/%E0%A4%A');
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));
    render(<App />);

    expect(await screen.findByRole('alert')).toHaveTextContent('Could not reach the ScopeSignal server');
  });
});
