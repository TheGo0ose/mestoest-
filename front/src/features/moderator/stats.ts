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

type BookingStatsWire = {
  totalBookings: number;
  confirmedBookings: number;
  cancelledBookings: number;
  covers?: number;
  totalCovers?: number;
  cancellationRate: number;
  days?: Array<{
    date: string;
    total: number;
    confirmed: number;
    cancelled: number;
    covers: number;
  }>;
  sources?: SourceStats[];
};

function formatDayLabels(isoDate: string, locale: string) {
  const [y, m, d] = isoDate.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d, 12, 0, 0));
  const tag = locale === 'en' ? 'en-US' : 'ru-RU';
  const shortFmt = new Intl.DateTimeFormat(tag, { day: 'numeric', month: 'short', timeZone: 'UTC' });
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

export async function getPlatformStats(
  restaurantId?: string,
  locale = 'ru',
): Promise<PlatformStats> {
  const query = restaurantId ? `?restaurantId=${encodeURIComponent(restaurantId)}` : '';
  const res = await apiFetch<BookingStatsWire>(`/admin/stats/bookings${query}`, { locale });

  if (!res.ok || !res.data) {
    return {
      periodLabel: '—',
      totalBookings: 0,
      confirmedBookings: 0,
      cancelledBookings: 0,
      covers: 0,
      cancellationRate: locale === 'en' ? '0.0' : '0,0',
      days: [],
      sources: [
        { source: 'WEB', percent: 0, total: 0, confirmed: 0, cancelled: 0, covers: 0 },
        { source: 'TELEGRAM', percent: 0, total: 0, confirmed: 0, cancelled: 0, covers: 0 },
      ],
    };
  }

  const rawDays = res.data.days ?? [];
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

  const periodLabel =
    days.length > 0 ? `${days[0].label} — ${days[days.length - 1].label}` : '—';

  const ratePct = (Number(res.data.cancellationRate ?? 0) * 100).toFixed(1);
  const formattedRate = locale === 'en' ? ratePct : ratePct.replace('.', ',');

  return {
    periodLabel,
    totalBookings: res.data.totalBookings ?? 0,
    confirmedBookings: res.data.confirmedBookings ?? 0,
    cancelledBookings: res.data.cancelledBookings ?? 0,
    covers: res.data.covers ?? res.data.totalCovers ?? 0,
    cancellationRate: formattedRate,
    days,
    sources: res.data.sources ?? [
      { source: 'WEB', percent: 0, total: 0, confirmed: 0, cancelled: 0, covers: 0 },
      { source: 'TELEGRAM', percent: 0, total: 0, confirmed: 0, cancelled: 0, covers: 0 },
    ],
  };
}
