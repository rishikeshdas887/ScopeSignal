import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import AnalysisPage from './AnalysisPage';
import { SESSION_ID, sampleApprovedSession, sampleResponses, sampleSession } from '../test/fixtures';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function mockSessionOk() {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue({ ok: true, json: async () => sampleSession() }),
  );
}

describe('AnalysisPage', () => {
  it('shows the original request and the three requirement groups', async () => {
    mockSessionOk();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    expect(await screen.findByRole('heading', { name: 'Analysis' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Original request' })).toBeInTheDocument();
    expect(screen.getByText(/The client will provide the content/)).toBeInTheDocument();

    expect(screen.getByRole('heading', { name: /Confirmed/ })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /Unclear/ })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /Missing/ })).toBeInTheDocument();

    expect(screen.getByText('The website must contain five pages.')).toBeInTheDocument();
    // The same sentence appears as a MISSING requirement and as a missing decision.
    expect(screen.getAllByText(/The names of the pages are not specified/).length).toBeGreaterThanOrEqual(2);
  });

  it('shows evidence source and review state for each claim', async () => {
    mockSessionOk();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });

    expect(screen.getByText('“five-page website”')).toBeInTheDocument();
    expect(screen.getAllByText('✓ verified in source').length).toBeGreaterThanOrEqual(2);

    const reviewCard = screen.getByText('The site must have a booking form.').closest('article')!;
    expect(within(reviewCard).getByText(/Needs review:/)).toBeInTheDocument();
    expect(within(reviewCard).getByText('“booking form”')).toBeInTheDocument();
    expect(within(reviewCard).getByText('! not verified')).toBeInTheDocument();
    expect(within(reviewCard).getByText('Source: AI suggestion (not client text)')).toBeInTheDocument();

    expect(screen.getByRole('status')).toHaveTextContent(/1 item needs your review/);
  });

  it('lists vague words and missing decisions', async () => {
    mockSessionOk();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });

    expect(screen.getByRole('heading', { name: 'Vague words that need clarification' })).toBeInTheDocument();
    expect(screen.getByText(/Design direction is a matter of taste/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Decisions still missing' })).toBeInTheDocument();
  });

  it('switches to the Clarifications tab and shows the question editor', async () => {
    mockSessionOk();
    const user = userEvent.setup();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });
    expect(screen.getByRole('tab', { name: /Requirements/ })).toHaveAttribute('aria-selected', 'true');

    await user.click(screen.getByRole('tab', { name: /Clarifications/ }));

    expect(screen.getByRole('heading', { name: /Clarification questions/ })).toBeInTheDocument();
    expect(screen.getByDisplayValue('What is the target delivery date?')).toBeInTheDocument();
    expect(screen.getByText('Clarifications', { selector: '.eyebrow' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /Confirmed/ })).not.toBeInTheDocument();
  });

  it('moves between tabs with the arrow keys and keeps focus on the active tab', async () => {
    mockSessionOk();
    const user = userEvent.setup();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });
    const requirementsTab = screen.getByRole('tab', { name: /Requirements/ });
    requirementsTab.focus();
    await user.keyboard('{ArrowRight}');

    const clarificationsTab = screen.getByRole('tab', { name: /Clarifications/ });
    expect(clarificationsTab).toHaveAttribute('aria-selected', 'true');
    expect(clarificationsTab).toHaveFocus();
    expect(requirementsTab).toHaveAttribute('tabindex', '-1');

    await user.keyboard('{ArrowLeft}');
    expect(requirementsTab).toHaveAttribute('aria-selected', 'true');
    expect(requirementsTab).toHaveFocus();

    await user.keyboard('{ArrowRight}{ArrowRight}');
    const responsesTab = screen.getByRole('tab', { name: /Client responses/ });
    expect(responsesTab).toHaveAttribute('aria-selected', 'true');
    expect(responsesTab).toHaveFocus();

    await user.keyboard('{Home}');
    expect(requirementsTab).toHaveAttribute('aria-selected', 'true');
    expect(requirementsTab).toHaveFocus();
  });

  it('shows all six sections with plain labels and no misleading step count', async () => {
    mockSessionOk();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });
    const tabs = screen.getAllByRole('tab');
    expect(tabs).toHaveLength(6);
    expect(tabs.map((tab) => tab.textContent?.trim())).toEqual([
      'Requirements',
      expect.stringMatching(/^Clarifications/),
      expect.stringMatching(/^Client responses/),
      'Scope brief',
      'Client portal',
      'Clarity & ledger',
    ]);
    expect(screen.queryByText(/Step \d of \d/)).not.toBeInTheDocument();
    expect(screen.queryByText(/^\d+ · /)).not.toBeInTheDocument();
    expect(screen.getByRole('tablist', { name: 'Analysis sections' })).toBeInTheDocument();
    expect(tabs[0]).toHaveAttribute('aria-selected', 'true');
    expect(tabs[0]).toHaveAttribute('tabindex', '0');
    tabs.slice(1).forEach((tab) => expect(tab).toHaveAttribute('tabindex', '-1'));
  });

  it('opens the Client responses tab with the response form', async () => {
    mockSessionOk();
    const user = userEvent.setup();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });
    await user.click(screen.getByRole('tab', { name: /Client responses/ }));

    expect(screen.getByRole('heading', { name: /Client responses/ })).toBeInTheDocument();
    expect(screen.getByText('Client responses', { selector: '.eyebrow' })).toBeInTheDocument();
    expect(screen.getByLabelText('Client response text')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /Confirmed/ })).not.toBeInTheDocument();
  });

  it('shows a clear error for an unknown or expired session', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 404,
        json: async () => ({
          error: { code: 'NOT_FOUND', message: 'This analysis session was not found. It may have expired.', fields: {} },
        }),
      }),
    );
    const navigate = vi.fn();
    const user = userEvent.setup();
    render(<AnalysisPage sessionId="missing" navigate={navigate} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('was not found');

    await user.click(screen.getByRole('button', { name: 'Back to workspace' }));
    expect(navigate).toHaveBeenCalledWith('/');
  });

  it('accepts a flagged requirement and clears the review warning', async () => {
    const session = sampleSession();
    const accepted = {
      ...session.analysis.requirements[3],
      reviewState: 'ACCEPTED',
      reviewNote: 'Accepted by the freelancer after review.',
    };
    const fetchMock = vi.fn().mockImplementation(async (url: string, init?: RequestInit) => {
      if (init?.method === 'POST' && url.endsWith('/requirements/req-4/review')) {
        return { ok: true, status: 200, json: async () => accepted };
      }
      return { ok: true, status: 200, json: async () => session };
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    const card = (await screen.findByText('The site must have a booking form.')).closest('article')!;
    expect(screen.getByRole('status')).toHaveTextContent(/1 item needs your review/);
    await user.click(within(card).getByRole('button', { name: 'Accept requirement' }));

    expect(await within(card).findByText('Requirement accepted.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/requirements/req-4/review`,
      expect.objectContaining({ method: 'POST', body: JSON.stringify({ decision: 'ACCEPT' }) }),
    );
    expect(within(card).queryByText(/Needs review:/)).not.toBeInTheDocument();
    expect(screen.queryByText(/item needs your review/)).not.toBeInTheDocument();
    expect(within(card).queryByRole('button', { name: 'Accept requirement' })).not.toBeInTheDocument();
  });

  it('edits a requirement text and classification through the API', async () => {
    const session = sampleSession();
    const original = session.analysis.requirements[0];
    const updated = {
      ...original,
      text: 'The website must have five pages.',
      reviewState: 'EDITED_BY_FREELANCER',
      evidence: { ...original.evidence, sourceType: 'FREELANCER_EDIT', sourceId: 'freelancer-edit-req-1' },
    };
    const fetchMock = vi.fn().mockImplementation(async (url: string, init?: RequestInit) => {
      if (init?.method === 'PUT' && url.endsWith('/requirements/req-1')) {
        return { ok: true, status: 200, json: async () => updated };
      }
      return { ok: true, status: 200, json: async () => session };
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    const card = (await screen.findByText('The website must contain five pages.')).closest('article')!;
    await user.click(within(card).getByRole('button', { name: 'Edit requirement' }));
    const textField = within(card).getByLabelText('Requirement text');
    await user.clear(textField);
    await user.type(textField, '  The website must have five pages.  ');
    await user.click(within(card).getByRole('button', { name: 'Save requirement' }));

    expect(await within(card).findByText('Requirement updated.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/requirements/req-1`,
      expect.objectContaining({
        method: 'PUT',
        body: JSON.stringify({ text: 'The website must have five pages.', status: 'CONFIRMED' }),
      }),
    );
    expect(within(card).getByText('The website must have five pages.')).toBeInTheDocument();
    expect(within(card).getByText('Source: Freelancer edit')).toBeInTheDocument();
  });

  it('refreshes the requirements list after a reviewed answer is applied to the brief', async () => {
    const base = { ...sampleApprovedSession(), responses: sampleResponses() };
    const applied = sampleResponses();
    applied[0].answers[0] = { ...applied[0].answers[0], appliedRequirementId: 'req-10' };
    const req10 = {
      id: 'req-10',
      category: 'DATE_MILESTONE',
      text: 'Launch deadline: 15 March 2027.',
      status: 'CONFIRMED',
      evidence: {
        quote: 'The target delivery date is 15 March 2027.',
        sourceType: 'CLIENT_RESPONSE',
        sourceId: 'response-1',
        verified: true,
        verificationNote: 'Quotation found in the client response.',
      },
      reviewState: 'EDITED_BY_FREELANCER',
      reviewNote: '',
      duplicateOf: null,
      contradicts: [],
    };
    const refreshed = {
      ...base,
      updatedAt: '2026-12-20T02:00:00Z',
      analysis: { ...base.analysis, requirements: [...base.analysis.requirements, req10] },
      responses: applied,
    };
    let appliedSaved = false;
    const fetchMock = vi.fn().mockImplementation(async (url: string, init?: RequestInit) => {
      if (init?.method === 'PUT' && url.includes('/responses/resp-1/answers/a-1-1')) {
        appliedSaved = true;
        return { ok: true, status: 200, json: async () => ({ responses: applied }) };
      }
      return { ok: true, status: 200, json: async () => (appliedSaved ? refreshed : base) };
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<AnalysisPage sessionId={SESSION_ID} navigate={vi.fn()} />);

    await screen.findByRole('heading', { name: 'Analysis' });
    await user.click(screen.getByRole('tab', { name: /Client responses/ }));
    const card = screen.getByRole('article', { name: 'What is the target delivery date?' });
    await user.click(within(card).getByLabelText('Use this answer in the scope brief'));
    await user.click(within(card).getByRole('button', { name: 'Save answer review' }));
    expect(
      await within(card).findByText('Answer review saved and added to the scope brief.'),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('tab', { name: /^Requirements/ }));
    const newCard = (await screen.findByText('Launch deadline: 15 March 2027.')).closest('article')!;
    expect(within(newCard).getByText('Source: Client response')).toBeInTheDocument();
    // A reviewed client answer is changed in the Client responses tab, not here.
    expect(within(newCard).queryByRole('button', { name: 'Edit requirement' })).not.toBeInTheDocument();
  });
});
