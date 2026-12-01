'use server';

import { revalidatePath } from 'next/cache';
import { apiFetch } from '@/api/client';
import type { ApiProblem } from '@/api/problem';
import { getCurrentUser } from '@/features/auth/session';
import { moderatorGate } from './gate';
import type { CreateOwnerResult, PlatformRestaurant, PlatformUser } from './moderator';
import { listPlatformUsers } from './moderatorStore';

export async function toggleUserStatusAction(
  locale: string,
  userId: string,
): Promise<{ ok: boolean; problem?: ApiProblem }> {
  const problem = await moderatorGate(locale);
  if (problem) return { ok: false, problem };

  const me = await getCurrentUser();
  const all = await listPlatformUsers();
  const target = all.find((u) => u.id === userId);
  if (!target) {
    return {
      ok: false,
      problem: { code: 'NOT_FOUND', title: 'User not found' },
    };
  }

  if (me && target.email.toLowerCase() === me.email.toLowerCase()) {
    return {
      ok: false,
      problem: { code: 'FORBIDDEN', title: 'Cannot disable own account' },
    };
  }

  const nextStatus = target.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE';
  const res = await apiFetch<PlatformUser>(`/admin/users/${encodeURIComponent(userId)}`, {
    method: 'PATCH',
    body: { status: nextStatus },
    locale,
  });

  if (!res.ok) {
    return { ok: false, problem: res.problem ?? undefined };
  }

  revalidatePath('/admin/users');
  return { ok: true };
}

type CreateOwnerInput = {
  displayName: string;
  email: string;
  phone?: string;
  locale: 'ru' | 'en';
};

type CreateOwnerWire = {
  user: Omit<PlatformUser, 'locale'> & { locale?: string };
  tempPassword?: string;
  temporaryPassword?: string;
};

export async function createOwnerAction(
  locale: string,
  input: CreateOwnerInput,
): Promise<{ ok: boolean; result?: CreateOwnerResult; problem?: ApiProblem }> {
  const problem = await moderatorGate(locale);
  if (problem) return { ok: false, problem };

  const fieldErrors: Record<string, string> = {};
  if (!input.displayName.trim()) fieldErrors.displayName = 'Required';
  if (!input.email.trim()) fieldErrors.email = 'Required';
  if (input.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(input.email.trim())) {
    fieldErrors.email = 'Invalid email';
  }

  if (Object.keys(fieldErrors).length > 0) {
    return {
      ok: false,
      problem: { code: 'VALIDATION_FAILED', title: 'Validation failed', fieldErrors },
    };
  }

  const res = await apiFetch<CreateOwnerWire>('/admin/owners', {
    method: 'POST',
    body: {
      displayName: input.displayName.trim(),
      email: input.email.trim().toLowerCase(),
      phone: input.phone?.trim() || undefined,
      locale: input.locale,
    },
    locale,
  });

  if (!res.ok || !res.data) {
    return { ok: false, problem: res.problem ?? undefined };
  }

  revalidatePath('/admin/users');
  return {
    ok: true,
    result: {
      user: {
        ...res.data.user,
        locale: res.data.user.locale === 'en' ? 'en' : 'ru',
      },
      tempPassword: res.data.tempPassword ?? res.data.temporaryPassword ?? '',
    },
  };
}

type CreateRestaurantInput = {
  name: string;
  city: string;
  address: string;
  phone: string;
  ownerId: string;
  description?: string;
};

export async function createRestaurantAction(
  locale: string,
  input: CreateRestaurantInput,
): Promise<{ ok: boolean; restaurant?: PlatformRestaurant; problem?: ApiProblem }> {
  const problem = await moderatorGate(locale);
  if (problem) return { ok: false, problem };

  const fieldErrors: Record<string, string> = {};
  if (!input.name.trim()) fieldErrors.name = 'Required';
  if (!input.city.trim()) fieldErrors.city = 'Required';
  if (!input.address.trim()) fieldErrors.address = 'Required';
  if (!input.phone.trim()) fieldErrors.phone = 'Required';
  if (!input.ownerId.trim()) fieldErrors.ownerId = 'Required';

  if (Object.keys(fieldErrors).length > 0) {
    return {
      ok: false,
      problem: { code: 'VALIDATION_FAILED', title: 'Validation failed', fieldErrors },
    };
  }

  const res = await apiFetch<PlatformRestaurant>('/admin/restaurants', {
    method: 'POST',
    body: {
      name: input.name.trim(),
      city: input.city.trim(),
      address: input.address.trim(),
      phone: input.phone.trim(),
      ownerId: input.ownerId.trim(),
      description: input.description?.trim() || undefined,
    },
    locale,
  });

  if (!res.ok || !res.data) {
    return { ok: false, problem: res.problem ?? undefined };
  }

  revalidatePath('/admin/restaurants');
  return { ok: true, restaurant: res.data };
}
