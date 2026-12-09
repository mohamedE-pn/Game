import express from 'express';
import * as cheerio from 'cheerio';
import dns from 'node:dns/promises';
import net from 'node:net';

const app = express();
app.set('trust proxy', true);
app.use(express.json({ limit: '1mb' }));

const PORT = process.env.PORT || 3000;
const START = process.env.START_URL || 'https://sprix-portal.com';
const ACCESS_KEY = process.env.ACCESS_KEY || '';
const ALLOWED_ORIGIN = process.env.ALLOWED_ORIGIN || '*';
const UA = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36';

app.use((req, res, next) => {
  res.set('Access-Control-Allow-Origin', ALLOWED_ORIGIN);
  res.set('Access-Control-Allow-Headers', 'content-type,x-key');
  if (req.method === 'OPTIONS') return res.sendStatus(204);
  next();
});

function auth(req, res, next) {
  if (!ACCESS_KEY) return next();
  const k = req.query.k || req.get('x-key');
  if (k === ACCESS_KEY) return next();
  res.status(401).send('Unauthorized');
}

function isPrivateIp(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number);
    return a === 0 || a === 10 || a === 127 || (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) ||
      (a === 100 && b >= 64 && b <= 127);
  }
  const l = ip.toLowerCase();
  return l === '::1' || l === '::' || l.startsWith('fc') || l.startsWith('fd') ||
    l.startsWith('fe80') || l.startsWith('::ffff:');
}
async function safeUrl(raw) {
  const u = new URL(raw);
  if (!['http:', 'https:'].includes(u.protocol)) throw new Error('bad protocol');
  const addrs = await dns.lookup(u.hostname, { all: true });
  if (addrs.some(a => isPrivateIp(a.address))) throw new Error('blocked address');
  return u;
}

app.get('/', (_req, res) => res.send('Sprix browser server OK'));

app.get('/proxy', auth, async (req, res) => {
  const self = process.env.PUBLIC_URL || `${req.protocol}://${req.get('host')}`;
  const k = req.query.k ? `&k=${encodeURIComponent(req.query.k)}` : '';
  const proxify = (href) => `${self}/proxy?url=${encodeURIComponent(href)}${k}`;
  try {
    const u = await safeUrl(req.query.url || START);
    const r = await fetch(u, {
      redirect: 'manual',
      headers: {
        'user-agent': UA,
        accept: req.get('accept') || '*/*',
        'accept-language': req.get('accept-language') || 'ar,en;q=0.8'
      }
    });
    const loc = r.headers.get('location');
    if (r.status >= 300 && r.status < 400 && loc) {
      return res.redirect(proxify(new URL(loc, u).href));
    }
    const type = r.headers.get('content-type') || 'application/octet-stream';
    res.status(r.status).set('content-type', type).set('cache-control', 'no-store');
    if (!type.includes('text/html')) return res.send(Buffer.from(await r.arrayBuffer()));

    const $ = cheerio.load(await r.text());
    $('meta[http-equiv="Content-Security-Policy"], meta[http-equiv="X-Frame-Options"]').remove();
    $('a[href]').each((_, el) => {
      const h = $(el).attr('href') || '';
      if (/^(#|javascript:|mailto:|tel:|data:)/i.test(h)) return;
      try { $(el).attr('href', proxify(new URL(h, u).href)).attr('target', '_self'); } catch {}
    });
    const inject = `(function(){
var REAL=${JSON.stringify(u.href)},SELF=${JSON.stringify(self)},K=${JSON.stringify(req.query.k || '')};
function p(x){return SELF+'/proxy?url='+encodeURIComponent(x)+(K?'&k='+encodeURIComponent(K):'')}
function tell(){try{parent.postMessage({type:'nav',url:REAL,title:document.title},'*')}catch(e){}}
tell();document.addEventListener('DOMContentLoaded',tell);
document.addEventListener('submit',function(e){
  var f=e.target;if((f.method||'get').toLowerCase()!=='get')return;
  e.preventDefault();var a=new URL(f.getAttribute('action')||REAL,REAL);
  new FormData(f).forEach(function(v,n){if(typeof v==='string')a.searchParams.set(n,v)});
  location.href=p(a.href);
},true);
})();`;
    $('head').prepend(`<base href="${u.href}"><script>${inject}</script>`);
    res.send($.html());
  } catch (e) {
    res.status(502).send(`<meta charset="utf-8"><body style="font-family:sans-serif;padding:24px;direction:rtl"><h3>تعذر فتح الصفحة</h3><p>${String(e.message).replace(/</g, '&lt;')}</p>`);
  }
});

app.post('/api/gemini', auth, async (req, res) => {
  const key = process.env.GEMINI_API_KEY;
  if (!key) return res.status(500).json({ error: 'GEMINI_API_KEY is not set on Railway' });
  try {
    const { messages = [], pageUrl } = req.body || {};
    let context = '';
    if (pageUrl) {
      try {
        const u = await safeUrl(pageUrl);
        const pr = await fetch(u, { headers: { 'user-agent': UA } });
        const $ = cheerio.load(await pr.text());
        $('script,style,noscript,svg').remove();
        context = $('body').text().replace(/\s+/g, ' ').trim().slice(0, 20000);
      } catch {}
    }
    const contents = messages.slice(-20).map(m => ({
      role: m.role === 'user' ? 'user' : 'model',
      parts: [{ text: String(m.text).slice(0, 20000) }]
    }));
    const system = 'You are Gemini inside a mobile web browser. Answer concisely in the same language the user writes in.' +
      (context ? `\n\nText of the page the user is viewing (${pageUrl}):\n${context}` : '');
    const model = process.env.GEMINI_MODEL || 'gemini-2.5-flash';
    const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-goog-api-key': key },
      body: JSON.stringify({ contents, systemInstruction: { parts: [{ text: system }] } })
    });
    const j = await r.json();
    if (!r.ok) return res.status(r.status).json({ error: j.error?.message || 'Gemini error' });
    res.json({ text: (j.candidates?.[0]?.content?.parts || []).map(p => p.text).join('') });
  } catch (e) {
    res.status(500).json({ error: e.message });
  }
});

app.listen(PORT, () => console.log('listening on', PORT));
