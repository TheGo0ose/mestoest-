# TableMint (mestoest) — Единая платформа бронирования столиков

Монорепозиторий платформы **TableMint** (Web + Backend API + Telegram-бот + PostgreSQL 16/17).

## Структура репозитория

- `front/` — веб-приложение **Next.js 16** (App Router, TypeScript, Tailwind CSS v4, `next-intl` RU/EN).
- `backend/api/` — сервер **Spring Boot 3.4 / Java 21** (PostgreSQL + Flyway, Spring Security Session + CSRF, защита от пересечений броней `booking_no_overlap`).
- `backend/bot/` — **Telegram-бот** на Java 21 (`TelegramLongPollingBot`, RU/EN, гостевое бронирование и обращения).
- `backend/contract/openapi.yaml` — единый OpenAPI 3.0.3 контракт с матрицей прав `x-access`.
- `backend/deploy/` — `docker-compose.yml`, `docker-compose.local.yml`, `Caddyfile`, `backup-db.sh`, `.env.example`.
- `backend/docs/DATABASE_SETUP.md` — подробная инструкция по настройке PostgreSQL и `.env`.

## Быстрый запуск локально (Windows PowerShell)

1. **База данных PostgreSQL** (`localhost:5432/tablemint`, пользователь `tablemint` / пароль `tablemint`, расширение `btree_gist` — см. `backend/docs/DATABASE_SETUP.md`).
2. **Backend API (порт `8080`):**
   ```powershell
   cd backend\api
   .\gradlew.bat bootRun --args="--spring.profiles.active=local"
   ```
3. **Frontend Next.js (порт `3000`):**
   ```powershell
   cd front
   npm install
   npm run dev
   ```
4. **Telegram-бот (по желанию, после заполнения `backend\bot\.env`):**
   ```powershell
   cd backend\bot
   .\gradlew.bat bootRun
   ```

Откройте в браузере: `http://localhost:3000`

### Демо-аккаунты (профиль `local`)
- **Модератор:** `moderator@tablemint.local` / `Password123!`
- **Владелец 1:** `owner1@tablemint.local` / `Password123!`
- **Владелец 2:** `owner2@tablemint.local` / `Password123!`
- **Клиент:** `customer1@tablemint.local` / `Password123!`
