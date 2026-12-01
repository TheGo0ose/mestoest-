'use server';

import { revalidatePath } from 'next/cache';
import { getLocale } from 'next-intl/server';
import { apiFetch } from '@/api/client';
import type { ApiProblem } from '@/api/problem';
import { ownerGate } from './gate';

type Result = { problem: ApiProblem | null };

export async function cancelOwnerBookingAction(bookingId: string): Promise<Result> {
  const locale = await getLocale();
  const denied = await ownerGate(locale);
  if (denied) return { problem: denied };

  const res = await apiFetch(`/bookings/${encodeURIComponent(bookingId)}/cancel`, {
    method: 'POST',
    locale,
  });

  if (!res.ok) {
    return { problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { problem: null };
}

export async function setContactStatusAction(input: {
  id: string;
  status: 'NEW' | 'HANDLED';
}): Promise<Result> {
  const locale = await getLocale();
  const denied = await ownerGate(locale);
  if (denied) return { problem: denied };

  const res = await apiFetch(`/admin/contact-requests/${encodeURIComponent(input.id)}`, {
    method: 'PATCH',
    body: { status: input.status },
    locale,
  });

  if (!res.ok) {
    return { problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { problem: null };
}
