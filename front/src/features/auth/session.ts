import { cookies } from 'next/headers';
import { apiFetch, SESSION_COOKIE } from '@/api/client';

export const MOCK_SESSION_COOKIE = 'tm_mock_session';

export type Role = 'CUSTOMER' | 'OWNER' | 'MODERATOR';

export type CurrentUser = {
  id: string;
  email: string;
  displayName: string;
  phone?: string;
  role: Role;
  mustChangePassword: boolean;
};

export type StoredSession = { email: string; name: string; role: Role; mustChange: boolean };

export function encodeSession(s: StoredSession) {
  return encodeURIComponent(JSON.stringify(s));
}

export async function getCurrentUser(): Promise<CurrentUser | null> {
  const sessionVal = (await cookies()).get(SESSION_COOKIE)?.value;
  if (!sessionVal) return null;

  const res = await apiFetch<CurrentUser>('/auth/me');
  if (!res.ok || !res.data) return null;

  return {
    id: res.data.id,
    email: res.data.email,
    displayName: res.data.displayName,
    phone: res.data.phone,
    role: res.data.role,
    mustChangePassword: Boolean(res.data.mustChangePassword),
  };
}
