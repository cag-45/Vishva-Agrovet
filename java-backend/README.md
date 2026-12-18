# Vishva Agrovet — Production Java Backend

Production WhatsApp Cloud API, Order Tracking, Employee Notification, and CRM Integration engine built with **Java 21 (Virtual Threads)**, **Spring Boot 3.4.3**, **Flyway**, **PostgreSQL 16**, **NocoDB**, and **Caddy 2**.

> **New to the codebase?** Read [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md) first—it explains every folder, table, security guard, and the exact CRM/Meta plug-in steps in plain English.

---

## 1. Run Locally on Windows (Dev & Testing)

1. Run the test suite:
   ```powershell
   mvn test
   ```
2. Start locally using the embedded H2 database (no PostgreSQL install needed):
   ```bat
   run-local.bat
   ```
3. Useful local URLs:
   - Health check: `http://localhost:8080/health`
   - H2 DB Console: `http://localhost:8080/h2-console` (JDBC URL: `jdbc:h2:file:./local-data/vishva;MODE=PostgreSQL;AUTO_SERVER=TRUE`, user `sa`, blank password)
   - Local CRM API secret (in `application-local.yml`): `X-CRM-Secret: local-crm-secret`

---

## 2. Production Deployment on Vishva Agrovet's VPS (Ubuntu 24.04)

1. Harden the VPS firewall, SSH, and `fail2ban`:
   ```bash
   sudo bash ops/vps-hardening.sh
   ```
2. Copy `.env.example` to `.env`, fill in all real secrets (`STRICT_SECURITY=true` refuses startup if secrets are missing!), and secure permissions:
   ```bash
   cp .env.example .env
   chmod 600 .env
   ```
3. Point DNS `A` records for `wa.vishvaagrovet.com` and `leads.vishvaagrovet.com` to the VPS IP.
4. Launch the full stack (PostgreSQL + Automated Backup Sidecar + Java Backend + NocoDB + Caddy HTTPS):
   ```bash
   docker compose up -d --build
   ```
5. Verify health & backups:
   - `curl https://wa.vishvaagrovet.com/health` → `{"status":"ok","db":"up","service":"vishva-wa-automation"}`
   - Check `backups/` for `.dump` + `.sha256` files created automatically by `postgres-backup`.
   - Test restore anytime using `ops/restore-postgres.sh`.
