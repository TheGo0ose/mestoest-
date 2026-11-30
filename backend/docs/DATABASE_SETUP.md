# Подключение и настройка базы данных PostgreSQL для TableMint

Ниже приведена пошаговая инструкция по подключению локальной базы данных **PostgreSQL 16 / 17** (установленной в Windows или запущенной в Docker) к бэкенду `backend/api` и Telegram-боту `backend/bot`.

---

## Вариант А: Локальный PostgreSQL на Windows (без Docker)

На вашей машине уже установлен сервис PostgreSQL (`postgresql-x64-17`). Чтобы подключить к нему TableMint:

### 1. Создайте пользователя и базу данных `tablemint`

Откройте **PowerShell** или **SQL Shell (psql)** под суперпользователем `postgres` и выполните:

```sql
CREATE USER tablemint WITH PASSWORD 'tablemint';
CREATE DATABASE tablemint OWNER tablemint ENCODING 'UTF8';
\c tablemint
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";
CREATE EXTENSION IF NOT EXISTS "btree_gist";
GRANT ALL PRIVILEGES ON DATABASE tablemint TO tablemint;
GRANT ALL ON SCHEMA public TO tablemint;
```

> Расширение `btree_gist` обязательно: его использует ограничение `booking_no_overlap`, которое на уровне СУБД гарантирует отсутствие двойного бронирования одного столика.

### 2. Проверьте переменные окружения в `backend/deploy/.env`

Файл `backend/deploy/.env` уже добавлен в `.gitignore` и не попадёт в GitHub. Проверьте в нём параметры подключения:

```dotenv
POSTGRES_DB=tablemint
POSTGRES_USER=tablemint
POSTGRES_PASSWORD=tablemint
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/tablemint
SPRING_DATASOURCE_USERNAME=tablemint
SPRING_DATASOURCE_PASSWORD=tablemint
```

### 3. Запустите API с автоматическими миграциями Flyway и тестовыми данными

Перейдите в каталог `backend/api` и запустите приложение с профилем `local`:

```powershell
cd c:\Users\user\institute\third_kurs\mestoest\backend\api
.\gradlew.bat bootRun --args="--spring.profiles.active=local"
```

При старте **Flyway** автоматически применит:
1. `V1__init.sql` — таблицы пользователей, ресторанов, часов работы, столиков, меню, бронирований (`booking_no_overlap`), обращений и идемпотентности.
2. `V2__align_frontend_fields.sql` — поля каталога (`city`, `about`, `image`) под фронтенд.
3. `R__seed_dev_data.sql` (в профиле `local`) — демо-аккаунты (`moderator@tablemint.local`, `owner1@tablemint.local`, `customer1@tablemint.local`, пароль `Password123!`) и опубликованные рестораны.

Проверить состояние подключения к БД можно по адресу:
- `http://localhost:8080/actuator/health`

---

## Вариант Б: Запуск PostgreSQL 16 через Docker Compose

Если установлен Docker Desktop:

```powershell
cd c:\Users\user\institute\third_kurs\mestoest\backend
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.local.yml --env-file deploy/.env up -d db
```

---

## Подключение Telegram-бота (`backend/bot`)

1. Получите токен бота у `@BotFather` в Telegram.
2. Откройте файл `backend/bot/.env` (он исключён из Git через `backend/.gitignore`) и впишите реальные значения вместо плейсхолдеров:
   ```dotenv
   TELEGRAM_BOT_TOKEN=ваш_токен_от_BotFather
   TELEGRAM_BOT_USERNAME=имя_вашего_бота_без_собачки
   APP_BOT_SERVICE_TOKEN=тот_же_сервисный_токен_что_и_в_deploy_.env_минимум_32_символа
   API_BASE_URL=http://localhost:8080/api/v1
   ```
3. Убедитесь, что `APP_BOT_SERVICE_TOKEN` в `backend/bot/.env` совпадает с `APP_BOT_SERVICE_TOKEN` в `backend/deploy/.env`.
4. Запустите бота во втором окне терминала:
   ```powershell
   cd c:\Users\user\institute\third_kurs\mestoest\backend\bot
   .\gradlew.bat bootRun
   ```

---

## Резервное копирование и восстановление (`B14`)

- Ночной бэкап (хранение за последние 7 суток + контрольная сумма SHA-256):
  ```bash
  ./backend/deploy/backup-db.sh
  ```
- Восстановление из дампа:
  ```bash
  pg_restore --clean --if-exists --no-owner --dbname=tablemint /var/backups/tablemint/tablemint_YYYYMMDDTHHMMSSZ.dump
  ```
