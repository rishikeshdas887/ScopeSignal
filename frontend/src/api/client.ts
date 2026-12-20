import type {
  AnswerReview,
  BriefUpdate,
  ClarificationQuestion,
  ClientResponse,
  CreateAnalysisResponse,
  Requirement,
  RequirementReviewDecision,
  RequirementUpdate,
  ResponseAnswerInput,
  ScopeBrief,
  SessionView,
} from './types';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '');

export const REQUEST_MIN_CHARS = 100;
export const REQUEST_MAX_CHARS = 20000;
export const LAST_SESSION_KEY = 'scopesignal.lastSessionId';
export const SESSION_TOKEN_KEY_PREFIX = 'scopesignal.sessionToken.';
export const SESSION_TOKEN_HEADER = 'X-Session-Token';

/** Keeps the session access token for this browser tab only. */
export function rememberSessionToken(sessionId: string, accessToken: string): void {
  sessionStorage.setItem(`${SESSION_TOKEN_KEY_PREFIX}${sessionId}`, accessToken);
}

export function getSessionToken(sessionId: string): string | null {
  return sessionStorage.getItem(`${SESSION_TOKEN_KEY_PREFIX}${sessionId}`);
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

async function send(path: string, init?: RequestInit): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(`${BASE_URL}${path}`, withSessionToken(path, init));
  } catch {
    throw new ApiError('NETWORK', 'Could not reach the ScopeSignal server. Check that the backend is running.', 0);
  }

  if (!response.ok) {
    let code = 'INTERNAL';
    let message = 'Something went wrong. Please try again.';
    let fields: Record<string, string> = {};
    try {
      const data = await response.json();
      if (data && typeof data === 'object' && data.error) {
        code = data.error.code ?? code;
        message = data.error.message ?? message;
        fields = data.error.fields ?? {};
      }
    } catch {
      // Body was not JSON; keep the default message.
    }
    throw new ApiError(code, message, response.status, fields);
  }
  return response;
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await send(path, init);
  return (await response.json()) as T;
}

async function requestText(path: string, init?: RequestInit): Promise<string> {
  const response = await send(path, init);
  return await response.text();
}

export function analyzeRequest(requestText: string): Promise<CreateAnalysisResponse> {
  return request<CreateAnalysisResponse>('/api/analyses', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ requestText }),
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

export function health(): Promise<{ status: string; aiMode: string }> {
  return request<{ status: string; aiMode: string }>('/api/health');
}
