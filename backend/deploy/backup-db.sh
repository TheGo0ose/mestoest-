#!/usr/bin/env bash
# TableMint Nightly PostgreSQL Backup Script (B14)
# Usage (cron at 03:00 Asia/Bishkek):
#   0 3 * * * /opt/tablemint/backend/deploy/backup-db.sh >> /var/log/tablemint-backup.log 2>&1

set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-/var/backups/tablemint}"
RETENTION_DAYS="${RETENTION_DAYS:-7}"
CONTAINER_NAME="${POSTGRES_CONTAINER:-tablemint-postgres}"
DB_NAME="${POSTGRES_DB:-tablemint}"
DB_USER="${POSTGRES_USER:-tablemint}"
DB_HOST="${PGHOST:-localhost}"
DB_PORT="${PGPORT:-5432}"

mkdir -p "${BACKUP_DIR}"
chmod 700 "${BACKUP_DIR}"

TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
DUMP_FILE="${BACKUP_DIR}/tablemint_${TIMESTAMP}.dump"
SHA_FILE="${DUMP_FILE}.sha256"

echo "[$(date -u +%FT%TZ)] Starting PostgreSQL backup for '${DB_NAME}'..."

if command -v docker >/dev/null 2>&1 && docker ps --format '{{.Names}}' | grep -qx "${CONTAINER_NAME}"; then
  docker exec "${CONTAINER_NAME}" pg_dump \
    --username="${DB_USER}" \
    --dbname="${DB_NAME}" \
    --format=custom \
    --compress=9 \
    --no-owner \
    --no-acl > "${DUMP_FILE}"
else
  pg_dump \
    --host="${DB_HOST}" \
    --port="${DB_PORT}" \
    --username="${DB_USER}" \
    --dbname="${DB_NAME}" \
    --format=custom \
    --compress=9 \
    --no-owner \
    --no-acl \
    --file="${DUMP_FILE}"
fi

if [ ! -s "${DUMP_FILE}" ]; then
  echo "[ERROR] Backup file '${DUMP_FILE}' is empty!" >&2
  rm -f "${DUMP_FILE}"
  exit 1
fi

sha256sum "${DUMP_FILE}" > "${SHA_FILE}"

# Prune backups older than RETENTION_DAYS
find "${BACKUP_DIR}" -maxdepth 1 -type f -name 'tablemint_*.dump*' -mtime +"${RETENTION_DAYS}" -delete

echo "[$(date -u +%FT%TZ)] Backup completed: ${DUMP_FILE} ($(du -h "${DUMP_FILE}" | cut -f1))"
