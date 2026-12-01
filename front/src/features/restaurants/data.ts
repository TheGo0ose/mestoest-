import { apiFetch } from '@/api/client';
import type { MenuSection, OpeningHours, Restaurant } from '@/mocks/restaurants';
import { getOwnerRestaurant, getOwnerRestaurants } from '@/features/owner/store';

type RestaurantPageWire = {
  items?: Restaurant[];
};

type PublicMenuWire = {
  sections?: MenuSection[];
};

function normalizeRestaurant(r: Restaurant & { openingHours?: OpeningHours[] }): Restaurant {
  return {
    id: r.id,
    name: r.name,
    city: r.city ?? 'Бишкек',
    description: r.description ?? '',
    about: r.about || r.description || '',
    address: r.address,
    phone: r.phone,
    image: r.image,
    hours: Array.isArray(r.hours) ? r.hours : Array.isArray(r.openingHours) ? r.openingHours : [],
  };
}

export async function fetchRestaurants(): Promise<Restaurant[]> {
  const res = await apiFetch<RestaurantPageWire>('/restaurants?page=0&size=100');
  if (!res.ok || !res.data?.items) return [];
  return res.data.items.map(normalizeRestaurant);
}

export async function fetchRestaurant(id: string): Promise<Restaurant | null> {
  if (!id) return null;
  const res = await apiFetch<Restaurant>(`/restaurants/${encodeURIComponent(id)}`);
  if (!res.ok || !res.data) return null;
  return normalizeRestaurant(res.data);
}

export async function fetchMenu(restaurantId: string): Promise<MenuSection[]> {
  if (!restaurantId) return [];
  const res = await apiFetch<PublicMenuWire>(
    `/restaurants/${encodeURIComponent(restaurantId)}/menu`,
  );
  return res.ok && res.data?.sections ? res.data.sections : [];
}

export async function fetchManagedRestaurant() {
  return getOwnerRestaurant();
}

export async function fetchManagedRestaurants() {
  return getOwnerRestaurants();
}
