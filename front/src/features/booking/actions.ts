'use server';

import { revalidatePath } from 'next/cache';
import { getLocale } from 'next-intl/server';
import { apiFetch } from '@/api/client';
import { getCurrentUser } from '@/features/auth/session';
import { unauthenticatedProblem } from './store';
import type { Booking, CancelBookingResult, CreateBookingResult } from './types';

export async function createBookingAction(input: {
  restaurantId: string;
  startsAt: string;
  guests: number;
  idempotencyKey: string;
}): Promise<CreateBookingResult> {
  const locale = await getLocale();
  if (!(await getCurrentUser())) {
    return { booking: null, problem: unauthenticatedProblem(locale) };
  }

  const res = await apiFetch<Booking>('/bookings', {
    method: 'POST',
    headers: { 'Idempotency-Key': input.idempotencyKey },
    body: {
      restaurantId: input.restaurantId,
      startsAt: input.startsAt,
      partySize: input.guests,
      consentAccepted: true,
      consentVersion: '1.0',
    },
    locale,
  });

  if (!res.ok || !res.data) {
    return { booking: null, problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { booking: res.data, problem: null };
}

export async function cancelBookingAction(input: {
  bookingId: string;
}): Promise<CancelBookingResult> {
  const locale = await getLocale();
  if (!(await getCurrentUser())) {
    return { problem: unauthenticatedProblem(locale) };
  }

  const res = await apiFetch<Booking>(`/bookings/${encodeURIComponent(input.bookingId)}/cancel`, {
    method: 'POST',
    locale,
  });

  if (!res.ok) {
    return { problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { problem: null };
}

export async function rescheduleBookingAction(input: {
  bookingId: string;
  startsAt: string;
}): Promise<CreateBookingResult> {
  const locale = await getLocale();
  if (!(await getCurrentUser())) {
    return { booking: null, problem: unauthenticatedProblem(locale) };
  }

  const res = await apiFetch<Booking>(
    `/bookings/${encodeURIComponent(input.bookingId)}/reschedule`,
    {
      method: 'POST',
      headers: { 'Idempotency-Key': crypto.randomUUID() },
      body: { startsAt: input.startsAt },
      locale,
    },
  );

  if (!res.ok || !res.data) {
    return { booking: null, problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { booking: res.data, problem: null };
}
