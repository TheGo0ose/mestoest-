import { apiFetch } from '@/api/client';
import type { MenuSection, OpeningHours } from '@/mocks/restaurants';
import type { OwnerRestaurant, OwnerTable, RestaurantStatus } from './types';

type ManagedRestaurantWire = {
  id: string;
  city?: string;
  image?: string;
  status: RestaurantStatus;
  name: string;
  description?: string;
  address: string;
  phone: string;
  hours?: OpeningHours[];
  openingHours?: Array<{
    dayOfWeek: number;
    opensAt: string;
    closesAt: string;
    day?: number;
    opens?: string;
    closes?: string;
  }>;
};

type ManagedMenuWire = {
  sections?: Array<{
    id: string;
    name: string;
    items?: Array<{
      id: string;
      name: string;
      description?: string;
      price?: string;
      priceAmount?: string;
      available: boolean;
    }>;
  }>;
};

function emptyOwnerRestaurant(): OwnerRestaurant {
  return {
    id: '',
    city: 'Бишкек',
    status: 'DRAFT',
    name: '',
    description: '',
    address: '',
    phone: '',
    hours: [],
    tables: [],
    menu: [],
  };
}

function mapHours(wire: ManagedRestaurantWire): OpeningHours[] {
  if (Array.isArray(wire.hours) && wire.hours.length > 0) {
    return wire.hours;
  }
  return (wire.openingHours ?? []).map((h) => ({
    day: h.day ?? h.dayOfWeek,
    opens: h.opens ?? h.opensAt.slice(0, 5),
    closes: h.closes ?? h.closesAt.slice(0, 5),
  }));
}

function mapOwnerRestaurant(
  wire: ManagedRestaurantWire,
  tables: OwnerTable[] = [],
  menu: MenuSection[] = [],
): OwnerRestaurant {
  return {
    id: wire.id,
    city: wire.city ?? 'Бишкек',
    image: wire.image,
    status: wire.status,
    name: wire.name,
    description: wire.description ?? '',
    address: wire.address,
    phone: wire.phone,
    hours: mapHours(wire),
    tables,
    menu,
  };
}

export async function getOwnerRestaurants(): Promise<OwnerRestaurant[]> {
  const listRes = await apiFetch<ManagedRestaurantWire[]>('/admin/restaurants');
  if (!listRes.ok || !Array.isArray(listRes.data)) {
    return [];
  }
  return listRes.data.map((item) => mapOwnerRestaurant(item));
}

export async function getOwnerRestaurant(): Promise<OwnerRestaurant> {
  const listRes = await apiFetch<ManagedRestaurantWire[]>('/admin/restaurants');
  const first = listRes.ok && Array.isArray(listRes.data) ? listRes.data[0] : undefined;
  if (!first) {
    return emptyOwnerRestaurant();
  }

  const [tablesRes, menuRes] = await Promise.all([
    apiFetch<OwnerTable[]>(`/admin/restaurants/${encodeURIComponent(first.id)}/tables`),
    apiFetch<ManagedMenuWire>(`/admin/restaurants/${encodeURIComponent(first.id)}/menu`),
  ]);

  const menu: MenuSection[] = (menuRes.data?.sections ?? []).map((sec) => ({
    id: sec.id,
    name: sec.name,
    items: (sec.items ?? []).map((item) => ({
      id: item.id,
      name: item.name,
      description: item.description ?? '',
      price: item.price ?? item.priceAmount ?? '0.00',
      available: Boolean(item.available),
    })),
  }));

  return mapOwnerRestaurant(
    first,
    tablesRes.ok && Array.isArray(tablesRes.data) ? tablesRes.data : [],
    menu,
  );
}

export function isMenuSaved(restaurant?: OwnerRestaurant): boolean {
  if (!restaurant) return false;
  return restaurant.menu.some((s) => s.items.length > 0);
}
