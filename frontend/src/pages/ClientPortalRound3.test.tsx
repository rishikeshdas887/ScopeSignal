import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ClientPortalPage from './ClientPortalPage';
import type { ClientPortalView } from '../api/types';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function ok(data: unknown, status = 200) {
  return { ok: true, status, json: async () => data };
}

function roundView(overrides: Partial<ClientPortalView> = {}): ClientPortalView {
  return {
    status: 'ACTIVE',
    expiresAt: '2027-01-01T00:00:00Z',
    introduction: 'You received this link because a project team wants to clarify the requirements.',
    projectTitle: 'Project scope clarification',
    questions: [
      {
        id: 'q-2',
        text: 'Please give more detail: What does attractive mean for this project?',
        priority: 'MEDIUM',
        answerType: 'FREE_TEXT',
        options: [],
        allowOther: false,
        allowNotDecided: true,
        order: 0,
        whyAsked: 'Your earlier answer was unclear. This follow-up asks for one specific answer.',
      },
    ],
    alreadyResponded: false,
    brief: null,
    feedbackRequested: false,
    feedbackSubmitted: false,
    privacyNotice: 'We do not ask for your name, email or phone number.',
    currentRound: 2,
    totalRounds: 2,
    draftAnswers: {},
    draftVersion: 0,
    answeredCount: 0,
    totalQuestions: 1,
    draftRestored: false,
    rounds: [
      {
        roundNumber: 1,
        status: 'ANSWERED',
        answeredCount: 1,
        questionCount: 1,
        questions: [
          {
            id: 'q-1',
            text: 'What does attractive mean for this project?',
            priority: 'MEDIUM',
            answerType: 'FREE_TEXT',
            options: [],
            allowOther: false,
            allowNotDecided: true,
            order: 0,
            whyAsked: undefined,
          },
        ],
        answers: { 'q-1': 'We want a clean, modern look.' },
        publishedAt: '2026-12-26T10:00:00Z',
        submittedAt: '2026-12-26T11:00:00Z',
      },
      {
        roundNumber: 2,
        status: 'OPEN',
        answeredCount: 0,
        questionCount: 1,
        questions: [],
        answers: {},
        publishedAt: '2026-12-27T10:00:00Z',
        submittedAt: null,
      },
    ],
    ...overrides,
  };
}

describe('ClientPortalPage round 3 drafts and follow-up rounds', () => {
  it('restores a server draft on another device, shows the round timeline and submits the next round', async () => {
    const view = roundView({
      draftAnswers: { 'q-2': 'Minimal and typography-led' },
      draftVersion: 3,
      draftRestored: true,
      answeredCount: 1,
      rounds: [
        roundView().rounds![0],
        {
          ...roundView().rounds![1],
          answeredCount: 1,
          answers: { 'q-2': 'Minimal and typography-led' },
        },
      ],
    });
    const fetchMock = vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
      const method = init?.method ?? 'GET';
      if (method === 'GET') return Promise.resolve(ok(view));
      if (method === 'PUT') {
        return Promise.resolve(ok({ status: 'saved', roundNumber: 2, answers: { 'q-2': 'Minimal and typography-led and clear' }, version: 4, updatedAt: '2026-12-27T12:00:00Z' }));
      }
      return Promise.resolve(ok({ status: 'received', message: 'Thank you. Your answers were sent to the project team for review.' }, 201));
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<ClientPortalPage token="round-two-token-1234567890" navigate={vi.fn()} />);

    expect(await screen.findByRole('heading', { name: 'Clarification questions · round 2 of 2' })).toBeInTheDocument();
    const answer = screen.getByLabelText('Answer for question 1');
    expect(answer).toHaveValue('Minimal and typography-led');
    expect(screen.getByText('Draft restored from server')).toBeInTheDocument();
    expect(screen.getByText(/Why we ask: Your earlier answer was unclear/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Rounds for this invitation' })).toBeInTheDocument();
    expect(screen.getByText('Round 1')).toBeInTheDocument();
    expect(screen.getByText('Round 2')).toBeInTheDocument();
    expect(screen.getByText('View your answers from round 1')).toBeInTheDocument();
    expect(screen.getByText('We want a clean, modern look.')).toBeInTheDocument();
    expect(screen.getAllByText('1 of 1 answered').length).toBeGreaterThanOrEqual(2);

    await user.type(answer, ' and clear');
    await waitFor(() => {
      const putCall = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
      expect(putCall).toBeTruthy();
      const body = JSON.parse(String(putCall?.[1]?.body));
      expect(body).toEqual({
        roundNumber: 2,
        draftVersion: 3,
        answers: [{ questionId: 'q-2', answerText: 'Minimal and typography-led and clear' }],
      });
    });
    expect(await screen.findByText('Saved on server')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Send answers' }));
    expect(await screen.findByRole('status')).toHaveTextContent('Thank you');
    const postCall = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST');
    const postBody = JSON.parse(String(postCall?.[1]?.body));
    expect(postBody).toEqual({
      roundNumber: 2,
      answers: [{ questionId: 'q-2', answerText: 'Minimal and typography-led and clear' }],
    });
  });

  it('shows a truthful save failure and lets the client retry without losing the answer', async () => {
    const view = roundView();
    let putAttempts = 0;
    const fetchMock = vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
      const method = init?.method ?? 'GET';
      if (method === 'GET') return Promise.resolve(ok(view));
      if (method === 'PUT') {
        putAttempts += 1;
        if (putAttempts === 1) {
          return Promise.resolve({
            ok: false,
            status: 503,
            json: async () => ({ error: { code: 'UNAVAILABLE', message: 'The draft could not be saved right now. Try again.' } }),
          });
        }
        return Promise.resolve(ok({ status: 'saved', roundNumber: 2, answers: { 'q-2': 'Bold and friendly' }, version: 1, updatedAt: '2026-12-27T12:00:00Z' }));
      }
      return Promise.resolve(ok({ status: 'received', message: 'Thank you.' }, 201));
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<ClientPortalPage token="round-two-token-1234567890" navigate={vi.fn()} />);

    const answer = await screen.findByLabelText('Answer for question 1');
    await user.type(answer, 'Bold and friendly');
    expect(await screen.findByText('Save failed', {}, { timeout: 2000 })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('Could not save your draft. Check your connection and try again.');
    expect(answer).toHaveValue('Bold and friendly');
    expect(screen.getByRole('button', { name: 'Retry save' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Send answers' })).toBeEnabled();

    await user.click(screen.getByRole('button', { name: 'Retry save' }));
    expect(await screen.findByText('Saved on server')).toBeInTheDocument();
    const putCalls = fetchMock.mock.calls.filter(([, init]) => init?.method === 'PUT');
    expect(putCalls).toHaveLength(2);
    expect(JSON.parse(String(putCalls[0][1]?.body)).draftVersion).toBe(0);
    expect(JSON.parse(String(putCalls[1][1]?.body)).draftVersion).toBe(0);
  });
});
