// Fof TV for Mac – web relay: lets the Fof TV website play everything the Mac plays.
//
// Browsers refuse plain-http streams on an https page, cannot read IPTV/addon streams that send no CORS headers, and
// cannot play .mkv/.avi files or Dolby/DTS sound. The Mac app runs a small server on 127.0.0.1 that
//   /s    passes a stream through (with CORS) and rewrites HLS playlists so every segment also comes through here,
//   /mkv  remuxes a file to fragmented MP4 with ffmpeg (video copied, sound to AAC) from a start second,
//   /probe reports a file's length, so the website can show a normal timeline for /mkv,
//   /ping says the relay is up.
// A free Cloudflare quick tunnel (bundled cloudflared, no account) gives it a public https address. The address and a
// random key are handed to the page, which saves them in the household's account settings; the website reads them
// from there. Every request needs the key. Only public internet hosts are fetched (never the home network).
'use strict';
const http = require('http');
const https = require('https');
const dns = require('dns').promises;
const net = require('net');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { spawn } = require('child_process');

const UA = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130 Safari/537.36';
const MAX_REMUX = 4;          // the IPTV login allows 4 streams; addon files are never more than that at once either
const ALLOW_LOCAL = process.env.FOF_RELAY_ALLOW_LOCAL === '1';   // tests only

let server = null, port = 0, key = '', publicUrl = '', tunnel = null, tunnelTries = 0, dataDir = '', binDir = '';
const remuxes = new Set();
let active = 0, onBusy = () => {};

// ------------------------------------------------------------------ helpers
function bin(name) {
  const cands = [
    binDir && path.join(binDir, name),
    process.resourcesPath && path.join(process.resourcesPath, 'bin', name),
    path.join(__dirname, 'bin', process.arch, name),
    '/opt/homebrew/bin/' + name, '/usr/local/bin/' + name, '/usr/bin/' + name
  ].filter(Boolean);
  return cands.find(p => { try { fs.accessSync(p, fs.constants.X_OK); return true; } catch (e) { return false; } }) || null;
}
function privateIp(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number);
    return a === 10 || a === 127 || a === 0 || (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) || (a === 100 && b >= 64 && b <= 127) || a >= 224;
  }
  const v = ip.toLowerCase();
  if (v.startsWith('::ffff:')) return privateIp(v.slice(7));
  return v === '::1' || v === '::' || v.startsWith('fc') || v.startsWith('fd') || v.startsWith('fe8') || v.startsWith('fe9') || v.startsWith('fea') || v.startsWith('feb');
}
async function publicTarget(raw) {
  let u; try { u = new URL(raw); } catch (e) { return null; }
  if (!['http:', 'https:'].includes(u.protocol)) return null;
  if (ALLOW_LOCAL) return u;
  const host = u.hostname.replace(/^\[|\]$/g, '');
  if (/^localhost$|\.local$|\.internal$/i.test(host)) return null;
  const ips = net.isIP(host) ? [host] : (await dns.lookup(host, { all: true }).catch(() => [])).map(a => a.address);
  if (!ips.length || ips.some(privateIp)) return null;
  return u;
}
function keyOk(k) {
  const a = Buffer.from(String(k || '')), b = Buffer.from(key);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}
function cors(res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Range');
  res.setHeader('Access-Control-Expose-Headers', 'Content-Length, Content-Range, Accept-Ranges, Content-Type');
  res.setHeader('Cache-Control', 'no-store');
}
function send(res, code, body, type) {
  if (res.headersSent) { res.end(); return; }
  res.writeHead(code, { 'Content-Type': type || 'application/json' }); res.end(typeof body === 'string' ? body : JSON.stringify(body));
}
// GET with manual redirects; every hop is checked again (a public host must not bounce us into the home network)
async function upstream(raw, headers, hops = 0) {
  const u = await publicTarget(raw);
  if (!u) throw Object.assign(new Error('blocked'), { code: 403 });
  return new Promise((resolve, reject) => {
    const req = (u.protocol === 'https:' ? https : http).get(u, { headers: Object.assign({ 'User-Agent': UA, Accept: '*/*' }, headers), timeout: 20000 }, r => {
      if ([301, 302, 303, 307, 308].includes(r.statusCode) && r.headers.location && hops < 6) {
        r.resume(); resolve(upstream(new URL(r.headers.location, u).href, headers, hops + 1)); return;
      }
      r.finalUrl = u.href; resolve(r);
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}
const relPath = (route, u, extra) => `/${route}?k=${encodeURIComponent(key)}&u=${encodeURIComponent(u)}${extra || ''}`;
function rewritePlaylist(text, base) {
  const abs = s => { try { return new URL(s.trim(), base).href; } catch (e) { return s; } };
  return text.split(/\r?\n/).map(line => {
    const t = line.trim();
    if (!t) return line;
    if (t.startsWith('#')) return line.replace(/URI="([^"]+)"/g, (m, s) => `URI="${relPath('s', abs(s))}"`);
    return relPath('s', abs(t));
  }).join('\n');
}
function busy(delta) { active = Math.max(0, active + delta); try { onBusy(active > 0); } catch (e) {} }

// ------------------------------------------------------------------ routes
async function pass(req, res, q) {
  const headers = {}; if (req.headers.range) headers.Range = req.headers.range;
  let r; try { r = await upstream(q.get('u'), headers); } catch (e) { return send(res, e.code || 502, { err: String(e.message || e) }); }
  const ct = String(r.headers['content-type'] || '');
  const isList = /mpegurl/i.test(ct) || /\.m3u8?(\?|$)/i.test(new URL(r.finalUrl).pathname + new URL(r.finalUrl).search);
  if (isList && r.statusCode < 300) {
    const chunks = []; let size = 0;
    r.on('data', c => { size += c.length; if (size > 8e6) r.destroy(); else chunks.push(c); });
    r.on('end', () => {
      const text = Buffer.concat(chunks).toString('utf8');
      if (!/^\s*#EXTM3U/.test(text)) { res.writeHead(r.statusCode, { 'Content-Type': ct || 'application/octet-stream' }); return res.end(Buffer.concat(chunks)); }
      res.writeHead(200, { 'Content-Type': 'application/vnd.apple.mpegurl' }); res.end(rewritePlaylist(text, r.finalUrl));
    });
    r.on('error', () => res.destroy());
    return;
  }
  const out = { 'Content-Type': ct || 'application/octet-stream' };
  for (const h of ['content-length', 'content-range', 'accept-ranges', 'last-modified']) if (r.headers[h]) out[h] = r.headers[h];
  res.writeHead(r.statusCode, out);
  busy(1); let done = false; const end = () => { if (!done) { done = true; busy(-1); } };
  r.pipe(res); res.on('close', () => { r.destroy(); end(); }); r.on('end', end); r.on('error', () => { res.destroy(); end(); });
}

function probe(url) {
  return new Promise(resolve => {
    const ff = bin('ffmpeg'); if (!ff) return resolve({ err: 'ffmpeg missing' });
    const p = spawn(ff, ['-hide_banner', '-user_agent', UA, '-i', url], { stdio: ['ignore', 'ignore', 'pipe'] });
    let err = ''; const t = setTimeout(() => p.kill('SIGKILL'), 15000);
    p.stderr.on('data', d => { err += d; if (err.length > 200000) p.kill('SIGKILL'); });
    p.on('close', () => {
      clearTimeout(t);
      const m = /Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)/.exec(err);
      const v = (/Stream #\S+?: Video: (\w+)/.exec(err) || [])[1] || '';
      const a = (/Stream #\S+?: Audio: ([\w-]+)/.exec(err) || [])[1] || '';
      resolve(m ? { dur: (+m[1]) * 3600 + (+m[2]) * 60 + parseFloat(m[3]), v, a } : { err: 'unreadable' });
    });
  });
}
const probes = new Map();   // url -> promise (the page asks once per start, the remux asks again)
function probeOnce(url) {
  if (!probes.has(url)) { probes.set(url, probe(url)); setTimeout(() => probes.delete(url), 10 * 60 * 1000); }
  return probes.get(url);
}

async function remux(req, res, q) {
  const u = await publicTarget(q.get('u')); if (!u) return send(res, 403, { err: 'blocked' });
  const ff = bin('ffmpeg'); if (!ff) return send(res, 501, { err: 'ffmpeg missing' });
  if (remuxes.size >= MAX_REMUX) return send(res, 429, { err: 'busy' });
  const info = await probeOnce(u.href);
  const t = Math.max(0, Math.min(+q.get('t') || 0, (info.dur || 1e9) - 5));
  const copyV = /^(h264|hevc)$/.test(info.v || 'h264');
  const copyA = /^aac$/.test(info.a || '');
  const args = ['-hide_banner', '-loglevel', 'error', '-user_agent', UA, '-reconnect', '1', '-reconnect_streamed', '1', '-reconnect_delay_max', '5',
    ...(t > 0 ? ['-ss', String(t)] : []), '-i', u.href,
    '-map', '0:v:0', '-map', '0:a:0?', '-sn', '-dn',
    ...(copyV ? ['-c:v', 'copy'] : ['-c:v', 'libx264', '-preset', 'veryfast', '-crf', '21']),
    ...(info.v === 'hevc' ? ['-tag:v', 'hvc1'] : []),
    ...(copyA ? ['-c:a', 'copy'] : ['-c:a', 'aac', '-b:a', '192k', '-ac', '2']),
    '-f', 'mp4', '-movflags', 'frag_keyframe+empty_moov+default_base_moof', '-frag_duration', '2000000', 'pipe:1'];
  const p = spawn(ff, args, { stdio: ['ignore', 'pipe', 'ignore'] });
  remuxes.add(p); busy(1);
  res.writeHead(200, { 'Content-Type': 'video/mp4' });
  p.stdout.pipe(res);
  const stop = () => { if (remuxes.delete(p)) { busy(-1); try { p.kill('SIGKILL'); } catch (e) {} } };
  res.on('close', stop); p.on('close', () => { stop(); res.end(); });
}

async function handle(req, res) {
  cors(res);
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }
  const url = new URL(req.url, 'http://relay');
  const q = url.searchParams;
  if (!keyOk(q.get('k'))) return send(res, 401, { err: 'key' });
  if (req.method !== 'GET' && req.method !== 'HEAD') return send(res, 405, { err: 'method' });
  try {
    if (url.pathname === '/ping') return send(res, 200, { ok: true, ffmpeg: !!bin('ffmpeg'), streams: active });
    if (url.pathname === '/s') return await pass(req, res, q);
    if (url.pathname === '/probe') { const u = await publicTarget(q.get('u')); if (!u) return send(res, 403, { err: 'blocked' }); return send(res, 200, await probeOnce(u.href)); }
    if (url.pathname === '/mkv') return await remux(req, res, q);
    send(res, 404, { err: 'not found' });
  } catch (e) { send(res, 500, { err: String(e.message || e).slice(0, 200) }); }
}

// ------------------------------------------------------------------ tunnel
function startTunnel() {
  const cf = bin('cloudflared'); if (!cf || tunnel) return;
  const p = tunnel = spawn(cf, ['tunnel', '--no-autoupdate', '--url', 'http://127.0.0.1:' + port], { stdio: ['ignore', 'pipe', 'pipe'] });
  const read = d => { const m = /https:\/\/[a-z0-9-]+\.trycloudflare\.com/.exec(String(d)); if (m && m[0] !== publicUrl) { publicUrl = m[0]; tunnelTries = 0; } };
  p.stdout.on('data', read); p.stderr.on('data', read);
  p.on('close', () => {
    if (tunnel === p) { tunnel = null; publicUrl = ''; }
    if (server) setTimeout(startTunnel, Math.min(5 * 60000, 5000 * Math.pow(2, tunnelTries++)));
  });
}

// ------------------------------------------------------------------ public
function start(opts = {}) {
  if (server) return Promise.resolve(info());
  dataDir = opts.dataDir || dataDir; binDir = opts.binDir || ''; onBusy = opts.onBusy || onBusy;
  const file = dataDir && path.join(dataDir, 'relay.json');
  let saved = {}; try { saved = JSON.parse(fs.readFileSync(file, 'utf8')); } catch (e) {}
  key = /^[a-f0-9]{48}$/.test(saved.key || '') ? saved.key : crypto.randomBytes(24).toString('hex');
  return new Promise(resolve => {
    const s = http.createServer((req, res) => { handle(req, res).catch(() => { try { res.destroy(); } catch (e) {} }); });
    let retried = !saved.port;   // last time's port is reused (fewer address changes); taken -> any free port
    s.on('error', () => { if (!retried) { retried = true; s.listen(0, '127.0.0.1'); } else resolve(info()); });
    s.listen(saved.port || 0, '127.0.0.1');
    s.on('listening', () => {
      server = s; port = s.address().port;
      if (file) try { fs.writeFileSync(file, JSON.stringify({ key, port }), { mode: 0o600 }); } catch (e) {}
      if (opts.tunnel !== false) startTunnel();
      resolve(info());
    });
  });
}
function stop() {
  const s = server; server = null;
  if (tunnel) { try { tunnel.kill(); } catch (e) {} tunnel = null; }
  remuxes.forEach(p => { try { p.kill('SIGKILL'); } catch (e) {} }); remuxes.clear();
  if (s) s.close();
}
function info() { return { url: publicUrl, local: port ? 'http://127.0.0.1:' + port : '', key, ffmpeg: !!bin('ffmpeg'), tunnel: !!bin('cloudflared'), streams: active }; }

module.exports = { start, stop, info, busy: () => active > 0, _test: { rewritePlaylist, privateIp, setKey: k => { key = k; } } };
