import { apiFetch } from '@/api/client';
import type { OwnerBooking } from './cabinet';

export async function getOwnerBookings(
  restaurantId: string,
  date: string,
): Promise<OwnerBooking[]> {
  if (!restaurantId) return [];
  const res = await apiFetch<OwnerBooking[]>(
    `/admin/restaurants/${encodeURIComponent(restaurantId)}/bookings?fromDate=${encodeURIComponent(date)}&toDate=${encodeURIComponent(date)}`,
  );
  if (!res.ok || !Array.isArray(res.data)) return [];
  return res.data;
}
