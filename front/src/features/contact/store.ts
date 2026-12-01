import { apiFetch } from '@/api/client';

export type ContactRequest = {
  id: string;
  restaurantId: string;
  name: string;
  phone: string;
  email: string;
  message: string;
  source: 'WEB' | 'TELEGRAM';
  status: 'NEW' | 'HANDLED';
  createdAt: string;
  handledAt?: string;
};

type ContactRequestWire = Omit<ContactRequest, 'phone' | 'email'> & {
  phone?: string | null;
  email?: string | null;
};

export async function listContactRequests(): Promise<ContactRequest[]> {
  const res = await apiFetch<ContactRequestWire[]>('/admin/contact-requests');
  if (!res.ok || !Array.isArray(res.data)) return [];
  return res.data.map((item) => ({
    ...item,
    phone: item.phone ?? '',
    email: item.email ?? '',
  }));
}
