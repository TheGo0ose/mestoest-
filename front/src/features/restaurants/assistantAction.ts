'use server';

import { apiFetch } from '@/api/client';
import type { ApiProblem } from '@/api/problem';

export type AssistantRecommendation = {
  restaurantId: string;
  name: string;
  city?: string;
  address?: string;
  phone?: string;
  tablesSummary?: string;
  reason?: string;
  availableSlots?: string[];
  restaurantUrl?: string;
  bookingUrl?: string;
};

export type AssistantChatResponse = {
  reply: string;
  provider: string;
  recommendations: AssistantRecommendation[];
};

export type AssistantChatActionResult =
  | { ok: true; data: AssistantChatResponse }
  | { ok: false; problem: ApiProblem | null };

export async function sendAssistantMessageAction(input: {
  message: string;
  locale: string;
}): Promise<AssistantChatActionResult> {
  const message = input.message.trim();
  const locale = input.locale === 'en' ? 'en' : 'ru';
  if (!message) {
    return { ok: false, problem: { code: 'VALIDATION_FAILED', title: 'Empty message' } };
  }

  const res = await apiFetch<AssistantChatResponse>('/assistant/chat', {
    method: 'POST',
    body: { message, locale },
    locale,
  });

  if (!res.ok || !res.data) {
    return { ok: false, problem: res.problem };
  }

  return { ok: true, data: res.data };
}
