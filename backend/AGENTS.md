# AGENTS.md — Инструкция для ИИ-ассистентов по бэкенду TableMint

Добро пожаловать в кодовую базу **TableMint**. Данный документ содержит критически важные правила, инварианты и архитектурные соглашения для серверной части (`backend/api`, `backend/bot`, `backend/contract`, `backend/deploy`).

---

## 1. Главные правила и инварианты (Strict Rules)

1. **Единый источник истины — `backend/contract/openapi.yaml`:**
   - Никаких самовольных эндпоинтов, полей или форматов ответов.
   - Любое изменение API начинается с правки `backend/contract/openapi.yaml`.
2. **Проверки предметной области живут ТОЛЬКО в API:**
   - Клиенты (Frontend и Telegram-бот) не дублируют бизнес-логику бронирования и показывают локализованные сообщения об ошибках из API.
3. **Строгий порядок блокировок при бронировании (Deadlock & Overlap Prevention):**
   - **Первый шаг:** Заблокировать строку в `idempotency_record` по `(scope, idem_key)`.
   - **Второй шаг:** Заблокировать строку ресторана `SELECT ... FROM restaurant WHERE id = :id FOR UPDATE`.
   - **Никогда** не блокировать ресторан до строки идемпотентности!
   - Не обходить и не удалять исключающее ограничение `booking_no_overlap` в PostgreSQL.
   - Исключение SQLSTATE `23P01` обязательно транслировать в HTTP 409 `BOOKING_NO_AVAILABILITY`.
4. **Безопасность и персональные данные:**
   - Пароли хешируются только через `BCrypt`.
   - Токен Telegram-бота (`TELEGRAM_BOT_TOKEN`) хранится **только** в окружении сервиса бота (`backend/bot/.env`).
   - API принимает вызовы от бота по заголовку `Authorization: Bearer <APP_BOT_SERVICE_TOKEN>`.
   - В логах (SLF4J) разрешено выводить только технические идентификаторы (`UUID`, `reference`). **Запрещено** логировать email, телефоны, имена, сообщения, токены и пароли.
5. **Двуязычность (i18n):**
   - Каждая строка интерфейса и ошибок существует на **двух языках**: `ru` (по умолчанию) и `en`.
   - Проверка паритета ключей выполняется скриптом `node backend/scripts/check-i18n.mjs`.
6. **Миграции базы данных:**
   - Схему меняют **только** новыми миграциями Flyway (`V{n}__{what}.sql`).
   - Уже применённые миграции (`V1__init.sql`, `V2__align_frontend_fields.sql`) изменять строго запрещено.
   - `spring.jpa.hibernate.ddl-auto` всегда установлен в `validate`.

---

## 2. Структура монорепозитория

```text
mestoest/
├── front/                     # Фронтенд на Next.js (App Router, TypeScript, next-intl)
└── backend/
    ├── AGENTS.md              # Правила для ИИ-ассистентов (Backend)
    ├── README.md              # Документация бэкенда
    ├── contract/openapi.yaml  # Единый контракт API (OpenAPI 3.0.3)
    ├── docs/                  # Спецификация и инструкция по БД (DATABASE_SETUP.md)
    ├── scripts/check-i18n.mjs # Скрипт проверки паритета переводов RU/EN
    ├── api/                   # Spring Boot API (Java 21, PostgreSQL 16+)
    ├── bot/                   # Telegram-бот (Java 21, long polling)
    └── deploy/                # Docker Compose, Caddyfile, backup-db.sh, .env.example
```

---

## 3. Матрица ошибок API (Problem Details RFC 9457)

Все ответы об ошибках имеют тип `application/problem+json`:
```json
{
  "type": "about:blank",
  "status": 409,
  "code": "BOOKING_NO_AVAILABILITY",
  "title": "На это время нет свободных столиков. Выберите другое время.",
  "fieldErrors": {}
}
```
