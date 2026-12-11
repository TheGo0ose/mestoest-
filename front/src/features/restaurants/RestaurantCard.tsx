import Image from 'next/image';
import { MapPin } from 'lucide-react';
import { useTranslations } from 'next-intl';
import { Link } from '@/i18n/navigation';
import type { Restaurant } from '@/mocks/restaurants';

export function RestaurantCard({ restaurant }: { restaurant: Restaurant }) {
  const t = useTranslations('catalog');

  return (
    <article className="flex h-full flex-col rounded-3xl bg-white p-3 shadow-sm">
      <div className="relative h-40 overflow-hidden rounded-2xl bg-gradient-to-br from-orange-100 to-orange-50">
        {restaurant.image && (
          <Image
            src={restaurant.image}
            alt=""
            fill
            sizes="(min-width: 1024px) 330px, 100vw"
            className="object-cover"
          />
        )}
        <span className="absolute top-3 left-3 flex items-center gap-1 rounded-full bg-white/80 px-3 py-1 text-xs font-medium backdrop-blur">
          <MapPin className="h-3 w-3 text-orange-500" aria-hidden />
          {restaurant.city}
        </span>
      </div>

      <div className="flex grow flex-col gap-4 p-3">
        <div className="min-w-0">
          <h3 className="text-lg font-bold">
            <Link href={`/restaurants/${restaurant.id}`} className="hover:text-orange-600">
              {restaurant.name}
            </Link>
          </h3>
          <p className="mt-1 text-sm text-neutral-500">{restaurant.description}</p>
        </div>
        <Link
          href={`/restaurants/${restaurant.id}`}
          className="mt-auto rounded-full bg-orange-500 px-5 py-2 text-center text-sm font-semibold text-white hover:bg-orange-600"
        >
          {t('book')}
        </Link>
      </div>
    </article>
  );
}
