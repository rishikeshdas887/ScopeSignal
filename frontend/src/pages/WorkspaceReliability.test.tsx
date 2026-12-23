import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import WorkspacePage from './WorkspacePage';
import { SAMPLE_REQUEST } from '../sampleRequest';
import { SESSION_ID, sampleSession } from '../test/fixtures';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
});

function ok(data: unknown) {
  return { ok: true, status: 200, json: async () => data };
}

describe('WorkspacePage cold start', () => {
  it('shows the wake-up copy, then analysis copy, and sends one POST', async () => {
    let resolveHealth: (value: unknown) => void = () => {};
    const healthPromise = new Promise((resolve) => {
      resolveHealth = resolve;
    });
    let resolvePost: (value: unknown) => void = () => {};
    const postPromise = new Promise((resolve) => {
      resolvePost = resolve;
    });
    const fetchMock = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return healthPromise;
      return postPromise;
    });
    vi.stubGlobal('fetch', fetchMock);
    const navigate = vi.fn();
    const user = userEvent.setup();
    render(<WorkspacePage navigate={navigate} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Connecting to ScopeSignal');
    expect(screen.getByRole('status')).toHaveTextContent('may need a moment to wake up');

    resolveHealth(ok({ status: 'UP' }));
    expect(await screen.findByRole('status')).toHaveTextContent('ScopeSignal is ready. Analysing your request');

    resolvePost(ok({ session: sampleSession(), accessToken: 'token' }));
    await waitFor(() => expect(navigate).toHaveBeenCalledWith(`/analysis/${SESSION_ID}`), { timeout: 3500 });
    const postCalls = fetchMock.mock.calls.filter(
      ([, init]) => (init as RequestInit | undefined)?.method === 'POST',
    );
    expect(postCalls).toHaveLength(1);
  }, 10000);

  it('shows the Vase bloom with the real backend counts and opens the session on Done', async () => {
    const fetchMock = vi.fn((input: RequestInfo | URL) => {
      if (String(input).endsWith('/api/health')) return Promise.resolve(ok({ status: 'UP' }));
      return Promise.resolve(ok({ session: sampleSession(), accessToken: 'token' }));
    });
    vi.stubGlobal('fetch', fetchMock);
    const navigate = vi.fn();
    const user = userEvent.setup();
    render(<WorkspacePage navigate={navigate} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    const dialog = await screen.findByRole('dialog', { name: 'Scope ready' });
    expect(dialog).toHaveAttribute('aria-modal', 'true');
    expect(dialog).toHaveTextContent('Found 4 requirements and 2 clarification questions.');
    expect(screen.getByRole('button', { name: 'Done' })).toHaveFocus();
    expect(navigate).not.toHaveBeenCalledWith(`/analysis/${SESSION_ID}`);

    await user.click(screen.getByRole('button', { name: 'Done' }));
    expect(navigate).toHaveBeenCalledWith(`/analysis/${SESSION_ID}`);
  });

  it('closes the Vase bloom and keeps the form usable when the user cancels', async () => {
    const fetchMock = vi.fn((input: RequestInfo | URL) => {
      if (String(input).endsWith('/api/health')) return Promise.resolve(ok({ status: 'UP' }));
      return new Promise(() => {
        // Keep the POST pending.
      });
    });
    vi.stubGlobal('fetch', fetchMock);
    const navigate = vi.fn();
    const user = userEvent.setup();
    render(<WorkspacePage navigate={navigate} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(await screen.findByRole('dialog', { name: 'Reading your request' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Cancel' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(screen.getByRole('button', { name: 'Analyse request' })).toBeEnabled();
    expect(screen.getByLabelText('Original request text')).toHaveValue(SAMPLE_REQUEST);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('blocks duplicate submissions from repeated clicks', async () => {
    const fetchMock = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
      if (String(input).endsWith('/api/health')) return Promise.resolve(ok({ status: 'UP' }));
      return new Promise(() => {
        // Keep the POST pending.
      });
    });
    vi.stubGlobal('fetch', fetchMock);
    const navigate = vi.fn();
    const user = userEvent.setup();
    render(<WorkspacePage navigate={navigate} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    const button = screen.getByRole('button', { name: 'Analyse request' });
    fireEvent.click(button);
    fireEvent.click(button);
    fireEvent.click(button);

    await waitFor(() => {
      const posts = fetchMock.mock.calls.filter(
        ([, init]) => (init as RequestInit | undefined)?.method === 'POST',
      );
      expect(posts).toHaveLength(1);
    });
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not send the POST or update state after the user navigates away', async () => {
    let resolveHealth: (value: unknown) => void = () => {};
    const healthPromise = new Promise((resolve) => {
      resolveHealth = resolve;
    });
    const fetchMock = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
      if (String(input).endsWith('/api/health')) return healthPromise;
      return Promise.resolve(ok({}));
    });
    vi.stubGlobal('fetch', fetchMock);
    const navigate = vi.fn();
    const user = userEvent.setup();
    const { unmount } = render(<WorkspacePage navigate={navigate} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));
    expect(fetchMock).toHaveBeenCalledTimes(1);

    unmount();
    resolveHealth(ok({ status: 'UP' }));
    await new Promise((resolve) => setTimeout(resolve, 10));

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('keeps the request text and shows the server error on AI_TIMEOUT', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: false,
      status: 504,
      json: async () => ({ error: { code: 'AI_TIMEOUT', message: 'The AI service did not respond in time.', fields: {} } }),
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<WorkspacePage navigate={vi.fn()} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('did not respond in time');
    expect(screen.getByLabelText('Original request text')).toHaveValue(SAMPLE_REQUEST);
    // Health check only; no POST was sent after the application error.
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
