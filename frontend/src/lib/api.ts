import type { ApiErrorPayload, TokenPair } from '../types';

const AUTH_STORAGE_KEY = 'linkpulse.auth';

export class ApiError extends Error {
  readonly status: number;
  readonly error: string;
  readonly details?: Record<string, string>;
  readonly retryAfterSeconds?: number;

  constructor(
    status: number,
    error: string,
    message: string,
    details?: Record<string, string>,
    retryAfterSeconds?: number,
  ) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.error = error;
    this.details = details;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

type AuthListener = () => void;
const listeners = new Set<AuthListener>();
let tokens: TokenPair | null = loadTokens();
let refreshInFlight: Promise<TokenPair | null> | null = null;

function storage(): Storage | null {
  try {
    return typeof localStorage !== 'undefined' ? localStorage : null;
  } catch {
    return null;
  }
}

function loadTokens(): TokenPair | null {
  try {
    const raw = storage()?.getItem(AUTH_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<TokenPair>;
    if (typeof parsed.accessToken === 'string' && typeof parsed.refreshToken === 'string') {
      return {
        accessToken: parsed.accessToken,
        refreshToken: parsed.refreshToken,
        tokenType: parsed.tokenType ?? 'Bearer',
        expiresIn: parsed.expiresIn ?? 900,
      };
    }
  } catch {
    // Corrupt storage: start signed out.
  }
  return null;
}

export function getTokens(): TokenPair | null {
  return tokens;
}

export function setTokens(pair: TokenPair | null): void {
  tokens = pair;
  const store = storage();
  try {
    if (pair) {
      store?.setItem(AUTH_STORAGE_KEY, JSON.stringify(pair));
    } else {
      store?.removeItem(AUTH_STORAGE_KEY);
    }
  } catch {
    // Storage may be unavailable (private mode/quota); the in-memory token still works.
  }
  listeners.forEach((listener) => listener());
}

export function subscribeAuth(listener: AuthListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export interface ApiRequestOptions extends Omit<RequestInit, 'body'> {
  /** JSON request body. */
  body?: unknown;
  /** Attach the bearer token and refresh on 401 (default true). */
  auth?: boolean;
  /** Internal: prevents infinite retry loops after a refresh. */
  retryOn401?: boolean;
}

async function performRefresh(): Promise<TokenPair | null> {
  const current = tokens;
  if (!current?.refreshToken) return null;
  try {
    const response = await fetch('/api/auth/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: current.refreshToken }),
    });
    if (!response.ok) {
      if (response.status === 400 || response.status === 401 || response.status === 403) {
        setTokens(null);
      }
      return null;
    }
    const pair = (await response.json()) as TokenPair;
    setTokens(pair);
    return pair;
  } catch {
    return null;
  }
}

/** Refresh tokens rotate on every use, so concurrent 401s must share a single refresh call. */
export function refreshTokensSingleFlight(): Promise<TokenPair | null> {
  if (!refreshInFlight) {
    refreshInFlight = performRefresh().finally(() => {
      refreshInFlight = null;
    });
  }
  return refreshInFlight;
}

function fallbackMessage(status: number): string {
  if (status === 400) return 'The request was invalid.';
  if (status === 401) return 'Your session has expired. Please sign in again.';
  if (status === 403) return 'You do not have permission to perform this action.';
  if (status === 404) return 'The requested resource was not found.';
  if (status === 409) return 'That value conflicts with an existing resource.';
  if (status === 429) return 'Too many requests. Please slow down and try again.';
  if (status >= 500) return 'The server ran into an unexpected error.';
  return 'Request failed.';
}

async function parseError(response: Response): Promise<ApiError> {
  let payload: ApiErrorPayload | null = null;
  try {
    payload = (await response.json()) as ApiErrorPayload;
  } catch {
    // Non-JSON error body.
  }
  const headerRetry = response.headers.get('Retry-After');
  const retryRaw = headerRetry ?? payload?.details?.retryAfterSeconds;
  const retryAfter = retryRaw != null && Number.isFinite(Number(retryRaw)) ? Number(retryRaw) : undefined;
  return new ApiError(
    response.status,
    payload?.error ?? response.statusText ?? 'Error',
    payload?.message ?? fallbackMessage(response.status),
    payload?.details,
    retryAfter,
  );
}

export async function apiFetch<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const { body, auth = true, retryOn401 = true, headers: inputHeaders, ...init } = options;
  const headers = new Headers(inputHeaders);
  if (body !== undefined && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (auth && tokens?.accessToken) {
    headers.set('Authorization', `Bearer ${tokens.accessToken}`);
  }

  const response = await fetch(path, {
    ...init,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });

  if (response.status === 401 && auth && retryOn401 && tokens?.refreshToken) {
    const refreshed = await refreshTokensSingleFlight();
    if (refreshed) {
      return apiFetch<T>(path, { ...options, retryOn401: false });
    }
  }

  if (!response.ok) {
    if (response.status === 401 && auth) {
      setTokens(null);
    }
    throw await parseError(response);
  }

  if (response.status === 204) {
    return undefined as T;
  }
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 429 && error.retryAfterSeconds) {
      return `Rate limit reached. Try again in ${error.retryAfterSeconds}s.`;
    }
    return error.message;
  }
  if (error instanceof TypeError) {
    return 'Cannot reach the LinkPulse API. Check that the backend is running.';
  }
  if (error instanceof Error) return error.message;
  return 'Something went wrong.';
}
