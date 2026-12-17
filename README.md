# Vishva Agrovet (`NutriRich`) — Free Local WhatsApp Automation Demo

This folder gives you an **instant, zero-install, ₹0 local demo** powered by Node.js (`demo-server.js`), **Cloudflare Quick Tunnel (`cloudflared.exe`)**, and a local spreadsheet (`data/leads.csv`) so **100% of lead data stays on your machine**.

*(Your exportable n8n workflow blueprints are also saved in `workflows/` for later deployment onto a Linux VPS.)*

---

## Files Included
- `start-demo.ps1` — 1-click launcher (starts Cloudflare HTTPS tunnel, opens the live dashboard at `http://localhost:5678`, and prints your Meta Webhook URL).
- `demo-server.js` — Instant local server with a built-in **Live Dashboard**, **Bilingual (English / తెలుగు) WhatsApp Bot**, **Local CSV Lead Logger**, **Browser Phone Simulator**, and **7-Day Follow-Up Engine**.
- `config.json` — Paste your Meta Phone Number ID & Access Token here for live WhatsApp messages.
- `data/leads.csv` — Local spreadsheet updated live as leads come in.
- `workflows/` — Ready-to-import n8n JSON blueprints for production deployment.

---

## Live Web Demo via GitHub Pages

1. On GitHub, open **Settings → Pages** in `cag-45/Vishva-Agrovet`.
2. Under **Build and deployment**, set **Source** to **Deploy from a branch**, select **`main`** and **`/ (root)`**, and click **Save**.
3. Open **`https://cag-45.github.io/Vishva-Agrovet/`** to use the interactive WhatsApp simulator, lead spreadsheet, Day-7 follow-up flow, and CSV export directly in the browser.

---

## How to Run the Demo Locally

### Mode A: Offline Browser Demo (Works Immediately — No Meta Account Needed)
1. Right-click `start-demo.ps1` → **Run with PowerShell** (or run `node demo-server.js` in PowerShell).
2. Open **`http://localhost:5678`** in your browser.
3. In the **Simulator** panel on the right, click **Start ("Hi")** → choose **English** or **తెలుగు (Telugu)** → pick a NutriRich product → type a district & herd size.
4. Watch the lead appear live in the **Local Lead Spreadsheet** (`data/leads.csv`) with `Follow-Up Due` set to **+7 days**.
5. Click **Set Due Today** on that row, then click **▶ Run 7-Day Follow-Up Engine** at the top to demo the automated Day-7 follow-up.

### Mode B: Real WhatsApp Demo on Your Phone (Free via Meta Sandbox)
1. Go to [developers.facebook.com](https://developers.facebook.com/) → **My Apps** → **Create App** → **Other** → **Business** → Add **WhatsApp**.
2. Open **WhatsApp → API Setup**:
   - Copy the **Temporary Access Token** and **Phone Number ID**.
   - Under **To**, click **Manage phone number list** and verify your WhatsApp number via OTP.
3. Open `config.json` and paste your `meta_phone_number_id` and `meta_access_token`.
4. Run `.\start-demo.ps1` in PowerShell — copy the **META CALLBACK URL** printed in yellow (`https://<random>.trycloudflare.com/webhook/vishva-wa`).
5. In Meta Developer Portal → **WhatsApp → Configuration → Webhook**:
   - Paste the **Callback URL** and Verify Token **`vishva_demo_2026`** → click **Verify and Save**.
   - Click **Manage** on Webhook Fields → subscribe **only** to **`messages`**.
6. Send **`Hi`** on WhatsApp to Meta's test number and show the live dashboard + `data/leads.csv` updating in real time!
