import { render, screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import SessionInsightsTab from './SessionInsightsTab';
import type { ScopeSignOff, ScopeVersion, ScopeVersionComparison, SessionInsights } from '../api/types';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const versionOne: ScopeVersion = {
  id: 'v1',
  label: 'Original scope',
  timestamp: '2026-12-20T01:00:00Z',
  number: 1,
  origin: 'ORIGINAL_REQUEST',
  reason: 'Initial scope from the original client request.',
  items: [{ id: 'req-1', text: 'The website must contain five pages.', status: 'CONFIRMED', category: 'PAGE_COMPONENT', reviewState: 'ACCEPTED' }],
  changes: [],
  unresolvedDecisions: ['The delivery date is missing.'],
  snapshotHash: 'a'.repeat(64),
};

const versionTwo: ScopeVersion = {
  id: 'v2',
  label: 'Client answer applied',
  timestamp: '2026-12-21T02:00:00Z',
  number: 2,
  origin: 'CLIENT_ANSWER',
  reason: 'Requirement added from the reviewed client answer.',
  sourceId: 'resp-1',
  items: [
    ...versionOne.items,
    { id: 'req-4', text: 'Home, About, Services, Portfolio and Contact.', status: 'CONFIRMED', category: 'PAGE_COMPONENT', reviewState: 'EDITED_BY_FREELANCER' },
  ],
  changes: [
    {
      type: 'ADDED',
      requirementId: 'req-4',
      before: null,
      after: 'Home, About, Services, Portfolio and Contact.',
      explanation: 'Client answer added requirement req-4.',
      origin: 'CLIENT_ANSWER',
      sourceId: 'resp-1',
      affectedDeliverable: 'Home, About, Services, Portfolio and Contact.',
    },
  ],
  unresolvedDecisions: [],
  snapshotHash: 'b'.repeat(64),
};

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
  versions: [versionOne, versionTwo],
};

const comparison: ScopeVersionComparison = {
  from: versionOne,
  to: versionTwo,
  changes: versionTwo.changes ?? [],
  added: 1,
  removed: 0,
  modified: 0,
  fromHashValid: true,
  toHashValid: true,
  impact: {
    affectedDeliverables: ['Home, About, Services, Portfolio and Contact.'],
    checklistChanges: ['Added page list: Home, About, Services, Portfolio and Contact.'],
    deadlineChanges: [],
    briefSectionsAffected: ['Deliverables'],
    resolvedDecisions: [],
    openDecisions: [],
    dependencyChanges: [],
    priorityChanges: [],
    budgetCalculable: false,
    budgetNote: 'Budget impact cannot be calculated: ScopeSignal does not store structured budget data.',
    checklistNote: 'Checklist changes use the same confirmed deliverable, page and content items as the brief checklist.',
    dependencyNote: 'Dependency impact cannot be calculated: ScopeSignal does not store structured dependency data yet.',
    priorityNote: 'Priority impact is not supported: requirements do not store a priority field.',
    disclaimer: 'This is a scope decision record, not a legal contract or a signed acceptance.',
  },
};

function signOff(overrides: Partial<ScopeSignOff> = {}): ScopeSignOff {
  return {
    id: '11111111-1111-4111-8111-111111111111',
    sessionId: 'session-r3',
    versionId: 'v2',
    previousVersionId: 'v1',
    proposedChange: 'Add the confirmed page list to the scope.',
    reviewer: 'Rishikesh Das',
    decision: 'APPROVED',
    reason: 'The client confirmed the pages in the portal response.',
    sourceEvidence: 'Client portal submission resp-1',
    clientResponseId: 'resp-1',
    affectedRequirements: ['req-4'],
    affectedDeliverables: ['Home, About, Services, Portfolio and Contact.'],
    createdAt: '2026-12-27T12:00:00Z',
    ...overrides,
  };
}

describe('SessionInsightsTab round 3 ledger, impact, sign-off and export', () => {
  it('shows structured impact, snapshot integrity, version detail and records a persistent sign-off', async () => {
    let signOffs: ScopeSignOff[] = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url.includes('/versions/compare')) {
        return { ok: true, status: 200, json: async () => comparison };
      }
      if (url.includes('/versions/v2/signoffs') && method === 'GET') {
        return { ok: true, status: 200, json: async () => signOffs };
      }
      if (url.includes('/versions/v2/signoffs') && method === 'POST') {
        const body = JSON.parse(String(init?.body));
        const saved = signOff({ id: body.requestId, ...body });
        signOffs = [...signOffs, saved];
        return { ok: true, status: 201, json: async () => saved };
      }
      return { ok: true, status: 200, json: async () => insights };
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<SessionInsightsTab sessionId="session-r3" />);

    expect(await screen.findByRole('heading', { name: 'Scope versions' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'Impact summary' })).toBeInTheDocument();
    expect(screen.getByText('Snapshot hashes verified')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Deliverables affected' })).toBeInTheDocument();
    expect(screen.getAllByText(/Home, About, Services, Portfolio and Contact\./).length).toBeGreaterThan(0);
    expect(screen.getByText(/Budget impact cannot be calculated/)).toBeInTheDocument();
    expect(screen.getByText(/Impact cannot yet be calculated/)).toBeInTheDocument();

    // Version detail is loaded on demand and shows the snapshot contents and hash.
    const detailButtons = screen.getAllByRole('button', { name: 'View version detail' });
    await user.click(detailButtons[1]);
    expect(screen.getByRole('heading', { name: 'Version detail: v2' })).toBeInTheDocument();
    expect(screen.getAllByText(/SHA-256:/).length).toBeGreaterThan(0);
    expect(screen.getByText('Requirements in this snapshot (2)')).toBeInTheDocument();

    // The form validates before it sends a request.
    await user.click(screen.getByRole('button', { name: 'Record sign-off' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Describe the proposed change');
    expect(fetchMock.mock.calls.some(([url, init]) => String(url).includes('/signoffs') && init?.method === 'POST')).toBe(false);

    await user.type(screen.getByLabelText('Proposed change'), 'Add the confirmed page list to the scope.');
    await user.type(screen.getByLabelText('Reviewer'), 'Rishikesh Das');
    await user.type(
      screen.getByLabelText('Reason for decision'),
      'The client confirmed the pages in the portal response.',
    );
    await user.type(screen.getByLabelText('Source evidence (optional)'), 'Client portal submission resp-1');
    await user.clear(screen.getByLabelText('Affected requirement IDs (comma separated)'));
    await user.type(screen.getByLabelText('Affected requirement IDs (comma separated)'), 'req-4');
    await user.click(screen.getByRole('button', { name: 'Record sign-off' }));

    expect(await screen.findByText(/Sign-off recorded: APPROVED by Rishikesh Das/)).toBeInTheDocument();
    const postCall = fetchMock.mock.calls.find(([url, init]) => String(url).includes('/signoffs') && init?.method === 'POST');
    const body = JSON.parse(String(postCall?.[1]?.body));
    expect(body).toMatchObject({
      previousVersionId: 'v1',
      proposedChange: 'Add the confirmed page list to the scope.',
      reviewer: 'Rishikesh Das',
      decision: 'APPROVED',
      reason: 'The client confirmed the pages in the portal response.',
      sourceEvidence: 'Client portal submission resp-1',
      affectedRequirements: ['req-4'],
      affectedDeliverables: ['Home, About, Services, Portfolio and Contact.'],
    });
    expect(body.requestId).toMatch(/^[0-9a-f-]{36}$/i);

    // The new sign-off appears in the approval history after the reload.
    await waitFor(() => {
      expect(screen.getByText('Rishikesh Das')).toBeInTheDocument();
    });
    const historySection = screen.getByRole('heading', { name: 'Approval history' }).closest('section');
    expect(historySection).not.toBeNull();
    expect(within(historySection as HTMLElement).getByText('APPROVED', { selector: '.chip' })).toBeInTheDocument();
    expect(within(historySection as HTMLElement).getByText(/Requirements: req-4/)).toBeInTheDocument();
    expect(within(historySection as HTMLElement).getByText('Add the confirmed page list to the scope.')).toBeInTheDocument();
  }, 15000);

  it('downloads the markdown impact report for the selected versions', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.includes('/versions/compare')) {
        return { ok: true, status: 200, json: async () => comparison };
      }
      if (url.includes('/versions/impact-report')) {
        return {
          ok: true,
          status: 200,
          text: async () => '# ScopeSignal impact report\n\nPrevious version: v1\n',
        };
      }
      if (url.includes('/signoffs')) {
        return { ok: true, status: 200, json: async () => [] };
      }
      return { ok: true, status: 200, json: async () => insights };
    });
    vi.stubGlobal('fetch', fetchMock);
    const createObjectURL = vi.fn(() => 'blob:impact-report');
    const revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true });
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true });
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    try {
      const user = userEvent.setup();
      render(<SessionInsightsTab sessionId="session-r3" />);

      const button = await screen.findByRole('button', { name: 'Download impact report (.md)' });
      await user.click(button);

      expect(await screen.findByText('Impact report downloaded.')).toBeInTheDocument();
      const reportCall = fetchMock.mock.calls.find(([url]) => String(url).includes('/versions/impact-report'));
      expect(String(reportCall?.[0])).toContain('/api/analyses/session-r3/versions/impact-report?from=v1&to=v2');
      expect(createObjectURL).toHaveBeenCalledTimes(1);
      expect(clickSpy).toHaveBeenCalledTimes(1);
      expect(revokeObjectURL).toHaveBeenCalledWith('blob:impact-report');
    } finally {
      delete (URL as unknown as { createObjectURL?: unknown }).createObjectURL;
      delete (URL as unknown as { revokeObjectURL?: unknown }).revokeObjectURL;
    }
  });
});
