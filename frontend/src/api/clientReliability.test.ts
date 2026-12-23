import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, analyzeRequest, getAnalysis, waitForBackend } from './client';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  sessionStorage.clear();
});

function jsonError(status: number, code: string, message: string) {
  return {
    ok: false,
    status,
    json: async () => ({ error: { code, message, fields: {} } }),
  };
}

function ok(data: unknown) {
  return { ok: true, status: 200, json: async () => data };
}

describe('backend wake-up reliability', () => {
  it('returns at once when health is ready', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok({ status: 'UP' }));
    vi.stubGlobal('fetch', fetchMock);

    await waitForBackend();

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(String(fetchMock.mock.calls[0][0])).toContain('/api/health');
  });

  it('retries a bare 502 gateway response, then returns on 200', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({ ok: false, status: 502, json: async () => { throw new Error('html'); } })
      .mockResolvedValueOnce(ok({ status: 'UP' }));
    vi.stubGlobal('fetch', fetchMock);

    await waitForBackend();

    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('retries a network failure, then returns on 200', async () => {
    const fetchMock = vi
      .fn()
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(ok({ status: 'UP' }));
    vi.stubGlobal('fetch', fetchMock);

    await waitForBackend();

    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('fails with a clear message when every retry is exhausted', async () => {
    const fetchMock = vi.fn().mockRejectedValue(new TypeError('Failed to fetch'));
    vi.stubGlobal('fetch', fetchMock);

    await expect(waitForBackend()).rejects.toSatisfy((e: unknown) => {
      expect(e).toBeInstanceOf(ApiError);
      expect((e as ApiError).code).toBe('NETWORK');
      expect((e as ApiError).message).toContain('Could not reach the ScopeSignal server');
      return true;
    });
    expect(fetchMock).toHaveBeenCalledTimes(5);
  });

  it('does not retry JSON application errors', async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      jsonError(504, 'AI_TIMEOUT', 'The AI service did not respond in time.'),
    );
    vi.stubGlobal('fetch', fetchMock);

    await expect(waitForBackend()).rejects.toSatisfy((e: unknown) => {
      expect((e as ApiError).code).toBe('AI_TIMEOUT');
      return true;
    });
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('sends the analysis POST once and never retries it', async () => {
    const fetchMock = vi.fn().mockRejectedValue(new TypeError('Failed to fetch'));
    vi.stubGlobal('fetch', fetchMock);

    await expect(analyzeRequest('Build a clear project scope for the client.')).rejects.toBeInstanceOf(ApiError);

    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit | undefined)?.method === 'POST');
    expect(posts).toHaveLength(1);
  });

  it('retries GET requests on a gateway page but not on a JSON error', async () => {
    const gatewayFetch = vi
      .fn()
      .mockResolvedValueOnce({ ok: false, status: 503, json: async () => { throw new Error('html'); } })
      .mockResolvedValueOnce(ok({ sessionId: 's1' }));
    vi.stubGlobal('fetch', gatewayFetch);
    await getAnalysis('s1');
    expect(gatewayFetch).toHaveBeenCalledTimes(2);

    const appFetch = vi.fn().mockResolvedValue(jsonError(429, 'RATE_LIMITED', 'Wait 12 seconds.'));
    vi.stubGlobal('fetch', appFetch);
    await expect(getAnalysis('s1')).rejects.toSatisfy((e: unknown) => (e as ApiError).code === 'RATE_LIMITED');
    expect(appFetch).toHaveBeenCalledTimes(1);
  });
});
