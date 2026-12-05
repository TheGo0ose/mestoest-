import { cookies } from 'next/headers';
import type { ApiProblem } from './problem';

export const SESSION_COOKIE = 'SESSION';
export const LEGACY_MOCK_COOKIE = 'tm_mock_session';

const API_BASE_URL = (
  process.env.API_BASE_URL ??
  process.env.NEXT_PUBLIC_API_BASE_URL ??
  'http://localhost:8081/api/v1'
).replace(/\/$/, '');

type ApiMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

export type ApiRequestOptions = {
  method?: ApiMethod;
  body?: unknown;
  locale?: string;
  headers?: Record<string, string>;
  skipSession?: boolean;
  captureSessionCookie?: boolean;
};

export type ApiResponse<T> = {
  ok: boolean;
  status: number;
  data: T | null;
  problem: ApiProblem | null;
};

const fallbackError = (locale?: string): ApiProblem => ({
  code: 'SERVICE_UNAVAILABLE',
  title:
    locale === 'en'
      ? `Backend API is unavailable (${API_BASE_URL}). Make sure backend/api is running.`
      : `Сервер API недоступен (${API_BASE_URL}). Убедитесь, что backend/api запущен.`,
});

function extractCookieValue(setCookieHeaders: string[], name: string): string | null {
  const prefix = `${name}=`;
  for (const raw of setCookieHeaders) {
    const firstPart = raw.split(';')[0]?.trim() ?? '';
    if (firstPart.startsWith(prefix)) {
      return firstPart.slice(prefix.length);
    }
  }
  return null;
}

export async function apiFetch<T>(
  path: string,
  options: ApiRequestOptions = {},
): Promise<ApiResponse<T>> {
  const method = options.method ?? 'GET';
  const normalizedLocale = options.locale === 'en' ? 'en' : 'ru';
  const cookieStore = await cookies();

  const cookieParts: string[] = [];
  if (!options.skipSession) {
    const sessionVal = cookieStore.get(SESSION_COOKIE)?.value;
    if (sessionVal) {
      cookieParts.push(`${SESSION_COOKIE}=${sessionVal}`);
    }
  }

  const reqHeaders: Record<string, string> = {
    Accept: 'application/json, application/problem+json',
    'Accept-Language': normalizedLocale,
    ...options.headers,
  };

  if (method !== 'GET') {
    const csrfToken = crypto.randomUUID();
    cookieParts.push(`XSRF-TOKEN=${csrfToken}`);
    reqHeaders['X-XSRF-TOKEN'] = csrfToken;
  }

  if (cookieParts.length > 0) {
    reqHeaders.Cookie = cookieParts.join('; ');
  }

  if (options.body !== undefined) {
    reqHeaders['Content-Type'] = 'application/json';
  }

  const url = path.startsWith('http') ? path : `${API_BASE_URL}${path}`;

  try {
    const res = await fetch(url, {
      method,
      headers: reqHeaders,
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
      cache: 'no-store',
    });

    if (options.captureSessionCookie) {
      const setCookies =
        typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : [];
      const newSession = extractCookieValue(setCookies, SESSION_COOKIE);
      if (newSession) {
        cookieStore.set(SESSION_COOKIE, newSession, {
          httpOnly: true,
          sameSite: 'lax',
          path: '/',
          maxAge: 60 * 60 * 24 * 7,
        });
        cookieStore.delete(LEGACY_MOCK_COOKIE);
      }
    }

    if (res.status === 204) {
      return { ok: true, status: 204, data: null, problem: null };
    }

    const rawText = await res.text();
    let parsed: unknown = null;
    if (rawText) {
      try {
        parsed = JSON.parse(rawText);
      } catch {
        parsed = null;
      }
    }

    if (res.ok) {
      return { ok: true, status: res.status, data: (parsed as T) ?? null, problem: null };
    }

    const p = parsed as Partial<ApiProblem> | null;
    const problem: ApiProblem = {
      code: typeof p?.code === 'string' ? p.code : `HTTP_${res.status}`,
      title:
        typeof p?.title === 'string' && p.title.trim()
          ? p.title
          : fallbackError(normalizedLocale).title,
      detail: typeof p?.detail === 'string' ? p.detail : undefined,
      fieldErrors:
        p?.fieldErrors && typeof p.fieldErrors === 'object' && !Array.isArray(p.fieldErrors)
          ? (p.fieldErrors as Record<string, string>)
          : undefined,
    };

    return { ok: false, status: res.status, data: null, problem };
  } catch {
    return {
      ok: false,
      status: 503,
      data: null,
      problem: fallbackError(normalizedLocale),
    };
  }
}
