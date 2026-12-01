import { apiFetch } from '@/api/client';
import type { ApiProblem } from '@/api/problem';
import type { Booking } from './types';

type BookingPageWire = {
  items?: Booking[];
};

const messages = {
  ru: { unauthenticated: 'Войдите, чтобы продолжить.' },
  en: { unauthenticated: 'Please sign in to continue.' },
};

export function unauthenticatedProblem(locale: string): ApiProblem {
  return {
    code: 'UNAUTHENTICATED',
    title: messages[locale === 'en' ? 'en' : 'ru'].unauthenticated,
  };
}

export function isModifiable(b: Booking): boolean {
  return b.status === 'CONFIRMED' && new Date(b.startsAt).getTime() > Date.now();
}

export async function listBookings(): Promise<Booking[]> {
  const res = await apiFetch<BookingPageWire>('/me/bookings?page=0&size=100');
  return res.ok && Array.isArray(res.data?.items) ? res.data.items : [];
}

export async function getBooking(id: string): Promise<Booking | null> {
  if (!id) return null;
  const res = await apiFetch<Booking>(`/bookings/${encodeURIComponent(id)}`);
  return res.ok && res.data ? res.data : null;
}
