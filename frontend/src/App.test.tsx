import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import App from './App';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
  window.history.replaceState({}, '', '/');
});

function portalView() {
  return {
    status: 'ACTIVE',
    expiresAt: '2027-01-01T00:00:00Z',
    introduction: 'You received this link because a project team wants to clarify the requirements.',
    projectTitle: 'Project scope clarification',
    questions: [],
    alreadyResponded: false,
    brief: null,
    feedbackRequested: false,
    feedbackSubmitted: false,
    privacyNotice: 'We do not ask for your name, email or phone number.',
  };
}

describe('App routing', () => {
  it('asks for a role at the root, then opens the workspace for a freelancer', async () => {
    render(<App />);
    expect(screen.getByText('ScopeSignal')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Are you a freelancer or a client?' })).toBeInTheDocument();
    expect(
      screen.queryByRole('heading', { name: 'Turn vague requests into clear scope.' }),
    ).not.toBeInTheDocument();

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /Continue as freelancer/ }));
    expect(await screen.findByRole('heading', { name: 'Turn vague requests into clear scope.' })).toBeInTheDocument();
  });

  it('shows clear role-specific explanatory text on the role screen', () => {
    render(<App />);

    expect(
      screen.getByText(
        "Create a clear project scope from your client's request and invite them to resolve missing details.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        'Open the invitation shared by your freelancer, answer clarification questions and review the agreed scope.',
      ),
    ).toBeInTheDocument();
    expect(screen.getByText(/Clients cannot\s+create analyses or invitation links/)).toBeInTheDocument();
  });

  it('sends a client from the role screen to the client access screen', async () => {
    const user = userEvent.setup();
    render(<App />);

    await user.click(screen.getByRole('button', { name: /Continue as client/ }));
    expect(window.location.pathname).toBe('/client');
    expect(await screen.findByRole('heading', { name: 'Open your invitation' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Are you a freelancer or a client?' })).not.toBeInTheDocument();
  });

  it('loads a direct invitation link immediately without asking for the link again', async () => {
    window.history.replaceState({}, '', '/client/direct-token-1234567890');
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => portalView(),
    });
    vi.stubGlobal('fetch', fetchMock);
    render(<App />);

    expect(await screen.findByRole('heading', { name: 'Project scope clarification' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Invitation link or code')).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Open your invitation' })).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Are you a freelancer or a client?' })).not.toBeInTheDocument();
    expect(String(fetchMock.mock.calls[0]?.[0])).toContain('/api/client/direct-token-1234567890');
  });

  it('does not let a client open the freelancer analysis workspace', async () => {
    const user = userEvent.setup();
    render(<App />);

    await user.click(screen.getByRole('button', { name: /Continue as client/ }));
    act(() => {
      window.history.pushState({}, '', '/analysis/abc-123');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });

    expect(await screen.findByRole('heading', { name: 'Open your invitation' })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/client');
    expect(screen.queryByRole('heading', { name: 'Analysis' })).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Turn vague requests into clear scope.' })).not.toBeInTheDocument();
  });

  it('keeps the role question for the reviews link on the role screen', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        json: async () => ({
          sufficient: false,
          submissionCount: 0,
          threshold: 5,
          message: 'Client insights are being collected.',
          label: 'No public statistics yet.',
          overallAverage: null,
          averages: {},
          distribution: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
          trend: [],
          comments: [],
          reviews: [],
        }),
      }),
    );
    const user = userEvent.setup();
    render(<App />);

    await user.click(screen.getByRole('button', { name: 'Read client reviews' }));
    expect(window.location.pathname).toBe('/reviews');
    expect(await screen.findByRole('heading', { name: 'Client insights' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'New analysis' }));
    expect(window.location.pathname).toBe('/');
    expect(screen.getByRole('heading', { name: 'Are you a freelancer or a client?' })).toBeInTheDocument();
  });

  it('opens the public review page directly at /reviews without the role gate', async () => {
    window.history.replaceState({}, '', '/reviews');
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        json: async () => ({
          sufficient: false,
          submissionCount: 0,
          threshold: 5,
          message: 'Client insights are being collected.',
          label: 'No public statistics yet.',
          overallAverage: null,
          averages: {},
          distribution: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
          trend: [],
          comments: [],
          reviews: [],
        }),
      }),
    );
    render(<App />);

    expect(await screen.findByRole('heading', { name: 'Client insights' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Client reviews' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Are you a freelancer or a client?' })).not.toBeInTheDocument();
  });

  it('opens the invitation link pasted on the client screen and skips the role question', async () => {
    window.history.replaceState({}, '', '/client');
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => portalView(),
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<App />);

    expect(screen.queryByRole('heading', { name: 'Are you a freelancer or a client?' })).not.toBeInTheDocument();
    await user.type(
      screen.getByLabelText('Invitation link or code'),
      'http://127.0.0.1:5173/client/invitation-token-1234567890',
    );
    await user.click(screen.getByRole('button', { name: 'Open client portal' }));

    expect(await screen.findByRole('heading', { name: 'Project scope clarification' })).toBeInTheDocument();
    expect(String(fetchMock.mock.calls[0]?.[0])).toContain('/api/client/invitation-token-1234567890');
  });

  it('shows an error for an invalid invitation entry on the client screen', async () => {
    window.history.replaceState({}, '', '/client');
    const user = userEvent.setup();
    render(<App />);

    await user.click(screen.getByRole('button', { name: 'Open client portal' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Paste the invitation link from your project team.');
  });

  it('opens the starting workspace for unknown paths and cleans the address', () => {
    window.history.replaceState({}, '', '/**');
    render(<App />);

    expect(screen.getByRole('heading', { name: 'Turn vague requests into clear scope.' })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/');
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
