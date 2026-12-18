# Vishva Agrovet — Developer Guide (Humanized Walkthrough)

Welcome to the codebase! This guide is written so **anyone on our team** can understand how every piece works, why each safety net exists, and what little work remains once Vishva Agrovet shares their CRM & Meta details.

---

## 1. The Big Picture in 30 Seconds

Our backend sits in the middle between **three** systems:
1. **Meta WhatsApp Cloud API** (talks to Farmers, Dealers, and Vishva's Employees)
2. **PostgreSQL** (our single source of truth on Vishva's VPS + NocoDB Excel-like UI)
3. **Vishva's External CRM / ERP** (plugged in through `CrmConnector`)

```text
  Customer / Employee on WhatsApp
               │  (POST /webhook/vishva-wa)
               ▼
     WebhookController  ──(saves raw payload BEFORE replying 200 OK!)
               │
               ▼
     WebhookIngestionService  ──(runs on Virtual Thread + retries failures)
               │
               ▼
     ConversationService ──┬── Customer Inquiry / Order Track ("track")
                           ├── Employee 1-Tap / "STATUS ..." update
                           └── Writes to leads + notification_outbox + audit_logs
                                       │
                                       ▼
                           OutboxDispatcher (every 3s, outside DB lock)
                                       │
                                       ▼
                           MetaWhatsAppClient ──▶ WhatsApp + delivery logs
```

---

## 2. Folder-by-Folder Map (What Every File Does)

### `db/migration/` (Database Schema — Managed by Flyway)
Never edit database tables by hand in production! Add a new `V4__...sql` file instead.
- **`V1__init_schema.sql`**: Core `leads`, `chat_sessions`, and `processed_messages` (prevents replying twice to the same Meta message ID).
- **`V2__orders_employees_outbox.sql`**: Adds `employees`, `orders`, `order_tracking_events`, `notification_outbox`, `whatsapp_delivery_logs`, and `crm_sync_cursors`.
- **`V3__security_audit_reliability.sql`**: Adds `inbound_webhook_events` (zero-loss webhook log), `audit_logs` (who changed what), `leads.sla_escalated_at`, and `notification_outbox.locked_until`.

### `controller/` (HTTP Entry Points)
- **`WebhookController.java`**:
  - `GET /health`: Runs `SELECT 1` on the database so Docker/Caddy/Uptime Kuma know if the DB is truly healthy.
  - `GET /webhook/vishva-wa`: Meta webhook verification handshake.
  - `POST /webhook/vishva-wa`: Checks rate limit → checks Meta HMAC signature → saves raw payload to DB → returns `200 OK` immediately.
- **`CrmSyncController.java`**:
  - All `/api/crm/**` endpoints require `X-CRM-Secret` (constant-time comparison) + per-IP rate limiting.
  - Used by Vishva's CRM/ERP, Tally bridge, or admin tools to sync orders (`/orders/sync`), push customer events (`/events`), manage employees (`/employees`), view/update leads (`/leads`, `/leads/{phone}/status`, `/leads/export.csv`), and inspect health/audit (`/outbox/stats`, `/audit`).
- **`GlobalExceptionHandler.java`**:
  - Catches unexpected errors and returns a clean `traceId` without ever leaking SQL or stack traces to callers.

### `service/` (Core Business Logic)
- **`WebhookIngestionService.java`**: Saves raw Meta JSON to `inbound_webhook_events` first, runs processing on a Java 21 Virtual Thread executor (with graceful 15s shutdown drain), and sweeps every 15s to retry any `RECEIVED`/`FAILED` events. **Result: zero lost WhatsApp messages.**
- **`ConversationService.java`**:
  - Checks if sender is an active employee (`emp_status:...` button tap or `STATUS <phone> <status>` text) → updates lead & CRM.
  - Handles `track` / `ట్రాక్` / `track_order` → returns live vehicle/LR/ETA status.
  - Runs the bilingual `EN` / `తెలుగు` inquiry menu → saves lead, routes regional desk, pushes to CRM, and queues employee alert.
  - Updates `whatsapp_delivery_logs` when Meta sends `sent`/`delivered`/`read`/`failed` status callbacks.
- **`NotificationOutboxService.java` & `OutboxDispatcher.java`**:
  - Every alert goes into `notification_outbox` with a unique `idempotency_key` so duplicates are impossible.
  - `OutboxDispatcher` leases a batch (`locked_until`), **releases the DB connection**, calls Meta over HTTPS, then saves the result (`SENT` + `wamid`, or exponential retry backoff `30s → 2m → 10m → 30m → 2h → DEAD`).
- **`RegionalDeskRouter.java`**: Maps Telangana & AP districts to Vishva's 5 regional desks.
- **`AuditService.java`**: Writes immutable records to `audit_logs` with phone numbers masked.

### `scheduler/` (Automated Background Jobs)
- **`FollowupScheduler.java`**: Runs daily at **10:00 AM IST**, finds unconverted leads due for Day-7 follow-up (skipping `CONVERTED`, `CLOSED`, `OPT_OUT`), and queues Meta templates into `notification_outbox`.
- **`SlaEscalationScheduler.java`**: Runs every **15 minutes**, checks if any `NEW` lead has been sitting untouched for `SLA_HOURS` (default `2` hours), and escalates to the regional `DESK_MANAGER` (or `ADMIN`).

### `crm/` (Plug-and-Play CRM Integration Layer)
- **`CrmConnector.java`**: The single interface our core code talks to.
- **`LocalPostgresCrmConnector.java`**: Active when `CRM_PROVIDER=local` (stores everything in PostgreSQL + NocoDB).
- **`GenericWebhookRestCrmConnector.java`**: Active when `CRM_PROVIDER=rest` (pushes new leads & status updates via `RestClient` Bearer auth).
- **`CrmSyncService.java`**: Handles incoming order tracking updates (SHA-256 hash check avoids re-notifying unchanged orders!) and customer update events.
- **`CrmPollingScheduler.java`**: Active when `CRM_POLL_ENABLED=true` (polls CRMs that lack webhooks using `crm_sync_cursors`).

### `security/` (Protection Layer)
- **`StartupSecurityValidator.java`**: Blocks startup in production (`STRICT_SECURITY=true`) if `META_APP_SECRET` or `CRM_WEBHOOK_SECRET` is missing.
- **`MetaSignatureVerifier.java`**: Fail-closed HMAC-SHA256 verification on Meta webhooks.
- **`SimpleRateLimiter.java`**: Per-IP minute rate limiter.
- **`PhoneNormalizer.java`**: Converts `+91 98765-43210`, `09876543210`, or `9876543210` into `919876543210` everywhere so CRM and WhatsApp phone numbers always match!
- **`PiiMasker.java`**: Masks phone numbers (`91******3210`) before writing logs/audit records.

### `ops/` (Production VPS & Disaster Recovery)
- **`vps-hardening.sh`**: Locks down Ubuntu 24.04 (`ufw` 22/80/443 only, `fail2ban`, SSH key-only, `chmod 600 .env`).
- **`backup-postgres.sh`**: Dumps compressed PostgreSQL backups every 6 hours, verifies readability with `pg_restore --list`, writes `.sha256` checksums, prunes >30 days, and optionally syncs off-site with `rclone`.
- **`restore-postgres.sh`**: Verifies SHA-256 checksum and restores safely.

---

## 3. The ONLY Things Left to Plug In (Minimum Integration Time!)

Everything in the core system is built and tested. Once Vishva Agrovet sends their details, your team only needs to do **these 3 quick integrations**:

1. **Map Their Specific CRM/ERP (30–60 min):**
   - **If their CRM pushes webhooks:** Point their CRM/ERP to `POST https://wa.vishvaagrovet.com/api/crm/orders/sync` and `/api/crm/events` with header `X-CRM-Secret: <CRM_WEBHOOK_SECRET>`. *(Zero Java changes needed if they match our JSON, or add 1 small mapper controller if their payload shape differs.)*
   - **If we push/pull via their REST API:** Set `CRM_PROVIDER=rest`, `CRM_BASE_URL`, `CRM_API_KEY`, and adjust the 2 URI paths/field names in `GenericWebhookRestCrmConnector.java` (or `CrmPollingScheduler.java` if polling).
2. **Add Real Secrets & Meta Templates (15 min):**
   - Copy `.env.example` → `.env` on the VPS, fill in `META_PHONE_NUMBER_ID`, permanent `META_ACCESS_TOKEN`, `META_APP_SECRET`, `DB_PASS`, `NOCODB_JWT_SECRET`, `CRM_WEBHOOK_SECRET`, and set `USE_TEMPLATES_FOR_ALERTS=true`.
   - Ensure the 5 Meta templates (`farmer_7day_followup_en`/`_te`, `vishva_order_update_en`/`_te`, `vishva_emp_customer_update`) are approved in Meta Business Manager.
3. **Register Employees & Off-Site Backup Remote (10 min):**
   - Add Vishva's reps & desk managers via `POST /api/crm/employees` (or directly in NocoDB `employees` table).
   - Configure `rclone` on the VPS to copy `java-backend/backups/` off-site to Cloudflare R2 / AWS S3 daily.
