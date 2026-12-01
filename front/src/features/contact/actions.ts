'use server';

import { revalidatePath } from 'next/cache';
import { getLocale } from 'next-intl/server';
import { apiFetch } from '@/api/client';
import type { ContactState } from './types';

const text = {
  ru: {
    validation: 'Проверьте отмеченные поля.',
    required: 'Заполните поле.',
    needContact: 'Укажите телефон или email.',
    consent: 'Чтобы продолжить, дайте согласие на обработку персональных данных.',
  },
  en: {
    validation: 'Please check the highlighted fields.',
    required: 'Fill in this field.',
    needContact: 'Enter a phone number or an email.',
    consent: 'Please agree to the processing of your personal data to continue.',
  },
};

const field = (fd: FormData, name: string) => String(fd.get(name) ?? '').trim();

export async function submitContactRequestAction(
  _prev: ContactState,
  formData: FormData,
): Promise<ContactState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const restaurantId = field(formData, 'restaurantId');
  const name = field(formData, 'name');
  const phone = field(formData, 'phone');
  const email = field(formData, 'email');
  const message = field(formData, 'message');
  const consent = formData.get('consent') === 'on';
  const values = { name, phone, email, message };

  const fieldErrors: Record<string, string> = {};
  if (!name) fieldErrors.name = tx.required;
  if (!message) fieldErrors.message = tx.required;
  if (!phone && !email) {
    fieldErrors.phone = tx.needContact;
    fieldErrors.email = tx.needContact;
  }
  if (Object.keys(fieldErrors).length > 0) {
    return {
      values,
      sent: false,
      problem: { code: 'VALIDATION_FAILED', title: tx.validation, fieldErrors },
    };
  }

  if (!consent) {
    return {
      values,
      sent: false,
      problem: {
        code: 'CONSENT_REQUIRED',
        title: tx.consent,
        fieldErrors: { consent: tx.consent },
      },
    };
  }

  const res = await apiFetch(`/restaurants/${encodeURIComponent(restaurantId)}/contact-requests`, {
    method: 'POST',
    body: {
      name,
      phone: phone || undefined,
      email: email || undefined,
      message,
      consentAccepted: true,
      consentVersion: '1.0',
    },
    locale,
  });

  if (!res.ok) {
    return {
      values,
      sent: false,
      problem: res.problem ?? { code: 'VALIDATION_FAILED', title: tx.validation },
    };
  }

  revalidatePath('/admin/contacts');
  return { values: {}, sent: true, problem: null };
}
