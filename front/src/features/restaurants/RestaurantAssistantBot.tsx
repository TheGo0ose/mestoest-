'use client';

import { useEffect, useRef, useState, type KeyboardEvent } from 'react';
import {
  ArrowUp,
  ChevronDown,
  ChevronUp,
  Headset,
  Maximize2,
  Minimize2,
  MoreHorizontal,
  Plus,
  X,
} from 'lucide-react';
import { useLocale, useTranslations } from 'next-intl';
import { Link } from '@/i18n/navigation';
import type { Restaurant } from '@/mocks/restaurants';
import type { AssistantChatResponse, AssistantRecommendation } from './assistantAction';
import { buildAssistantReply } from './assistantReplies';

type AssistantProvider = 'gemini' | 'local' | 'stub' | 'offline';

type ChatMessage =
  | {
      id: string;
      role: 'user';
      text: string;
      time: string;
    }
  | {
      id: string;
      role: 'bot';
      paragraphs: string[];
      recommendations: AssistantRecommendation[];
      provider?: AssistantProvider;
      suggestedSearch?: string;
      time: string;
    };

function toBookingHref(restaurantId: string, bookingUrl?: string): string {
  if (bookingUrl) {
    try {
      const u = new URL(bookingUrl);
      return `/restaurants/${restaurantId}/book${u.search}`;
    } catch {
      // Fall back to base restaurant booking route
    }
  }
  return `/restaurants/${restaurantId}/book`;
}

function mapOfflineRecommendations(restaurants: Restaurant[]): AssistantRecommendation[] {
  return restaurants.map((r) => ({
    restaurantId: r.id,
    name: r.name,
    city: r.city,
    address: r.address,
    phone: r.phone,
  }));
}

function formatClock(locale: string): string {
  return new Intl.DateTimeFormat(locale === 'en' ? 'en-US' : 'ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date());
}

export function RestaurantAssistantBot({
  items,
  onApplySearch,
}: {
  items: Restaurant[];
  onApplySearch: (query: string) => void;
}) {
  const t = useTranslations('assistant');
  const locale = useLocale();

  const [open, setOpen] = useState(true);
  const [collapsed, setCollapsed] = useState(false);
  const [expanded, setExpanded] = useState(false);
  const [showPrompts, setShowPrompts] = useState(true);
  const [draft, setDraft] = useState('');
  const [pending, setPending] = useState(false);
  const [messages, setMessages] = useState<ChatMessage[]>([]);

  const streamRef = useRef<HTMLDivElement>(null);
  const nextIdRef = useRef(1);

  const quickPrompts = [
    t('promptAsian'),
    t('promptRamen'),
    t('promptCoffee'),
    t('promptVegan'),
    t('promptBishkek'),
  ];

  useEffect(() => {
    const el = streamRef.current;
    if (!el || (messages.length === 0 && !pending)) return;
    const frameId = requestAnimationFrame(() => {
      el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
    });
    return () => cancelAnimationFrame(frameId);
  }, [messages, pending]);

  async function sendMessage(rawText: string) {
    const text = rawText.trim();
    if (!text || pending) return;

    const userMsg: ChatMessage = {
      id: `u-${nextIdRef.current++}`,
      role: 'user',
      text,
      time: formatClock(locale),
    };

    setMessages((prev) => [...prev, userMsg]);
    setDraft('');
    setPending(true);

    try {
      const response = await fetch('/api/v1/assistant/chat', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'application/json, application/problem+json',
          'Accept-Language': locale === 'en' ? 'en' : 'ru',
        },
        body: JSON.stringify({
          message: text,
          locale: locale === 'en' ? 'en' : 'ru',
        }),
      });

      const payload = (await response.json().catch(() => null)) as
        | (AssistantChatResponse & { code?: string; title?: string })
        | null;
      const time = formatClock(locale);

      if (response.ok && payload && typeof payload.reply === 'string') {
        const paragraphs = payload.reply
          .split(/\n+/)
          .map((p) => p.trim())
          .filter(Boolean);
        const provider: AssistantProvider =
          payload.provider === 'gemini' || payload.provider === 'local'
            ? payload.provider
            : 'stub';
        const recommendations = payload.recommendations ?? [];
        const botMsg: ChatMessage = {
          id: `b-${nextIdRef.current++}`,
          role: 'bot',
          paragraphs: paragraphs.length > 0 ? paragraphs : [payload.reply],
          recommendations,
          provider,
          suggestedSearch: recommendations[0]?.name,
          time,
        };
        setMessages((prev) => [...prev, botMsg]);
      } else if (response.status >= 502) {
        console.error('[TableMint Assistant] Backend unreachable:', response.status, payload);
        const fallback = buildAssistantReply(text, items, locale);
        const botMsg: ChatMessage = {
          id: `b-${nextIdRef.current++}`,
          role: 'bot',
          paragraphs: [t('offlineFallback'), ...fallback.paragraphs],
          recommendations: mapOfflineRecommendations(fallback.recommendations),
          provider: 'offline',
          suggestedSearch: fallback.suggestedSearch,
          time,
        };
        setMessages((prev) => [...prev, botMsg]);
      } else {
        console.error('[TableMint Assistant] API error:', response.status, payload);
        const botMsg: ChatMessage = {
          id: `b-${nextIdRef.current++}`,
          role: 'bot',
          paragraphs: [payload?.title || t('errorReply')],
          recommendations: [],
          time,
        };
        setMessages((prev) => [...prev, botMsg]);
      }
    } catch (err) {
      console.error('[TableMint Assistant] Request failed:', err);
      const fallback = buildAssistantReply(text, items, locale);
      const botMsg: ChatMessage = {
        id: `b-${nextIdRef.current++}`,
        role: 'bot',
        paragraphs: [t('offlineFallback'), ...fallback.paragraphs],
        recommendations: mapOfflineRecommendations(fallback.recommendations),
        provider: 'offline',
        suggestedSearch: fallback.suggestedSearch,
        time: formatClock(locale),
      };
      setMessages((prev) => [...prev, botMsg]);
    } finally {
      setPending(false);
    }
  }

  function handleKeyDown(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      if (!pending) {
        void sendMessage(draft);
      }
    }
  }

  function providerLabel(provider?: AssistantProvider) {
    if (provider === 'gemini') return t('providerGemini');
    if (provider === 'local') return t('providerLocal');
    if (provider === 'offline') return t('providerOffline');
    return t('providerStub');
  }

  function resetChat() {
    setMessages([]);
    setDraft('');
    setShowPrompts(true);
    setCollapsed(false);
  }

  if (!open) {
    return (
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="mt-5 flex w-full items-center justify-between rounded-2xl border border-neutral-200/90 bg-white px-5 py-3.5 text-left text-sm font-medium text-neutral-800 shadow-sm transition hover:border-orange-300 hover:bg-[#FFF7F4]"
      >
        <span className="flex items-center gap-2.5">
          <Headset className="h-4 w-4 text-orange-500" strokeWidth={1.75} aria-hidden />
          <span>{t('openButton')}</span>
        </span>
        <ChevronUp className="h-4 w-4 text-neutral-400" aria-hidden />
      </button>
    );
  }

  const canSend = draft.trim().length > 0;
  const iconBtnClass =
    'flex h-7 w-7 items-center justify-center rounded-lg text-neutral-700 transition hover:bg-neutral-100';

  return (
    <section
      aria-label={t('title')}
      className="mt-5 overflow-hidden rounded-3xl border border-neutral-200/80 bg-white shadow-[0_8px_30px_rgba(0,0,0,0.06)]"
    >
      {/* Верхняя панель управления в стиле примера */}
      <div className="flex items-center justify-between px-4 pt-3 pb-2">
        <span className="text-xs font-medium text-neutral-400">{collapsed ? t('title') : ''}</span>
        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={resetChat}
            aria-label={t('resetLabel')}
            title={t('resetLabel')}
            className={iconBtnClass}
          >
            <MoreHorizontal className="h-4 w-4" strokeWidth={1.75} aria-hidden />
          </button>
          <button
            type="button"
            onClick={() => {
              setCollapsed(false);
              setExpanded((v) => !v);
            }}
            aria-label={expanded ? t('shrinkLabel') : t('expandLabel')}
            title={expanded ? t('shrinkLabel') : t('expandLabel')}
            className={iconBtnClass}
          >
            {expanded ? (
              <Minimize2 className="h-4 w-4" strokeWidth={1.75} aria-hidden />
            ) : (
              <Maximize2 className="h-4 w-4" strokeWidth={1.75} aria-hidden />
            )}
          </button>
          <button
            type="button"
            onClick={() => setCollapsed((v) => !v)}
            aria-label={collapsed ? t('uncollapseLabel') : t('collapseLabel')}
            title={collapsed ? t('uncollapseLabel') : t('collapseLabel')}
            className={iconBtnClass}
          >
            {collapsed ? (
              <ChevronUp className="h-4 w-4" strokeWidth={1.75} aria-hidden />
            ) : (
              <ChevronDown className="h-4 w-4" strokeWidth={1.75} aria-hidden />
            )}
          </button>
          <button
            type="button"
            onClick={() => setOpen(false)}
            aria-label={t('closeLabel')}
            title={t('closeLabel')}
            className={iconBtnClass}
          >
            <X className="h-4 w-4" strokeWidth={1.75} aria-hidden />
          </button>
        </div>
      </div>

      {!collapsed && (
        <div className="px-4 pb-4">
          {/* Лента сообщений */}
          <div
            ref={streamRef}
            className={`space-y-3 overflow-y-auto border-t border-neutral-100 pt-3 pr-2.5 transition-[max-height] duration-200 ${
              expanded ? 'max-h-[440px]' : 'max-h-[328px]'
            }`}
          >
            {/* Информационная карточка системы */}
            <div className="rounded-2xl border border-neutral-200 bg-white px-4 py-2.5 text-[13px] leading-relaxed text-neutral-800">
              {t('systemNotice')}
            </div>

            {/* Статус подключения ассистента */}
            <div className="inline-block rounded-2xl border border-neutral-200 bg-white px-4 py-2 text-[13px] text-neutral-800">
              {t('joinedStatus')}
            </div>

            {/* Приветственное сообщение бота с иконкой слева */}
            <div className="flex items-start gap-3 pt-0.5">
              <Headset
                className="mt-0.5 h-5 w-5 shrink-0 text-neutral-800"
                strokeWidth={1.65}
                aria-hidden
              />
              <div className="min-w-0 flex-1">
                <div className="space-y-2 text-[14px] leading-relaxed text-neutral-900">
                  <p>{t('greeting1')}</p>
                  <p>{t('greeting2')}</p>
                </div>
                <p className="mt-1.5 text-xs text-neutral-500">{t('justNow')}</p>
              </div>
            </div>

            {/* Диалог пользователя и бота */}
            {messages.map((msg) =>
              msg.role === 'user' ? (
                <div key={msg.id} className="flex flex-col items-end">
                  <div className="max-w-[85%] rounded-2xl bg-neutral-100 px-4 py-2.5 text-[14px] leading-relaxed text-neutral-900">
                    {msg.text}
                  </div>
                  <span className="mt-1 text-[11px] text-neutral-400">{msg.time}</span>
                </div>
              ) : (
                <div key={msg.id} className="flex items-start gap-3">
                  <Headset
                    className="mt-0.5 h-5 w-5 shrink-0 text-neutral-800"
                    strokeWidth={1.65}
                    aria-hidden
                  />
                  <div className="min-w-0 flex-1">
                    <div className="space-y-2 text-[14px] leading-relaxed text-neutral-900">
                      {msg.paragraphs.map((paragraph, index) => (
                        <p key={index}>{paragraph}</p>
                      ))}
                    </div>

                    {msg.recommendations.length > 0 && (
                      <div className="mt-2.5 space-y-2">
                        {msg.recommendations.map((rec) => (
                          <div
                            key={rec.restaurantId}
                            className="rounded-2xl border border-[#F8CFC2] bg-[#FFF7F4] px-3.5 py-2.5 text-xs"
                          >
                            <div className="flex flex-wrap items-center justify-between gap-2">
                              <Link
                                href={`/restaurants/${rec.restaurantId}`}
                                className="font-semibold text-[#9A4A33] hover:underline"
                              >
                                {rec.name}
                                {rec.city ? ` · ${rec.city}` : ''}
                              </Link>
                              <Link
                                href={toBookingHref(rec.restaurantId, rec.bookingUrl)}
                                className="inline-flex items-center rounded-full bg-orange-500 px-2.5 py-1 text-[11px] font-semibold text-white transition hover:bg-orange-600"
                              >
                                {t('bookAction')}
                              </Link>
                            </div>
                            {rec.tablesSummary && (
                              <p className="mt-1 text-[11px] text-neutral-600">{rec.tablesSummary}</p>
                            )}
                            {rec.availableSlots && rec.availableSlots.length > 0 && (
                              <p className="mt-1 text-[11px] text-neutral-700">
                                {t('slotsLabel')} {rec.availableSlots.slice(0, 5).join(', ')}
                              </p>
                            )}
                          </div>
                        ))}
                        {msg.suggestedSearch && (
                          <button
                            type="button"
                            onClick={() => onApplySearch(msg.suggestedSearch ?? '')}
                            className="inline-flex items-center rounded-full border border-neutral-200 bg-white px-3 py-1 text-xs font-medium text-neutral-700 transition hover:bg-neutral-100"
                          >
                            {t('filterAction')}
                          </button>
                        )}
                      </div>
                    )}

                    <p className="mt-2 text-xs text-neutral-500">
                      {msg.time}
                      {msg.provider ? ` · ${providerLabel(msg.provider)}` : ''}
                    </p>
                  </div>
                </div>
              ),
            )}

            {pending && (
              <div className="flex items-start gap-3">
                <Headset
                  className="mt-0.5 h-5 w-5 shrink-0 animate-pulse text-orange-500"
                  strokeWidth={1.65}
                  aria-hidden
                />
                <div className="min-w-0 flex-1 text-[14px] text-neutral-500">{t('thinking')}</div>
              </div>
            )}
          </div>

          {/* Подсказки быстрых сообщений */}
          {showPrompts && (
            <div className="mt-3 flex flex-wrap gap-1.5">
              {quickPrompts.map((prompt) => (
                <button
                  key={prompt}
                  type="button"
                  disabled={pending}
                  onClick={() => void sendMessage(prompt)}
                  className="rounded-full border border-neutral-200 bg-white px-3 py-1.5 text-xs font-medium text-neutral-700 shadow-2xs transition hover:border-orange-300 hover:bg-[#FFF7F4] hover:text-orange-700 disabled:opacity-50"
                >
                  {prompt}
                </button>
              ))}
            </div>
          )}

          {/* Приподнятая карточка ввода в стиле референса */}
          <div className="mt-3 rounded-[22px] border border-neutral-200/80 bg-white px-4 pt-3.5 pb-3 shadow-[0_6px_24px_rgba(0,0,0,0.08)]">
            <textarea
              rows={2}
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              onKeyDown={handleKeyDown}
              placeholder={t('inputPlaceholder')}
              aria-label={t('inputLabel')}
              className="w-full resize-none bg-transparent text-[15px] leading-snug text-neutral-900 outline-none placeholder:text-neutral-500"
            />
            <div className="mt-2 flex items-center justify-between">
              <button
                type="button"
                onClick={() => setShowPrompts((v) => !v)}
                aria-label={t('togglePromptsLabel')}
                title={t('togglePromptsLabel')}
                aria-expanded={showPrompts}
                className="flex h-8 w-8 items-center justify-center rounded-full text-neutral-800 transition hover:bg-neutral-100"
              >
                <Plus className="h-5 w-5" strokeWidth={1.75} aria-hidden />
              </button>
              <button
                type="button"
                onClick={() => void sendMessage(draft)}
                disabled={!canSend || pending}
                aria-label={t('sendLabel')}
                title={t('sendLabel')}
                className={`flex h-8 w-8 items-center justify-center rounded-full transition ${
                  canSend && !pending
                    ? 'bg-orange-500 text-white shadow-xs hover:bg-orange-600'
                    : 'bg-neutral-200 text-neutral-500'
                }`}
              >
                <ArrowUp className="h-4 w-4" strokeWidth={2} aria-hidden />
              </button>
            </div>
          </div>

          {/* Нижняя подпись под полем ввода */}
          <p className="mt-3 px-1 text-center text-[11px] leading-relaxed text-neutral-500">
            {t('disclaimer')}
            <br />
            <Link href="/about" className="underline underline-offset-2 hover:text-neutral-800">
              {t('aboutLink')}
            </Link>
            {' | '}
            <button
              type="button"
              onClick={resetChat}
              className="underline underline-offset-2 hover:text-neutral-800"
            >
              {t('newChatLink')}
            </button>
          </p>
        </div>
      )}
    </section>
  );
}
