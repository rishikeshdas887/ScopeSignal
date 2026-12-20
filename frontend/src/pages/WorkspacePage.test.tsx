import { render, screen } from '@testing-library/react';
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

describe('WorkspacePage', () => {
  it('asks for a request when the text area is empty', async () => {
    const user = userEvent.setup();
    render(<WorkspacePage navigate={vi.fn()} />);

    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(screen.getByRole('alert')).toHaveTextContent('Paste the client request before analysing.');
  });

  it('rejects a request that is too short and does not call the API', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<WorkspacePage navigate={vi.fn()} />);

    await user.type(screen.getByLabelText('Original request text'), 'Build a website.');
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(screen.getByRole('alert')).toHaveTextContent('too short');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('fills the sample request and shows a live character count', async () => {
    const user = userEvent.setup();
    render(<WorkspacePage navigate={vi.fn()} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));

    expect(screen.getByLabelText('Original request text')).toHaveValue(SAMPLE_REQUEST);
    expect(screen.getByText(/characters/)).toHaveTextContent(SAMPLE_REQUEST.length.toLocaleString());
  });

  it('submits a valid request, stores the session and opens the analysis page', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({ session: sampleSession(), accessToken: 'tab-access-token' }),
    });
    vi.stubGlobal('fetch', fetchMock);
    const navigate = vi.fn();
    const user = userEvent.setup();
    render(<WorkspacePage navigate={navigate} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(await screen.findByRole('button', { name: 'Analyse request' })).toBeEnabled();
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/analyses',
      expect.objectContaining({ method: 'POST', body: JSON.stringify({ requestText: SAMPLE_REQUEST }) }),
    );
    expect(navigate).toHaveBeenCalledWith(`/analysis/${SESSION_ID}`);
    expect(sessionStorage.getItem('scopesignal.lastSessionId')).toBe(SESSION_ID);
    expect(sessionStorage.getItem(`scopesignal.sessionToken.${SESSION_ID}`)).toBe('tab-access-token');
  });

  it('shows the server error message and keeps the request text', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: false,
      status: 504,
      json: async () => ({
        error: { code: 'AI_TIMEOUT', message: 'The AI service did not respond in time. Please try again.', fields: {} },
      }),
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<WorkspacePage navigate={vi.fn()} />);

    await user.click(screen.getByRole('button', { name: 'Use sample request' }));
    await user.click(screen.getByRole('button', { name: 'Analyse request' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('did not respond in time');
    expect(screen.getByLabelText('Original request text')).toHaveValue(SAMPLE_REQUEST);
  });
});
