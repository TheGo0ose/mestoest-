#!/usr/bin/env node
/**
 * TableMint i18n Parity Checker (B15 / Section 1.11 & 3.5)
 * Verifies 1-to-1 key parity, non-empty translations, and {0}..{n} placeholder parity
 * across RU and EN bundles in backend/api, backend/bot, and frontend (when merged).
 */

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(__dirname, '..', '..');

function parseProperties(filePath) {
  const content = fs.readFileSync(filePath, 'utf8');
  const map = new Map();
  for (const rawLine of content.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#') || line.startsWith('!')) continue;
    const eqIdx = line.indexOf('=');
    if (eqIdx === -1) continue;
    const key = line.slice(0, eqIdx).trim();
    const val = line.slice(eqIdx + 1).trim();
    map.set(key, val);
  }
  return map;
}

function flattenJson(obj, prefix = '', out = new Map()) {
  for (const [k, v] of Object.entries(obj)) {
    const nextKey = prefix ? `${prefix}.${k}` : k;
    if (v !== null && typeof v === 'object' && !Array.isArray(v)) {
      flattenJson(v, nextKey, out);
    } else {
      out.set(nextKey, String(v ?? ''));
    }
  }
  return out;
}

function extractPlaceholders(text) {
  // Extract top-level {var} and {var, plural/select, ...} variable names at brace depth 1
  const vars = new Set();
  let depth = 0;
  let start = -1;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (ch === '{') {
      depth++;
      if (depth === 1) start = i + 1;
    } else if (ch === '}') {
      if (depth === 1 && start !== -1) {
        const inner = text.slice(start, i).trim();
        const varName = inner.split(/[\s,]/)[0];
        if (varName) vars.add(varName);
        start = -1;
      }
      if (depth > 0) depth--;
    }
  }
  return [...vars].sort().join(',');
}

function compareBundles(label, ruMap, enMap, errors) {
  for (const [k, ruVal] of ruMap.entries()) {
    if (!enMap.has(k)) {
      errors.push(`[${label}] Missing in EN: ${k}`);
      continue;
    }
    if (!ruVal) errors.push(`[${label}] Blank RU value: ${k}`);
    const enVal = enMap.get(k);
    if (!enVal) errors.push(`[${label}] Blank EN value: ${k}`);

    const ruPh = extractPlaceholders(ruVal);
    const enPh = extractPlaceholders(enVal);
    if (ruPh !== enPh) {
      errors.push(`[${label}] Placeholder mismatch for "${k}": RU=[${ruPh}] vs EN=[${enPh}]`);
    }
  }
  for (const k of enMap.keys()) {
    if (!ruMap.has(k)) {
      errors.push(`[${label}] Missing in RU: ${k}`);
    }
  }
  console.log(`✓ Checked ${label}: ${ruMap.size} RU keys / ${enMap.size} EN keys`);
}

const errors = [];

const propTargets = [
  {
    label: 'backend/api',
    ru: path.join(repoRoot, 'backend', 'api', 'src', 'main', 'resources', 'messages_ru.properties'),
    en: path.join(repoRoot, 'backend', 'api', 'src', 'main', 'resources', 'messages_en.properties'),
  },
  {
    label: 'backend/bot',
    ru: path.join(repoRoot, 'backend', 'bot', 'src', 'main', 'resources', 'messages_ru.properties'),
    en: path.join(repoRoot, 'backend', 'bot', 'src', 'main', 'resources', 'messages_en.properties'),
  },
];

for (const t of propTargets) {
  if (!fs.existsSync(t.ru) || !fs.existsSync(t.en)) {
    errors.push(`[${t.label}] Missing properties bundle(s): ${t.ru} / ${t.en}`);
    continue;
  }
  compareBundles(t.label, parseProperties(t.ru), parseProperties(t.en), errors);
}

const jsonTargets = [
  {
    label: 'front/messages',
    ru: path.join(repoRoot, 'front', 'messages', 'ru.json'),
    en: path.join(repoRoot, 'front', 'messages', 'en.json'),
  },
  {
    label: 'web/messages',
    ru: path.join(repoRoot, 'web', 'messages', 'ru.json'),
    en: path.join(repoRoot, 'web', 'messages', 'en.json'),
  },
];

for (const jt of jsonTargets) {
  if (fs.existsSync(jt.ru) && fs.existsSync(jt.en)) {
    const ruObj = JSON.parse(fs.readFileSync(jt.ru, 'utf8'));
    const enObj = JSON.parse(fs.readFileSync(jt.en, 'utf8'));
    compareBundles(jt.label, flattenJson(ruObj), flattenJson(enObj), errors);
  }
}

if (errors.length > 0) {
  console.error('\n✗ i18n parity check FAILED:');
  for (const err of errors) {
    console.error('  - ' + err);
  }
  process.exit(1);
}

console.log('\n✓ All i18n bundles have 100% RU/EN parity.');
