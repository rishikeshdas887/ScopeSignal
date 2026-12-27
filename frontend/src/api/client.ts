import type {
  AnswerReview,
  BriefUpdate,
  ClarificationQuestion,
  ClientAnswerInput,
  ClientDraftView,
  ClientPortalView,
  ClientResponse,
  CreateAnalysisResponse,
  CreatedInvitation,
  FeedbackInput,
  InvitationHistoryEvent,
  InvitationView,
  Requirement,
  RequirementReviewDecision,
  RequirementUpdate,
  ResponseAnswerInput,
  SatisfactionSummary,
  ScopeBrief,
  ScopeSignOff,
  ScopeSignOffInput,
  ScopeVersionComparison,
  SessionInsights,
  SessionView,
} from './types';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '');

export const REQUEST_MIN_CHARS = 100;
export const REQUEST_MAX_CHARS = 20000;
export const LAST_SESSION_KEY = 'scopesignal.lastSessionId';
export const SESSION_TOKEN_KEY_PREFIX = 'scopesignal.sessionToken.';
export const SESSION_TOKEN_HEADER = 'X-Session-Token';

/* A sleeping free server can take 30-60 seconds to start. Wait and try again. */
const WAKE_RETRY_DELAYS_MS =
  import.meta.env.MODE === 'test' ? [0, 0, 0, 0] : [2000, 3000, 5000, 8000, 12000, 15000];
const WAKE_GATEWAY_STATUSES = new Set([502, 503, 504]);
const UNREACHABLE_MESSAGE =
  'Could not reach the ScopeSignal server. It may be starting up. Wait a moment and try again.';

const memorySessionValues = new Map<string, string>();

function readSessionValue(key: string): string | null {
  try {
    return sessionStorage.getItem(key);
  } catch {
    // Some private or hardened browser modes block site storage.
    return memorySessionValues.get(key) ?? null;
  }
}

function writeSessionValue(key: string, value: string): void {
  memorySessionValues.set(key, value);
  try {
    sessionStorage.setItem(key, value);
  } catch {
    // Keep the value in memory for this tab when storage is blocked.
  }
}

/** Keeps the session access token for this browser tab only. */
export function rememberSessionToken(sessionId: string, accessToken: string): void {
  writeSessionValue(`${SESSION_TOKEN_KEY_PREFIX}${sessionId}`, accessToken);
}

export function getSessionToken(sessionId: string): string | null {
  return readSessionValue(`${SESSION_TOKEN_KEY_PREFIX}${sessionId}`);
}

export function getLastSessionId(): string | null {
  return readSessionValue(LAST_SESSION_KEY);
}

export function rememberLastSessionId(sessionId: string): void {
  writeSessionValue(LAST_SESSION_KEY, sessionId);
}

export class ApiError extends Error {
  code: string;
  status: number;
  fields: Record<string, string>;

  constructor(code: string, message: string, status: number, fields: Record<string, string> = {}) {
    super(message);
    this.name = 'ApiError';
    this.code = code;
    this.status = status;
    this.fields = fields;
  }
}

function withSessionToken(path: string, init?: RequestInit): RequestInit | undefined {
  const match = path.match(/^\/api\/analyses\/([^/?#]+)/);
  if (!match) {
    return init;
  }
  let sessionId = match[1];
  try {
    sessionId = decodeURIComponent(match[1]);
  } catch {
    // Keep the raw segment; the server will reject it.
  }
  const token = getSessionToken(sessionId);
  if (!token) {
    return init;
  }
  const headers = new Headers(init?.headers);
  headers.set(SESSION_TOKEN_HEADER, token);
  return { ...init, headers };
}

function wait(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new ApiError('ABORTED', 'Request cancelled.', 0));
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    function onAbort() {
      clearTimeout(timer);
      reject(new ApiError('ABORTED', 'Request cancelled.', 0));
    }
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

/** Reads a JSON application error. Returns null for empty or non-JSON gateway pages. */
async function readApiError(response: Response): Promise<ApiError | null> {
  try {
    const data = await response.json();
    if (data && typeof data === 'object' && data.error) {
      const err = data.error as { code?: string; message?: string; fields?: Record<string, string> };
      return new ApiError(
        err.code ?? 'INTERNAL',
        err.message ?? 'Something went wrong. Please try again.',
        response.status,
        err.fields ?? {},
      );
    }
  } catch {
    // Body was not JSON; this may be a gateway page from a starting server.
  }
  return null;
}

function isSafeToRetry(init?: RequestInit): boolean {
  const method = (init?.method ?? 'GET').toUpperCase();
  return method === 'GET' || method === 'HEAD';
}

async function send(path: string, init?: RequestInit): Promise<Response> {
  const safeRetry = isSafeToRetry(init);
  const delays = safeRetry ? WAKE_RETRY_DELAYS_MS : [];
  const signal = init?.signal ?? undefined;
  const maxAttempts = delays.length + 1;
  for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
    const canRetry = attempt < delays.length;
    let response: Response;
    try {
      response = await fetch(`${BASE_URL}${path}`, withSessionToken(path, init));
    } catch (e) {
      if (signal?.aborted || (e instanceof Error && e.name === 'AbortError')) {
        throw new ApiError('ABORTED', 'Request cancelled.', 0);
      }
      if (canRetry) {
        await wait(delays[attempt], signal);
        continue;
      }
      throw new ApiError('NETWORK', UNREACHABLE_MESSAGE, 0);
    }

    if (response.ok) {
      return response;
    }

    const appError = await readApiError(response);
    if (appError) {
      // Real application errors (AI_TIMEOUT, VALIDATION_FAILED, RATE_LIMITED, ...) are never retried.
      throw appError;
    }
    if (safeRetry && WAKE_GATEWAY_STATUSES.has(response.status) && canRetry) {
      await wait(delays[attempt], signal);
      continue;
    }
    throw new ApiError('INTERNAL', 'Something went wrong. Please try again.', response.status);
  }
  throw new ApiError('NETWORK', UNREACHABLE_MESSAGE, 0);
}

/**
 * Waits for the backend to be awake using safe GET retries on /api/health.
 * Returns only after HTTP 200. Application JSON errors are not retried.
 */
export async function waitForBackend(
  signal?: AbortSignal,
  onWait?: (attempt: number) => void,
): Promise<void> {
  const delays = WAKE_RETRY_DELAYS_MS;
  const maxAttempts = delays.length + 1;
  for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
    const canRetry = attempt < delays.length;
    let response: Response;
    try {
      response = await fetch(`${BASE_URL}/api/health`, {
        headers: { Accept: 'application/json' },
        signal,
      });
    } catch (e) {
      if (signal?.aborted || (e instanceof Error && e.name === 'AbortError')) {
        throw new ApiError('ABORTED', 'Request cancelled.', 0);
      }
      if (canRetry) {
        onWait?.(attempt + 1);
        await wait(delays[attempt], signal);
        continue;
      }
      throw new ApiError('NETWORK', UNREACHABLE_MESSAGE, 0);
    }
    if (response.ok) {
      return;
    }
    const appError = await readApiError(response);
    if (appError) {
      throw appError;
    }
    if (WAKE_GATEWAY_STATUSES.has(response.status) && canRetry) {
      onWait?.(attempt + 1);
      await wait(delays[attempt], signal);
      continue;
    }
    throw new ApiError('INTERNAL', 'Something went wrong. Please try again.', response.status);
  }
  throw new ApiError('NETWORK', UNREACHABLE_MESSAGE, 0);
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await send(path, init);
  return (await response.json()) as T;
}

async function requestText(path: string, init?: RequestInit): Promise<string> {
  const response = await send(path, init);
  return await response.text();
}

/** Sends the analysis POST exactly once. Call waitForBackend() first. */
export function analyzeRequest(requestText: string, signal?: AbortSignal): Promise<CreateAnalysisResponse> {
  return request<CreateAnalysisResponse>('/api/analyses', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ requestText }),
    signal,
  });
}

export function getAnalysis(sessionId: string): Promise<SessionView> {
  return request<SessionView>(`/api/analyses/${encodeURIComponent(sessionId)}`);
}

export function reviewRequirement(
  sessionId: string,
  requirementId: string,
  decision: RequirementReviewDecision,
): Promise<Requirement> {
  return request<Requirement>(
    `/api/analyses/${encodeURIComponent(sessionId)}/requirements/${encodeURIComponent(requirementId)}/review`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ decision }),
    },
  );
}

export function updateRequirement(
  sessionId: string,
  requirementId: string,
  update: RequirementUpdate,
): Promise<Requirement> {
  return request<Requirement>(
    `/api/analyses/${encodeURIComponent(sessionId)}/requirements/${encodeURIComponent(requirementId)}`,
    {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(update),
    },
  );
}

export function updateQuestions(
  sessionId: string,
  questions: ClarificationQuestion[],
): Promise<ClarificationQuestion[]> {
  return request<ClarificationQuestion[]>(`/api/analyses/${encodeURIComponent(sessionId)}/questions`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ questions }),
  });
}

export function approveAllQuestions(sessionId: string): Promise<ClarificationQuestion[]> {
  return request<ClarificationQuestion[]>(
    `/api/analyses/${encodeURIComponent(sessionId)}/questions/accept-unreviewed`,
    { method: 'POST' },
  );
}

export function addClientResponse(
  sessionId: string,
  responseText: string,
  answers?: ResponseAnswerInput[],
): Promise<ClientResponse[]> {
  const body = answers && answers.length > 0 ? { responseText, answers } : { responseText };
  return request<{ responses: ClientResponse[] }>(`/api/analyses/${encodeURIComponent(sessionId)}/responses`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  }).then((data) => data.responses);
}

export function updateResponseAnswer(
  sessionId: string,
  responseId: string,
  answerId: string,
  review: AnswerReview,
): Promise<ClientResponse[]> {
  return request<{ responses: ClientResponse[] }>(
    `/api/analyses/${encodeURIComponent(sessionId)}/responses/${encodeURIComponent(responseId)}/answers/${encodeURIComponent(answerId)}`,
    {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(review),
    },
  ).then((data) => data.responses);
}

export function getBrief(sessionId: string): Promise<ScopeBrief> {
  return request<ScopeBrief>(`/api/analyses/${encodeURIComponent(sessionId)}/brief`);
}

export function updateBrief(sessionId: string, brief: BriefUpdate): Promise<ScopeBrief> {
  return request<ScopeBrief>(`/api/analyses/${encodeURIComponent(sessionId)}/brief`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(brief),
  });
}

export function regenerateBrief(sessionId: string): Promise<ScopeBrief> {
  return request<ScopeBrief>(`/api/analyses/${encodeURIComponent(sessionId)}/brief/regenerate`, {
    method: 'POST',
  });
}

export function getBriefMarkdown(sessionId: string): Promise<string> {
  return requestText(`/api/analyses/${encodeURIComponent(sessionId)}/export?format=md`);
}

export function health(): Promise<{ status: string; aiMode: string; persistence?: string }> {
  return request<{ status: string; aiMode: string; persistence?: string }>('/api/health');
}

/* Client invitations (freelancer side, session token protected). */

export function createInvitation(sessionId: string, expiresInDays: number): Promise<CreatedInvitation> {
  return request<CreatedInvitation>(`/api/analyses/${encodeURIComponent(sessionId)}/invitations`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ expiresInDays }),
  });
}

export function listInvitations(sessionId: string): Promise<InvitationView[]> {
  return request<InvitationView[]>(`/api/analyses/${encodeURIComponent(sessionId)}/invitations`);
}

export function revokeInvitation(sessionId: string, invitationId: string): Promise<InvitationView> {
  return request<InvitationView>(
    `/api/analyses/${encodeURIComponent(sessionId)}/invitations/${encodeURIComponent(invitationId)}/revoke`,
    { method: 'POST' },
  );
}

export function requestFeedback(sessionId: string, invitationId: string): Promise<InvitationView> {
  return request<InvitationView>(
    `/api/analyses/${encodeURIComponent(sessionId)}/invitations/${encodeURIComponent(invitationId)}/request-feedback`,
    { method: 'POST' },
  );
}

export function publishInvitationRound(
  sessionId: string,
  invitationId: string,
  questionIds?: string[],
): Promise<InvitationView> {
  return request<InvitationView>(
    `/api/analyses/${encodeURIComponent(sessionId)}/invitations/${encodeURIComponent(invitationId)}/rounds`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(questionIds && questionIds.length > 0 ? { questionIds } : {}),
    },
  );
}

export function getInvitationHistory(
  sessionId: string,
  invitationId: string,
): Promise<InvitationHistoryEvent[]> {
  return request<InvitationHistoryEvent[]>(
    `/api/analyses/${encodeURIComponent(sessionId)}/invitations/${encodeURIComponent(invitationId)}/history`,
  );
}

/* Public client portal (invitation token only, no session token). */

export function getClientPortal(token: string): Promise<ClientPortalView> {
  return request<ClientPortalView>(`/api/client/${encodeURIComponent(token)}`);
}

export function saveClientDraft(
  token: string,
  draft: { roundNumber: number; answers: ClientAnswerInput[]; draftVersion: number },
  keepalive = false,
): Promise<ClientDraftView> {
  return request<ClientDraftView>(`/api/client/${encodeURIComponent(token)}/draft`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(draft),
    keepalive,
  });
}

export function submitClientAnswers(
  token: string,
  answers: ClientAnswerInput[],
  roundNumber?: number,
): Promise<{ status: string; message: string; submittedAt?: string; roundNumber?: string }> {
  return request<{ status: string; message: string; submittedAt?: string; roundNumber?: string }>(
    `/api/client/${encodeURIComponent(token)}/responses`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(roundNumber === undefined ? { answers } : { answers, roundNumber }),
    },
  );
}

export function submitClientFeedback(
  token: string,
  feedback: FeedbackInput,
): Promise<{ status: string; message: string }> {
  return request<{ status: string; message: string }>(
    `/api/client/${encodeURIComponent(token)}/feedback`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(feedback),
    },
  );
}

/* Analytics. */

export function getSessionInsights(sessionId: string): Promise<SessionInsights> {
  return request<SessionInsights>(`/api/analyses/${encodeURIComponent(sessionId)}/insights`);
}

export function compareScopeVersions(
  sessionId: string,
  from: string,
  to: string,
): Promise<ScopeVersionComparison> {
  const params = new URLSearchParams({ from, to });
  return request<ScopeVersionComparison>(
    `/api/analyses/${encodeURIComponent(sessionId)}/versions/compare?${params.toString()}`,
  );
}

export function getScopeVersionSignOffs(sessionId: string, versionId: string): Promise<ScopeSignOff[]> {
  return request<ScopeSignOff[]>(
    `/api/analyses/${encodeURIComponent(sessionId)}/versions/${encodeURIComponent(versionId)}/signoffs`,
  );
}

export function createScopeVersionSignOff(
  sessionId: string,
  versionId: string,
  signOff: ScopeSignOffInput,
): Promise<ScopeSignOff> {
  return request<ScopeSignOff>(
    `/api/analyses/${encodeURIComponent(sessionId)}/versions/${encodeURIComponent(versionId)}/signoffs`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(signOff),
    },
  );
}

export function getImpactReportMarkdown(sessionId: string, from: string, to: string): Promise<string> {
  const params = new URLSearchParams();
  if (from) params.set('from', from);
  if (to) params.set('to', to);
  return requestText(
    `/api/analyses/${encodeURIComponent(sessionId)}/versions/impact-report?${params.toString()}`,
  );
}

export function getSatisfaction(): Promise<SatisfactionSummary> {
  return request<SatisfactionSummary>('/api/insights/satisfaction');
}
