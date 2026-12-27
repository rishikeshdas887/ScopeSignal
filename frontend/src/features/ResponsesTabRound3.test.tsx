import { useState } from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ResponsesTab from './ResponsesTab';
import type { ClientResponse, SessionView } from '../api/types';
import { SESSION_ID, sampleApprovedSession, sampleResponses } from '../test/fixtures';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function Harness({ initial }: { initial: SessionView }) {
  const [session, setSession] = useState(initial);
  return (
    <ResponsesTab
      session={session}
      onResponsesChange={(responses) => setSession((s) => ({ ...s, responses }))}
    />
  );
}

function withDecision(
  responses: ClientResponse[],
  answerId: string,
  patch: Partial<ClientResponse['answers'][number]>,
): ClientResponse[] {
  return responses.map((response) => ({
    ...response,
    answers: response.answers.map((answer) => (answer.id === answerId ? { ...answer, ...patch } : answer)),
  }));
}

function mockFetchOk(handler: (url: string, init?: RequestInit) => unknown) {
  const fetchMock = vi.fn().mockImplementation(async (url: string, init?: RequestInit) => ({
    ok: true,
    status: 200,
    json: async () => handler(url, init),
  }));
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

describe('ResponsesTab reviewer decision workflow', () => {
  it('approves an answer into the scope with an explicit decision action', async () => {
    const initial = { ...sampleApprovedSession(), responses: sampleResponses() };
    const updated = withDecision(sampleResponses(), 'a-1-1', {
      decisionState: 'APPROVED',
      decisionReason: null,
      appliedRequirementId: 'req-10',
    });
    const fetchMock = mockFetchOk(() => ({ responses: updated }));
    const user = userEvent.setup();
    render(<Harness initial={initial} />);

    const dateCard = screen.getByRole('article', { name: 'What is the target delivery date?' });
    expect(within(dateCard).getByText('Draft review')).toBeInTheDocument();
    await user.click(within(dateCard).getByRole('checkbox', { name: 'Use this answer in the scope brief' }));
    await user.click(within(dateCard).getByRole('button', { name: 'Approve answer' }));

    expect(await within(dateCard).findByText('Answer approved and added to the scope brief.')).toBeInTheDocument();
    const [url, init] = fetchMock.mock.calls[0];
    expect(String(url)).toBe(`/api/analyses/${SESSION_ID}/responses/resp-1/answers/a-1-1`);
    expect(init?.method).toBe('PUT');
    const body = JSON.parse(String(init?.body));
    expect(body).toMatchObject({
      state: 'FULLY_ANSWERED',
      applyToScope: true,
      action: 'APPROVE',
    });
    expect(within(dateCard).getByText('Approved')).toBeInTheDocument();
    expect(within(dateCard).getByText('✓ In scope brief (req-10)')).toBeInTheDocument();
  });

  it('requires a reason to reject an answer and never sends it to the scope', async () => {
    const initial = { ...sampleApprovedSession(), responses: sampleResponses() };
    const updated = withDecision(sampleResponses(), 'a-1-2', {
      decisionState: 'REJECTED',
      decisionReason: 'The answer does not define a style.',
    });
    const fetchMock = mockFetchOk(() => ({ responses: updated }));
    const user = userEvent.setup();
    render(<Harness initial={initial} />);

    const modernCard = screen.getByRole('article', { name: "What does 'modern' mean for this project?" });
    await user.click(within(modernCard).getByRole('checkbox', { name: 'Use this answer in the scope brief' }));
    await user.click(within(modernCard).getByRole('button', { name: 'Reject' }));
    expect(within(modernCard).getByRole('alert')).toHaveTextContent(
      'Add a reason of at least 3 characters for this decision.',
    );
    expect(fetchMock).not.toHaveBeenCalled();

    await user.type(within(modernCard).getByLabelText('Decision reason'), 'The answer does not define a style.');
    await user.click(within(modernCard).getByRole('button', { name: 'Reject' }));

    expect(await within(modernCard).findByText('Answer rejected. It was not added to the scope.')).toBeInTheDocument();
    const body = JSON.parse(String(fetchMock.mock.calls[0][1]?.body));
    expect(body).toMatchObject({
      action: 'REJECT',
      reason: 'The answer does not define a style.',
      applyToScope: false,
    });
    expect(within(modernCard).getByText('Rejected')).toBeInTheDocument();
    expect(within(modernCard).getByText('Decision reason: The answer does not define a style.')).toBeInTheDocument();
  });

  it('requests clarification and shows the server error when settle is not allowed yet', async () => {
    const initial = { ...sampleApprovedSession(), responses: sampleResponses() };
    const updated = withDecision(sampleResponses(), 'a-1-2', {
      decisionState: 'CLARIFICATION_REQUESTED',
      decisionReason: 'Ask which style details matter.',
    });
    vi.stubGlobal(
      'fetch',
      vi.fn(async (_url: string, init?: RequestInit) => {
        const body = JSON.parse(String(init?.body));
        if (body.action === 'SETTLE') {
          return {
            ok: false,
            status: 409,
            json: async () => ({
              error: {
                code: 'INVALID_TRANSITION',
                message: 'This answer is in state DRAFT. You cannot settle it. Approve the answer first, or request clarification.',
                fields: {},
              },
            }),
          };
        }
        return { ok: true, status: 200, json: async () => ({ responses: updated }) };
      }),
    );
    const user = userEvent.setup();
    render(<Harness initial={initial} />);

    const modernCard = screen.getByRole('article', { name: "What does 'modern' mean for this project?" });
    await user.type(within(modernCard).getByLabelText('Decision reason'), 'Ask which style details matter.');
    await user.click(within(modernCard).getByRole('button', { name: 'Request clarification' }));
    expect(await within(modernCard).findByText('Clarification requested. A draft follow-up question is ready in Clarifications.')).toBeInTheDocument();
    expect(within(modernCard).getByText('Clarification requested')).toBeInTheDocument();
    expect(within(modernCard).getByText('Decision reason: Ask which style details matter.')).toBeInTheDocument();

    // The same test card can show a server-side transition error without staying stuck.
    const dateCard = screen.getByRole('article', { name: 'What is the target delivery date?' });
    await user.type(within(dateCard).getByLabelText('Decision reason'), 'Try to settle early.');
    await user.click(within(dateCard).getByRole('button', { name: 'Mark settled' }));
    expect(await within(dateCard).findByRole('alert')).toHaveTextContent('You cannot settle it');
    expect(within(dateCard).getByRole('button', { name: 'Mark settled' })).toBeEnabled();
  });
});
