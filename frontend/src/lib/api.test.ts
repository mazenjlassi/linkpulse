import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  apiFetch,
  errorMessage,
  getTokens,
  refreshTokensSingleFlight,
  setTokens,
} from './api';
import type { TokenPair } from '../types';

function storageMock(): Storage {
  const data = new Map<string, string>();
  return {
    get length() {
      return data.size;
    },
    clear: () => data.clear(),
    getItem: (key) => data.get(key) ?? null,
    key: (index) => [...data.keys()][index] ?? null,
    removeItem: (key) => {
      data.delete(key);
    },
    setItem: (key, value) => {
      data.set(key, value);
    },
  };
}

function jsonResponse(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });
}

const pair = (suffix: string): TokenPair => ({
  accessToken: `access-${suffix}`,
  refreshToken: `refresh-${suffix}`,
  tokenType: 'Bearer',
  expiresIn: 900,
});

describe('api client', () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.stubGlobal('localStorage', storageMock());
    vi.stubGlobal('fetch', fetchMock);
    setTokens(null);
    fetchMock.mockReset();
  });

  afterEach(() => {
    setTokens(null);
    vi.unstubAllGlobals();
  });

  it('persists, loads and clears token pairs', () => {
    setTokens(pair('one'));
    expect(getTokens()?.accessToken).toBe('access-one');
    expect(JSON.parse(localStorage.getItem('linkpulse.auth') ?? '{}').refreshToken).toBe('refresh-one');
    setTokens(null);
    expect(getTokens()).toBeNull();
    expect(localStorage.getItem('linkpulse.auth')).toBeNull();
  });

  it('attaches the bearer token and parses JSON responses', async () => {
    setTokens(pair('one'));
    fetchMock.mockResolvedValueOnce(jsonResponse({ ok: true }));
    const result = await apiFetch<{ ok: boolean }>('/api/users/me');
    expect(result).toEqual({ ok: true });
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe('/api/users/me');
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer access-one');
  });

  it('omits auth when requested and serialises bodies', async () => {
    setTokens(pair('one'));
    fetchMock.mockResolvedValueOnce(jsonResponse(pair('two')));
    await apiFetch('/api/auth/login', { method: 'POST', body: { email: 'a@b.c', password: 'x' }, auth: false });
    const [, init] = fetchMock.mock.calls[0];
    const headers = new Headers(init?.headers);
    expect(headers.get('Authorization')).toBeNull();
    expect(headers.get('Content-Type')).toBe('application/json');
    expect(init?.body).toBe(JSON.stringify({ email: 'a@b.c', password: 'x' }));
  });

  it('returns undefined for 204 responses', async () => {
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
    await expect(apiFetch<void>('/api/auth/logout', { method: 'POST', auth: false })).resolves.toBeUndefined();
  });

  it('refreshes once on 401 and retries with the rotated token', async () => {
    setTokens(pair('old'));
    fetchMock
      .mockResolvedValueOnce(
        jsonResponse({ error: 'Unauthorized', message: 'expired' }, 401),
      )
      .mockResolvedValueOnce(jsonResponse(pair('new')))
      .mockResolvedValueOnce(jsonResponse({ id: 7 }));

    const result = await apiFetch<{ id: number }>('/api/urls');
    expect(result).toEqual({ id: 7 });
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(fetchMock.mock.calls[1][0]).toBe('/api/auth/refresh');
    expect(fetchMock.mock.calls[1][1]?.body).toBe(JSON.stringify({ refreshToken: 'refresh-old' }));
    const retriedHeaders = new Headers(fetchMock.mock.calls[2][1]?.headers);
    expect(retriedHeaders.get('Authorization')).toBe('Bearer access-new');
    expect(getTokens()?.refreshToken).toBe('refresh-new');
  });

  it('clears tokens when the refresh fails', async () => {
    setTokens(pair('old'));
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ error: 'Unauthorized', message: 'expired' }, 401))
      .mockResolvedValueOnce(jsonResponse({ error: 'Unauthorized', message: 'revoked' }, 401));

    await expect(apiFetch('/api/urls')).rejects.toMatchObject({ status: 401, message: 'expired' });
    expect(getTokens()).toBeNull();
  });

  it('shares one refresh request across concurrent 401s (rotating refresh tokens)', async () => {
    setTokens(pair('old'));
    let refreshCalls = 0;
    fetchMock.mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/auth/refresh') {
        refreshCalls += 1;
        return jsonResponse(pair('new'));
      }
      const authHeader = new Headers(init?.headers).get('Authorization');
      if (authHeader === 'Bearer access-old') {
        return jsonResponse({ error: 'Unauthorized', message: 'expired' }, 401);
      }
      return jsonResponse({ url });
    });

    const [first, second] = await Promise.all([apiFetch('/api/urls'), apiFetch('/api/analytics/dashboard')]);
    expect(first).toEqual({ url: '/api/urls' });
    expect(second).toEqual({ url: '/api/analytics/dashboard' });
    expect(refreshCalls).toBe(1);
  });

  it('shares a direct single-flight refresh call', async () => {
    setTokens(pair('old'));
    let resolveRefresh: (value: Response) => void = () => {};
    fetchMock.mockImplementationOnce(
      () =>
        new Promise<Response>((resolve) => {
          resolveRefresh = resolve;
        }),
    );
    const a = refreshTokensSingleFlight();
    const b = refreshTokensSingleFlight();
    expect(a).toBe(b);
    resolveRefresh(jsonResponse(pair('new')));
    await expect(a).resolves.toEqual(pair('new'));
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('parses structured API errors including validation details and retry-after', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse(
        {
          error: 'Too Many Requests',
          message: 'Rate limit exceeded',
          details: { retryAfterSeconds: 12 },
        },
        429,
        { 'Retry-After': '12' },
      ),
    );
    const error = await apiFetch('/api/urls', { method: 'POST', body: {}, auth: false }).catch(
      (err: unknown) => err,
    );
    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(429);
    expect(apiError.message).toBe('Rate limit exceeded');
    expect(apiError.retryAfterSeconds).toBe(12);
    expect(errorMessage(apiError)).toBe('Rate limit reached. Try again in 12s.');
  });

  it('keeps field-level validation details for 400 errors', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse(
        {
          error: 'Bad Request',
          message: 'Validation failed',
          details: { originalUrl: 'must be a valid URL' },
        },
        400,
      ),
    );
    const error = (await apiFetch('/api/urls', { method: 'POST', body: {}, auth: false }).catch(
      (err: unknown) => err,
    )) as ApiError;
    expect(error.details).toEqual({ originalUrl: 'must be a valid URL' });
    expect(errorMessage(error)).toBe('Validation failed');
  });

  it('maps network failures to a helpful message', () => {
    expect(errorMessage(new TypeError('Failed to fetch'))).toContain('Cannot reach the LinkPulse API');
    expect(errorMessage('weird')).toBe('Something went wrong.');
  });
});
