import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { SiteFooter } from '@/components/SiteFooter';
import { SiteHeader } from '@/components/SiteHeader';
import { Link } from '@/i18n/navigation';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('meta');
  return { title: t('notFound') };
}

export default async function NotFoundPage() {
  const t = await getTranslations('notFound');

  return (
    <>
      <SiteHeader />
      <main className="mx-auto max-w-6xl px-6 py-24 text-center">
        <p className="text-7xl font-bold text-orange-500">404</p>
        <h1 className="mt-4 text-3xl font-bold">{t('title')}</h1>
        <p className="mx-auto mt-3 max-w-md text-neutral-500">{t('text')}</p>
        <Link
          href="/"
          className="mt-8 inline-block rounded-full bg-orange-500 px-6 py-3 text-sm font-semibold text-white hover:bg-orange-600"
        >
          {t('back')}
        </Link>
      </main>
      <SiteFooter />
    </>
  );
}
