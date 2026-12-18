# Vishva Agrovet (`NutriRich`) — WhatsApp Automation & CRM Hub

This repository contains **two clean parts**:

1. **[index.html](index.html)** — Live interactive browser demo (deployed via GitHub Pages at `https://cag-45.github.io/Vishva-Agrovet/`) for client walkthroughs.
2. **[java-backend/](java-backend/)** — Production **Java 21 + Spring Boot 3.4 + PostgreSQL 16 + NocoDB + Caddy** platform built for Vishva Agrovet's VPS.

---

## What Is Already Built & Production-Ready
- **Bilingual WhatsApp Bot (`EN` / `తెలుగు`):** Captures Silage, TMR, Organics, and Dealership inquiries and routes them by district (`Nizamabad Plant Desk`, `Hyderabad Kondapur HO`, `Andhra Pradesh Desk`, `Telangana South Desk`, `Central Dispatch Desk`).
- **Live Order Tracking:** Automatic WhatsApp notifications when order/vehicle/LR/ETA updates arrive, plus on-demand `TRACK` / `ట్రాక్` lookup on WhatsApp.
- **Employee WhatsApp Alerts & 2-Way Updates:** Notifies assigned desk reps on customer updates, supports 1-tap quick-reply buttons / `STATUS <phone> <status>` commands, and escalates untouched `NEW` leads after `SLA_HOURS` (default `2h`).
- **CRM Adapter Layer (`CrmConnector`):** Ready-to-plug REST connector (`CRM_PROVIDER=rest`) + polling scheduler (`CRM_POLL_ENABLED=true`) + authenticated webhook endpoints (`/api/crm/**`).
- **Security, Zero Data Loss & Automated Backups:** Strict startup secret validation, Meta HMAC verification, per-IP rate limiting, raw inbound webhook persistence & recovery, non-blocking outbox retries, immutable `audit_logs`, and automated verified PostgreSQL backups (`pg_dump -Fc` + SHA-256) every 6 hours.

---

## Quick Links
- **Team Developer Handbook (Read First):** [java-backend/DEVELOPER_GUIDE.md](java-backend/DEVELOPER_GUIDE.md)
- **Local & VPS Deployment Guide:** [java-backend/README.md](java-backend/README.md)
