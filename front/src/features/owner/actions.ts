'use server';

import { revalidatePath } from 'next/cache';
import { getLocale } from 'next-intl/server';
import { apiFetch } from '@/api/client';
import type { ApiProblem } from '@/api/problem';
import type { MenuSection } from '@/mocks/restaurants';
import { ownerGate } from './gate';
import { getOwnerRestaurant } from './store';
import type {
  DetailsState,
  HoursRow,
  HoursState,
  MenuState,
  OwnerTable,
  TablesState,
} from './types';

const text = {
  ru: {
    validation: 'Проверьте отмеченные поля.',
    required: 'Заполните поле.',
    noRestaurant: 'За вашим аккаунтом ещё не закреплён ресторан. Обратитесь к модератору.',
    invalidTime: 'Закрытие должно быть позже открытия.',
    invalidSeats: 'Вместимость должна быть от 1 до 50.',
    duplicateLabel: 'Метки столиков должны быть уникальными.',
  },
  en: {
    validation: 'Please check the highlighted fields.',
    required: 'Fill in this field.',
    noRestaurant: 'No restaurant is assigned to your account yet. Please contact a moderator.',
    invalidTime: 'Closing must be later than opening.',
    invalidSeats: 'Capacity must be between 1 and 50.',
    duplicateLabel: 'Table labels must be unique.',
  },
};

const field = (fd: FormData, name: string) => String(fd.get(name) ?? '').trim();

export async function saveDetailsAction(
  _prev: DetailsState,
  formData: FormData,
): Promise<DetailsState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const values = {
    name: field(formData, 'name'),
    description: field(formData, 'description'),
    address: field(formData, 'address'),
    phone: field(formData, 'phone'),
  };

  const denied = await ownerGate(locale);
  if (denied) return { values, saved: false, problem: denied };

  const fieldErrors: Record<string, string> = {};
  if (!values.name) fieldErrors.name = tx.required;
  if (!values.address) fieldErrors.address = tx.required;
  if (!values.phone) fieldErrors.phone = tx.required;
  if (Object.keys(fieldErrors).length > 0) {
    return {
      values,
      saved: false,
      problem: { code: 'VALIDATION_FAILED', title: tx.validation, fieldErrors },
    };
  }

  const current = await getOwnerRestaurant();
  if (!current.id) {
    return { values, saved: false, problem: { code: 'NOT_FOUND', title: tx.noRestaurant } };
  }

  const res = await apiFetch(`/admin/restaurants/${encodeURIComponent(current.id)}`, {
    method: 'PATCH',
    body: {
      name: values.name,
      description: values.description,
      about: values.description,
      address: values.address,
      phone: values.phone,
    },
    locale,
  });

  if (!res.ok) {
    return { values, saved: false, problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { values, saved: true, problem: null };
}

export async function setPublicationAction(input: {
  published: boolean;
}): Promise<{ problem: ApiProblem | null }> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const denied = await ownerGate(locale);
  if (denied) return { problem: denied };

  const current = await getOwnerRestaurant();
  if (!current.id) {
    return { problem: { code: 'NOT_FOUND', title: tx.noRestaurant } };
  }

  const res = await apiFetch(`/admin/restaurants/${encodeURIComponent(current.id)}/publication`, {
    method: 'PUT',
    body: { status: input.published ? 'PUBLISHED' : 'HIDDEN' },
    locale,
  });

  if (!res.ok) {
    return { problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { problem: null };
}

export async function saveHoursAction(rows: HoursRow[]): Promise<HoursState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const denied = await ownerGate(locale);
  if (denied) return { saved: false, problem: denied };

  for (const row of rows) {
    if (!row.open) continue;
    if (row.closes <= row.opens) {
      return { saved: false, problem: { code: 'VALIDATION_FAILED', title: tx.invalidTime } };
    }
  }

  const current = await getOwnerRestaurant();
  if (!current.id) {
    return { saved: false, problem: { code: 'NOT_FOUND', title: tx.noRestaurant } };
  }

  const payload = rows
    .filter((r) => r.open)
    .map((r) => ({
      dayOfWeek: r.day,
      opensAt: r.opens.length === 5 ? `${r.opens}:00` : r.opens,
      closesAt: r.closes.length === 5 ? `${r.closes}:00` : r.closes,
    }));

  const res = await apiFetch(`/admin/restaurants/${encodeURIComponent(current.id)}/opening-hours`, {
    method: 'PUT',
    body: payload,
    locale,
  });

  if (!res.ok) {
    return { saved: false, problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { saved: true, problem: null };
}

export async function saveTablesAction(tables: OwnerTable[]): Promise<TablesState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const denied = await ownerGate(locale);
  if (denied) return { saved: false, problem: denied };

  for (const t of tables) {
    if (t.seats < 1 || t.seats > 50) {
      return { saved: false, problem: { code: 'VALIDATION_FAILED', title: tx.invalidSeats } };
    }
  }
  const labels = tables.map((t) => t.label.trim().toLowerCase());
  if (new Set(labels).size !== labels.length) {
    return { saved: false, problem: { code: 'VALIDATION_FAILED', title: tx.duplicateLabel } };
  }

  const current = await getOwnerRestaurant();
  if (!current.id) {
    return { saved: false, problem: { code: 'NOT_FOUND', title: tx.noRestaurant } };
  }

  const res = await apiFetch(`/admin/restaurants/${encodeURIComponent(current.id)}/tables`, {
    method: 'PUT',
    body: tables.map((t) => ({
      id: t.id,
      label: t.label.trim(),
      seats: t.seats,
      active: t.active,
    })),
    locale,
  });

  if (!res.ok) {
    return { saved: false, problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { saved: true, problem: null };
}

export async function saveMenuAction(sections: MenuSection[]): Promise<MenuState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const denied = await ownerGate(locale);
  if (denied) return { saved: false, problem: denied };

  const current = await getOwnerRestaurant();
  if (!current.id) {
    return { saved: false, problem: { code: 'NOT_FOUND', title: tx.noRestaurant } };
  }

  const res = await apiFetch(`/admin/restaurants/${encodeURIComponent(current.id)}/menu`, {
    method: 'PUT',
    body: {
      sections: sections.map((sec, sIdx) => ({
        id: sec.id,
        name: sec.name.trim(),
        position: sIdx,
        items: sec.items.map((item, iIdx) => ({
          id: item.id,
          name: item.name.trim(),
          description: item.description,
          priceAmount: item.price,
          available: item.available,
          position: iIdx,
        })),
      })),
    },
    locale,
  });

  if (!res.ok) {
    return { saved: false, problem: res.problem };
  }

  revalidatePath('/', 'layout');
  return { saved: true, problem: null };
}
