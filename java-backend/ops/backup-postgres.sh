#!/bin/sh
set -eu

BACKUP_DIR="${BACKUP_DIR:-/backups}"
KEEP_DAYS="${BACKUP_KEEP_DAYS:-30}"
TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
DUMP_FILE="${BACKUP_DIR}/vishva_leads_${TIMESTAMP}.dump"
TMP_FILE="${DUMP_FILE}.tmp"

mkdir -p "${BACKUP_DIR}"

echo "[backup] Dumping PostgreSQL database ${POSTGRES_DB} -> ${DUMP_FILE}"
pg_dump -h "${PGHOST:-postgres}" -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" -Fc --no-owner --no-privileges -f "${TMP_FILE}"

# Verify archive integrity before promoting
pg_restore --list "${TMP_FILE}" >/dev/null
mv "${TMP_FILE}" "${DUMP_FILE}"
sha256sum "${DUMP_FILE}" > "${DUMP_FILE}.sha256"

# Prune old local backups beyond retention window
find "${BACKUP_DIR}" -type f \( -name "*.dump" -o -name "*.sha256" \) -mtime +"${KEEP_DAYS}" -delete

echo "[backup] Verified and saved $(du -h "${DUMP_FILE}" | cut -f1) backup."

# Optional off-site sync (e.g., Cloudflare R2 / AWS S3 via rclone on host cron)
if command -v rclone >/dev/null 2>&1 && [ -n "${RCLONE_REMOTE:-}" ]; then
  rclone copy "${DUMP_FILE}" "${RCLONE_REMOTE}"
  rclone copy "${DUMP_FILE}.sha256" "${RCLONE_REMOTE}"
  echo "[backup] Synced off-site to ${RCLONE_REMOTE}"
fi
