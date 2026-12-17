# Vishva Agrovet — Java 21 + Spring Boot 3 Backend

Production-grade WhatsApp Cloud API automation built with **Java 21 (Virtual Threads)**, **Spring Boot 3.4**, **Flyway**, **PostgreSQL**, and **NocoDB**.

## Architecture
- `WebhookController` — Meta webhook verification (`GET /webhook/vishva-wa`) + raw-body `X-Hub-Signature-256` HMAC check (`POST /webhook/vishva-wa`), dispatching work on Java 21 Virtual Threads in `<5ms`.
- `ConversationService` — Bilingual (`EN` / `తెలుగు`) state machine, `processed_messages` idempotency, Telangana/AP regional desk routing, and `leads` persistence.
- `FollowupScheduler` — `@Scheduled(cron = "0 0 10 * * *", zone = "Asia/Kolkata")` firing Meta-approved 7-day templates while skipping `CONVERTED`, `CLOSED`, and `OPT_OUT`.
- `NocoDB` (Docker) — Attaches directly to PostgreSQL to give Vishva Agrovet's team a private Excel-style spreadsheet (`leads.vishvaagrovet.com`) with zero frontend code.

---

## Option 1: Run Locally on Windows (To Learn & Test Java)

1. Open a normal Windows PowerShell and install **Java 21 (Temurin)** and **Maven**:
   ```powershell
   winget install EclipseAdoptium.Temurin.21.JDK
   winget install Apache.Maven
   ```
   *(Close and reopen PowerShell so `java -version` and `mvn -v` are on PATH.)*

2. Run locally with the **H2 file database** (no PostgreSQL install required on Windows):
   ```powershell
   cd "c:\Users\SIRI TECH_HYD\Desktop\Vishwa Agrovet\java-backend"
   mvn spring-boot:run "-Dspring-boot.run.profiles=local"
   ```
3. Verify it's running:
   - Health check: `http://localhost:8080/health`
   - Local DB console: `http://localhost:8080/h2-console` (JDBC URL: `jdbc:h2:file:./local-data/vishva;MODE=PostgreSQL;AUTO_SERVER=TRUE`)

---

## Option 2: Production Deployment on Indian VPS (Ubuntu 24.04)

1. Copy `java-backend/` to the VPS, copy `.env.example` to `.env`, and fill in PostgreSQL + Meta credentials.
2. Point DNS `A` records for `wa.vishvaagrovet.com` and `leads.vishvaagrovet.com` to the VPS IP.
3. Launch the full private stack (Java + PostgreSQL + NocoDB + Caddy HTTPS):
   ```bash
   docker compose up -d --build
   ```
4. Log into `https://leads.vishvaagrovet.com` once, connect NocoDB to the `vishva_leads` PostgreSQL database, and share access with Vishva Agrovet's sales team.
