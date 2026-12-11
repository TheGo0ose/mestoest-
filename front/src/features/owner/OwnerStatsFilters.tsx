'use client';

import { useTranslations } from 'next-intl';
import { SelectField } from '@/components/SelectField';
import { useRouter } from '@/i18n/navigation';

type RestaurantOption = {
  id: string;
  name: string;
};

export function OwnerStatsFilters({
  selectedId,
  restaurants,
  periodLabel,
}: {
  selectedId: string;
  restaurants: RestaurantOption[];
  periodLabel?: string;
}) {
  const t = useTranslations('cabinet');
  const tm = useTranslations('moderator');
  const router = useRouter();

  const currentRestaurant = restaurants.find((r) => r.id === selectedId) ?? restaurants[0];
  const rangeLabel = periodLabel && periodLabel !== '—' ? periodLabel : tm('dateRangeWeek');

  function updateRestaurant(newId: string) {
    // Разрешаем выбор только из списка ресторанов текущего владельца
    if (!restaurants.some((r) => r.id === newId)) return;
    const query: Record<string, string> = {};
    if (restaurants.length > 1) query.restaurant = newId;
    router.replace({ pathname: '/admin/statistics', query });
  }

  return (
    <section className="rounded-3xl bg-white p-5 shadow-sm sm:p-8">
      <div className="grid gap-6 sm:grid-cols-2">
        <SelectField
          id="owner-stats-date-range"
          label={tm('filterDateRange')}
          value="week"
          onChange={() => {}}
        >
          <option value="week">{rangeLabel}</option>
        </SelectField>

        <SelectField
          id="owner-stats-restaurant"
          label={t('filterRestaurant')}
          value={currentRestaurant?.id ?? ''}
          onChange={updateRestaurant}
        >
          {restaurants.map((r) => (
            <option key={r.id} value={r.id}>
              {r.name}
            </option>
          ))}
        </SelectField>
      </div>

      <div className="mt-6 flex flex-wrap items-center justify-between gap-2 border-t border-neutral-100 pt-4 text-xs">
        <span className="text-neutral-500">
          {t('statsOwnerScope', { name: currentRestaurant?.name ?? '' })}
        </span>
        <span className="rounded-full bg-[#FDE7E0] px-3 py-1 font-semibold text-orange-600">
          {tm('stats7Days')}
        </span>
      </div>
    </section>
  );
}
