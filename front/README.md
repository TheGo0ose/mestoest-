# 🍽️ TableMint — Frontend

Веб-приложение платформы **TableMint** для бронирования столиков в ресторанах.  
Включает публичный каталог, кабинет владельца ресторана и панель модератора, подключённые к Spring Boot API (`backend/api`) по контракту `backend/contract/openapi.yaml`.

---

## Стек технологий

| Категория      | Технология                                                     | Версия       |
| -------------- | -------------------------------------------------------------- | ------------ |
| Фреймворк      | [Next.js](https://nextjs.org/) (App Router)                    | 16.4         |
| UI             | [React](https://react.dev/)                                    | 19.3         |
| Язык           | [TypeScript](https://www.typescriptlang.org/)                  | 5.x          |
| Стили          | [Tailwind CSS](https://tailwindcss.com/) v4 (PostCSS)          | 4.3          |
| Иконки         | [Lucide React](https://lucide.dev/)                            | 1.66+        |
| i18n           | [next-intl](https://next-intl.dev/)                            | 4.14         |

---

## Быстрый старт

```bash
cd front
cp .env.example .env.local
npm install
npm run dev
```

По умолчанию фронтенд обращается к бэкенду по адресу `API_BASE_URL=http://localhost:8080/api/v1` и открывается на [http://localhost:3000](http://localhost:3000).

---

## Скрипты

| Команда                | Описание                                         |
| ---------------------- | ------------------------------------------------ |
| `npm run dev`          | Запуск dev-сервера с HMR (`localhost:3000`)      |
| `npm run build`        | Продакшн-сборка (`standalone` output)            |
| `npm start`            | Запуск продакшн-сервера                          |
| `npm run lint`         | ESLint — проверка кода                           |
| `npm run typecheck`    | TypeScript — проверка типов без эмиссии          |
| `npm run i18n:check`   | Проверка совпадения ключей `ru.json` и `en.json` |

---

## Демо-аккаунты (при запуске бэкенда с профилем `local`)

| Email                       | Роль      | Пароль         |
| --------------------------- | --------- | -------------- |
| `moderator@tablemint.local` | Модератор | `Password123!` |
| `owner1@tablemint.local`    | Владелец  | `Password123!` |
| `customer1@tablemint.local` | Клиент    | `Password123!` |
