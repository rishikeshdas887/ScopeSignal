import { useState } from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ClarificationsTab from './ClarificationsTab';
import type { ClarificationQuestion, SessionView } from '../api/types';
import { SESSION_ID, sampleSession } from '../test/fixtures';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function Harness({ initial }: { initial: SessionView }) {
  const [session, setSession] = useState(initial);
  return (
    <ClarificationsTab
      session={session}
      onQuestionsChange={(questions) =>
        setSession((s) => ({ ...s, analysis: { ...s.analysis, questions } }))
      }
    />
  );
}

function mockPutEcho() {
  const fetchMock = vi.fn().mockImplementation(async (_url: string, init?: RequestInit) => {
    const body = JSON.parse(String(init?.body ?? '{}'));
    return { ok: true, status: 200, json: async () => body.questions as ClarificationQuestion[] };
  });
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

function lastPutBody(fetchMock: ReturnType<typeof vi.fn>) {
  const putCall = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
  return JSON.parse(String(putCall?.[1]?.body)) as { questions: ClarificationQuestion[] };
}

describe('ClarificationsTab', () => {
  it('shows question cards with priority, reasons, answer type and related requirement', () => {
    render(<Harness initial={sampleSession()} />);

    expect(screen.getByRole('heading', { name: /Clarification questions/ })).toBeInTheDocument();
    expect(screen.getByDisplayValue('What is the target delivery date?')).toBeInTheDocument();
    expect(screen.getByText('High priority')).toBeInTheDocument();
    expect(screen.getByText('Medium priority')).toBeInTheDocument();
    expect(screen.getAllByText('Related requirement:')[0]).toBeInTheDocument();
    expect(screen.getByText(/req-1: The website must contain five pages\./)).toBeInTheDocument();
    expect(screen.getAllByLabelText('Answer type')[0]).toHaveValue('DATE');
    expect(screen.getAllByText('Draft').length).toBe(2);
  });

  it('edits a question and saves the order and trimmed text', async () => {
    const fetchMock = mockPutEcho();
    const user = userEvent.setup();
    render(<Harness initial={sampleSession()} />);

    const textareas = screen.getAllByLabelText('Question text');
    await user.clear(textareas[0]);
    await user.type(textareas[0], '  When do you need the website delivered?  ');
    expect(screen.getByText('You have unsaved changes.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Save questions' }));

    expect(await screen.findByText('Questions saved.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/questions`,
      expect.objectContaining({ method: 'PUT' }),
    );
    const body = lastPutBody(fetchMock);
    expect(body.questions[0].text).toBe('When do you need the website delivered?');
    expect(body.questions.map((q) => q.order)).toEqual([0, 1]);
  });

  it('validates a new question before calling the API', async () => {
    const fetchMock = mockPutEcho();
    const user = userEvent.setup();
    render(<Harness initial={sampleSession()} />);

    await user.click(screen.getByRole('button', { name: 'Add question' }));
    expect(screen.getAllByLabelText('Question text')).toHaveLength(3);

    await user.click(screen.getByRole('button', { name: 'Save questions' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Question 3: add the question text');
    expect(fetchMock).not.toHaveBeenCalled();

    const textareas = screen.getAllByLabelText('Question text');
    await user.type(textareas[2], 'How many rounds of changes are included?');
    const reasons = screen.getAllByLabelText('Why this question matters');
    await user.type(reasons[2], 'Revision limits prevent scope creep.');

    await user.click(screen.getByRole('button', { name: 'Save questions' }));

    expect(await screen.findByText('Questions saved.')).toBeInTheDocument();
    const body = lastPutBody(fetchMock);
    expect(body.questions).toHaveLength(3);
    expect(body.questions[2].text).toBe('How many rounds of changes are included?');
    expect(body.questions[2].origin).toBe('CUSTOM');
    expect(body.questions[2].priorityReason.length).toBeGreaterThan(3);
  });

  it('reorders and removes questions', async () => {
    const fetchMock = mockPutEcho();
    const user = userEvent.setup();
    render(<Harness initial={sampleSession()} />);

    await user.click(screen.getAllByRole('button', { name: 'Move down' })[0]);
    await user.click(screen.getByRole('button', { name: 'Save questions' }));
    await screen.findByText('Questions saved.');
    let body = lastPutBody(fetchMock);
    expect(body.questions[0].id).toBe('q-2');
    expect(body.questions[1].id).toBe('q-1');

    fetchMock.mockClear();
    await user.click(screen.getAllByRole('button', { name: 'Remove question' })[0]);
    await user.click(screen.getByRole('button', { name: 'Save questions' }));
    await screen.findByText('Questions saved.');
    body = lastPutBody(fetchMock);
    expect(body.questions).toHaveLength(1);
    expect(body.questions[0].id).toBe('q-1');
  });

  it('marks all questions as approved through the API', async () => {
    const session = sampleSession();
    const approved = session.analysis.questions.map((q) => ({ ...q, approved: true }));
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => approved,
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<Harness initial={session} />);

    await user.click(screen.getByRole('button', { name: 'Mark all as approved' }));

    expect(await screen.findByText('All questions marked as approved.')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/questions/accept-unreviewed`,
      expect.objectContaining({ method: 'POST' }),
    );
    expect(screen.getAllByText('✓ Approved').length).toBe(2);
  });

  it('shows the options editor for choice answers and requires an option or Other', async () => {
    const fetchMock = mockPutEcho();
    const user = userEvent.setup();
    render(<Harness initial={sampleSession()} />);

    const typeSelects = screen.getAllByLabelText('Answer type');
    await user.selectOptions(typeSelects[0], 'SINGLE_CHOICE');

    const firstCard = screen.getAllByRole('listitem')[0];
    expect(within(firstCard).getByRole('group', { name: 'Answer options' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Save questions' }));
    expect(screen.getByRole('alert')).toHaveTextContent('add at least one option');
    expect(fetchMock).not.toHaveBeenCalled();

    await user.click(within(firstCard).getByRole('button', { name: 'Add option' }));
    await user.type(within(firstCard).getByLabelText('Option 1'), 'Within one week');
    await user.click(screen.getByRole('button', { name: 'Save questions' }));

    expect(await screen.findByText('Questions saved.')).toBeInTheDocument();
    const body = lastPutBody(fetchMock);
    expect(body.questions[0].answerType).toBe('SINGLE_CHOICE');
    expect(body.questions[0].options).toEqual(['Within one week']);
  });
});
