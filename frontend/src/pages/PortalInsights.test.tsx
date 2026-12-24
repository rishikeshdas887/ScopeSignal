import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ClientPortalPage from './ClientPortalPage';
import InsightsPage from './InsightsPage';
import type { ClientPortalView, SatisfactionSummary } from '../api/types';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
});

function ok(data: unknown, status = 200) {
  return { ok: true, status, json: async () => data };
}

function portalView(overrides: Partial<ClientPortalView> = {}): ClientPortalView {
  return {
    status: 'ACTIVE',
    expiresAt: '2027-01-01T00:00:00Z',
    introduction: 'You received this link because a project team wants to clarify the requirements.',
    projectTitle: 'Project scope clarification',
    questions: [
      {
        id: 'q-1',
        text: 'What is the target delivery date?',
        priority: 'HIGH',
        answerType: 'DATE',
        options: [],
        allowOther: false,
        allowNotDecided: false,
        order: 0,
      },
      {
        id: 'q-2',
        text: 'Which pages do you need?',
        priority: 'MEDIUM',
        answerType: 'SINGLE_CHOICE',
        options: ['Home', 'About'],
        allowOther: true,
        allowNotDecided: true,
        order: 1,
      },
    ],
    alreadyResponded: false,
    brief: null,
    feedbackRequested: false,
    feedbackSubmitted: false,
    privacyNotice: 'We do not ask for your name, email or phone number.',
    ...overrides,
  };
}

function satisfaction(overrides: Partial<SatisfactionSummary> = {}): SatisfactionSummary {
  return {
    sufficient: false,
    submissionCount: 2,
    threshold: 5,
    message:
      'Client insights are being collected. Aggregate results will appear when sufficient feedback is available.',
    label: 'No public statistics yet.',
    overallAverage: null,
    averages: {},
    distribution: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
    trend: [],
    comments: [],
    reviews: [],
    ...overrides,
  };
}

describe('ClientPortalPage', () => {
  it('opens without an account, shows approved questions, and submits answers', async () => {
    const fetchMock = vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
      if ((init?.method ?? 'GET') === 'GET') return Promise.resolve(ok(portalView()));
      return Promise.resolve(ok({ status: 'received', message: 'Thank you. Your answers were sent.' }, 201));
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<ClientPortalPage token="valid-token-value-1234567890" navigate={vi.fn()} />);

    expect(await screen.findByRole('heading', { name: 'Project scope clarification' })).toBeInTheDocument();
    expect(screen.getByText('What is the target delivery date?')).toBeInTheDocument();
    expect(screen.getByText('Which pages do you need?')).toBeInTheDocument();
    // No identity fields are requested.
    expect(screen.queryByLabelText(/your name/i)).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/email/i)).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/phone/i)).not.toBeInTheDocument();

    await user.type(screen.getByLabelText('Answer for question 1'), 'The launch date is 15 March 2027.');
    await user.click(screen.getByRole('button', { name: 'Send answers' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Thank you');
    const postCall = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST');
    expect(postCall).toBeTruthy();
    expect(String(postCall?.[0])).toContain('/api/client/valid-token-value-1234567890/responses');
    const body = JSON.parse(String(postCall?.[1]?.body));
    expect(body).toEqual({
      answers: [{ questionId: 'q-1', answerText: 'The launch date is 15 March 2027.' }],
    });
  });

  it('shows a clear error for an invalid invitation link', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 404,
        json: async () => ({ error: { code: 'NOT_FOUND', message: 'This invitation link is not valid.', fields: {} } }),
      }),
    );
    render(<ClientPortalPage token="bad-token-value-1234567890" navigate={vi.fn()} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('This invitation link is not valid.');
    expect(screen.getByRole('heading', { name: 'This invitation cannot be opened' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Open another invitation' })).toBeInTheDocument();
  });

  it('shows a clear expired state for an expired invitation link', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 410,
        json: async () => ({
          error: { code: 'INVITATION_EXPIRED', message: 'This invitation link has expired.', fields: {} },
        }),
      }),
    );
    render(<ClientPortalPage token="expired-token-value-1234567890" navigate={vi.fn()} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('This invitation link has expired.');
    expect(screen.getByRole('heading', { name: 'This invitation has expired' })).toBeInTheDocument();
    expect(screen.getByText('Ask your freelancer to send a new invitation link.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Send answers' })).not.toBeInTheDocument();
  });

  it('shows a clear revoked state for a revoked invitation link', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 410,
        json: async () => ({
          error: { code: 'INVITATION_REVOKED', message: 'This invitation link was revoked by the project owner.', fields: {} },
        }),
      }),
    );
    render(<ClientPortalPage token="revoked-token-value-1234567890" navigate={vi.fn()} />);

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'This invitation link was revoked by the project owner.',
    );
    expect(screen.getByRole('heading', { name: 'This invitation was revoked' })).toBeInTheDocument();
    expect(
      screen.getByText('The project team closed this link. Ask your freelancer for a new invitation.'),
    ).toBeInTheDocument();
  });

  it('shows only approved questions and no workspace links for clients', async () => {
    const view = portalView({
      questions: [
        {
          id: 'q-approved',
          order: 1,
          text: 'What is the target delivery date?',
          priority: 'HIGH',
          answerType: 'DATE',
          options: [],
          allowOther: false,
          allowNotDecided: true,
        },
      ],
    });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok(view)));
    render(<ClientPortalPage token="valid-token-value-1234567890" navigate={vi.fn()} />);

    expect(await screen.findByRole('heading', { name: 'Project scope clarification' })).toBeInTheDocument();
    expect(screen.getByText('What is the target delivery date?')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /analyse/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /invitation link/i })).not.toBeInTheDocument();
    expect(screen.queryByText('Client portal · Share questions and collect feedback')).not.toBeInTheDocument();
  });

  it('shows the published brief, honest unresolved items and optional anonymous feedback', async () => {
    const view = portalView({
      alreadyResponded: true,
      projectTitle: 'Website scope brief',
      brief: {
        projectTitle: 'Website scope brief',
        objective: 'Build a five-page website.',
        deliverables: ['Five pages'],
        features: [],
        constraints: [],
        datesAndMilestones: [],
        clientResponsibilities: [],
        developerResponsibilities: [],
        acceptanceCriteria: [],
        unresolvedDecisions: ['The delivery deadline is not specified.'],
        toBeConfirmed: [],
        disclaimer: 'This is a project scope clarification record, not a legal contract.',
      },
      feedbackRequested: true,
    });
    const fetchMock = vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
      if ((init?.method ?? 'GET') === 'GET') return Promise.resolve(ok(view));
      return Promise.resolve(ok({ status: 'received', message: 'Thank you for your feedback.' }, 201));
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    const navigate = vi.fn();
    render(<ClientPortalPage token="valid-token-value-1234567890" navigate={navigate} />);

    expect(await screen.findByRole('heading', { level: 2, name: 'Website scope brief' })).toBeInTheDocument();
    expect(screen.getByText('The delivery deadline is not specified.')).toBeInTheDocument();

    const clarity = screen.getByRole('radiogroup', {
      name: 'How much clearer are the project requirements now?',
    });
    await user.click(within(clarity).getByRole('radio', { name: '4 out of 5' }));
    const usefulness = screen.getByRole('radiogroup', {
      name: 'Were the clarification questions relevant and useful?',
    });
    await user.click(within(usefulness).getByRole('radio', { name: '5 out of 5' }));
    const accuracy = screen.getByRole('radiogroup', {
      name: 'Does the resulting brief reflect the expectations discussed?',
    });
    await user.click(within(accuracy).getByRole('radio', { name: '4 out of 5' }));
    const overall = screen.getByRole('radiogroup', {
      name: 'How satisfied are you with the overall ScopeSignal experience?',
    });
    await user.click(within(overall).getByRole('radio', { name: '5 out of 5' }));

    const consent = screen.getByRole('checkbox', { name: /anonymous comment may be shown publicly/i });
    expect(consent).not.toBeChecked();
    await user.click(screen.getByRole('button', { name: 'Send feedback' }));

    expect(await screen.findByText('Thank you for your feedback.')).toBeInTheDocument();
    const postCall = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST');
    const body = JSON.parse(String(postCall?.[1]?.body));
    expect(body).toEqual({ clarity: 4, usefulness: 5, accuracy: 4, overall: 5, consentPublic: false });

    const reviewLink = screen.getByRole('button', { name: /Read client reviews/ });
    await user.click(reviewLink);
    expect(navigate).toHaveBeenCalledWith('/reviews');
  });

  it('requires a star rating for each feedback question', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        ok(
          portalView({
            alreadyResponded: true,
            feedbackRequested: true,
            brief: null,
          }),
        ),
      ),
    );
    const user = userEvent.setup();
    render(<ClientPortalPage token="valid-token-value-1234567890" navigate={vi.fn()} />);

    await user.click(await screen.findByRole('button', { name: 'Send feedback' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a star rating for each question.');
  });
});

describe('InsightsPage', () => {
  it('shows the honest collection message below the privacy threshold', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok(satisfaction())));
    render(<InsightsPage />);

    expect(await screen.findByRole('heading', { name: 'Client insights are being collected' })).toBeInTheDocument();
    expect(
      screen.getByText(
        'Client insights are being collected. Aggregate results will appear when sufficient feedback is available.',
      ),
    ).toBeInTheDocument();
    expect(screen.getByText(/2 of 5 feedback submissions/)).toBeInTheDocument();
    expect(screen.queryByText('Overall satisfaction')).not.toBeInTheDocument();
  });

  it('shows honestly labelled aggregate statistics from real submissions', async () => {
    const data = satisfaction({
      sufficient: true,
      submissionCount: 5,
      message: 'Aggregate results are ready.',
      label: 'Based on 5 anonymous feedback submissions.',
      overallAverage: 4.2,
      averages: { clarity: 4.8, usefulness: 4.2, accuracy: 4.6, overall: 4.2 },
      distribution: { '1': 0, '2': 0, '3': 0, '4': 4, '5': 1 },
      trend: [
        { date: '2026-12-21', averageOverall: 4, count: 3 },
        { date: '2026-12-22', averageOverall: 4.5, count: 2 },
      ],
      comments: [],
    });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok(data)));
    render(<InsightsPage />);

    expect(await screen.findByRole('heading', { name: 'Client insights' })).toBeInTheDocument();
    expect(screen.getByText(/Based on 5 anonymous feedback submissions/)).toBeInTheDocument();
    expect(screen.getByText(/not identity-verified/)).toBeInTheDocument();
    expect(screen.getByRole('img', { name: /Satisfaction trend with 2 days of data/ })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Client reviews' })).toBeInTheDocument();
    expect(screen.getByText('No client reviews yet')).toBeInTheDocument();
    expect(screen.queryByText(/example/i)).not.toBeInTheDocument();
  });

  it('shows consented client reviews in the palimpsest card even below the statistics threshold', async () => {
    const data = satisfaction({
      submissionCount: 1,
      reviews: [
        { comment: 'The brief made the next steps clear.', overallRating: 5, createdAt: '2026-12-22T10:00:00Z' },
        { comment: 'Good questions and a clear result.', overallRating: 4, createdAt: '2026-12-21T09:00:00Z' },
      ],
    });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok(data)));
    const user = userEvent.setup();
    render(<InsightsPage />);

    expect(await screen.findByText('“The brief made the next steps clear.”')).toBeInTheDocument();
    expect(screen.getByRole('img', { name: 'Rated 5 out of 5' })).toBeInTheDocument();
    expect(screen.getByText(/Only comments that clients agreed to share are shown/)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Show review 2 of 2' }));
    expect(await screen.findByText('“Good questions and a clear result.”')).toBeInTheDocument();
  });
});
