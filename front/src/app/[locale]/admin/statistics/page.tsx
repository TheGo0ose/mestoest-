import { Info, ShieldAlert } from 'lucide-react';
import { getTranslations, setRequestLocale } from 'next-intl/server';
import { requireStaff } from '@/features/auth/guard';
import { ModernDailyBarChart } from '@/features/moderator/ModernDailyBarChart';
import { getOwnerRestaurantStats } from '@/features/moderator/stats';
import { StatsSourcesTable } from '@/features/moderator/StatsSourcesTable';
import { CabinetShell } from '@/features/owner/CabinetShell';
import { OwnerStatsFilters } from '@/features/owner/OwnerStatsFilters';
import { fetchManagedRestaurants } from '@/features/restaurants/data';
import { Link, redirect } from '@/i18n/navigation';
import { pageTitle } from '@/lib/pageTitle';

type SearchParams = {
  restaurant?: string | string[];
};

const one = (v: string | string[] | undefined) => (typeof v === 'string' ? v : '');

export const generateMetadata = pageTitle('statistics');

export default async function StatisticsPage({
  params,
  searchParams,
}: {
  params: Promise<{ locale: string }>;
  searchParams: Promise<SearchParams>;
}) {
  const { locale } = await params;
  setRequestLocale(locale);
  const user = await requireStaff(locale, '/admin/statistics');
  if (user.role === 'MODERATOR') return redirect({ href: '/admin/stats', locale });
  if (user.role !== 'OWNER') return redirect({ href: '/admin', locale });

  const sp = await searchParams;
  const requestedRestaurantId = one(sp.restaurant);

  const t = await getTranslations('moderator');
  const tc = await getTranslations('cabinet');

  // Загружаем только рестораны, принадлежащие текущему владельцу
  const managedRestaurants = await fetchManagedRestaurants();
  const allowedIds = managedRestaurants.map((r) => r.id);
  const result = await getOwnerRestaurantStats(allowedIds, requestedRestaurantId, locale);

  const activeRestaurant =
    (result.ok ? managedRestaurants.find((r) => r.id === result.restaurantId) : undefined) ??
    managedRestaurants[0];

  if (!activeRestaurant) {
    return redirect({ href: '/admin', locale });
  }

  return (
    <CabinetShell restaurant={activeRestaurant} active="statistics">
      <p className="text-xs font-semibold tracking-wide text-orange-500 uppercase">
        {tc('statsLabel')}
      </p>
      <h1 className="mt-5 text-4xl font-bold text-neutral-900">{tc('statsTitle')}</h1>
      <p className="mt-3 text-neutral-500">{tc('statsSubtitle')}</p>

      {!result.ok ? (
        <section
          role="alert"
          className="mt-6 rounded-3xl border border-orange-200 bg-white p-5 shadow-sm sm:p-8"
        >
          <div className="flex items-start gap-4">
            <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl bg-[#FDE7E0] text-orange-600">
              <ShieldAlert className="h-5 w-5" aria-hidden />
            </div>
            <div>
              <h2 className="text-lg font-bold text-neutral-900">{tc('statsForbiddenTitle')}</h2>
              <p className="mt-1 text-sm text-neutral-500">{tc('statsForbiddenText')}</p>
              <Link
                href="/admin/statistics"
                className="mt-5 inline-flex items-center rounded-full bg-orange-500 px-5 py-2.5 text-xs font-semibold text-white hover:bg-orange-600"
              >
                {tc('statsBackToOwn')}
              </Link>
            </div>
          </div>
        </section>
      ) : (
        <>
          {/* Фильтр периода и ресторана (только рестораны владельца) */}
          <div className="mt-6">
            <OwnerStatsFilters
              selectedId={result.restaurantId}
              restaurants={managedRestaurants.map((r) => ({ id: r.id, name: r.name }))}
              periodLabel={result.stats.periodLabel}
            />
          </div>

          {/* 3 карточки основных метрик */}
          <div className="mt-6 grid gap-4 sm:grid-cols-3">
            <section className="rounded-3xl bg-white p-6 shadow-sm">
              <p className="text-sm text-neutral-500">{t('metricTotal')}</p>
              <p className="mt-2 text-4xl font-bold text-neutral-900">
                {result.stats.totalBookings}
              </p>
              <p className="mt-2 text-xs text-neutral-500">
                {tc('statsMetricTotalHint', {
                  confirmed: result.stats.confirmedBookings,
                  cancelled: result.stats.cancelledBookings,
                })}
              </p>
            </section>

            <section className="rounded-3xl bg-white p-6 shadow-sm">
              <p className="text-sm text-neutral-500">{t('metricCovers')}</p>
              <p className="mt-2 text-4xl font-bold text-neutral-900">{result.stats.covers}</p>
              <p className="mt-2 text-xs text-neutral-500">{t('metricCoversHint')}</p>
            </section>

            <section className="rounded-3xl bg-white p-6 shadow-sm">
              <p className="text-sm text-neutral-500">{t('metricCancelled')}</p>
              <p className="mt-2 text-4xl font-bold text-neutral-900">
                {result.stats.cancelledBookings}
              </p>
              <p className="mt-2 text-xs text-neutral-500">
                {t('metricCancelledHint', { rate: result.stats.cancellationRate })}
              </p>
            </section>
          </div>

          {/* График бронирований по дням */}
          <div className="mt-6">
            <ModernDailyBarChart
              days={result.stats.days}
              totalConfirmed={result.stats.confirmedBookings}
              totalCancelled={result.stats.cancelledBookings}
              totalBookings={result.stats.totalBookings}
            />
          </div>

          {/* Таблица источников бронирований */}
          <div className="mt-6">
            <StatsSourcesTable
              sources={result.stats.sources}
              totalBookings={result.stats.totalBookings}
              totalConfirmed={result.stats.confirmedBookings}
              totalCancelled={result.stats.cancelledBookings}
              totalCovers={result.stats.covers}
            />
          </div>

          {/* Информационная плашка внизу */}
          <div className="mt-6 flex items-start gap-3 rounded-2xl border border-neutral-200/70 bg-white/80 p-4 text-xs text-neutral-500">
            <Info className="mt-0.5 h-4 w-4 shrink-0 text-neutral-500" aria-hidden />
            <div>
              <p className="font-semibold text-neutral-700">{tc('statsInfoTitle')}</p>
              <p className="mt-0.5">
                {tc('statsInfoText', {
                  cancelled: result.stats.cancelledBookings,
                  total: result.stats.totalBookings,
                  rate: result.stats.cancellationRate,
                })}
              </p>
            </div>
          </div>
        </>
      )}
    </CabinetShell>
  );
}
