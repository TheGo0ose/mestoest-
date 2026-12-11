import { getTranslations } from 'next-intl/server';
import { getCurrentUser } from '@/features/auth/session';
import { Link } from '@/i18n/navigation';
import { BrandLogo } from './BrandLogo';

export async function SiteFooter() {
  const t = await getTranslations('footer');
  const nav = await getTranslations('nav');

  const user = await getCurrentUser();
  const isCustomer = user?.role === 'CUSTOMER';
  const isStaff = Boolean(user) && !isCustomer;

  const columns = [
    {
      title: t('guestsTitle'),
      links: [
        { href: '/', label: nav('catalog') },
        ...(isStaff ? [] : [{ href: '/bookings', label: nav('myBookings') }]),
        ...(isCustomer ? [{ href: '/account', label: t('account') }] : []),
        { href: '/about', label: nav('about') },
      ],
    },
    // Клиенту кабинет недоступен (404), поэтому колонку ему не показываем
    ...(isCustomer
      ? []
      : [
          {
            title: t('ownersTitle'),
            links: [
              isStaff
                ? { href: '/admin', label: nav('cabinet') }
                : { href: '/login', label: t('cabinetLogin') },
            ],
          },
        ]),
  ];

  return (
    // sticky + top-[100vh] прижимает подвал к низу экрана, даже если на странице мало контента
    <footer className="sticky top-[100vh] mt-8 border-t border-neutral-200 bg-white">
      <div className="mx-auto max-w-6xl px-6">
        <div className="grid grid-cols-2 gap-x-6 gap-y-10 py-10 md:grid-cols-[1fr_180px_180px] md:py-12">
          <div className="col-span-2 md:col-span-1">
            <Link href="/" className="inline-flex items-center gap-3">
              <BrandLogo size={36} />
              <span className="text-lg font-semibold">TableMint</span>
            </Link>
            <p className="mt-4 max-w-xs text-sm leading-relaxed text-neutral-500">{t('tagline')}</p>
          </div>

          {columns.map((column) => (
            <nav key={column.title} aria-label={column.title}>
              <p className="text-sm font-semibold">{column.title}</p>
              <ul className="mt-3 text-sm">
                {column.links.map((link) => (
                  <li key={link.href}>
                    <Link
                      href={link.href}
                      className="inline-block py-1.5 text-neutral-600 transition-colors hover:text-orange-600"
                    >
                      {link.label}
                    </Link>
                  </li>
                ))}
              </ul>
            </nav>
          ))}
        </div>

        <div className="flex flex-col gap-1 border-t border-neutral-100 py-5 text-xs text-neutral-500 sm:flex-row sm:justify-between sm:gap-4">
          <p>© {new Date().getFullYear()} TableMint</p>
          <p>{t('note')}</p>
        </div>
      </div>
    </footer>
  );
}
