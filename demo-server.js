const http = require('http');
const fs = require('fs');
const path = require('path');
const { URL } = require('url');

const PORT = 5678;
const ROOT_DIR = __dirname;
const CONFIG_PATH = path.join(ROOT_DIR, 'config.json');
const DATA_DIR = path.join(ROOT_DIR, 'data');
const LEADS_PATH = path.join(DATA_DIR, 'leads.csv');
const SESSIONS_PATH = path.join(DATA_DIR, 'sessions.json');
const INDEX_HTML_PATH = path.join(ROOT_DIR, 'public', 'index.html');

const CSV_HEADERS = [
  'phone', 'name', 'language', 'customer_type', 'product',
  'district', 'assigned_desk', 'herd_or_acres', 'status',
  'created_at', 'followup_due', 'followup_sent', 'followup_sent_at'
];

const PRODUCT_MAP = {
  prod_silage: { en: 'NutriRich Maize Silage (100kg/400kg)', te: 'న్యూట్రిరిచ్ సైలేజ్ (100kg/400kg)', type: 'Dairy Farmer' },
  prod_tmr: { en: 'NutriRich TMR Dairy Feed (Premium/Gold)', te: 'న్యూట్రిరిచ్ TMR దాణా', type: 'Dairy Farmer' },
  prod_organics: { en: 'NutriRich Organics & Crop Inputs', te: 'న్యూట్రిరిచ్ ఆర్గానిక్స్ ఎరువులు', type: 'Crop Farmer' },
  type_dealer: { en: 'Dealership Inquiry (200+ Network)', te: 'డీలర్‌షిప్ విచారణ', type: 'Prospective Dealer' },
  talk_sales: { en: 'Direct Sales Callback', te: 'సేల్స్ టీమ్ కాల్‌బ్యాక్', type: 'General Inquiry' }
};

const VALID_STATUSES = ['New', 'Contacted', 'Quoted', 'Converted', 'Closed', 'Opt-Out'];

const activityLogs = [];
const seenMessageIds = [];

function isDuplicateMessage(msgId) {
  if (!msgId) return false;
  if (seenMessageIds.includes(msgId)) return true;
  seenMessageIds.push(msgId);
  if (seenMessageIds.length > 500) seenMessageIds.shift();
  return false;
}

function formatISTDate(offsetDays = 0) {
  const istMs = Date.now() + (5.5 * 60 * 60 * 1000) + (offsetDays * 86400000);
  return new Date(istMs).toISOString().slice(0, 10);
}

function formatISTTimestamp(offsetDays = 0) {
  const istMs = Date.now() + (5.5 * 60 * 60 * 1000) + (offsetDays * 86400000);
  return new Date(istMs).toISOString().replace('T', ' ').slice(0, 19) + ' IST';
}

function logEvent(type, detail) {
  activityLogs.unshift({ time: formatISTTimestamp(), type, detail });
  if (activityLogs.length > 80) activityLogs.pop();
}

function assignRegionalDesk(districtRaw) {
  const d = String(districtRaw || '').toLowerCase();
  if (/nizamabad|kamareddy|karimnagar|adilabad|jagtial|nirmal|mancherial|dichpally/.test(d)) {
    return 'Nizamabad Plant Desk';
  }
  if (/hyderabad|rangareddy|medak|sangareddy|siddipet|vikarabad|kondapur/.test(d)) {
    return 'Hyderabad Kondapur HO';
  }
  if (/guntur|vijayawada|krishna|prakasam|nellore|ongole|east godavari|west godavari|vizag|kurnool|tirupati/.test(d)) {
    return 'Andhra Pradesh Desk';
  }
  if (/warangal|khammam|nalgonda|suryapet|mahabubnagar/.test(d)) {
    return 'Telangana South Desk';
  }
  return 'Central Dispatch Desk';
}

function csvEscape(v) {
  return '"' + String(v ?? '').replace(/"/g, '""') + '"';
}

function parseCsvLine(line) {
  const cols = [];
  let cur = '';
  let inQ = false;
  for (let c = 0; c < line.length; c++) {
    const ch = line[c];
    if (ch === '"') {
      if (inQ && line[c + 1] === '"') { cur += '"'; c++; }
      else { inQ = !inQ; }
    } else if (ch === ',' && !inQ) {
      cols.push(cur);
      cur = '';
    } else {
      cur += ch;
    }
  }
  cols.push(cur);
  return cols;
}

function readLeads() {
  ensureDataFiles();
  const content = fs.readFileSync(LEADS_PATH, 'utf8').trim();
  const lines = content.split(/\r?\n/).filter(Boolean);
  if (lines.length <= 1) return [];
  const fileHeaders = parseCsvLine(lines[0]);
  const rows = [];
  for (let i = 1; i < lines.length; i++) {
    const cols = parseCsvLine(lines[i]);
    const raw = {};
    fileHeaders.forEach((h, idx) => { raw[h] = cols[idx] || ''; });
    const normalized = {};
    CSV_HEADERS.forEach(h => { normalized[h] = raw[h] || ''; });
    if (!normalized.assigned_desk) {
      normalized.assigned_desk = assignRegionalDesk(normalized.district);
    }
    rows.push(normalized);
  }
  return rows;
}

function writeLeads(rows) {
  ensureDataFiles();
  const out = [CSV_HEADERS.join(',')];
  for (const r of rows) {
    out.push(CSV_HEADERS.map(h => csvEscape(r[h])).join(','));
  }
  const tmpPath = LEADS_PATH + '.tmp';
  fs.writeFileSync(tmpPath, out.join('\n') + '\n', 'utf8');
  fs.renameSync(tmpPath, LEADS_PATH);
}

function getSeedLeads() {
  return [
    {
      phone: '919440128731',
      name: 'Srinivas Reddy (Sri Sai Dairy)',
      language: 'TE',
      customer_type: 'Dairy Farmer',
      product: 'న్యూట్రిరిచ్ సైలేజ్ (100kg/400kg)',
      district: 'Karimnagar / Choppadandi',
      assigned_desk: 'Nizamabad Plant Desk',
      herd_or_acres: '28 Buffaloes (400 kg bales)',
      status: 'Quoted',
      created_at: formatISTTimestamp(-7),
      followup_due: formatISTDate(0),
      followup_sent: 'No',
      followup_sent_at: ''
    },
    {
      phone: '919848219044',
      name: 'Venkateswara Agro Agencies',
      language: 'EN',
      customer_type: 'Prospective Dealer',
      product: 'Dealership Inquiry (200+ Network)',
      district: 'Guntur / Tenali',
      assigned_desk: 'Andhra Pradesh Desk',
      herd_or_acres: '15 MT / month initial requirement',
      status: 'New',
      created_at: formatISTTimestamp(-2),
      followup_due: formatISTDate(5),
      followup_sent: 'No',
      followup_sent_at: ''
    },
    {
      phone: '919949305512',
      name: 'Maheshwar Rao',
      language: 'EN',
      customer_type: 'Dairy Farmer',
      product: 'NutriRich TMR Dairy Feed (Premium/Gold)',
      district: 'Nizamabad / Dichpally',
      assigned_desk: 'Nizamabad Plant Desk',
      herd_or_acres: '14 HF Cows (TMR Premium 19%)',
      status: 'Converted',
      created_at: formatISTTimestamp(-9),
      followup_due: formatISTDate(-2),
      followup_sent: 'No',
      followup_sent_at: ''
    }
  ];
}

function ensureDataFiles() {
  if (!fs.existsSync(DATA_DIR)) fs.mkdirSync(DATA_DIR, { recursive: true });
  if (!fs.existsSync(LEADS_PATH)) {
    const out = [CSV_HEADERS.join(',')];
    for (const r of getSeedLeads()) {
      out.push(CSV_HEADERS.map(h => csvEscape(r[h])).join(','));
    }
    fs.writeFileSync(LEADS_PATH, out.join('\n') + '\n', 'utf8');
  }
  if (!fs.existsSync(SESSIONS_PATH)) {
    fs.writeFileSync(SESSIONS_PATH, '{}', 'utf8');
  }
}

function readConfig() {
  try {
    return JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8'));
  } catch {
    return { meta_verify_token: 'vishva_demo_2026', meta_api_version: 'v21.0', followup_days: 7 };
  }
}

function isMetaConfigured(cfg) {
  return Boolean(
    cfg.meta_phone_number_id &&
    cfg.meta_access_token &&
    !cfg.meta_phone_number_id.includes('PASTE_YOUR') &&
    !cfg.meta_access_token.includes('PASTE_YOUR')
  );
}

function upsertLead(lead) {
  const rows = readLeads();
  const idx = rows.findIndex(r => r.phone === lead.phone);
  if (idx >= 0) rows[idx] = lead;
  else rows.unshift(lead);
  writeLeads(rows);
}

function makeMenuPayload(phone, lang) {
  if (lang === 'te') {
    return {
      messaging_product: 'whatsapp',
      to: phone,
      type: 'interactive',
      interactive: {
        type: 'list',
        header: { type: 'text', text: 'విశ్వ ఆగ్రోవెట్ (NutriRich)' },
        body: { text: 'నమస్కారం! దయచేసి మీకు అవసరమైన విభాగాన్ని ఎంచుకోండి:' },
        footer: { text: 'నిజామాబాద్ & హైదరాబాద్ ప్లాంట్' },
        action: {
          button: 'విభాగాలు చూడండి',
          sections: [{
            title: 'NutriRich ఉత్పత్తులు & డీలర్‌షిప్',
            rows: [
              { id: 'prod_silage', title: 'NutriRich సైలేజ్', description: '100 kg & 400 kg బేల్స్ (18 నెలల నిల్వ)' },
              { id: 'prod_tmr', title: 'NutriRich TMR దాణా', description: 'ప్రీమియం 19% & గోల్డ్ 14% ప్రోటీన్ (50 kg)' },
              { id: 'prod_organics', title: 'NutriRich ఆర్గానిక్స్', description: 'వరి, పసుపు పంటల కోసం సేంద్రీయ ఎరువు' },
              { id: 'type_dealer', title: 'డీలర్‌గా చేరండి', description: '200+ డీలర్ల నెట్‌వర్క్‌లో భాగస్వామి అవ్వండి' },
              { id: 'talk_sales', title: 'సేల్స్ కాల్ బ్యాక్', description: 'నేరుగా సేల్స్ ప్రతినిధితో మాట్లాడండి' }
            ]
          }]
        }
      }
    };
  }
  return {
    messaging_product: 'whatsapp',
    to: phone,
    type: 'interactive',
    interactive: {
      type: 'list',
      header: { type: 'text', text: 'Vishva Agrovet (NutriRich)' },
      body: { text: 'Welcome! Please select a product or dealership option below:' },
      footer: { text: 'Nizamabad Plant & Hyderabad Office' },
      action: {
        button: 'View Options',
        sections: [{
          title: 'NutriRich Products & Dealership',
          rows: [
            { id: 'prod_silage', title: 'NutriRich Silage', description: '100 kg & 400 kg round bales (18-mo shelf life)' },
            { id: 'prod_tmr', title: 'NutriRich TMR Feed', description: 'TMR Premium (19% protein) & Gold (14%)' },
            { id: 'prod_organics', title: 'NutriRich Organics', description: 'Enriched organic manure for paddy & turmeric' },
            { id: 'type_dealer', title: 'Become a Dealer', description: 'Join our 200+ Telangana & AP dealer network' },
            { id: 'talk_sales', title: 'Talk to Sales Team', description: 'Request an instant callback' }
          ]
        }]
      }
    }
  };
}

function handleIncomingTurn(phone, profileName, userInput, rawText) {
  ensureDataFiles();
  const cfg = readConfig();
  let sessions = {};
  try {
    sessions = JSON.parse(fs.readFileSync(SESSIONS_PATH, 'utf8'));
  } catch { sessions = {}; }

  const normalized = (userInput || '').toLowerCase().trim();
  const resetWords = ['hi', 'hello', 'hey', 'menu', 'start', 'namaste', 'నమస్కారం'];

  if (!sessions[phone] || resetWords.includes(normalized)) {
    sessions[phone] = { step: 'LANGUAGE', lang: 'en', name: profileName || 'Farmer/Dealer' };
  }

  const s = sessions[phone];
  let replyPayload = null;
  let repAlertPayload = null;

  if (['fu_quote', 'fu_call', 'fu_bought', 'fu_optout'].includes(normalized)) {
    const rows = readLeads();
    const row = rows.find(r => r.phone === phone);
    if (row) {
      if (normalized === 'fu_bought') row.status = 'Converted';
      else if (normalized === 'fu_optout') row.status = 'Opt-Out';
      else if (normalized === 'fu_quote' || normalized === 'fu_call') row.status = 'Contacted';
      writeLeads(rows);
    }
    const isTe = (s.lang || (row && row.language === 'TE' ? 'te' : 'en')) === 'te';
    let replyText = '';
    if (normalized === 'fu_bought') {
      replyText = isTe
        ? 'ధన్యవాదాలు! మీరు NutriRich ఎంచుకున్నందుకు సంతోషం. తదుపరి ఆర్డర్ కోసం ఎప్పుడైనా *Hi* అని పంపండి.'
        : 'Thank you for choosing NutriRich! Reply *Hi* anytime when you need your next batch.';
    } else if (normalized === 'fu_optout') {
      replyText = isTe
        ? 'మీరు ఆటోమేటిక్ అప్‌డేట్స్ నిలిపివేశారు. ధన్యవాదాలు.'
        : 'You have been unsubscribed from automated follow-up reminders.';
    } else {
      replyText = isTe
        ? 'మీ అభ్యర్థన నమోదైంది. మా ప్రాంతీయ సేల్స్ మేనేజర్ ఈరోజు ధర వివరాలతో త్వరలో కాల్ చేస్తారు.'
        : 'Noted. Our Vishva Agrovet regional manager has been notified and will call with today\'s bulk pricing.';
    }
    replyPayload = { messaging_product: 'whatsapp', to: phone, type: 'text', text: { body: replyText } };
    logEvent('FOLLOWUP_REPLY', `${phone} selected ${normalized}`);
  } else if (s.step === 'COMPLETED') {
    logEvent('HANDOFF_MSG', `${phone} sent follow-up text during sales handoff: ${rawText}`);
  } else if (s.step === 'LANGUAGE' && normalized !== 'lang_en' && normalized !== 'lang_te') {
    s.step = 'WAIT_LANGUAGE';
    replyPayload = {
      messaging_product: 'whatsapp',
      to: phone,
      type: 'interactive',
      interactive: {
        type: 'button',
        body: { text: 'Welcome to *Vishva Agrovet (NutriRich)*.\nదయచేసి మీ భాషను ఎంచుకోండి / Please choose your language:' },
        action: {
          buttons: [
            { type: 'reply', reply: { id: 'lang_en', title: 'English' } },
            { type: 'reply', reply: { id: 'lang_te', title: 'తెలుగు (Telugu)' } }
          ]
        }
      }
    };
  } else if (s.step === 'WAIT_LANGUAGE' || normalized === 'lang_en' || normalized === 'lang_te') {
    s.lang = normalized === 'lang_te' ? 'te' : 'en';
    s.step = 'WAIT_PRODUCT';
    replyPayload = makeMenuPayload(phone, s.lang);
  } else if (s.step === 'WAIT_PRODUCT' && PRODUCT_MAP[normalized]) {
    const prod = PRODUCT_MAP[normalized];
    s.product = prod[s.lang];
    s.customer_type = prod.type;
    s.product_id = normalized;
    s.step = 'WAIT_DISTRICT';
    replyPayload = {
      messaging_product: 'whatsapp',
      to: phone,
      type: 'text',
      text: {
        body: s.lang === 'te'
          ? `మీరు *${s.product}* ఎంచుకున్నారు.\n\nదయచేసి మీ *జిల్లా & మండలం* పేరు పంపండి (ఉదా: నిజామాబాద్ / డిచ్‌పల్లి):`
          : `You selected *${s.product}*.\n\nPlease reply with your *District & Mandal* (e.g. Nizamabad / Karimnagar):`
      }
    };
  } else if (s.step === 'WAIT_DISTRICT' && rawText.trim().length > 0) {
    s.district = rawText.trim();
    s.step = 'WAIT_QUANTITY';
    const isDealer = s.product_id === 'type_dealer';
    replyPayload = {
      messaging_product: 'whatsapp',
      to: phone,
      type: 'text',
      text: {
        body: s.lang === 'te'
          ? (isDealer ? 'మీ *షాప్/బిజినెస్ పేరు & నెలవారీ ఆర్డర్ (MT)* పంపండి:' : 'మీ వద్ద ఉన్న *పశువుల సంఖ్య లేదా ఎకరాల వివరాలను* పంపండి:')
          : (isDealer ? 'Please share your *Shop/Firm Name & expected monthly volume (MT)*:' : 'How many *Cows/Buffaloes* (or *Acres* for Organics) do you have?')
      }
    };
  } else if (s.step === 'WAIT_QUANTITY' && rawText.trim().length > 0) {
    s.herd_or_acres = rawText.trim();
    const followupDays = Number(cfg.followup_days || 7);
    const assignedDesk = assignRegionalDesk(s.district);
    const lead = {
      phone,
      name: s.name || profileName || 'Farmer/Dealer',
      language: s.lang.toUpperCase(),
      customer_type: s.customer_type || 'Farmer',
      product: s.product || 'General',
      district: s.district || '',
      assigned_desk: assignedDesk,
      herd_or_acres: s.herd_or_acres || '',
      status: 'New',
      created_at: formatISTTimestamp(),
      followup_due: formatISTDate(followupDays),
      followup_sent: 'No',
      followup_sent_at: ''
    };
    upsertLead(lead);
    logEvent('LEAD_CAPTURED', `${lead.name} (${lead.phone}) -> ${lead.product} | Routed to ${assignedDesk}`);
    replyPayload = {
      messaging_product: 'whatsapp',
      to: phone,
      type: 'text',
      text: {
        body: s.lang === 'te'
          ? `ధన్యవాదాలు *${lead.name}* గారు!\n\nమీ వివరాలు నమోదు చేయబడ్డాయి:\n• ఉత్పత్తి: ${lead.product}\n• ప్రాంతం: ${lead.district}\n• వివరాలు: ${lead.herd_or_acres}\n• విభాగం: ${assignedDesk}\n\nమా ప్రతినిధి త్వరలో మీకు కాల్ చేస్తారు. (మళ్ళీ మెనూ కోసం *Menu* అని పంపండి)`
          : `Thank you, *${lead.name}*.\n\nYour inquiry has been logged:\n• Product: ${lead.product}\n• Location: ${lead.district}\n• Requirement: ${lead.herd_or_acres}\n• Assigned Desk: ${assignedDesk}\n\nOur regional representative will reach out shortly. (Reply *Menu* anytime to start a new inquiry.)`
      }
    };
    if (cfg.sales_rep_phone && String(cfg.sales_rep_phone).trim() !== '') {
      repAlertPayload = {
        messaging_product: 'whatsapp',
        to: String(cfg.sales_rep_phone).trim(),
        type: 'text',
        text: {
          body: `New Vishva Agrovet Lead (${assignedDesk})\nName: ${lead.name}\nPhone: ${lead.phone}\nType: ${lead.customer_type}\nProduct: ${lead.product}\nDistrict: ${lead.district}\nScale: ${lead.herd_or_acres}`
        }
      };
    }
    sessions[phone] = { step: 'COMPLETED', lang: s.lang, name: profileName };
  } else {
    s.step = 'WAIT_PRODUCT';
    replyPayload = makeMenuPayload(phone, s.lang || 'en');
  }

  fs.writeFileSync(SESSIONS_PATH, JSON.stringify(sessions, null, 2), 'utf8');
  return { replyPayload, repAlertPayload };
}

async function sendToMeta(payload) {
  const cfg = readConfig();
  if (!isMetaConfigured(cfg)) {
    logEvent('CHANNEL_PREVIEW', `Delivered locally in preview mode to ${payload.to}`);
    return { simulated: true, ok: true };
  }
  const url = `https://graph.facebook.com/${cfg.meta_api_version || 'v21.0'}/${cfg.meta_phone_number_id}/messages`;
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: {
        'Authorization': `Bearer ${cfg.meta_access_token}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(10000)
    });
    const data = await res.json().catch(() => ({}));
    logEvent(res.ok ? 'META_API_SENT' : 'META_API_ERROR', `${payload.to} -> HTTP ${res.status} ${JSON.stringify(data).slice(0, 180)}`);
    return { simulated: false, ok: res.ok, status: res.status, data };
  } catch (err) {
    logEvent('META_NETWORK_ERROR', `${payload.to} -> ${err.message}`);
    return { simulated: false, ok: false, error: err.message };
  }
}

function buildFollowupPayload(lead) {
  const isTe = (lead.language || '').toUpperCase() === 'TE';
  return {
    messaging_product: 'whatsapp',
    to: lead.phone,
    type: 'interactive',
    interactive: {
      type: 'button',
      body: {
        text: isTe
          ? `నమస్కారం *${lead.name}* గారు, 7 రోజుల క్రితం మీరు *${lead.product}* గురించి సంప్రదించారు. మీకు తాజా ధర లేదా దగ్గరలోని డీలర్ వివరాలు కావాలా?`
          : `Hello *${lead.name}*, following up from *Vishva Agrovet (NutriRich)* regarding your *${lead.product}* inquiry from 7 days ago. Would you like today's rate or nearest dealer details?`
      },
      action: {
        buttons: [
          { type: 'reply', reply: { id: 'fu_quote', title: isTe ? 'ధర వివరాలు కావాలి' : 'Get Price Quote' } },
          { type: 'reply', reply: { id: 'fu_call', title: isTe ? 'నాకు కాల్ చేయండి' : 'Call Me' } },
          { type: 'reply', reply: { id: 'fu_bought', title: isTe ? 'కొనుగోలు చేశాను' : 'Already Purchased' } }
        ]
      }
    }
  };
}

async function runFollowupEngine() {
  const rows = readLeads();
  const today = formatISTDate(0);
  const results = [];

  for (const r of rows) {
    const statusLower = (r.status || '').toLowerCase();
    const skipStatus = ['converted', 'closed', 'opt-out'].includes(statusLower);
    const isDue = r.followup_due && r.followup_due <= today;
    const notSent = (r.followup_sent || '').toLowerCase() !== 'yes';

    if (!skipStatus && isDue && notSent && r.phone) {
      const payload = buildFollowupPayload(r);
      const sendRes = await sendToMeta(payload);
      if (sendRes.ok || sendRes.simulated) {
        r.followup_sent = 'Yes';
        r.followup_sent_at = formatISTTimestamp();
        writeLeads(rows);
        logEvent('FOLLOWUP_DISPATCHED', `7-day follow-up sent to ${r.name} (${r.phone})`);
        results.push({ phone: r.phone, name: r.name, payload, sendRes });
      } else {
        logEvent('FOLLOWUP_FAILED', `Failed sending 7-day follow-up to ${r.name} (${r.phone})`);
      }
    }
  }
  return results;
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let raw = '';
    req.on('data', chunk => {
      raw += chunk;
      if (raw.length > 2 * 1024 * 1024) reject(new Error('Payload too large'));
    });
    req.on('end', () => {
      try { resolve(raw ? JSON.parse(raw) : {}); }
      catch (e) { reject(e); }
    });
    req.on('error', reject);
  });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${PORT}`);
  const pathname = url.pathname;

  try {
    if (req.method === 'GET' && pathname === '/') {
      const html = fs.readFileSync(INDEX_HTML_PATH, 'utf8');
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      return res.end(html);
    }

    if (req.method === 'GET' && pathname === '/api/state') {
      const cfg = readConfig();
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({
        metaConfigured: isMetaConfigured(cfg),
        leads: readLeads(),
        logs: activityLogs
      }));
    }

    if (req.method === 'GET' && pathname === '/api/export.csv') {
      ensureDataFiles();
      const csvData = fs.readFileSync(LEADS_PATH, 'utf8');
      const fileDate = formatISTDate(0);
      res.writeHead(200, {
        'Content-Type': 'text/csv; charset=utf-8',
        'Content-Disposition': `attachment; filename="vishva-agrovet-leads-${fileDate}.csv"`
      });
      return res.end(csvData);
    }

    // Meta Webhook Verification
    if (req.method === 'GET' && pathname === '/webhook/vishva-wa') {
      const cfg = readConfig();
      const mode = url.searchParams.get('hub.mode');
      const token = url.searchParams.get('hub.verify_token');
      const challenge = url.searchParams.get('hub.challenge') || '';
      if (mode === 'subscribe' && token === (cfg.meta_verify_token || 'vishva_demo_2026')) {
        logEvent('WEBHOOK_VERIFIED', 'Meta webhook verification succeeded');
        res.writeHead(200, { 'Content-Type': 'text/plain' });
        return res.end(challenge);
      }
      res.writeHead(403, { 'Content-Type': 'text/plain' });
      return res.end('Forbidden');
    }

    // Meta Incoming WhatsApp Message & Status Webhook
    if (req.method === 'POST' && pathname === '/webhook/vishva-wa') {
      const body = await readJsonBody(req);
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      res.end('EVENT_RECEIVED');

      const value = body?.entry?.[0]?.changes?.[0]?.value;
      if (!value) return;

      if (Array.isArray(value.statuses)) {
        for (const st of value.statuses) {
          if (st.status === 'failed') {
            const err = st.errors?.[0] || {};
            logEvent('META_DELIVERY_FAILED', `To ${st.recipient_id} -> Code ${err.code || 'ERR'}: ${err.title || err.message || 'Delivery failed'}`);
          } else {
            logEvent('META_STATUS', `To ${st.recipient_id} -> ${st.status}`);
          }
        }
      }

      if (!value?.messages?.length) return;

      const msg = value.messages[0];
      if (isDuplicateMessage(msg.id)) {
        logEvent('DUPLICATE_SKIPPED', `Ignored duplicate webhook message ${msg.id}`);
        return;
      }

      const phone = String(msg.from || '').trim();
      const profileName = value?.contacts?.[0]?.profile?.name || 'Farmer/Dealer';
      let userInput = '';
      let rawText = '';

      if (msg.type === 'text' && msg.text) {
        rawText = (msg.text.body || '').trim();
        userInput = rawText;
      } else if (msg.type === 'interactive' && msg.interactive) {
        if (msg.interactive.button_reply) {
          userInput = msg.interactive.button_reply.id;
          rawText = msg.interactive.button_reply.title;
        } else if (msg.interactive.list_reply) {
          userInput = msg.interactive.list_reply.id;
          rawText = msg.interactive.list_reply.title;
        }
      } else if (msg.type === 'button' && msg.button) {
        userInput = msg.button.payload || msg.button.text || '';
        rawText = msg.button.text || '';
      }

      logEvent('WHATSAPP_IN', `${phone} (${profileName}): ${rawText || '[' + msg.type + ']'}`);
      const { replyPayload, repAlertPayload } = handleIncomingTurn(phone, profileName, userInput, rawText);
      if (replyPayload) await sendToMeta(replyPayload);
      if (repAlertPayload) await sendToMeta(repAlertPayload);
      return;
    }

    if (req.method === 'POST' && pathname === '/api/simulate') {
      const body = await readJsonBody(req);
      const { replyPayload } = handleIncomingTurn(
        body.phone || '919876543210',
        body.name || 'Ramesh Dairy Farm',
        body.inputId || '',
        body.rawText || ''
      );
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true, replyPayload }));
    }

    if (req.method === 'POST' && pathname === '/api/lead/status') {
      const body = await readJsonBody(req);
      if (!VALID_STATUSES.includes(body.status)) {
        res.writeHead(400, { 'Content-Type': 'application/json' });
        return res.end(JSON.stringify({ error: 'Invalid status' }));
      }
      const rows = readLeads();
      const row = rows.find(r => r.phone === body.phone);
      if (row) {
        row.status = body.status;
        writeLeads(rows);
        logEvent('STATUS_UPDATED', `${row.name} (${row.phone}) marked as ${body.status}`);
      }
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true }));
    }

    if (req.method === 'POST' && pathname === '/api/make-due-today') {
      const body = await readJsonBody(req);
      const rows = readLeads();
      const row = rows.find(r => r.phone === body.phone);
      if (row) {
        row.followup_due = formatISTDate(0);
        row.followup_sent = 'No';
        row.followup_sent_at = '';
        writeLeads(rows);
        logEvent('FOLLOWUP_SCHEDULED', `${row.name} (${row.phone}) scheduled due for today (${row.followup_due})`);
      }
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true }));
    }

    if (req.method === 'POST' && pathname === '/api/send-followup-now') {
      const body = await readJsonBody(req);
      const rows = readLeads();
      const row = rows.find(r => r.phone === body.phone);
      if (!row) {
        res.writeHead(404, { 'Content-Type': 'application/json' });
        return res.end(JSON.stringify({ error: 'Lead not found' }));
      }
      row.followup_due = formatISTDate(0);
      const payload = buildFollowupPayload(row);
      const sendRes = await sendToMeta(payload);
      if (sendRes.ok || sendRes.simulated) {
        row.followup_sent = 'Yes';
        row.followup_sent_at = formatISTTimestamp();
        writeLeads(rows);
        logEvent('FOLLOWUP_DISPATCHED', `7-day follow-up sent to ${row.name} (${row.phone})`);
      }
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true, sentItem: { phone: row.phone, name: row.name, payload, sendRes } }));
    }

    if (req.method === 'POST' && pathname === '/api/run-followup') {
      const sent = await runFollowupEngine();
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true, sent }));
    }

    if (req.method === 'POST' && pathname === '/api/clear-demo') {
      writeLeads([]);
      fs.writeFileSync(SESSIONS_PATH, '{}', 'utf8');
      logEvent('REGISTER_CLEARED', 'Cleared all lead entries and chat sessions');
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true }));
    }

    if (req.method === 'POST' && pathname === '/api/seed-demo') {
      writeLeads(getSeedLeads());
      fs.writeFileSync(SESSIONS_PATH, '{}', 'utf8');
      logEvent('SAMPLE_RESTORED', 'Loaded 3 sample Telangana & AP agrovet enquiries');
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ ok: true }));
    }

    res.writeHead(404, { 'Content-Type': 'text/plain' });
    res.end('Not Found');
  } catch (err) {
    logEvent('SERVER_ERROR', err.message);
    if (!res.headersSent) {
      res.writeHead(500, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ error: err.message }));
    }
  }
});

ensureDataFiles();
server.listen(PORT, '0.0.0.0', () => {
  console.log(`Vishva Agrovet Lead & WhatsApp Desk running at http://127.0.0.1:${PORT}`);
});
