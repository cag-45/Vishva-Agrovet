#!/bin/sh
set -eu

if [ "$#" -lt 1 ]; then
  echo "Usage: $0 <path-to-backup.dump>"
  exit 1
fi

DUMP_FILE="$1"
if [ ! -f "${DUMP_FILE}" ]; then
  echo "ERROR: Backup file not found: ${DUMP_FILE}"
  exit 1
fi

if [ -f "${DUMP_FILE}.sha256" ]; then
  echo "[restore] Verifying SHA-256 checksum..."
  sha256sum -c "${DUMP_FILE}.sha256"
fi

echo "[restore] Validating archive contents..."
pg_restore --list "${DUMP_FILE}" >/dev/null

echo "[restore] Restoring into ${POSTGRES_DB} on ${PGHOST:-postgres}..."
pg_restore -h "${PGHOST:-postgres}" -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" --clean --if-exists --no-owner --no-privileges "${DUMP_FILE}"
echo "[restore] Database restore complete."
