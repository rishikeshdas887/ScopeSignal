import { render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import SessionInsightsTab from './SessionInsightsTab';
import type { ScopeVersionComparison, SessionInsights } from '../api/types';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const insights: SessionInsights = {
  totalApprovedQuestions: 2,
  fullyAnswered: 1,
  partiallyAnswered: 0,
  ambiguous: 1,
  conflicting: 0,
  unanswered: 0,
  remainingUnresolvedDecisions: 1,
  resolutionRate: 50,
  label: 'Clarifying',
  remainingDecisions: ['Define what "modern" means.'],
  timeline: [],
  versions: [
    {
      id: 'v1',
      label: 'Original scope',
      timestamp: '2026-12-20T01:00:00Z',
      number: 1,
      origin: 'ORIGINAL_REQUEST',
      reason: 'Initial scope from the original client request.',
      items: [{ id: 'req-1', text: 'The website must contain five pages.' }],
      changes: [],
      unresolvedDecisions: ['The delivery date is missing.'],
    },
    {
      id: 'v2',
      label: 'Client answer applied',
      timestamp: '2026-12-21T02:00:00Z',
      number: 2,
      origin: 'CLIENT_ANSWER',
      reason: 'Requirement added from the reviewed client answer.',
      sourceId: 'q-1',
      items: [
        { id: 'req-1', text: 'The website must contain five pages.' },
        { id: 'req-4', text: 'Launch on 15 March 2027.' },
      ],
      changes: [
        {
          type: 'ADDED',
          requirementId: 'req-4',
          before: null,
          after: 'Launch on 15 March 2027.',
          explanation: 'Client answer to "What is the target delivery date?" added this requirement.',
          origin: 'CLIENT_ANSWER',
          sourceId: 'q-1',
          affectedDeliverable: 'Launch date',
        },
      ],
      unresolvedDecisions: [],
    },
  ],
};

const comparison: ScopeVersionComparison = {
  from: insights.versions[0],
  to: insights.versions[1],
  changes: insights.versions[1].changes ?? [],
  added: 1,
  removed: 0,
  modified: 0,
};

describe('SessionInsightsTab', () => {
  it('shows version history and explained comparison with origin and source', async () => {
    const fetchMock = vi.fn((input: RequestInfo | URL) => {
      const url = String(input);
      if (url.includes('/versions/compare')) {
        return Promise.resolve({ ok: true, status: 200, json: async () => comparison });
      }
      return Promise.resolve({ ok: true, status: 200, json: async () => insights });
    });
    vi.stubGlobal('fetch', fetchMock);

    render(<SessionInsightsTab sessionId="session-123" />);

    expect(await screen.findByRole('heading', { name: 'Scope versions' })).toBeInTheDocument();
    const history = screen.getByRole('list', { name: 'Scope version history' });
    expect(within(history).getByText('Version 1')).toBeInTheDocument();
    expect(within(history).getByText(/Version 2 · Current version/)).toBeInTheDocument();
    expect(within(history).getByText('Client answer')).toBeInTheDocument();
    expect(within(history).getByText('Requirement added from the reviewed client answer.')).toBeInTheDocument();

    const compareCall = fetchMock.mock.calls.find(([input]) => String(input).includes('/versions/compare'));
    expect(String(compareCall?.[0])).toContain('/api/analyses/session-123/versions/compare?from=v1&to=v2');

    expect(await screen.findByText('Added: 1')).toBeInTheDocument();
    expect(screen.getByText(/Launch on 15 March 2027\./)).toBeInTheDocument();
    expect(
      screen.getByText('Client answer to "What is the target delivery date?" added this requirement.'),
    ).toBeInTheDocument();
    expect(screen.getByText('Source: q-1')).toBeInTheDocument();
    expect(screen.getByText('Affected deliverable: Launch date')).toBeInTheDocument();
  });

  it('shows an error with a retry action when insights cannot load', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 500,
        json: async () => ({ error: { code: 'INTERNAL_ERROR', message: 'Could not load insights.', fields: {} } }),
      }),
    );
    render(<SessionInsightsTab sessionId="session-123" />);

    expect(await screen.findByRole('alert')).toHaveTextContent('Could not load insights.');
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument();
  });
});
