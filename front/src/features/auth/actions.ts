'use server';

import { cookies } from 'next/headers';
import { getLocale } from 'next-intl/server';
import { apiFetch, LEGACY_MOCK_COOKIE, SESSION_COOKIE } from '@/api/client';
import { redirect } from '@/i18n/navigation';
import { landingPath } from './guard';
import { getCurrentUser, type CurrentUser } from './session';
import type { AuthState } from './types';

const text = {
  ru: {
    validation: 'Проверьте отмеченные поля.',
    consent: 'Чтобы продолжить, дайте согласие на обработку персональных данных.',
    required: 'Заполните поле.',
    password: 'Пароль не короче 10 символов.',
    mismatch: 'Пароли не совпадают.',
    unauthenticated: 'Войдите, чтобы продолжить.',
  },
  en: {
    validation: 'Please check the highlighted fields.',
    consent: 'Please agree to the processing of your personal data to continue.',
    required: 'Fill in this field.',
    password: 'Password must be at least 10 characters.',
    mismatch: 'The passwords do not match.',
    unauthenticated: 'Please sign in to continue.',
  },
};

function safeNext(value: FormDataEntryValue | null): string {
  const s = typeof value === 'string' ? value : '';
  return s.startsWith('/') && !s.startsWith('//') && !s.includes('\\') ? s : '/';
}

function field(formData: FormData, name: string) {
  return String(formData.get(name) ?? '').trim();
}

export async function loginAction(_prev: AuthState, formData: FormData): Promise<AuthState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const email = field(formData, 'email');
  const password = String(formData.get('password') ?? '');
  const next = safeNext(formData.get('next'));

  const fieldErrors: Record<string, string> = {};
  if (!email) fieldErrors.email = tx.required;
  if (!password) fieldErrors.password = tx.required;
  if (Object.keys(fieldErrors).length > 0) {
    return {
      values: { email },
      problem: { code: 'VALIDATION_FAILED', title: tx.validation, fieldErrors },
    };
  }

  const res = await apiFetch<CurrentUser>('/auth/login', {
    method: 'POST',
    body: { email, password },
    locale,
    skipSession: true,
    captureSessionCookie: true,
  });

  if (!res.ok || !res.data) {
    return {
      values: { email },
      problem: res.problem ?? { code: 'INVALID_CREDENTIALS', title: tx.validation },
    };
  }

  redirect({ href: landingPath(res.data, next), locale });
  return { problem: null, values: {} };
}

export async function registerAction(_prev: AuthState, formData: FormData): Promise<AuthState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const displayName = field(formData, 'displayName');
  const email = field(formData, 'email');
  const phone = field(formData, 'phone');
  const password = String(formData.get('password') ?? '');
  const consent = formData.get('consent') === 'on';
  const next = safeNext(formData.get('next'));
  const values = { email, displayName, phone };

  const fieldErrors: Record<string, string> = {};
  if (!displayName) fieldErrors.displayName = tx.required;
  if (!email) fieldErrors.email = tx.required;
  if (!password) fieldErrors.password = tx.required;
  else if (password.length < 10) fieldErrors.password = tx.password;
  if (Object.keys(fieldErrors).length > 0) {
    return { values, problem: { code: 'VALIDATION_FAILED', title: tx.validation, fieldErrors } };
  }

  if (!consent) {
    return {
      values,
      problem: {
        code: 'CONSENT_REQUIRED',
        title: tx.consent,
        fieldErrors: { consent: tx.consent },
      },
    };
  }

  const res = await apiFetch<CurrentUser>('/auth/register', {
    method: 'POST',
    body: {
      email,
      password,
      displayName,
      phone: phone || undefined,
      consentAccepted: true,
      consentVersion: '1.0',
    },
    locale,
    skipSession: true,
    captureSessionCookie: true,
  });

  if (!res.ok || !res.data) {
    return {
      values,
      problem: res.problem ?? { code: 'VALIDATION_FAILED', title: tx.validation },
    };
  }

  redirect({ href: next, locale });
  return { problem: null, values: {} };
}

export async function changePasswordAction(
  _prev: AuthState,
  formData: FormData,
): Promise<AuthState> {
  const locale = await getLocale();
  const tx = text[locale === 'en' ? 'en' : 'ru'];

  const user = await getCurrentUser();
  if (!user) {
    return { values: {}, problem: { code: 'UNAUTHENTICATED', title: tx.unauthenticated } };
  }

  const currentPassword = String(formData.get('currentPassword') ?? '');
  const newPassword = String(formData.get('newPassword') ?? '');
  const confirmPassword = String(formData.get('confirmPassword') ?? '');

  const fieldErrors: Record<string, string> = {};
  if (!currentPassword) fieldErrors.currentPassword = tx.required;
  if (!newPassword) fieldErrors.newPassword = tx.required;
  else if (newPassword.length < 10) fieldErrors.newPassword = tx.password;
  if (!confirmPassword) fieldErrors.confirmPassword = tx.required;
  else if (newPassword && confirmPassword !== newPassword) {
    fieldErrors.confirmPassword = tx.mismatch;
  }
  if (Object.keys(fieldErrors).length > 0) {
    return {
      values: {},
      problem: { code: 'VALIDATION_FAILED', title: tx.validation, fieldErrors },
    };
  }

  const res = await apiFetch<void>('/auth/password', {
    method: 'POST',
    body: { currentPassword, newPassword },
    locale,
  });

  if (!res.ok) {
    return {
      values: {},
      problem: res.problem ?? { code: 'VALIDATION_FAILED', title: tx.validation },
    };
  }

  redirect({
    href: user.role === 'CUSTOMER' ? '/account?password=changed#password' : '/admin',
    locale,
  });
  return { problem: null, values: {} };
}

export async function logoutAction(): Promise<void> {
  const locale = await getLocale();
  await apiFetch<void>('/auth/logout', { method: 'POST', locale });
  const cookieStore = await cookies();
  cookieStore.delete(SESSION_COOKIE);
  cookieStore.delete(LEGACY_MOCK_COOKIE);
  redirect({ href: '/', locale });
}
