// Walkie-Talkie backend (Cloudflare Worker + D1)
// No deletion endpoints by design: data is kept forever.

const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET,POST,OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type,X-Token',
};

function j(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', ...CORS },
  });
}

function now() { return Date.now(); }

async function auth(req, env) {
  const url = new URL(req.url);
  const token = req.headers.get('X-Token') || url.searchParams.get('token') || '';
  if (!token) return null;
  const row = await env.DB.prepare('SELECT * FROM users WHERE token = ?').bind(token).first();
  return row || null;
}

async function readJson(req) {
  try { return await req.json(); } catch (e) { return {}; }
}

function normPhone(p) {
  if (!p) return '';
  let s = String(p).replace(/[^0-9+]/g, '');
  if (s.startsWith('00')) s = '+' + s.slice(2);
  if (!s.startsWith('+')) s = '+' + s;
  return s;
}


// ---- live audio relay: one Durable Object per call room ----
export class Room {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.socks = [];
    this.floor = null; // who holds the talk floor
  }

  broadcast(obj, except) {
    const msg = JSON.stringify(obj);
    for (const s of this.socks) {
      if (s === except) continue;
      try { s.ws.send(msg); } catch (e) {}
    }
  }

  async fetch(req) {
    const url = new URL(req.url);
    if (url.pathname.endsWith('/notify')) {
      this.broadcast({ t: 'notify' });
      return new Response('ok');
    }
    if (url.pathname.endsWith('/close')) {
      for (const s of this.socks) { try { s.ws.close(1000, 'call ended'); } catch (e) {} }
      this.socks = [];
      this.floor = null;
      return new Response('closed');
    }
    if (req.headers.get('Upgrade') !== 'websocket') {
      return new Response(JSON.stringify({ ok: true, peers: this.socks.length, floor: this.floor }), { headers: { 'Content-Type': 'application/json' } });
    }
    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];
    server.accept();
    const me = { ws: server, who: url.searchParams.get('who') || '' };
    this.socks.push(me);
    this.broadcast({ t: 'peer-joined', who: me.who, peers: this.socks.length }, me);
    try { server.send(JSON.stringify({ t: 'hello', peers: this.socks.length, floor: this.floor })); } catch (e) {}
    // someone joins while the other side is already talking: let them listen right away
    if (this.floor !== null && this.floor !== me.who) {
      try { server.send(JSON.stringify({ t: 'peer-talking', who: this.floor })); } catch (e) {}
    }

    server.addEventListener('message', (ev) => {
      const data = ev.data;
      if (typeof data === 'string') {
        let msg = null;
        try { msg = JSON.parse(data); } catch (e) {}
        if (msg && msg.t === 'floor') {
          if (this.floor === null || this.floor === me.who) {
            this.floor = me.who;
            try { server.send(JSON.stringify({ t: 'granted', who: me.who })); } catch (e) {}
            this.broadcast({ t: 'peer-talking', who: me.who }, me);
          } else {
            try { server.send(JSON.stringify({ t: 'busy', owner: this.floor })); } catch (e) {}
          }
          return;
        }
        if (msg && msg.t === 'ping') {
          try { server.send(JSON.stringify({ t: 'pong' })); } catch (e) {}
          return;
        }
        if (msg && msg.t === 'release') {
          if (this.floor === me.who) {
            this.floor = null;
            this.broadcast({ t: 'floor-free', who: me.who });
          }
          return;
        }
        this.broadcast({ t: 'control', who: me.who, data: data }, me);
        return;
      }
      // binary audio: only the floor holder may transmit
      if (this.floor !== null && this.floor !== me.who) return;
      for (const s of this.socks) {
        if (s === me) continue;
        try { s.ws.send(data); } catch (e) {}
      }
    });

    const drop = () => {
      this.socks = this.socks.filter((x) => x !== me);
      if (this.floor === me.who) {
        this.floor = null;
        this.broadcast({ t: 'floor-free', who: me.who });
      }
      this.broadcast({ t: 'peer-left', who: me.who, peers: this.socks.length });
    };
    server.addEventListener('close', drop);
    server.addEventListener('error', drop);
    return new Response(null, { status: 101, webSocket: client });
  }
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, '') || '/';
    if (req.method === 'OPTIONS') return new Response(null, { headers: CORS });

    try {
      if (path === '/ping') return j({ ok: true, t: now() });

      // ---- live audio relay ----
      if (path === '/live' || path === '/live/close') {
        const room = url.searchParams.get('room') || '';
        if (!room) return j({ error: 'no room' }, 400);
        const id = env.ROOM.idFromName(room);
        const stub = env.ROOM.get(id);
        return stub.fetch(req);
      }

      // ---- register / login by phone number ----
      if (path === '/register' && req.method === 'POST') {
        const body = await readJson(req);
        const phone = normPhone(body.phone);
        const name = String(body.name || '').trim().slice(0, 60);
        if (phone.length < 8) return j({ error: 'رقم غير صحيح' }, 400);
        if (!name) return j({ error: 'الاسم مطلوب' }, 400);
        let row = await env.DB.prepare('SELECT * FROM users WHERE phone = ?').bind(phone).first();
        const token = crypto.randomUUID().replace(/-/g, '') + crypto.randomUUID().replace(/-/g, '');
        if (row) {
          await env.DB.prepare('UPDATE users SET name = ?, token = ?, last_seen = ? WHERE phone = ?')
            .bind(name, token, now(), phone).run();
        } else {
          await env.DB.prepare('INSERT INTO users (phone, name, token, last_seen) VALUES (?,?,?,?)')
            .bind(phone, name, token, now()).run();
        }
        return j({ ok: true, phone, name, token });
      }

      // ---- who am I ----
      if (path === '/me') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        await env.DB.prepare('UPDATE users SET last_seen = ? WHERE phone = ?').bind(now(), u.phone).run();
        return j({ ok: true, phone: u.phone, name: u.name });
      }

      // ---- lookup a number before adding it ----
      if (path === '/lookup') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const phone = normPhone(url.searchParams.get('phone'));
        const row = await env.DB.prepare('SELECT phone, name, last_seen FROM users WHERE phone = ?').bind(phone).first();
        return j({ ok: true, found: !!row, user: row || null });
      }

      // ---- contacts ----
      if (path === '/contact' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const body = await readJson(req);
        const phone = normPhone(body.phone);
        const name = String(body.name || '').trim().slice(0, 60) || phone;
        if (phone === u.phone) return j({ error: 'نفس الرقم' }, 400);
        await env.DB.prepare('INSERT INTO contacts (owner, peer, name, created) VALUES (?,?,?,?) ON CONFLICT(owner, peer) DO UPDATE SET name = excluded.name')
          .bind(u.phone, phone, name, now()).run();
        return j({ ok: true, phone, name });
      }

      if (path === '/contacts') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const res = await env.DB.prepare(
          'SELECT c.peer AS phone, c.name AS name, u.name AS userName, u.last_seen AS lastSeen FROM contacts c LEFT JOIN users u ON u.phone = c.peer WHERE c.owner = ? ORDER BY c.created ASC'
        ).bind(u.phone).all();
        return j({ ok: true, contacts: res.results || [] });
      }

      // ---- send a message (voice / text / request / note) ----
      if (path === '/send' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const b = await readJson(req);
        const to = normPhone(b.to);
        const kind = String(b.kind || 'text');
        if (!to) return j({ error: 'مفيش مرسل له' }, 400);
        const created = now();
        const r = await env.DB.prepare(
          'INSERT INTO messages (from_phone, from_name, to_phone, kind, body, audio_id, dur, created, acked) VALUES (?,?,?,?,?,?,?,?,0)'
        ).bind(u.phone, u.name, to, kind, String(b.text || ''), b.audioId || null, Number(b.dur || 0), created).run();
        const id = r.meta && r.meta.last_row_id;
        try {
          const stub = env.ROOM.get(env.ROOM.idFromName('u' + to));
          await stub.fetch(new Request('https://room/notify'));
        } catch (e) {}
        return j({ ok: true, id, created });
      }

      // ---- inbox: messages sent to me ----
      if (path === '/inbox') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const since = Number(url.searchParams.get('since') || 0);
        const res = await env.DB.prepare(
          'SELECT id, from_phone AS sender, from_name AS senderName, kind, body AS text, audio_id AS audioId, dur, created, done, done_at AS doneAt, done_by AS doneBy, (SELECT chunks FROM audio WHERE audio.id = messages.audio_id) AS audioChunks FROM messages WHERE to_phone = ? AND id > ? ORDER BY id ASC LIMIT 200'
        ).bind(u.phone, since).all();
        const list = res.results || [];
        const lastId = list.length ? list[list.length - 1].id : since;
        return j({ ok: true, messages: list, lastId });
      }

      // ---- acknowledge receipt (stops the sender's retry queue) ----
      if (path === '/ack' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const b = await readJson(req);
        const ids = Array.isArray(b.ids) ? b.ids.map(Number).filter(n => n > 0) : [];
        for (const id of ids) {
          await env.DB.prepare('UPDATE messages SET acked = 1 WHERE id = ? AND to_phone = ?').bind(id, u.phone).run();
        }
        return j({ ok: true, acked: ids.length });
      }

      // ---- delivery state of my outgoing messages (for the retry queue) ----
      if (path === '/state') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const ids = (url.searchParams.get('ids') || '').split(',').map(Number).filter(n => n > 0);
        if (!ids.length) return j({ ok: true, states: [] });
        const q = 'SELECT id, acked FROM messages WHERE from_phone = ? AND id IN (' + ids.map(() => '?').join(',') + ')';
        const res = await env.DB.prepare(q).bind(u.phone, ...ids).all();
        return j({ ok: true, states: res.results || [] });
      }

      // ---- full thread history with one contact ----
      if (path === '/thread') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const peer = normPhone(url.searchParams.get('peer'));
        const res = await env.DB.prepare(
          'SELECT id, from_phone AS sender, from_name AS senderName, to_phone AS recipient, kind, body AS text, audio_id AS audioId, dur, created, done, done_at AS doneAt, done_by AS doneBy FROM messages WHERE (from_phone = ? AND to_phone = ?) OR (from_phone = ? AND to_phone = ?) ORDER BY id ASC LIMIT 500'
        ).bind(u.phone, peer, peer, u.phone).all();
        return j({ ok: true, messages: res.results || [] });
      }

      // ---- mark a request done (either side may mark; the log says who) ----
      if (path === '/done' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const b = await readJson(req);
        const id = Number(b.id || 0);
        const done = Number(b.done ? 1 : 0);
        if (!id) return j({ error: 'missing id' }, 400);
        const row = await env.DB.prepare('SELECT from_phone, to_phone, kind FROM messages WHERE id = ?').bind(id).first();
        if (!row) return j({ error: 'not found' }, 404);
        if (row.from_phone !== u.phone && row.to_phone !== u.phone) return j({ error: 'forbidden' }, 403);
        const at = done ? now() : 0;
        await env.DB.prepare('UPDATE messages SET done = ?, done_at = ?, done_by = ? WHERE id = ?')
          .bind(done, at, done ? u.phone : null, id).run();
        return j({ ok: true, id, done, doneAt: at, doneBy: done ? u.phone : null });
      }

      // ---- every request that involves me, both directions ----
      if (path === '/requests') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const res = await env.DB.prepare(
          "SELECT id, from_phone AS sender, from_name AS senderName, to_phone AS recipient, body AS text, created, done, done_at AS doneAt, done_by AS doneBy FROM messages WHERE kind = 'request' AND (from_phone = ? OR to_phone = ?) ORDER BY id DESC LIMIT 500"
        ).bind(u.phone, u.phone).all();
        return j({ ok: true, requests: res.results || [] });
      }

      // ---- audio upload (chunked) ----
      if (path === '/audio' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const id = url.searchParams.get('id') || '';
        const idx = Number(url.searchParams.get('idx') || 0);
        const chunks = Number(url.searchParams.get('chunks') || 1);
        if (!id) return j({ error: 'missing id' }, 400);
        const buf = await req.arrayBuffer();
        if (!buf || buf.byteLength === 0) return j({ error: 'empty' }, 400);
        if (buf.byteLength > 700000) return j({ error: 'chunk too big' }, 413);
        const u8 = new Uint8Array(buf);
        let bin = '';
        for (let off = 0; off < u8.length; off += 8192) {
          bin += String.fromCharCode.apply(null, u8.subarray(off, Math.min(off + 8192, u8.length)));
        }
        const b64 = btoa(bin);
        await env.DB.prepare('INSERT OR REPLACE INTO audio_chunks (audio_id, idx, data) VALUES (?,?,?)')
          .bind(id, idx, b64).run();
        if (idx === 0) {
          await env.DB.prepare('INSERT OR REPLACE INTO audio (id, chunks, created, owner) VALUES (?,?,?,?)')
            .bind(id, chunks, now(), u.phone).run();
        }
        return j({ ok: true, id, idx });
      }

      if (path.startsWith('/audio/') && req.method === 'GET') {
        const id = path.slice('/audio/'.length);
        const idx = Number(url.searchParams.get('idx') || 0);
        const row = await env.DB.prepare('SELECT data FROM audio_chunks WHERE audio_id = ? AND idx = ?').bind(id, idx).first();
        if (!row) return new Response('not found', { status: 404, headers: CORS });
        let bytes;
        const d = row.data;
        if (typeof d === 'string') {
          if (d.indexOf(',') >= 0) {
            const parts = d.split(',');
            bytes = new Uint8Array(parts.length);
            for (let i = 0; i < parts.length; i++) bytes[i] = Number(parts[i]) & 255;
          } else {
            const bin = atob(d);
            bytes = new Uint8Array(bin.length);
            for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
          }
        } else if (d instanceof ArrayBuffer) {
          bytes = new Uint8Array(d);
        } else if (Array.isArray(d)) {
          bytes = new Uint8Array(d);
        } else {
          bytes = new Uint8Array(0);
        }
        return new Response(bytes, { headers: { 'Content-Type': 'application/octet-stream', ...CORS } });
      }

      if (path.startsWith('/audio-info/')) {
        const id = path.slice('/audio-info/'.length);
        const row = await env.DB.prepare('SELECT chunks, created FROM audio WHERE id = ?').bind(id).first();
        if (!row) return j({ error: 'not found' }, 404);
        return j({ ok: true, chunks: row.chunks, created: row.created });
      }

      // ---- calls (ring / answer). Live audio relay is added in the next build. ----
      if (path === '/call/ring' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const b = await readJson(req);
        const to = normPhone(b.to);
        const id = crypto.randomUUID();
        await env.DB.prepare('INSERT INTO calls (id, from_phone, from_name, to_phone, state, created) VALUES (?,?,?,?,?,?)')
          .bind(id, u.phone, u.name, to, 'ringing', now()).run();
        return j({ ok: true, callId: id });
      }

      if (path === '/call/poll') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const since = Number(url.searchParams.get('since') || 0);
        const res = await env.DB.prepare(
          'SELECT id, from_phone AS sender, from_name AS senderName, state, created FROM calls WHERE to_phone = ? AND created > ? ORDER BY created ASC LIMIT 20'
        ).bind(u.phone, since).all();
        return j({ ok: true, calls: res.results || [] });
      }

      if (path === '/call/answer' && req.method === 'POST') {
        const u = await auth(req, env);
        if (!u) return j({ error: 'unauthorized' }, 401);
        const b = await readJson(req);
        await env.DB.prepare('UPDATE calls SET state = ? WHERE id = ? AND to_phone = ?')
          .bind(String(b.state || 'answered'), String(b.callId || ''), u.phone).run();
        return j({ ok: true });
      }

      return j({ error: 'not found', path }, 404);
    } catch (e) {
      return j({ error: String(e && e.message ? e.message : e) }, 500);
    }
  },
};
