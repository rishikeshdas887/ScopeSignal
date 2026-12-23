import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ShareTab from './ShareTab';
import { sampleSession } from '../test/fixtures';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
});

function ok(data: unknown, status = 200) {
  return { ok: true, status, json: async () => data };
}

describe('ShareTab', () => {
  it('shows only approved questions and creates a one-time invitation link', async () => {
    const session = sampleSession();
    session.analysis.questions = session.analysis.questions.map((q, i) => ({
      ...q,
      approved: i === 0,
    }));
    const invitation = {
      id: 'inv-1',
      status: 'ACTIVE',
      createdAt: '2026-12-22T00:00:00Z',
      expiresAt: '2026-12-29T00:00:00Z',
      respondedAt: null,
      feedbackRequested: false,
      feedbackSubmitted: false,
      briefPublished: false,
    };
    let created = false;
    const fetchMock = vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (method === 'GET') return Promise.resolve(ok(created ? [invitation] : []));
      if (url.endsWith('/invitations')) {
        created = true;
        return Promise.resolve(ok({ invitation, token: 'secret-token-1234567890' }, 201));
      }
      return Promise.resolve(ok(invitation));
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<ShareTab session={session} />);

    expect(await screen.findByText('No invitations yet. Generate a link to invite your client.')).toBeInTheDocument();
    const preview = screen.getByRole('heading', { name: 'Questions shared with the client' }).closest('section')!;
    expect(preview.querySelectorAll('.preview-list li')).toHaveLength(1);

    await user.click(screen.getByRole('button', { name: 'Generate secure invitation link' }));

    const linkInput = await screen.findByLabelText('Invitation link (shown once)');
    expect(linkInput).toHaveValue(`${window.location.origin}/client/secret-token-1234567890`);
    expect(screen.getByText('Invitation link created. Copy it now: the full link is shown only once.')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText('Active')).toBeInTheDocument());
  });
});
