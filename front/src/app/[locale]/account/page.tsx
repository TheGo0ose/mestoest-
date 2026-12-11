import type { ReactNode } from 'react';
import {
  ArrowRight,
  CalendarCheck,
  CalendarX,
  CircleCheck,
  History,
  LogOut,
  Search,
} from 'lucide-react';
import { getTranslations, setRequestLocale } from 'next-intl/server';
import { SiteFooter } from '@/components/SiteFooter';
import { SiteHeader } from '@/components/SiteHeader';
import { logoutAction } from '@/features/auth/actions';
import { ChangePasswordForm } from '@/features/auth/ChangePasswordForm';
import { requireUser } from '@/features/auth/guard';
import { DetailRows } from '@/features/booking/DetailRows';
import { StatusBadge } from '@/features/booking/StatusBadge';
import { isModifiable, listBookings } from '@/features/booking/store';
import { fetchRestaurant } from '@/features/restaurants/data';
import { Link, redirect } from '@/i18n/navigation';
import { pageTitle } from '@/lib/pageTitle';
import { formatDate, formatTime } from '@/lib/time';

export const generateMetadata = pageTitle('account');

function StatCard({ icon, label, value }: { icon: ReactNode; label: string; value: number }) {
  return (
    <div className="flex items-center gap-4 rounded-3xl bg-white p-3 shadow-sm sm:p-5">
      <div className="hidden h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-[#FDE7E0] text-orange-600 sm:flex">
        {icon}
      </div>
      <div>
        <p className="text-2xl font-bold">{value}</p>
        <p className="text-xs text-neutral-500 sm:text-sm">{label}</p>
      </div>
    </div>
  );
}

// Кабинет гостя: профиль, ближайшая бронь и смена пароля.
// Сам список броней, перенос и отмена остаются на экранах C6 и C7.
export default async function AccountPage({
  params,
  searchParams,
}: {
  params: Promise<{ locale: string }>;
  searchParams: Promise<{ password?: string | string[] }>;
}) {
  const { locale } = await params;
  setRequestLocale(locale);
  const user = await requireUser(locale, '/account');
  // У владельца и модератора свой кабинет
  if (user.role !== 'CUSTOMER') redirect({ href: '/admin', locale });

  const passwordChanged = (await searchParams).password === 'changed';
  const t = await getTranslations('account');
  const tb = await getTranslations('bookings');
  const tn = await getTranslations('nav');

  const bookings = await listBookings();
  const upcoming = bookings
    .filter((b) => isModifiable(b))
    .sort((a, b) => new Date(a.startsAt).getTime() - new Date(b.startsAt).getTime());
  const cancelled = bookings.filter((b) => b.status === 'CANCELLED').length;
  const visited = bookings.length - upcoming.length - cancelled;

  const next = upcoming[0];
  const restaurant = next ? await fetchRestaurant(next.restaurantId) : null;

  const profile: [string, string][] = [
    [t('name'), user.displayName],
    [t('email'), user.email],
    [t('phone'), user.phone || t('phoneEmpty')],
  ];

  return (
    <>
      <SiteHeader />
      <main className="mx-auto max-w-6xl px-6 pt-8 pb-16">
        <div className="flex items-center gap-4">
          <div
            aria-hidden
            className="flex h-16 w-16 shrink-0 items-center justify-center rounded-full bg-orange-500 text-2xl font-bold text-white"
          >
            {user.displayName.trim().charAt(0).toLocaleUpperCase(locale)}
          </div>
          <div className="min-w-0">
            <h1 className="text-3xl font-bold break-words">
              {t('greeting', { name: user.displayName })}
            </h1>
            <p className="mt-1 text-sm text-neutral-500">{t('subtitle')}</p>
          </div>
        </div>

        <section aria-label={t('statsLabel')} className="mt-8 grid grid-cols-3 gap-2 sm:gap-4">
          <StatCard
            icon={<CalendarCheck className="h-5 w-5" aria-hidden />}
            label={t('statUpcoming')}
            value={upcoming.length}
          />
          <StatCard
            icon={<History className="h-5 w-5" aria-hidden />}
            label={t('statVisited')}
            value={visited}
          />
          <StatCard
            icon={<CalendarX className="h-5 w-5" aria-hidden />}
            label={t('statCancelled')}
            value={cancelled}
          />
        </section>

        <div className="mt-6 grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_380px]">
          <div className="space-y-6">
            <section className="rounded-3xl bg-white p-5 shadow-sm sm:p-8">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h2 className="text-xl font-bold">{t('nextTitle')}</h2>
                <Link
                  href="/bookings"
                  className="flex items-center gap-1 text-sm font-semibold text-orange-600 hover:underline"
                >
                  {t('allBookings')}
                  <ArrowRight className="h-4 w-4" aria-hidden />
                </Link>
              </div>

              {next ? (
                <div className="mt-5 rounded-2xl bg-[#FFF7F4] p-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="min-w-0">
                      <p className="text-lg font-semibold">{restaurant?.name ?? '—'}</p>
                      <p className="mt-1 text-sm text-neutral-600">
                        {formatDate(next.startsAt, locale)} · {formatTime(next.startsAt, locale)} ·{' '}
                        {tb('guestsCount', { count: next.partySize })}
                      </p>
                      {restaurant && (
                        <p className="mt-1 text-sm text-neutral-500">
                          {restaurant.address}, {restaurant.city}
                        </p>
                      )}
                    </div>
                    <StatusBadge status={next.status} />
                  </div>
                  <div className="mt-5 flex flex-wrap items-center justify-between gap-3">
                    <p className="font-bold tracking-wide text-orange-600">{next.reference}</p>
                    <Link
                      href={`/bookings/${next.id}`}
                      className="rounded-full bg-orange-500 px-5 py-2 text-sm font-semibold text-white hover:bg-orange-600"
                    >
                      {t('manageBooking')}
                    </Link>
                  </div>
                </div>
              ) : (
                <div className="py-8 text-center">
                  <p className="text-neutral-500">{tb('emptyUpcoming')}</p>
                  <Link
                    href="/"
                    className="mt-4 inline-flex items-center gap-2 rounded-full bg-orange-500 px-6 py-3 text-sm font-semibold text-white hover:bg-orange-600"
                  >
                    <Search className="h-4 w-4" aria-hidden />
                    {tb('findTable')}
                  </Link>
                </div>
              )}
            </section>

            <section id="password" className="rounded-3xl bg-white p-5 shadow-sm sm:p-8">
              <h2 className="text-xl font-bold">{t('passwordTitle')}</h2>
              {passwordChanged && (
                <p
                  role="status"
                  className="mt-4 flex items-center gap-2 rounded-2xl bg-[#E6F4EA] px-4 py-3 text-sm font-semibold text-[#1E7B3C]"
                >
                  <CircleCheck className="h-4 w-4 shrink-0" aria-hidden />
                  {t('passwordChanged')}
                </p>
              )}
              <ChangePasswordForm variant="account" />
            </section>
          </div>

          <section className="rounded-3xl bg-white p-5 shadow-sm sm:p-8">
            <h2 className="text-xl font-bold">{t('profileTitle')}</h2>
            <div className="mt-2 break-words">
              <DetailRows rows={profile} />
            </div>
            <form action={logoutAction} className="mt-4">
              <button
                type="submit"
                className="flex w-full items-center justify-center gap-2 rounded-full border border-neutral-200 px-5 py-3 text-sm font-semibold hover:bg-neutral-50"
              >
                <LogOut className="h-4 w-4" aria-hidden />
                {tn('logout')}
              </button>
            </form>
          </section>
        </div>
      </main>
      <SiteFooter />
    </>
  );
}
