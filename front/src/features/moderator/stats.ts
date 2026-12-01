import { apiFetch } from '@/api/client';

export type DailyStats = {
  date: string;
  label: string;
  fullLabel: string;
  confirmed: number;
  cancelled: number;
  total: number;
  covers: number;
};

export type SourceStats = {
  source: 'WEB' | 'TELEGRAM';
  percent: number;
  total: number;
  confirmed: number;
  cancelled: number;
  covers: number;
};

export type PlatformStats = {
  periodLabel: string;
  totalBookings: number;
  confirmedBookings: number;
  cancelledBookings: number;
  covers: number;
  cancellationRate: string;
  days: DailyStats[];
  sources: SourceStats[];
};

export type OwnerStatsResult =
  { ok: true; restaurantId: string; stats: PlatformStats } | { ok: false; code: 'FORBIDDEN' };

type BookingStatsWire = {
  totalBookings: number;
  confirmedBookings: number;
  cancelledBookings: number;
  covers?: number;
  totalCovers?: number;
  cancellationRate: number;
  dailySeries?: Array<{
    date: string;
    total: number;
    confirmed: number;
    cancelled: number;
    covers: number;
  }>;
  days?: Array<{
    date: string;
    total: number;
    confirmed: number;
    cancelled: number;
    covers: number;
  }>;
  sources?: SourceStats[];
};

function defaultSources(): SourceStats[] {
  return [
    { source: 'WEB', percent: 0, total: 0, confirmed: 0, cancelled: 0, covers: 0 },
    { source: 'TELEGRAM', percent: 0, total: 0, confirmed: 0, cancelled: 0, covers: 0 },
  ];
}

function emptyStats(locale: string): PlatformStats {
  return {
    periodLabel: '—',
    totalBookings: 0,
    confirmedBookings: 0,
    cancelledBookings: 0,
    covers: 0,
    cancellationRate: locale === 'en' ? '0.0' : '0,0',
    days: [],
    sources: defaultSources(),
  };
}

function formatDayLabels(isoDate: string, locale: string) {
  const [y, m, d] = isoDate.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d, 12, 0, 0));
  const tag = locale === 'en' ? 'en-US' : 'ru-RU';
  const shortFmt = new Intl.DateTimeFormat(tag, {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
  const fullFmt = new Intl.DateTimeFormat(tag, {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    timeZone: 'UTC',
  });
  const label = shortFmt.format(dt).replace('.', '');
  const fullRaw = fullFmt.format(dt);
  const fullLabel = fullRaw.charAt(0).toUpperCase() + fullRaw.slice(1);
  return { label, fullLabel };
}

function mapBookingStats(data: BookingStatsWire, locale: string): PlatformStats {
  const rawDays = data.days ?? data.dailySeries ?? [];
  const days: DailyStats[] = rawDays.map((pt) => {
    const { label, fullLabel } = formatDayLabels(pt.date, locale);
    return {
      date: pt.date,
      label,
      fullLabel,
      confirmed: pt.confirmed,
      cancelled: pt.cancelled,
      total: pt.total,
      covers: pt.covers,
    };
  });

  const periodLabel = days.length > 0 ? `${days[0].label} — ${days[days.length - 1].label}` : '—';

  const ratePct = (Number(data.cancellationRate ?? 0) * 100).toFixed(1);
  const formattedRate = locale === 'en' ? ratePct : ratePct.replace('.', ',');

  return {
    periodLabel,
    totalBookings: data.totalBookings ?? 0,
    confirmedBookings: data.confirmedBookings ?? 0,
    cancelledBookings: data.cancelledBookings ?? 0,
    covers: data.covers ?? data.totalCovers ?? 0,
    cancellationRate: formattedRate,
    days,
    sources: data.sources && data.sources.length > 0 ? data.sources : defaultSources(),
  };
}

/** Статистика всей платформы или выбранного ресторана для модератора */
export async function getPlatformStats(
  restaurantId?: string,
  locale = 'ru',
): Promise<PlatformStats> {
  const query = restaurantId ? `?restaurantId=${encodeURIComponent(restaurantId)}` : '';
  const res = await apiFetch<BookingStatsWire>(`/admin/stats/bookings${query}`, { locale });

  if (!res.ok || !res.data) {
    return emptyStats(locale);
  }

  return mapBookingStats(res.data, locale);
}

/**
 * Статистика строго в пределах ресторанов текущего владельца.
 * При попытке передать чужой restaurantId возвращает FORBIDDEN.
 */
export async function getOwnerRestaurantStats(
  allowedRestaurantIds: string[],
  requestedRestaurantId?: string,
  locale = 'ru',
): Promise<OwnerStatsResult> {
  if (allowedRestaurantIds.length === 0) {
    return { ok: false, code: 'FORBIDDEN' };
  }

  const targetId = requestedRestaurantId || allowedRestaurantIds[0];
  if (!allowedRestaurantIds.includes(targetId)) {
    return { ok: false, code: 'FORBIDDEN' };
  }

  const res = await apiFetch<BookingStatsWire>(
    `/admin/stats/bookings?restaurantId=${encodeURIComponent(targetId)}`,
    { locale },
  );

  if (!res.ok) {
    if (res.status === 403 || res.status === 404) {
      return { ok: false, code: 'FORBIDDEN' };
    }
    return {
      ok: true,
      restaurantId: targetId,
      stats: emptyStats(locale),
    };
  }

  return {
    ok: true,
    restaurantId: targetId,
    stats: res.data ? mapBookingStats(res.data, locale) : emptyStats(locale),
  };
}
