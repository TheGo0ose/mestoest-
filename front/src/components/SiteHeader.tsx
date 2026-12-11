import { LogOut, UserRound } from 'lucide-react';
import { getTranslations } from 'next-intl/server';
import { logoutAction } from '@/features/auth/actions';
import { getCurrentUser } from '@/features/auth/session';
import { Link } from '@/i18n/navigation';
import { BrandLogo } from './BrandLogo';
import { LocaleSwitcher } from './LocaleSwitcher';
import { NavLink } from './NavLink';

export async function SiteHeader() {
  const t = await getTranslations('nav');
  const user = await getCurrentUser();

  return (
    <header className="mx-auto mt-4 flex w-[calc(100%-2rem)] max-w-6xl flex-wrap items-center justify-between gap-x-3 gap-y-3 rounded-3xl bg-white px-3 py-4 shadow-[0_0_40px_rgba(0,0,0,0.08)] sm:mt-8 sm:px-8 lg:flex-nowrap lg:rounded-full">
      <Link href="/" className="flex items-center gap-2 sm:gap-3">
        <BrandLogo size={40} />
        <span className="text-lg font-semibold max-[374px]:sr-only sm:text-xl">TableMint</span>
      </Link>

      {/* На узких экранах меню переносится на вторую строку */}
      <nav className="order-last flex w-full flex-wrap items-center justify-center gap-1 text-sm whitespace-nowrap sm:gap-2 lg:order-none lg:w-auto">
        <NavLink href="/" match={['/', '/restaurants']}>
          {t('catalog')}
        </NavLink>
        {user?.role === 'CUSTOMER' && (
          <NavLink href="/bookings" match={['/bookings']}>
            {t('myBookings')}
          </NavLink>
        )}
        {user && user.role !== 'CUSTOMER' && (
          <NavLink href="/admin" match={['/admin']}>
            {t('cabinet')}
          </NavLink>
        )}
        <NavLink href="/about" match={['/about']}>
          {t('about')}
        </NavLink>
      </nav>

      <div className="flex items-center gap-1 sm:gap-3">
        <LocaleSwitcher />
        {user ? (
          <>
            {/* Имя ведёт в кабинет; на телефоне вместо имени иконка */}
            <Link
              href={user.role === 'CUSTOMER' ? '/account' : '/admin'}
              aria-label={t('account', { name: user.displayName })}
              className="flex h-9 max-w-[10rem] min-w-9 items-center justify-center rounded-full bg-orange-500 text-sm font-semibold text-white hover:bg-orange-600 sm:px-5"
            >
              <UserRound className="h-4 w-4 sm:hidden" aria-hidden />
              <span className="hidden truncate sm:block">{user.displayName}</span>
            </Link>
            <form action={logoutAction}>
              <button
                type="submit"
                aria-label={t('logout')}
                title={t('logout')}
                className="flex h-9 w-9 items-center justify-center rounded-full text-neutral-500 hover:bg-neutral-100"
              >
                <LogOut className="h-4 w-4" aria-hidden />
              </button>
            </form>
          </>
        ) : (
          <Link
            href="/login"
            className="rounded-full bg-orange-500 px-5 py-2 text-sm font-semibold text-white hover:bg-orange-600"
          >
            {t('login')}
          </Link>
        )}
      </div>
    </header>
  );
}
