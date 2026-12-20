import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  SESSION_TOKEN_HEADER,
  addClientResponse,
  analyzeRequest,
  getAnalysis,
  rememberSessionToken,
  updateBrief,
} from './client';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
});

function okResponse(data: unknown) {
  return { ok: true, status: 200, json: async () => data };
}

describe('API client session access token', () => {
  it('sends the token header only for session-scoped calls', async () => {
    const fetchMock = vi.fn().mockResolvedValue(okResponse({}));
    vi.stubGlobal('fetch', fetchMock);
    rememberSessionToken('session-1', 'secret-token');

    await getAnalysis('session-1');
    const getInit = fetchMock.mock.calls[0][1] as RequestInit;
    expect(new Headers(getInit.headers).get(SESSION_TOKEN_HEADER)).toBe('secret-token');

    await updateBrief('session-1', {
      projectTitle: 'T',
      objective: '',
      deliverables: [],
      features: [],
      constraints: [],
      datesAndMilestones: [],
      clientResponsibilities: [],
      developerResponsibilities: [],
      acceptanceCriteria: [],
      unresolvedDecisions: [],
      toBeConfirmed: [],
    });
    const putInit = fetchMock.mock.calls[1][1] as RequestInit;
    expect(putInit.method).toBe('PUT');
    expect(new Headers(putInit.headers).get(SESSION_TOKEN_HEADER)).toBe('secret-token');
    expect(new Headers(putInit.headers).get('Content-Type')).toBe('application/json');

    await analyzeRequest('some request text');
    const createInit = fetchMock.mock.calls[2][1] as RequestInit;
    expect(new Headers(createInit.headers).get(SESSION_TOKEN_HEADER)).toBeNull();

    // Another session id does not get this session's token.
    await getAnalysis('session-2');
    const otherInit = fetchMock.mock.calls[3][1] as RequestInit | undefined;
    expect(otherInit).toBeUndefined();
  });

  it('sends explicit answer mappings only when they are filled', async () => {
    const fetchMock = vi.fn().mockResolvedValue(okResponse({ responses: [] }));
    vi.stubGlobal('fetch', fetchMock);

    await addClientResponse('session-1', '1. Yes', undefined);
    expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({ responseText: '1. Yes' });

    await addClientResponse('session-1', 'Yes, we agree.', [{ questionId: 'q-1', answerText: 'Yes' }]);
    expect(JSON.parse(String(fetchMock.mock.calls[1][1]?.body))).toEqual({
      responseText: 'Yes, we agree.',
      answers: [{ questionId: 'q-1', answerText: 'Yes' }],
    });
  });

  it('turns a 429 response into a clear ApiError with the wait time', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 429,
        json: async () => ({
          error: {
            code: 'RATE_LIMITED',
            message: 'Too many requests. Please wait 12 seconds and try again.',
            fields: {},
          },
        }),
      }),
    );

    await expect(getAnalysis('session-1')).rejects.toSatisfy((e: unknown) => {
      expect(e).toBeInstanceOf(ApiError);
      const api = e as ApiError;
      expect(api.status).toBe(429);
      expect(api.code).toBe('RATE_LIMITED');
      expect(api.message).toContain('Please wait 12 seconds');
      return true;
    });
  });
});
