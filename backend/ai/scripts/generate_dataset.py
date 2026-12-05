#!/usr/bin/env python3
"""
Generate a synthetic QLoRA SFT dataset (JSONL) from the live TableMint API
(scanning real restaurants, descriptions, menus, and free availability slots).

Usage:
  python scripts/generate_dataset.py --api-url http://localhost:8081/api/v1 --out data/train.jsonl
"""

import argparse
import datetime as dt
import json
from pathlib import Path
import requests


SYSTEM_PROMPT = (
    'You are TableMint AI Concierge. Return strict JSON: '
    '{"reply": string, "recommendedIds": string[]} using only restaurants from context.'
)


def fetch_catalog_snapshot(api_url: str, date_str: str, party_size: int) -> list[dict]:
    base = api_url.rstrip("/")
    restaurants = requests.get(f"{base}/restaurants?page=0&size=50", timeout=10).json().get("items", [])
    snapshot = []
    for r in restaurants:
        rid = r["id"]
        menu_res = requests.get(f"{base}/restaurants/{rid}/menu", timeout=10).json()
        dishes = []
        for sec in menu_res.get("sections", []):
            for item in sec.get("items", []):
                if item.get("available", True):
                    dishes.append(f"{item['name']} ({item.get('priceAmount', item.get('price'))} {item.get('currency', 'KGS')})")

        avail_res = requests.get(
            f"{base}/restaurants/{rid}/availability",
            params={"date": date_str, "partySize": party_size},
            timeout=10,
        )
        slots = []
        if avail_res.ok:
            for s in avail_res.json().get("slots", [])[:6]:
                slots.append(s[11:16] if len(s) >= 16 else s)

        snapshot.append({
            "id": rid,
            "name": r["name"],
            "city": r.get("city", ""),
            "description": r.get("description", ""),
            "menu": dishes[:10],
            "freeSlots": slots,
        })
    return snapshot


def build_examples(snapshot: list[dict]) -> list[dict]:
    ctx_json = json.dumps(snapshot, ensure_ascii=False)
    examples = []

    for r in snapshot:
        rid = r["id"]
        name = r["name"]
        city = r["city"]
        desc = r["description"]
        dish = r["menu"][0] if r["menu"] else "фирменные блюда"
        slots_txt = ", ".join(r["freeSlots"][:3]) if r["freeSlots"] else "уточняйте при выборе даты"

        prompts_ru = [
            f"Посоветуй ресторан в городе {city}, где есть {dish.split('(')[0].strip()}",
            f"Хочу забронировать столик в {city}: {desc}",
            f"Где можно вкусно поесть в {city} сегодня на двоих?",
        ]
        for q in prompts_ru:
            reply = (
                f"Рекомендую «{name}» ({city}) — {desc}. "
                f"В меню есть {dish}. Свободное время: {slots_txt}. "
                f"Переходите по ссылке ниже для бронирования столика."
            )
            examples.append({
                "messages": [
                    {"role": "system", "content": SYSTEM_PROMPT},
                    {"role": "user", "content": f"Context: {ctx_json}\nUser request (ru): {q}"},
                    {"role": "assistant", "content": json.dumps({"reply": reply, "recommendedIds": [rid]}, ensure_ascii=False)},
                ]
            })

        reply_en = (
            f"I recommend «{name}» in {city} ({desc}). "
            f"Highlights include {dish}. Available times: {slots_txt}. "
            f"Follow the link below to book a table."
        )
        examples.append({
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": f"Context: {ctx_json}\nUser request (en): Recommend a place in {city} for 2 guests"},
                {"role": "assistant", "content": json.dumps({"reply": reply_en, "recommendedIds": [rid]}, ensure_ascii=False)},
            ]
        })

    return examples


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--api-url", default="http://localhost:8081/api/v1")
    parser.add_argument("--out", default="data/train.jsonl")
    parser.add_argument("--party-size", type=int, default=2)
    args = parser.parse_args()

    tomorrow = (dt.date.today() + dt.timedelta(days=1)).isoformat()
    snapshot = fetch_catalog_snapshot(args.api_url, tomorrow, args.party_size)
    examples = build_examples(snapshot)

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with out_path.open("w", encoding="utf-8") as f:
        for ex in examples:
            f.write(json.dumps(ex, ensure_ascii=False) + "\n")

    print(f"Generated {len(examples)} training examples from {len(snapshot)} restaurants -> {out_path}")


if __name__ == "__main__":
    main()
