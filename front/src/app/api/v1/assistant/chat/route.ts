import { NextResponse } from 'next/server';

export const maxDuration = 120;

const API_BASE_URL = (
  process.env.API_BASE_URL ??
  process.env.NEXT_PUBLIC_API_BASE_URL ??
  'http://localhost:8081/api/v1'
).replace(/\/$/, '');

export async function POST(request: Request) {
  const acceptLanguage = request.headers.get('accept-language') ?? 'ru';
  let bodyText = '';
  try {
    bodyText = await request.text();
  } catch {
    return NextResponse.json(
      { code: 'VALIDATION_FAILED', title: 'Invalid request body' },
      { status: 400 },
    );
  }

  try {
    const upstream = await fetch(`${API_BASE_URL}/assistant/chat`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json, application/problem+json',
        'Accept-Language': acceptLanguage,
      },
      body: bodyText,
      cache: 'no-store',
      signal: AbortSignal.timeout(90_000),
    });

    const raw = await upstream.text();
    const contentType = upstream.headers.get('content-type') ?? 'application/json; charset=utf-8';
    return new NextResponse(raw, {
      status: upstream.status,
      headers: { 'Content-Type': contentType },
    });
  } catch (err) {
    console.error('[TableMint Assistant Proxy] Upstream request failed:', err);
    return NextResponse.json(
      {
        code: 'SERVICE_UNAVAILABLE',
        title:
          acceptLanguage.toLowerCase().startsWith('en')
            ? `Backend API is unavailable (${API_BASE_URL}).`
            : `Сервер API недоступен (${API_BASE_URL}).`,
      },
      { status: 503 },
    );
  }
}
