# TableMint AI — Консьерж подбора ресторанов (QLoRA + RAG)

Директория для подготовки датасета, дообучения собственной LLM-модели (QLoRA) и её запуска через **Ollama** в связке с `backend/api` и `backend/bot`.

---

## Архитектура: как ИИ сканирует меню, описания и свободные места

```text
Пользователь (Web / Telegram)
        │
        ▼
POST /api/v1/assistant/chat (Spring Boot)
        │
        ├── 1. Сканирует PostgreSQL в реальном времени:
        │      • опубликованные рестораны (город, описание, адрес, часы работы)
        │      • доступные блюда меню с ценами (menu_section + menu_item)
        │      • свободные слоты на выбранную дату и число гостей (AvailabilityService)
        │
        ├── 2. Передаёт компактный JSON-контекст + вопрос пользователя в LLM:
        │      • сейчас: Gemini API (APP_ASSISTANT_PROVIDER=gemini)
        │      • после обучения: локальная модель в Ollama (APP_ASSISTANT_PROVIDER=local)
        │
        └── 3. Валидирует UUID из ответа и собирает 100% рабочие ссылки:
               {APP_WEB_BASE_URL}/{locale}/restaurants/{id}/book?date=...&guests=...
```

> **Почему именно RAG + QLoRA, а не просто обучение на текстах ресторанов:**
> Меню, цены и свободные столики меняются каждую минуту. Живые данные всегда подтягиваются из PostgreSQL перед вызовом модели, а дообучение QLoRA учит модель стилю общения, точному анализу блюд/описаний/слотов на русском и английском и строгому JSON-формату ответа без галлюцинаций.

---

## Рекомендуемая базовая модель

- **`unsloth/Qwen2.5-7B-Instruct-bnb-4bit`** *(основной выбор)* — лучшее качество для **RU + EN**, уверенный строгий JSON, обучается за 15–25 минут на бесплатном Google Colab T4 (15 ГБ VRAM) или RTX 3060/4060+ (12 ГБ).
- **`unsloth/Qwen2.5-3B-Instruct-bnb-4bit`** — облегчённый вариант для ноутбуков и серверов с ≤ 8 ГБ памяти (~2.2 ГБ в формате `Q4_K_M`).

---

## Пошаговый запуск обучения

### 1. Соберите датасет из живого API (или используйте `data/sample_dataset.jsonl`)
```bash
python scripts/generate_dataset.py --api-url http://localhost:8081/api/v1 --out data/train.jsonl
```

### 2. Установите зависимости (рекомендуется Linux / WSL2 / Google Colab с CUDA GPU)
```bash
pip install -r requirements.txt
```

### 3. Запустите QLoRA-дообучение и экспорт в GGUF
```bash
python scripts/train_qlora.py \
  --model unsloth/Qwen2.5-7B-Instruct-bnb-4bit \
  --data data/train.jsonl \
  --output-dir outputs \
  --epochs 3 \
  --export-gguf
```

### 4. Поднимите обученную модель в Ollama
```bash
ollama create tablemint-ai -f Modelfile
ollama serve
```

### 5. Переключите `backend/api` с Gemini на вашу обученную модель
В файле `backend/deploy/.env` измените всего одну переменную:
```dotenv
APP_ASSISTANT_PROVIDER=local
APP_ASSISTANT_LOCAL_BASE_URL=http://localhost:11434/v1/chat/completions
APP_ASSISTANT_LOCAL_MODEL=tablemint-ai
```
Перезапустите `backend/api` — чат на сайте и в Telegram-боте автоматически начнут использовать вашу обученную модель без изменений кода!
