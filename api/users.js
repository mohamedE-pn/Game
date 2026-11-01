// Vercel serverless API: shared accounts stored in Upstash Redis (Vercel Storage)
const crypto = require('crypto');
const U = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL;
const T = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN;
const SECRET = process.env.TOKEN_SECRET || T || 'dev';
const H = 'kcg:users';
const rc = async (...c) => { const r = await fetch(U, { method: 'POST', headers: { Authorization: 'Bearer ' + T }, body: JSON.stringify(c) }); const j = await r.json(); if (j.error) throw new Error(j.error); return j.result; };
const hash = (p, s) => crypto.scryptSync(p, s, 32).toString('hex');
const mac = b => crypto.createHmac('sha256', SECRET).update(b).digest('base64url');
const sign = o => { const b = Buffer.from(JSON.stringify(o)).toString('base64url'); return b + '.' + mac(b); };
const verify = t => { try { const [b, m] = String(t).split('.'); if (m !== mac(b)) return null; const o = JSON.parse(Buffer.from(b, 'base64url')); return o.exp > Date.now() ? o : null; } catch (e) { return null; } };
const same = (a, b) => { const x = Buffer.from(String(a)), y = Buffer.from(String(b)); return x.length === y.length && crypto.timingSafeEqual(x, y); };
module.exports = async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  if (req.method !== 'POST') return res.status(405).json({ error: 'POST only' });
  if (!U || !T) return res.status(500).json({ error: 'قاعدة البيانات مش مربوطة بالمشروع (Storage → Upstash Redis)' });
  const b = typeof req.body === 'string' ? JSON.parse(req.body || '{}') : (req.body || {});
  const bad = (m, c = 400) => res.status(c).json({ error: m });
  const me = verify(b.token);
  try {
    const a = b.action, user = String(b.user || '').trim(), key = user.toLowerCase();
    const mk = () => {
      if (!/^[A-Za-z0-9_]{3,20}$/.test(user)) return 'اسم المستخدم: 3-20 حرف/رقم إنجليزي أو _';
      if (String(b.pass || '').length < 4) return 'كلمة السر 4 خانات على الأقل';
      return null;
    };
    if (a === 'signup' || a === 'create') {
      if (a === 'create' && !(me && me.role === 'admin')) return bad('مش مسموح', 403);
      const e = mk(); if (e) return bad(e);
      if (process.env.ADMIN_USER && key === String(process.env.ADMIN_USER).toLowerCase()) return bad('اسم المستخدم موجود بالفعل');
      const salt = crypto.randomBytes(16).toString('hex');
      const rec = { user, name: String(b.name || user).slice(0, 20), role: 'player', salt, hash: hash(String(b.pass), salt) };
      if (!(await rc('HSETNX', H, key, JSON.stringify(rec)))) return bad('اسم المستخدم موجود بالفعل');
      const u = { user, name: rec.name, role: 'player' };
