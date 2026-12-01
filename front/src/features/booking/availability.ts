'use server';

import { apiFetch } from '@/api/client';
import type { AvailabilityResult } from './types';

type AvailabilityWire = {
  slots?: string[];
};

export async function fetchAvailability(params: {
  restaurantId: string;
  date: string; // 'YYYY-MM-DD'
  guests: number;
  locale: string;
}): Promise<AvailabilityResult> {
  const { restaurantId, date, guests, locale } = params;
  if (!restaurantId || !/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    return { slots: [], problem: null };
  }

  const res = await apiFetch<AvailabilityWire>(
    `/restaurants/${encodeURIComponent(restaurantId)}/availability?date=${encodeURIComponent(date)}&partySize=${encodeURIComponent(String(guests))}`,
    { locale },
  );

  if (!res.ok) {
    return { slots: [], problem: res.problem };
  }

  return { slots: res.data?.slots ?? [], problem: null };
}
