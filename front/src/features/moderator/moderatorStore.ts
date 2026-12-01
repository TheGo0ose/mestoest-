import { apiFetch } from '@/api/client';
import type { PlatformRestaurant, PlatformUser } from './moderator';

type UserPageWire = {
  items?: Array<Omit<PlatformUser, 'locale'> & { locale?: string }>;
};

type ManagedRestaurantWire = {
  id: string;
  name: string;
  city?: string;
  address: string;
  phone: string;
  description?: string;
  ownerId: string;
  ownerName?: string;
  ownerEmail?: string;
  status: 'DRAFT' | 'PUBLISHED' | 'HIDDEN';
  createdAt: string;
};

export async function listPlatformUsers(): Promise<PlatformUser[]> {
  const res = await apiFetch<UserPageWire>('/admin/users?page=0&size=200');
  if (!res.ok || !Array.isArray(res.data?.items)) return [];
  return res.data.items.map((u) => ({
    id: u.id,
    displayName: u.displayName,
    email: u.email,
    phone: u.phone ?? undefined,
    role: u.role,
    status: u.status,
    locale: u.locale === 'en' ? 'en' : 'ru',
  }));
}

export async function listActiveOwners(): Promise<PlatformUser[]> {
  const users = await listPlatformUsers();
  return users.filter((u) => u.role === 'OWNER' && u.status === 'ACTIVE');
}

export async function listPlatformRestaurants(): Promise<PlatformRestaurant[]> {
  const res = await apiFetch<ManagedRestaurantWire[]>('/admin/restaurants');
  if (!res.ok || !Array.isArray(res.data)) return [];
  return res.data.map((r) => ({
    id: r.id,
    name: r.name,
    city: r.city ?? 'Бишкек',
    address: r.address,
    phone: r.phone,
    description: r.description ?? undefined,
    ownerId: r.ownerId,
    ownerName: r.ownerName ?? '—',
    ownerEmail: r.ownerEmail ?? '',
    status: r.status,
    createdAt: r.createdAt,
  }));
}
