import { useState } from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ResponsesTab from './ResponsesTab';
import type { ClientResponse, SessionView } from '../api/types';
import { SESSION_ID, sampleApprovedSession, sampleResponses, sampleSession } from '../test/fixtures';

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

function mockFetchOk(handler: (url: string, init?: RequestInit) => unknown) {
  const fetchMock = vi.fn().mockImplementation(async (url: string, init?: RequestInit) => ({
    ok: true,
    status: 200,
    json: async () => handler(url, init),
  }));
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

function bodyOf(fetchMock: ReturnType<typeof vi.fn>, callIndex = 0) {
  return JSON.parse(String(fetchMock.mock.calls[callIndex][1]?.body)) as Record<string, unknown>;
}

describe('ResponsesTab', () => {
  it('shows a warning and disables reconcile when no question is approved', () => {
    render(<Harness initial={sampleSession()} />);

    expect(screen.getByRole('heading', { name: /Client responses/ })).toBeInTheDocument();
    expect(screen.getByText(/No questions are approved yet/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reconcile response' })).toBeDisabled();
    expect(screen.getByText('No client responses recorded yet.')).toBeInTheDocument();
  });

  it('lists approved questions and reconciles a pasted response', async () => {
    const fetchMock = mockFetchOk(() => ({ responses: sampleResponses() }));
    const user = userEvent.setup();
    render(<Harness initial={sampleApprovedSession()} />);

    expect(screen.getByText(/The client answered these 2 approved questions/)).toBeInTheDocument();
    const textarea = screen.getByLabelText('Client response text');
    await user.type(textarea, '1. The target delivery date is 15 March 2027.\n\n2. We like a clean, modern look.');
    await user.click(screen.getByRole('button', { name: 'Reconcile response' }));

    expect(await screen.findByText('Client response reconciled. Review each answer below.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/responses`,
      expect.objectContaining({ method: 'POST' }),
    );
    expect(bodyOf(fetchMock).responseText).toBe(
      '1. The target delivery date is 15 March 2027.\n\n2. We like a clean, modern look.',
    );

    expect(screen.getByRole('heading', { name: /Round 1/ })).toBeInTheDocument();
    const dateCard = screen.getByRole('article', { name: 'What is the target delivery date?' });
    expect(within(dateCard).getByText('Fully answered', { selector: '.badge' })).toBeInTheDocument();
    expect(within(dateCard).getByText('The answer gives a date or time frame.')).toBeInTheDocument();
    const modernCard = screen.getByRole('article', { name: "What does 'modern' mean for this project?" });
    expect(within(modernCard).getByText('Ambiguous', { selector: '.badge' })).toBeInTheDocument();
    expect(screen.getByText('Deterministic rules')).toBeInTheDocument();
    expect(textarea).toHaveValue('');
  });

  it('sends explicit per-question answers mapped by question id', async () => {
    const fetchMock = mockFetchOk(() => ({ responses: sampleResponses() }));
    const user = userEvent.setup();
    render(<Harness initial={sampleApprovedSession()} />);

    const raw = 'The target delivery date is 15 March 2027. We like a clean, modern look.';
    await user.type(screen.getByLabelText('Client response text'), raw);
    await user.type(
      screen.getByLabelText(/Answer to question 1:/),
      'The target delivery date is 15 March 2027.',
    );
    await user.click(screen.getByRole('button', { name: 'Reconcile response' }));

    expect(await screen.findByText('Client response reconciled. Review each answer below.')).toBeInTheDocument();
    const body = bodyOf(fetchMock);
    expect(body.responseText).toBe(raw);
    expect(body.answers).toEqual([
      { questionId: 'q-1', answerText: 'The target delivery date is 15 March 2027.' },
    ]);
    // The mapping fields are cleared after a successful reconcile.
    expect(screen.getByLabelText(/Answer to question 1:/)).toHaveValue('');
  });

  it('shows the server error when the answers cannot be matched with confidence', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 400,
        json: async () => ({
          error: {
            code: 'VALIDATION_FAILED',
            message:
              'Could not match the answers to the questions with confidence. Number each answer once from 1. up to the number of approved questions, or enter each answer under its question.',
            fields: { responseText: 'Could not match the answers.' },
          },
        }),
      }),
    );
    const user = userEvent.setup();
    render(<Harness initial={sampleApprovedSession()} />);

    await user.type(screen.getByLabelText('Client response text'), 'The launch is in March. We like modern design.');
    await user.click(screen.getByRole('button', { name: 'Reconcile response' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Could not match the answers to the questions with confidence',
    );
  });

  it('validates an empty response before calling the API', async () => {
    const fetchMock = mockFetchOk(() => ({ responses: [] }));
    const user = userEvent.setup();
    render(<Harness initial={sampleApprovedSession()} />);

    await user.click(screen.getByRole('button', { name: 'Reconcile response' }));

    expect(screen.getByRole('alert')).toHaveTextContent('Paste the client response before reconciling.');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('edits the interpretation, overrides the state and saves the review', async () => {
    const responses = sampleResponses();
    const saved: ClientResponse[] = [
      {
        ...responses[0],
        answers: responses[0].answers.map((a, i) =>
          i === 0 ? { ...a, state: 'PARTIALLY_ANSWERED', interpretation: 'Launch date is not fixed yet.' } : a,
        ),
      },
    ];
    const fetchMock = mockFetchOk(() => ({ responses: saved }));
    const user = userEvent.setup();
    render(<Harness initial={{ ...sampleApprovedSession(), responses }} />);

    const card = screen.getByRole('article', { name: 'What is the target delivery date?' });
    await user.selectOptions(within(card).getByLabelText('Answer state'), 'PARTIALLY_ANSWERED');
    expect(within(card).getByText('You have unsaved changes to this answer.')).toBeInTheDocument();

    const interpretation = within(card).getByLabelText('Interpretation');
    await user.clear(interpretation);
    await user.type(interpretation, '  Launch date is not fixed yet.  ');
    await user.click(within(card).getByRole('button', { name: 'Save answer review' }));

    expect(await within(card).findByText('Answer review saved.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/responses/resp-1/answers/a-1-1`,
      expect.objectContaining({ method: 'PUT' }),
    );
    expect(bodyOf(fetchMock)).toEqual({
      state: 'PARTIALLY_ANSWERED',
      answerText: 'The target delivery date is 15 March 2027.',
      interpretation: 'Launch date is not fixed yet.',
      applyToScope: false,
    });
    expect(within(card).getByText('Partially answered', { selector: '.badge' })).toBeInTheDocument();
    expect(within(card).getByText('Rule suggestion: Fully answered')).toBeInTheDocument();
  });

  it('adds a reviewed answer to the scope brief when the box is checked', async () => {
    const responses = sampleResponses();
    const saved: ClientResponse[] = [
      {
        ...responses[0],
        answers: responses[0].answers.map((a, i) =>
          i === 0 ? { ...a, appliedRequirementId: 'req-10' } : a,
        ),
      },
    ];
    const fetchMock = mockFetchOk(() => ({ responses: saved }));
    const user = userEvent.setup();
    render(<Harness initial={{ ...sampleApprovedSession(), responses }} />);

    const card = screen.getByRole('article', { name: 'What is the target delivery date?' });
    await user.click(within(card).getByLabelText('Use this answer in the scope brief'));
    await user.click(within(card).getByRole('button', { name: 'Save answer review' }));

    expect(
      await within(card).findByText('Answer review saved and added to the scope brief.'),
    ).toBeInTheDocument();
    expect(bodyOf(fetchMock)).toMatchObject({
      state: 'FULLY_ANSWERED',
      interpretation: 'Client answered: The target delivery date is 15 March 2027.',
      applyToScope: true,
    });
    expect(within(card).getByText('✓ In scope brief (req-10)')).toBeInTheDocument();
  });

  it('disables the answer text and the scope option for an unanswered question', async () => {
    const user = userEvent.setup();
    render(<Harness initial={{ ...sampleApprovedSession(), responses: sampleResponses() }} />);

    const card = screen.getByRole('article', { name: "What does 'modern' mean for this project?" });
    await user.selectOptions(within(card).getByLabelText('Answer state'), 'UNANSWERED');

    expect(within(card).getByLabelText('Client answer')).toBeDisabled();
    expect(within(card).getByLabelText('Use this answer in the scope brief')).toBeDisabled();
  });

  it('shows the server error message when a review fails', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 400,
        json: async () => ({
          error: {
            code: 'VALIDATION_FAILED',
            message: 'The answer text must be copied from the client response.',
            fields: { answerText: 'The answer text must be copied from the client response.' },
          },
        }),
      }),
    );
    const user = userEvent.setup();
    render(<Harness initial={{ ...sampleApprovedSession(), responses: sampleResponses() }} />);

    const card = screen.getByRole('article', { name: 'What is the target delivery date?' });
    const answerField = within(card).getByLabelText('Client answer');
    await user.clear(answerField);
    await user.type(answerField, 'Made up text.');
    await user.click(within(card).getByRole('button', { name: 'Save answer review' }));

    expect(await within(card).findByRole('alert')).toHaveTextContent(
      'must be copied from the client response',
    );
  });

  it('labels AI-assisted rounds and explains that a saved ambiguous answer becomes a draft follow-up', async () => {
    const baseAnswer = sampleResponses()[0].answers[1];
    const aiResponses: ClientResponse[] = [
      {
        ...sampleResponses()[0],
        engine: 'ai-reconciler-v1+rule-reconciler-v2',
        answers: [
          {
            ...baseAnswer,
            id: 'a-1-2',
            state: 'AMBIGUOUS',
            suggestedState: 'FULLY_ANSWERED',
            note: 'AI: the answer does not define what "modern" means.',
          },
        ],
      },
    ];
    const savedAi: ClientResponse[] = [
      {
        ...aiResponses[0],
        answers: [
          {
            ...aiResponses[0].answers[0],
            interpretation: 'Client means a clean and modern style; details still unclear.',
            state: 'AMBIGUOUS',
          },
        ],
      },
    ];
    const fetchMock = mockFetchOk(() => ({ responses: savedAi }));
    const user = userEvent.setup();
    render(<Harness initial={{ ...sampleApprovedSession(), responses: aiResponses }} />);

    expect(screen.getByText('AI-assisted + deterministic rules')).toBeInTheDocument();
    const card = screen.getByRole('article', { name: "What does 'modern' mean for this project?" });
    expect(within(card).getByText('AI suggestion: Fully answered')).toBeInTheDocument();
    expect(within(card).getByText('AI: the answer does not define what "modern" means.')).toBeInTheDocument();
    expect(
      within(card).getByText(/Saving this answer creates a draft follow-up question in Clarifications/),
    ).toBeInTheDocument();

    const interpretation = within(card).getByLabelText('Interpretation');
    await user.clear(interpretation);
    await user.type(interpretation, 'Client means a clean and modern style; details still unclear.');
    await user.click(within(card).getByRole('button', { name: 'Save answer review' }));

    expect(await within(card).findByText('Answer review saved.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalled();
  });
});
