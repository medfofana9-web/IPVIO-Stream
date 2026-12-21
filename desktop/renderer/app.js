// Fof TV for Mac – the TV app's account, profiles, catalog, addons, playlist and player in a desktop window.
'use strict';

// ------------------------------------------------------------------ account service (same as the TV app)
const SB = 'https://msooylkizqvdrgxrdjww.supabase.co';
const ANON = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im1zb295bGtpenF2ZHJneHJkand3Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTQ3MTAzMTksImV4cCI6MjExMDI4NjMxOX0.PBF00osXJngq78z74Q2jVKFkc5yvJ41z9d7E0jJjryo';
const CM = 'https://v3-cinemeta.strem.io';
// The iPhone app runs these same screens in a native iOS shell (mobile/, Capacitor). There the shell fetches IPTV and
// addon data natively (no CORS or http limits) and the native video player (AVPlayer) plays HLS and mp4, with AirPlay.
let GUEST = null;   // set when someone enters with the guest passcode (see startGuest)
// Website: keep Chrome's install offer for the Guest screen ("Install FOF TV" puts it on the phone like an app)
let installOffer = null;
window.addEventListener('beforeinstallprompt', e => { e.preventDefault(); installOffer = e; const b = document.getElementById('ginst'); if (b) b.hidden = false; });
const NATIVE = !!(window.Capacitor && window.Capacitor.isNativePlatform && window.Capacitor.isNativePlatform());
if (NATIVE) { window.Hls = undefined; window.mpegts = undefined; }   // their segment loaders would bypass the native fetch
const VERSION = (window.fof && window.fof.version) || window.FOF_IOS_VERSION || '0.1';
// Web relay: on the website, plain-http IPTV, CORS-less streams and .mkv files go through the household's Mac app
// (desktop/relay.js). The Mac saves its address and key in the account settings (web_relay); the website finds it there.
const relay = { on: false, url: '', key: '', ffmpeg: false, checked: 0 };
const relayLink = (route, u, extra) => relay.url + '/' + route + '?k=' + encodeURIComponent(relay.key) + '&u=' + encodeURIComponent(u) + (extra || '');
if (!window.fof && !NATIVE) {
  const fetch0 = window.fetch.bind(window);
  window.fetch = (input, init) => {
    const u = typeof input === 'string' ? input : input && input.url;
    if (relay.on && /^http:\/\//i.test(u || '')) return fetch0(relayLink('s', u), Object.assign({}, init, { credentials: 'omit', referrerPolicy: 'no-referrer' }));
    return fetch0(input, init);
  };
}

const $ = (s, el = document) => el.querySelector(s);
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const store = {
  get(k, d) { try { const v = localStorage.getItem('fof.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('fof.' + k, JSON.stringify(v)); } catch (e) {} },
  del(k) { localStorage.removeItem('fof.' + k); }
};
function toast(msg, ms = 3500) { const t = $('#toast'); t.textContent = msg; t.classList.remove('hidden'); clearTimeout(toast.h); toast.h = setTimeout(() => t.classList.add('hidden'), ms); }

let session = store.get('session', null), sessionEpoch=0;
let sessionReady=false, vaultAvailable=false, vaultTail=Promise.resolve();
function sessionVault(op,value) {
  if(window.fof && typeof window.fof.vault==='function')return window.fof.vault(op,value);
  const native=NATIVE && window.Capacitor.Plugins && window.Capacitor.Plugins.FofNative;
  if(native && typeof native.sessionVault==='function')return native.sessionVault({op,value});
  return Promise.resolve({ok:false});
}
function persistSession(value) {
  const epoch=sessionEpoch;
  const work=async()=>{
    if(epoch!==sessionEpoch)return;
    try{const r=await sessionVault(value?'write':'clear',value?JSON.stringify(value):undefined);
      if(epoch!==sessionEpoch)return;
      if(r&&r.ok){vaultAvailable=true;store.del('session');return;}
    }catch(e){}
    // Older shells still work; once migrated, never downgrade the credential store to plaintext.
    if(value&&!vaultAvailable)store.set('session',value);
    else if(!value)store.del('session');
    else toast('Could not save sign-in securely on this device.');
  };
  vaultTail=vaultTail.then(work,work);return vaultTail;
}
async function restoreSession(){
  if(sessionReady)return;sessionReady=true;
  try{const r=await sessionVault('read');if(r&&r.ok){vaultAvailable=true;if(r.value){const parsed=JSON.parse(r.value);if(parsed.access&&parsed.refresh){session=parsed;store.del('session');return;}}if(session)await persistSession(session);}}catch(e){}
}

async function ownerIdentity(user) {
  if (!user?.id || !user.email_confirmed_at || !user.email) return false;
  const bytes = new TextEncoder().encode(user.email.trim().toLowerCase());
  const hash = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(hash), n => n.toString(16).padStart(2, '0')).join('') === 'bf4c92a18f28137597584034194d02a9fcdf63417a08b209fbf03aced64e79f3';
}
async function auth(path, body) {
  const epoch=sessionEpoch;
  const r = await fetch(SB + path, { method: 'POST', headers: { apikey: ANON, 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error_description || j.msg || j.message || ('Sign-in failed (' + r.status + ')'));
  if(epoch!==sessionEpoch)throw Error('Signed out');
  if (!await ownerIdentity(j.user)) { await forgetLogin(); throw Error('This email is not the owner. Tap Guest and use the passcode.'); }
  if(epoch!==sessionEpoch)throw Error('Signed out');
  session = { access: j.access_token, refresh: j.refresh_token, exp: Date.now() + (j.expires_in || 3600) * 1000, email: (j.user && j.user.email) || (session && session.email) };
  await persistSession(session);
  return session;
}
let refreshFlight = null;
async function token() {
  if (!session) throw new Error('signed out');
  if (Date.now() > session.exp - 60000) {
    if (!refreshFlight) refreshFlight = auth('/auth/v1/token?grant_type=refresh_token', { refresh_token: session.refresh }).finally(() => { refreshFlight = null; });
    await refreshFlight;
  }
  return session.access;
}
async function sb(path, opts = {}) {
  if (GUEST) throw new Error('guest');   // guests never read or write account data
  const t = await token();
  const r = await fetch(SB + path, {
    method: opts.method || 'GET',
    headers: Object.assign({ apikey: ANON, Authorization: 'Bearer ' + t, 'Content-Type': 'application/json' }, opts.headers || {}),
    body: opts.body ? JSON.stringify(opts.body) : undefined
  });
  if (r.status === 401) { signOut(); throw new Error('signed out'); }
  const txt = await r.text();
  if (!r.ok) throw new Error('HTTP ' + r.status + ' ' + txt.slice(0, 120));
  return txt ? JSON.parse(txt) : null;
}
const rpc = (name, args = {}) => sb('/rest/v1/rpc/' + name, { method: 'POST', body: args });
async function forgetLogin() { sessionEpoch++; session = null; store.del('session'); store.del('profile'); await persistSession(null); }
async function signOut() { store.del('guest'); store.del('castTV'); await forgetLogin(); location.reload(); }

function deviceId() {
  let id = store.get('device', null);
  if (!id) { id = crypto.randomUUID(); store.set('device', id); }
  return id;
}

// ------------------------------------------------------------------ account data: profiles, secrets, Continue Watching
const acct = { profiles: [], pins: {}, addons: [], playlist: '', profile: null, watch: [] };

async function loadAccount() {
  await rpc('fof_register_device', { p_id: deviceId(), p_name: NATIVE ? 'iPhone' : WEB ? 'Phone' : 'Mac', p_kind: NATIVE ? 'iPhone app' : WEB ? 'Web app' : 'Mac app', p_version: VERSION }).catch(() => {});
  acct.profiles = await sb('/rest/v1/fof_profiles?select=id,slot,name,avatar,photo&deleted=eq.false&order=slot');
  const ps = await rpc('fof_pin_status').catch(() => []);
  acct.pins = {}; (ps || []).forEach(p => acct.pins[p.profile_id] = p);
  const sec = await rpc('fof_secrets_get').catch(() => []);
  (sec || []).forEach(s => {
    if (s.name === 'addons') { try { acct.addons = JSON.parse(s.value || '[]').filter(a => /^https?:/.test(a) && !retiredAddon(a)); } catch (e) {} }
    if (s.name === 'playlist') acct.playlist = s.value || '';
  });
  // Addon names come from their manifests: an addon's link need not contain its name (DragonStreams now lives on
  // strem01.nimrod.to, so "dragon" in the link no longer finds it). Remembered names are used at once, then refreshed.
  addonNames().catch(() => {});
  await findRelay();
  publishRelay().catch(() => {});
  // Your IPTV's movie and series list is loaded in the background, so the first Play does not wait for it
  setTimeout(() => providerIndex().catch(() => {}), 4000);
}

// Website: read the Mac's relay from the account and check that it answers (4 s at most)
async function findRelay() {
  if (window.fof || NATIVE) return;
  relay.checked = Date.now();
  try {
    const rows = await sb('/rest/v1/fof_account_config?select=settings');
    const r = rows && rows[0] && rows[0].settings && rows[0].settings.web_relay;
    if (!r || !/^https:\/\/[a-z0-9-]+\.trycloudflare\.com$/.test(r.url || '') || !/^[a-f0-9]{48}$/.test(r.key || '')) { relay.on = false; return; }
    const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), 4000);
    const p = await fetch(r.url + '/ping?k=' + r.key, { signal: ctl.signal, credentials: 'omit', referrerPolicy: 'no-referrer' }).then(x => x.json()).finally(() => clearTimeout(t));
    Object.assign(relay, { on: !!(p && p.ok), url: r.url, key: r.key, ffmpeg: !!(p && p.ffmpeg) });
  } catch (e) { relay.on = false; }
}
// Mac app: save the relay's current address and key in the account (when it changes, else every 30 minutes)
async function publishRelay() {
  if (!window.fof || !window.fof.relay || !session) return;
  const r = await window.fof.relay(); if (!r || !r.url || !r.key) return;
  const last = store.get('relayPub', null);
  if (last && last.url === r.url && last.key === r.key && Date.now() - last.at < 30 * 60000) return;
  const rows = await sb('/rest/v1/fof_account_config?select=settings');
  const web_relay = { url: r.url, key: r.key, at: Date.now() };
  const settings = Object.assign({}, (rows && rows[0] && rows[0].settings) || {}, { web_relay });
  await sb('/rest/v1/fof_account_config?on_conflict=account_id', { method: 'POST', body: { settings }, headers: { Prefer: 'resolution=merge-duplicates,return=minimal' } });
  store.set('relayPub', web_relay);
}
if (window.fof && window.fof.relay) setInterval(() => publishRelay().catch(() => {}), 60000);
// Website: a Mac that was off may be on now
document.addEventListener('visibilitychange', () => { if (!document.hidden && !relay.on && session && Date.now() - relay.checked > 60000) findRelay(); });
const iptvHere = () => !WEB || relay.on;

const addonBase = a => a.replace(/\/manifest\.json$/, '').replace(/\/$/, '');
async function addonNames() {
  const names = store.get('addonNames', {});
  await Promise.all(acct.addons.map(async a => {
    try {
      const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), 10000);
      const m = await (await fetch(addonBase(a) + '/manifest.json', { signal: ctl.signal, credentials: 'omit', referrerPolicy: 'no-referrer' })).json();
      clearTimeout(t);
      if (m && m.name) names[addonHost(a)] = String(m.name).slice(0, 60);  // keyed by host: the link itself holds the addon's key
    } catch (e) {}
  }));
  store.set('addonNames', names);
  acct.addons = acct.addons.filter(a => !retiredAddon(a));
}
// Match the failing VOD host, without filtering unrelated numbered servers.
const failedVodHost = /^(?:(?:https?|stremio):\/\/)?(?:[\w-]+\.)*st\.111477\.xyz\.?(?=[:/?#\s]|$)/i;
const cncVerse = /cnc[\s._-]*verse/i;
const RETIRED = /hd ?hub|pengu/i;
const retiredName = value => RETIRED.test(value) || cncVerse.test(value) || failedVodHost.test(String(value || '').trim());
const retiredAddon = a => retiredName(a) || retiredName(store.get('addonNames', {})[addonHost(a)]);
// DragonStreams, found by its link or by the name in its manifest
const addonHost = a => a.replace(/^https?:\/\//, '').split('/')[0].toLowerCase();
const isDragonAddon = a => /dragon/i.test(a) || /dragon/i.test(store.get('addonNames', {})[addonHost(a)] || '');

// The TV keeps each profile's data as Android preference files inside fof_profile_data ({files: {store: {key: ["s", "<json>"]}}}).
// The Mac reads Continue Watching and My List from it and writes back the same way the TV does: a change is saved only
// if nobody saved in between (otherwise it reads again and retries), and every add/remove carries an edit marker so the
// TV's merge keeps it.
const strOf = (files, store, key) => { const v = files && files[store] && files[store][key]; return v && v[0] === 's' ? v[1] : null; };
const setStr = (files, store, key, val) => { (files[store] = files[store] || {})[key] = ['s', val]; };
function readProfile(files) {
  acct.watch = []; acct.mylist = [];
  try { const w = strOf(files, 'ipvio_watch', 'e'); if (w) acct.watch = JSON.parse(w).map(o => ({ id: o.i, title: o.t, url: o.u, pos: o.p, dur: o.d, ts: o.ts, s: o.s || 0, e: o.e || 0, next: !!o.n })); } catch (e) {}
  acct.watch.sort((a, b) => (b.ts || 0) - (a.ts || 0));
  try { acct.mylist = (strOf(files, 'ipvio_lib', 'watch') || '').split('\n').filter(Boolean); } catch (e) {}
  // Synced with the TVs: pinned Sports channels and "Share what I'm watching"
  const pins = strOf(files, 'fof_sport', 'pins'); acct.sportPins = pins == null ? null : pins.split('\n').filter(Boolean);
  const sh = files && files.fof_share && files.fof_share.watching; acct.shareW = sh && sh[0] === 'b' ? !!sh[1] : null;
  acct.favTeams = (strOf(files, 'ipvio_sportfavs', 'k') || '').split('|').filter(Boolean);
  acct.searches = (strOf(files, 'fof_search', 'hist') || strOf(files, 'ipvio_settings', 'search_hist') || '').split('\n').filter(Boolean);
  acct.teamInfo = {}; (strOf(files, 'ipvio_sporthub', 't') || '').split('\n').forEach(l => { const x = l.split('\t'); if (x.length >= 6) acct.teamInfo[x[0]] = { name: x[1], short: x[2], logo: x[3], path: x[4], id: x[5] }; });
  try { acct.onboard = JSON.parse(strOf(files, 'fof_onboard', 'v') || 'null'); } catch (e) { acct.onboard = null; }
  acct.catItems = {}; try { JSON.parse(strOf(files, 'fof_catalog_items', 'a') || '[]').forEach(o => acct.catItems[o.i] = o); } catch (e) {}
}
async function loadWatch(pid) {
  if (GUEST) { try { const d = await guestData(); if (acct.profile && acct.profile.id === pid) readProfile(d.files || {}); } catch (e) {} return; }
  try {
    const rows = await sb('/rest/v1/fof_profile_data?select=data&profile_id=eq.' + pid);
    if (acct.profile && acct.profile.id === pid) readProfile(rows && rows[0] && rows[0].data && rows[0].data.files);
  } catch (e) { console.warn('profile data', e); }
}
async function saveProfile(mutate, pid = acct.profile && acct.profile.id) {
  if (!pid || !acct.profile || acct.profile.id !== pid) return false;
  if (GUEST) {
    const d = await guestData().catch(() => null); if (!d) return false;
    d.files = d.files || {}; mutate(d.files);
    const ok = await guestRpc('fof_guest_put', { p_token: GUEST.token, p_data: d }).catch(() => false);
    if (ok && acct.profile && acct.profile.id === pid) readProfile(d.files);
    return !!ok;
  }
  for (let tries = 0; tries < 4; tries++) {
    const rows = await sb('/rest/v1/fof_profile_data?select=data,updated_at&profile_id=eq.' + pid);
    if (!acct.profile || acct.profile.id !== pid) return false;
    if (!rows || !rows[0]) {
      // A new profile may not have been initialized by a TV yet. Insert only, never overwrite a concurrent creation.
      const data = { files: {} }; mutate(data.files);
      try {
        const created = await sb('/rest/v1/fof_profile_data?on_conflict=profile_id', { method: 'POST', body: { profile_id: pid, data }, headers: { Prefer: 'resolution=ignore-duplicates,return=representation' } });
        if (created && created.length) { if (acct.profile && acct.profile.id === pid) readProfile(data.files); return true; }
      } catch (e) { if (!acct.profile || acct.profile.id !== pid) return false; }
      continue;
    }
    const data = rows[0].data || {}; data.files = data.files || {};
    mutate(data.files);
    const out = await sb('/rest/v1/fof_profile_data?profile_id=eq.' + pid + '&updated_at=eq.' + encodeURIComponent(rows[0].updated_at),
      { method: 'PATCH', body: { data }, headers: { Prefer: 'return=representation' } });
    if (out && out.length) { if (acct.profile && acct.profile.id === pid) readProfile(data.files); return true; }
    await new Promise(r => setTimeout(r, 400 + tries * 300));  // someone saved first: read again
  }
  return false;
}
const editMark = (files, store, key, id, present, at = Date.now()) => {
  let e = {}; try { e = JSON.parse(strOf(files, store, key) || '{}'); } catch (x) {}
  if (e[id] && +e[id].t > at) return;
  e[id] = { p: present, t: at };
  const keys = Object.keys(e); if (keys.length > 2000) keys.sort((a, b) => e[a].t - e[b].t).slice(0, keys.length - 2000).forEach(k => delete e[k]);
  setStr(files, store, key, JSON.stringify(e));
};
function toggleMyList(id) {
  const on = !acct.mylist.includes(id);
  acct.mylist = on ? [id, ...acct.mylist] : acct.mylist.filter(x => x !== id);
  return saveProfile(files => {
    const l = (strOf(files, 'ipvio_lib', 'watch') || '').split('\n').filter(x => x && x !== id);
    if (on) l.unshift(id);
    setStr(files, 'ipvio_lib', 'watch', l.slice(0, 2000).join('\n'));
    editMark(files, 'ipvio_lib', 'watch_edits', id, on);
  }).then(ok => { if (!ok) toast('My List could not be saved to your account.'); return on; });
}
// Durable, profile-scoped resume outbox. No stream URLs or tokens are persisted in this queue.
let lastSave = 0, resumeFlight = false;
const resumeKey = pid => 'resumePending:' + pid;
function nextEpisode(videos, season, episode) {
  const eps = (videos || []).filter(v => +v.season > 0 && +v.episode > 0)
    .sort((a,b) => a.season-b.season || a.episode-b.episode);
  const i = eps.findIndex(v => +v.season === +season && +v.episode === +episode);
  return i < 0 ? undefined : eps[i+1] || null;
}
function applyResumeEdit(files, op) {
  let list = [], edits = {};
  try { list = JSON.parse(strOf(files, 'ipvio_watch', 'e') || '[]'); } catch (e) {}
  try { edits = JSON.parse(strOf(files, 'ipvio_watch', 'edits') || '{}'); } catch (e) {}
  const existing = list.find(x => x.i === op.id);
  if ((existing && +existing.ts > op.ts) || (edits[op.id] && +edits[op.id].t > op.ts)) return;
  list = list.filter(x => x.i !== op.id);
  if (op.entry) list.unshift(op.entry);
  list.sort((a,b) => (+b.ts || 0) - (+a.ts || 0));
  setStr(files, 'ipvio_watch', 'e', JSON.stringify(list.slice(0, 60)));
  editMark(files, 'ipvio_watch', 'edits', op.id, !!op.entry, op.ts);
}
function queueResume(pid, op) {
  const q = store.get(resumeKey(pid), []).filter(x => x.id !== op.id);
  q.unshift(op); store.set(resumeKey(pid), q.slice(0, 60));
}
async function flushResume() {
  const pid = acct.profile && acct.profile.id;
  if (!pid || resumeFlight || (!session && !GUEST) || navigator.onLine === false) return;
  resumeFlight = true;
  try {
    const pending = store.get(resumeKey(pid), []);
    for (const op of pending.slice().reverse()) {
      if (!acct.profile || acct.profile.id !== pid) break;
      if (op.completedSeries) {
        const meta = await metaOf('series', op.reqId);
        if (!meta || !Array.isArray(meta.videos)) continue; // Keep the completion until actual episode metadata is available.
        const nx = nextEpisode(meta.videos, op.entry.s, op.entry.e);
        if (nx === undefined) continue;
        op.entry = nx ? Object.assign({}, op.entry, { s: +nx.season, e: +nx.episode, t: op.name + ' S' + nx.season + 'E' + nx.episode, n: true, p: 0, u: '' }) : null;
      }
      const ok = await saveProfile(files => applyResumeEdit(files, op), pid);
      if (!ok) break;
      const left = store.get(resumeKey(pid), []).filter(x => x.id !== op.id || x.ts !== op.ts);
      store.set(resumeKey(pid), left);
    }
  } catch (e) { /* retained locally; retry on reconnect or foreground */ }
  finally { resumeFlight = false; }
}
window.addEventListener('online', flushResume);
document.addEventListener('visibilitychange', () => { if (!document.hidden) flushResume(); });
setInterval(flushResume, 20000);
function saveResume(force, posS, durS) {
  const it = cur, D = durS != null ? durS : pD(), P = posS != null ? posS : pT();
  const pid = acct.profile && acct.profile.id;
  if (!pid || !it || it.live || !it.req || !Number.isFinite(D) || !Number.isFinite(P) || D < 60) return;
  presenceBeat(it, P, D);
  const now = Date.now(); if (!force && now - lastSave < 30000) return; lastSave = now;
  const pos = Math.round(P * 1000), dur = Math.round(D * 1000);
  if (pos < 20000) return;
  const id = 'stremio:' + it.req.id, done = pos > dur * 0.93, series = it.req.type === 'series';
  const title = it.req.name + (series ? ' S' + it.req.season + 'E' + it.req.episode : '');
  const entry = done && !series ? null : { i: id, t: title, u: '', p: pos, d: dur, ts: now, s: it.req.season || 0, e: it.req.episode || 0, n: false };
  queueResume(pid, { id, ts: now, entry, completedSeries: done && series, reqId: it.req.id, name: it.req.name });
  flushResume();
}

const AV_COLORS = ['#E60023', '#2563EB', '#16A34A', '#D97706', '#7C3AED', '#DB2777', '#0891B2', '#65A30D'];
function avatarHtml(p, i) {
  const img = p.photo && p.photo.length > 50 ? (p.photo.startsWith('data:') ? p.photo : 'data:image/jpeg;base64,' + p.photo)
    : (p.avatar && /^https?:/.test(p.avatar) ? p.avatar : null);
  const bg = AV_COLORS[(p.slot != null ? p.slot : i) % AV_COLORS.length];
  return img ? `<img src="${esc(img)}">` : `<span style="background:${bg};width:100%;height:100%;display:flex;align-items:center;justify-content:center">${esc((p.name || '?').trim().charAt(0).toUpperCase())}</span>`;
}

// ------------------------------------------------------------------ screens: sign in, who's watching, PIN
function showSignIn(err) {
  $('#app').innerHTML = `<div class="center"><div class="wordmark">FOF TV</div>
    <form class="signin" id="f"><h1>Sign In</h1>
      <input class="field" id="em" type="email" placeholder="Email" autocomplete="username" required>
      <input class="field" id="pw" type="password" placeholder="Password" autocomplete="current-password" required>
      <button class="btn-red" type="submit">Sign In</button>
      <div class="err" id="er">${esc(err || '')}</div>
      <button class="btn-guest" type="button" id="gst">Guest</button>
    </form>
    <form class="signin" id="gf" hidden><h1>Guest</h1>
      <input class="field" id="gpc" type="password" placeholder="Guest passcode" autocomplete="off" required>
      <button class="btn-red" type="submit">Continue</button>
      <div class="err" id="ger"></div>
      <button class="btn-guest" type="button" id="own">Owner sign in</button>
      <button class="btn-guest" type="button" id="ginst" hidden>Install FOF TV</button>
      <div class="note" id="gtip" hidden>On iPhone: tap Share, then Add to Home Screen, to keep FOF TV like an app.</div>
    </form></div>`;
  const pick = g => { $('#f').hidden = g; $('#gf').hidden = !g; if (!NATIVE) $(g ? '#gpc' : '#em').focus(); };
  $('#ginst').hidden = !installOffer;
  $('#ginst').onclick = async () => { if (!installOffer) return; installOffer.prompt(); try { await installOffer.userChoice; } catch (e) {} installOffer = null; $('#ginst').hidden = true; };
  $('#gtip').hidden = !(WEB && /iPhone|iPad/.test(navigator.userAgent) && !navigator.standalone);
  $('#gst').onclick = () => pick(true); $('#own').onclick = () => pick(false);
  if (location.hash === '#guest') pick(true);   // the TV opens these screens straight on the guest passcode
  $('#gf').onsubmit = async e => {
    e.preventDefault(); $('#ger').textContent = '';
    try { await enterGuest($('#gpc').value); }
    catch (x) { $('#ger').textContent = x.message; }
  };
  if (!NATIVE) $('#em').focus();   // on the iPhone the keyboard would cover the screen before anything is tapped
  $('#f').onsubmit = async e => {
    e.preventDefault(); $('#er').textContent = '';
    try { await auth('/auth/v1/token?grant_type=password', { email: $('#em').value.trim(), password: $('#pw').value }); await start(); }
    catch (x) { $('#er').textContent = x.message; }
  };
}

function showWho() {
  // Welcome (same as the TV): round profile pictures over a dim wall of pictures from the catalog, and under each
  // profile what it was last watching
  const lockOf = p => acct.pins[p.id] && acct.pins[p.id].pin_set;
  $('#app').innerHTML = `<div class="center who wv"><div class="wwall" id="wwall"></div><div class="wshade"></div><div class="wordmark">FOF TV</div><h1>Who's watching?</h1>
    <div class="tiles">${acct.profiles.map((p, i) => `<button class="tile" data-i="${i}"><div class="av">${avatarHtml(p, i)}</div><span class="wn">${esc(p.name || 'Profile')}</span>${lockOf(p) ? '<div class="lock"><i class=ic-lock></i>PIN</div>' : ''}<div class="wc" data-p="${esc(p.id)}"></div></button>`).join('')}</div>
    <div class="wsor"><button class="wso" id="gpb">Guests</button><button class="wso" id="so">Sign out</button></div></div>`;
  document.querySelectorAll('.tile').forEach(b => b.onclick = () => pickProfile(acct.profiles[+b.dataset.i]));
  $('#so').onclick = signOut; $('#gpb').onclick = guestPassSheet;
  // Apple TV look (6 Dec 2026): a soft wash of the focused profile's color glides behind the circles
  const AVC = typeof AV_COLORS !== 'undefined' ? AV_COLORS : ['#7f77dd'];
  const washOf = i => { const p = acct.profiles[i] || {}; return AVC[(p.slot != null ? p.slot : i) % AVC.length]; };
  document.querySelectorAll('.tile').forEach(b => { b.onfocus = b.onmouseenter = () => { const w = $('.who'); if (w) w.style.setProperty('--wash', washOf(+b.dataset.i)); }; });
  const f = $('.tile'); if (f) f.focus();
  catalog('movie').then(l => {
    const w = $('#wwall'); if (!w) return;
    w.innerHTML = l.filter(m => ttOf(m.id)).slice(0, 24).map(m => `<div style="background-image:url('${esc(bgOf(ttOf(m.id)))}')"></div>`).join('');
  }).catch(() => {});
  const ids = acct.profiles.map(p => p.id).filter(Boolean);
  if (ids.length) sb('/rest/v1/fof_profile_data?select=profile_id,w:data->files->ipvio_watch->e&profile_id=in.(' + ids.join(',') + ')').then(rows => {
    for (const r of rows || []) {
      try {
        const v = r.w && r.w[0] === 's' ? JSON.parse(r.w[1]) : [];
        const last = v.sort((x, y) => (y.ts || 0) - (x.ts || 0))[0]; if (!last) continue;
        const el = document.querySelector(`.wc[data-p="${r.profile_id}"]`); if (!el) continue;
        el.textContent = 'Continue: ' + String(last.t || '').replace(/\s*S\d+\s*E\d+\s*$/i, '') + (last.s || last.e ? ` · S${last.s} E${last.e}` : '');
      } catch (e) {}
    }
  }).catch(() => {});
}

async function pickProfile(p) {
  const st = acct.pins[p.id];
  if (st && st.pin_set && !st.unlocked) return askPin(p);
  await openProfile(p);
}

function askPin(p, err, len = 4) {
  // Same PIN as on the TV (checked by the account). 4 boxes like the TV; checked as soon as the 4th digit is in.
  // A longer PIN (5 or 6 digits, possible on the TV) gets its boxes with "My PIN is longer".
  $('#app').innerHTML = `<div class="center"><div class="wordmark">FOF TV</div>
    <div style="text-align:center;display:flex;flex-direction:column;align-items:center"><div style="color:var(--grey);font-size:18px">Profile lock is on.</div>
    <h1 style="font-weight:500;font-size:40px;margin:10px 0 26px">Enter your PIN to watch as ${esc(p.name)}</h1>
    <div class="pin">${Array.from({ length: len }, (_, i) => `<input type="password" maxlength="1" inputmode="numeric" data-i="${i}">`).join('')}</div>
    <div class="err">${esc(err || '')}</div>
    ${len < 6 ? '<button id="longer" style="color:var(--grey);font-size:14px;margin-top:6px">My PIN is longer</button>' : ''}
    <button class="btn-outline" id="bk">Back</button></div></div>`;
  const ins = [...document.querySelectorAll('.pin input')];
  ins[0].focus();
  let busy = false;
  const submit = async () => {
    const pin = ins.map(i => i.value).join('');
    if (pin.length < len || busy) return;
    busy = true;
    try {
      let r = await rpc('fof_verify_pin', { p_profile: p.id, p_pin: pin });
      if (r && r.err === 'signed_out') {
        // This Mac was not registered with the account yet: register, then try once more
        await rpc('fof_register_device', { p_id: deviceId(), p_name: NATIVE ? 'iPhone' : WEB ? 'Phone' : 'Mac', p_kind: NATIVE ? 'iPhone app' : WEB ? 'Web app' : 'Mac app', p_version: VERSION }).catch(() => {});
        r = await rpc('fof_verify_pin', { p_profile: p.id, p_pin: pin });
      }
      if (r && r.ok) { (acct.pins[p.id] = acct.pins[p.id] || {}).unlocked = true; return openProfile(p); }
      const e = !r ? 'The account did not answer.'
        : r.err === 'wrong' ? `Wrong PIN. ${r.left != null ? r.left + ' tries left.' : ''}`
        : r.err === 'locked' ? `Too many tries. Wait ${Math.ceil((r.wait_s || 60) / 60)} min.`
        : r.err === 'no_pin' ? 'This profile has no PIN.'
        : r.err === 'signed_out' ? 'This Mac is not allowed on the account yet. Sign out and sign in again.'
        : 'This profile could not be opened.';
      if (r && r.err === 'no_pin') return openProfile(p);
      askPin(p, e, len);
    } catch (x) { askPin(p, 'No connection to the account.', len); }
  };
  ins.forEach((inp, i) => {
    inp.addEventListener('keydown', e => {
      if (e.key === 'Enter') return submit();
      if (e.key === 'Backspace' && !inp.value && i > 0) { ins[i - 1].focus(); ins[i - 1].value = ''; e.preventDefault(); }
    });
    inp.addEventListener('input', () => {
      inp.value = inp.value.replace(/\D/g, '').slice(-1);
      if (inp.value && i < len - 1) ins[i + 1].focus();
      if (ins.every(x => x.value)) submit();
    });
  });
  const lg = $('#longer'); if (lg) lg.onclick = () => askPin(p, '', len + 1);
  $('#bk').onclick = showWho;
}

async function openProfile(p) {
  acct.profile = p; store.set('profile', p.id);
  readProfile({}); // Clear the previous profile immediately, including during offline startup.
  await loadWatch(p.id);
  if (acct.profile && acct.profile.id === p.id) {
    const pending = store.get(resumeKey(p.id), []);
    for (const op of pending.slice().reverse()) {
      const existing = acct.watch.find(x => x.id === op.id);
      if (existing && +existing.ts > op.ts) continue;
      acct.watch = acct.watch.filter(x => x.id !== op.id);
      if (op.entry) { const e = op.entry; acct.watch.unshift({ id:e.i, title:e.t, url:e.u, pos:e.p, dur:e.d, ts:e.ts, s:e.s, e:e.e, next:e.n }); }
    }
    acct.watch.sort((a,b) => (+b.ts || 0)-(+a.ts || 0));
    renderShell('home'); resetPin(p); flushResume();
  }
}

// ------------------------------------------------------------------ catalog (Cinemeta, like the TV app without a TMDB key)
const cache = new Map(), pendingJson = new Map();
const MAX_JSON_CACHE = 192;
async function getJson(url, ttl = 30 * 60 * 1000) {
  const c = cache.get(url);
  if (c && Date.now() - c.t < ttl) { cache.delete(url); cache.set(url, c); return c.v; }
  if (pendingJson.has(url)) return pendingJson.get(url);
  const request = (async () => {
    const r = await fetch(url, { credentials: 'omit', referrerPolicy: 'no-referrer' });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    const v = await r.json();
    cache.delete(url); cache.set(url, { t: Date.now(), v });
    while (cache.size > MAX_JSON_CACHE) cache.delete(cache.keys().next().value);
    return v;
  })();
  pendingJson.set(url, request);
  try { return await request; } finally { if (pendingJson.get(url) === request) pendingJson.delete(url); }
}
const catalog = (type, extra, id = 'top') => getJson(`${CM}/catalog/${type}/${id}${extra ? '/' + extra : ''}.json`).then(j => j.metas || []).catch(() => []);
const metaOf = (type, id) => getJson(`${CM}/meta/${type}/${id}.json`).then(j => j.meta).catch(() => null);
const posterOf = m => m.poster || (m.id && m.id.startsWith('tt') ? `https://images.metahub.space/poster/medium/${m.id}/img` : '');
const bgOf = id => `https://images.metahub.space/background/large/${id}/img`;
const logoOf = id => `https://images.metahub.space/logo/medium/${id}/img`;
const ttOf = id => (String(id || '').replace(/^stremio:/, '').match(/^tt\d+/) || [null])[0];

// ------------------------------------------------------------------ shell: left rail like the TV
const ICONS = {
  search: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.5 15.5 5 5"/></svg>',
  home: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M11.1 2.9a1.4 1.4 0 0 1 1.8 0l8 6.6c.3.3.5.7.5 1.1V19a2 2 0 0 1-2 2h-4.2v-6.2h-6.4V21H4.6a2 2 0 0 1-2-2v-8.4c0-.4.2-.8.5-1.1z"/></svg>',
  shows: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M8.3 2.6 12 5.6l3.7-3 1.2 1.4L14.6 6H19a3 3 0 0 1 3 3v8.5a3 3 0 0 1-3 3H5a3 3 0 0 1-3-3V9a3 3 0 0 1 3-3h4.4L7.1 4z"/></svg>',
  movies: '<svg viewBox="0 0 24 24" fill="currentColor"><path fill-rule="evenodd" d="M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3zm-.5 3.5v2h2v-2zm0 4.5v2h2v-2zm0 4.5v2h2v-2zm11-9v2h2v-2zm0 4.5v2h2v-2zm0 4.5v2h2v-2z"/></svg>',
  sports: '<svg viewBox="0 0 24 24" fill="currentColor"><path fill-rule="evenodd" d="M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm-1 2.1a8 8 0 0 0-4.3 1.8A9.9 9.9 0 0 1 9 11h2zm2 0V11h2a9.9 9.9 0 0 1 2.3-5.1A8 8 0 0 0 13 4.1zM18.7 7.3A7.9 7.9 0 0 0 17 11h2.9a8 8 0 0 0-1.2-3.7zM5.3 7.3A8 8 0 0 0 4.1 11H7a7.9 7.9 0 0 0-1.7-3.7zM4.1 13a8 8 0 0 0 1.2 3.7A7.9 7.9 0 0 0 7 13zm2.6 5.1A8 8 0 0 0 11 19.9V13H9a9.9 9.9 0 0 1-2.3 5.1zM13 19.9a8 8 0 0 0 4.3-1.8A9.9 9.9 0 0 1 15 13h-2zm5.7-3.2a8 8 0 0 0 1.2-3.7H17a7.9 7.9 0 0 0 1.7 3.7z"/></svg>',
  mylist: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M7 2.5h10A2.5 2.5 0 0 1 19.5 5v15.6c0 .8-.9 1.3-1.6.8L12 17.3l-5.9 4.1c-.7.5-1.6 0-1.6-.8V5A2.5 2.5 0 0 1 7 2.5z"/></svg>',
  live: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><circle cx="12" cy="12" r="2.4" fill="currentColor" stroke="none"/><path d="M16.2 7.8a6 6 0 0 1 0 8.4M7.8 16.2a6 6 0 0 1 0-8.4M19.1 4.9a10 10 0 0 1 0 14.2M4.9 19.1a10 10 0 0 1 0-14.2"/></svg>',
  library: '<svg viewBox="0 0 24 24" fill="currentColor"><rect x="3" y="9" width="18" height="12" rx="2.6"/><rect x="5" y="5.5" width="14" height="2" rx="1"/><rect x="7" y="2.5" width="10" height="1.8" rx=".9"/></svg>',
  downloads: '<svg viewBox="0 0 24 24" fill="currentColor"><path fill-rule="evenodd" d="M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm1 5.5a1 1 0 1 0-2 0v6.1l-2.3-2.3a1 1 0 0 0-1.4 1.4l4 4a1 1 0 0 0 1.4 0l4-4a1 1 0 0 0-1.4-1.4L13 13.6z"/></svg>'
};
// The same screens run as the phone web app (no Mac shell there)
const WEB = !window.fof && !NATIVE;
if(window.fof) document.body.classList.add('macShell');
// Use the same hero and title actions in the packaged and browser screens.
const webLook = typeof WebSources !== 'undefined' && !!document.querySelector('link[href*="web-sources.css"]');
// The four web players back up DragonStreams for everyone (owner and guests) wherever the screens load them
let webPlayers = typeof WebSources !== 'undefined' ? WebSources : null;
// Play starts on a ready direct source without waiting for web metadata.
// Give direct providers a short head start if an embed is already available.
// Late results only append, so they can never replace the active player.
function playbackChoices(req, fast = false) {
  if (!webPlayers) return streamsFor(req);
  const direct = acct.addons.length || acct.playlist ? streamsFor(req).catch(() => []) : Promise.resolve([]);
  const embeds = webPlayers.choices(req).catch(() => []);
  if (!fast) return Promise.all([direct, embeds]).then(([d,e]) => d.concat(e));
  return new Promise(resolve => {
    let ready, backups, started = false, expired = false;
    const list = [];
    const timer = setTimeout(() => { expired = true; check(); }, 1600);
    function check() {
      if (started) return;
      if (!ready?.length && !(backups?.length && (ready || expired)) && !(ready && backups)) return;
      started = true;
      clearTimeout(timer);
      list.push(...(ready || []), ...(backups || []));
      if (!backups) {
        const pending = embeds.then(() => {
          delete list.pendingWeb;
          if (cur?.list === list && list.length > 1) $('#pl-src').classList.remove('hidden');
        });
        Object.defineProperty(list,'pendingWeb',{value:pending,configurable:true});
      }
      resolve(list);
    }
    direct.then(rows => { ready = rows; if (started) list.push(...rows); else check(); });
    embeds.then(rows => { backups = rows; if (started) list.push(...rows); else check(); });
  });
}
// Resolve just the focused title. No player, autoplay or progress writes.
function warmVod(card, request) {
  if (card._cinemaWarmCleanup) card._cinemaWarmCleanup();
  let timer;
  const cancel = () => clearTimeout(timer);
  const prepare = () => {
    cancel();
    if (navigator.connection?.saveData) return;
    timer = setTimeout(() => {
      if (!card.isConnected || document.hidden) return;
      const req = request();
      if (!req) return;
      if (acct.addons.length || acct.playlist) streamsFor(req).catch(() => {});
      if (webPlayers) metaOf(req.type,req.id).then(m => webPlayers.note(req.type,req.id,m)).catch(() => {});
    }, 240);
  };
  card.onpointerenter = prepare;
  card.addEventListener('focusin', prepare);
  card.onpointerleave = cancel;
  card.addEventListener('focusout', cancel);
  card._cinemaWarmCleanup = () => { cancel(); card.removeEventListener('focusin', prepare); card.removeEventListener('focusout', cancel); };
}
const HERE = NATIVE ? 'iPhone' : WEB ? 'phone' : 'Mac';
const DL = window.fof && window.fof.downloads;
const NAV = [['home', 'Home'], ['movies', 'Movies'], ['shows', 'Series'], ['sports', 'Sports'], ['live', 'Live TV'], ['mylist', 'My List'], ['library', 'Library'], ...(DL ? [['downloads', 'Downloads']] : []), ['search', 'Search']];
let current = 'home';
const navStack = [];
let pageEpoch = 0, currentArgs = null;

const GUEST_HIDE = ['live', 'mylist', 'library', 'downloads'];
function renderShell(tab) {
  clearProviderCatalog(); // Metadata credentials/results are session-only and never cross a profile switch.
  document.body.classList.toggle('noScores',!!store.get('hideScores:'+acct.profile?.id,true));
  const p = acct.profile;
  $('#app').innerHTML = `<div class="shell"><nav class="rail" aria-label="Main navigation"><span class="cinema-brand">FOF TV</span><div class="tabs">
    ${NAV.filter(([k]) => !GUEST || !GUEST_HIDE.includes(k)).map(([k, l]) => `<a data-k="${k}" role="button" tabindex="0" aria-current="${k === tab ? 'page' : 'false'}" class="${k === tab ? 'on' : ''}" title="${l}">${ICONS[k]}<span>${l}</span></a>`).join('')}</div><div class="tend">
    <a class="shr" id="shr"><svg viewBox="0 0 24 24" width="22" height="22"><path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z" fill="none" stroke="currentColor" stroke-width="2"/><circle cx="12" cy="12" r="3" fill="currentColor"/></svg><span></span></a>
    <a class="me" id="me" role="button" tabindex="0" title="Profile"><div class="av">${avatarHtml(p, 0)}</div><span>${esc(p.name)}</span></a></div></nav>
    <main class="page" id="page"></main></div>`;
  navStack.length = 0;
  document.querySelectorAll('.rail a[data-k]').forEach(a => {
    a.onclick = () => { navStack.length = 0; go(a.dataset.k); };
    a.onkeydown = e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); a.click(); } };
  });
  // The bar turns to frosted glass once the page scrolls under it
  $('#page').addEventListener('scroll', e => { const n = $('.rail'); if (n) n.classList.toggle('solid', e.target.scrollTop > 8); }, { passive: true });
  $('#me').onkeydown=e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();$('#me').click();}};
  if (GUEST) { $('#me').title = acct.profile.name; $('#me').onclick = () => { if (cur) closePlayer(); guestMenu(); }; go(tab); return; }
  $('#me').onclick = () => profileMenu(() => { if(cur)closePlayer(); if(multi.length){multi.splice(0);multiDraw();} resetPin(null); acct.profile = null; store.del('profile'); showWho(); });
  const shr = () => { const on = sharing(), a = $('#shr'); a.classList.toggle('off', !on); a.title = on ? 'Sharing what you watch with your other profiles. Click to stop.' : 'Not sharing what you watch. Click to share.'; $('span', a).textContent = on ? 'Sharing' : 'Private'; };
  shr(); $('#shr').onclick = () => { const on = !sharing(); store.set(shareKey(), on); acct.shareW = on; if (!on) pinSignal = ""; idleAt = presAt = 0; saveProfile(files => { (files.fof_share = files.fof_share || {}).watching = ['b', on]; }).catch(() => {}); if (!on && acct.profile) sb('/rest/v1/fof_presence?profile_id=eq.' + acct.profile.id, { method: 'DELETE' }).catch(() => {}); shr(); toast(on ? 'Others on your account can see what you watch' : 'What you watch is private now'); };
  castButton();
  go(tab);
}
function go(tab, arg) {
  gameRequest++;
  if (GUEST && (GUEST_HIDE.includes(tab) || tab === 'devices' || tab === 'health')) tab = 'home';
  current = tab; currentArgs = arg || null; pageEpoch++; setGlow(null);
  clearTimeout(previewT); stopPreview();
  clearInterval(lmHeroWire.t);
  document.querySelectorAll('.rail a[data-k]').forEach(a => {
    const active = a.dataset.k === tab || (a.dataset.k === 'home' && tab === 'provider') || (a.dataset.k === 'library' && LIB_TABS.includes(tab));
    a.classList.toggle('on', active); a.setAttribute('aria-current', active ? 'page' : 'false');
  });
  const pg = $('#page'); pg.scrollTop = 0; pg.dataset.tab = tab;
  const n = $('.rail'); if (n) n.classList.remove('solid');
  if (tab === 'home') return renderHome(pg);
  else if (tab === 'movies') return renderCategory(pg, 'movie');
  else if (tab === 'shows') return renderCategory(pg, 'series');
  else if (tab === 'live') return renderLive(pg);
  else if (tab === 'sports') return renderSports(pg);
  else if (tab === 'mylist') return renderMyList(pg);
  else if (tab === 'search') return renderSearch(pg);
  else if (tab === 'downloads') return renderDownloads(pg);
  else if (tab === 'provider') return renderProvider(pg, arg);
  else if (tab === 'detail') return renderDetail(pg, arg);
  else if (tab === 'library') return renderLibrary(pg);
  else if (tab === 'devices') return renderDevices(pg);
  else if (tab === 'health') return renderHealth(pg);
}
// Provider category names often carry emoji ("USA | Sports ⚽"): shown without them, the name itself is unchanged
const noEmoji = s => String(s || '').replace(/[\p{Extended_Pictographic}\uFE0F\u200D]/gu, '').replace(/\s{2,}/g, ' ').trim();
// Phones keep five tabs (Home, Sports, Live TV, Library, Search); Library holds the rest, like the Apple TV app
const LIB_TABS = ['movies', 'shows', 'mylist', 'downloads', 'devices', 'health'];
function renderLibrary(pg) {
  const row = (k, l, sub) => `<button class="lrow" data-k="${k}"><span class="li">${ICONS[k] || ''}</span><span class="lt"><b>${l}</b>${sub ? `<small>${sub}</small>` : ''}</span><i class=ic-chevr></i></button>`;
  const p = acct.profile || {};
  pg.innerHTML = `<div class="lib"><h1>Library</h1>
    <div class="lgrp">${row('movies', 'Movies')}${row('shows', 'TV Shows')}${row('mylist', 'My List', acct.mylist.length ? acct.mylist.length + ' saved' : '')}${DL ? row('downloads', 'Downloads') : ''}${row('devices', 'Your devices', 'Manage account access')}${row('health', 'Playback health', 'Local performance information')}</div>
    <div class="lgrp"><button class="lrow" id="lshare"><span class="li"><i class=ic-eye></i></span><span class="lt"><b>Share what I watch</b><small>${sharing() ? 'On · other profiles can see it' : 'Off'}</small></span><span class="sw ${sharing() ? 'on' : ''}"><i></i></span></button>
    <button class="lrow" id="lwho"><span class="li av">${avatarHtml(p, 0)}</span><span class="lt"><b>${esc(p.name || 'Profile')}</b><small>Profile settings</small></span><i class=ic-chevr></i></button><button class="lrow" id="librarySignOut"><span class="lt"><b>Sign out</b><small>On this device</small></span></button></div></div>`;
  pg.querySelectorAll('.lrow[data-k]').forEach(b => b.onclick = () => go(b.dataset.k));
  $('#lshare').onclick = () => { const s = $('#shr'); if (s) s.click(); setTimeout(() => current === 'library' && renderLibrary(pg), 50); };
  $('#librarySignOut',pg).onclick=signOut;
  $('#lwho').onclick = () => $('#me').click();
}
// Guests: one passcode per person (Who's watching › Guests on the Mac, Library › Your devices on phones)
function guestPassSheet() {
  const bg = document.createElement('div'); bg.className = 'sheet-bg';
  bg.innerHTML = `<div class="sheet"><button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">FOF TV</small><h2>Guests</h2>
    <p class="gpi">Each guest has their own passcode. It tells FOF TV who they are, so their Continue Watching and teams follow them. They get movies, TV shows and sports, never your profiles or sources.</p>
    <button class="btn" id="copySite">Copy website link</button><p>Choose Guest and enter your personal passcode.</p><div class="glist" id="gl"><div class="skel"></div></div>
    <form class="gpass" id="gadd"><div class="gk">Add a guest</div><div class="gprow"><input class="field" id="gan" maxlength="40" placeholder="Name" autocomplete="off" required><input class="field" id="gac" type="text" inputmode="numeric" minlength="4" maxlength="64" placeholder="Passcode" autocomplete="off" required><button class="btn" type="submit">Add</button></div><small id="gam"></small></form></div>`;
  document.body.appendChild(bg); requestAnimationFrame(() => bg.classList.add('on'));
  $('#copySite',bg).onclick=async()=>{const url='https://foftv.com/app/';try{await navigator.clipboard.writeText(url);toast('Website link copied');}catch{$('#copySite',bg).textContent=url;}};
  const shut = () => { bg.remove(); document.removeEventListener('keydown', esc2); };
  const esc2 = e => { if (e.key === 'Escape') shut(); };
  document.addEventListener('keydown', esc2);
  bg.onclick = e => { if (e.target === bg || e.target.closest('.sx')) shut(); };
  const draw = async () => {
    const l = $('#gl', bg);
    try {
      const gs = (await rpc('fof_guests_list')) || [];
      l.innerHTML = gs.length ? gs.map(g => `<div class="gitem"><span class="gav">${esc((g.name || '?').charAt(0).toUpperCase())}</span><b>${esc(g.name)}</b><button class="btn sm" data-rm="${esc(g.id)}">Remove</button></div>`).join('') : '<div class="gpi">No guests yet.</div>';
      l.querySelectorAll('[data-rm]').forEach(b => b.onclick = async () => {
        if (b.dataset.sure !== '1') { b.dataset.sure = '1'; b.textContent = 'Remove for good?'; return; }
        b.disabled = true; try { await rpc('fof_guest_remove', { p_id: b.dataset.rm }); draw(); } catch (e) { b.disabled = false; toast('Could not remove this guest.'); }
      });
    } catch (e) { l.innerHTML = '<div class="gpi">Could not load your guests. Try again when online.</div>'; }
  };
  draw();
  $('#gadd', bg).onsubmit = async e => {
    e.preventDefault(); const b = $('#gadd button', bg), m = $('#gam', bg); b.disabled = true; m.textContent = '';
    try { await rpc('fof_guest_add', { p_name: $('#gan', bg).value, p_code: $('#gac', bg).value }); m.textContent = $('#gan', bg).value.trim() + ' can sign in now.'; $('#gan', bg).value = ''; $('#gac', bg).value = ''; draw(); }
    catch (x) { m.textContent = /already has/.test(x.message) ? 'Another guest already has that passcode.' : /4 to 64/.test(x.message) ? 'Use 4 to 64 characters for the passcode.' : 'Could not add this guest. Try again when online.'; }
    b.disabled = false;
  };
}
async function renderDevices(pg) {
  pg.innerHTML='<div class="lib"><button class="btn" id="device-back">Back to Library</button><h1>Your devices</h1><div id="device-list" class="lgrp">Loading…</div><h1 style="margin-top:34px">Guests</h1><div class="lgrp"><button class="lrow" id="gopen"><span class="lt"><b>Manage guests</b><small>One passcode per person</small></span><i class=ic-chevr></i></button></div></div>';
  $('#device-back',pg).onclick=()=>go('library');
  $('#gopen',pg).onclick=guestPassSheet;

  const box=$('#device-list',pg);
  try {
    const rows=await sb('/rest/v1/fof_devices?select=id,name,kind,app_version,last_seen,revoked&order=last_seen.desc');
    if(!box.isConnected||current!=='devices')return;
    box.innerHTML=(rows||[]).map((x,i)=>'<div class="lrow"><span class="lt"><b>'+esc(x.name||'Device')+(x.id===deviceId()?' (this device)':'')+'</b><small>'+esc([x.kind,x.app_version,x.revoked?'Signed out':x.last_seen?new Date(x.last_seen).toLocaleString():''].filter(Boolean).join(' · '))+'</small></span>'+(x.revoked||x.id===deviceId()?'':'<button class="btn" data-revoke="'+i+'">Sign out</button>')+'</div>').join('')||'<p>No devices registered.</p>';
    box.querySelectorAll('[data-revoke]').forEach(b=>b.onclick=async()=>{
      const row=rows[+b.dataset.revoke];if(!row||!confirm('Sign out '+(row.name||'this device')+'?'))return;b.disabled=true;
      try{await rpc('fof_revoke_device',{p_id:row.id});if(box.isConnected)renderDevices(pg);}catch(e){b.disabled=false;toast('Could not sign out this device.');}
    });
  }catch(e){if(box.isConnected)box.textContent='Could not load devices. Try again when online.';}
}
function renderHealth(pg) {
  const h=playbackHealth;
  const values=[['App version',VERSION],['Last startup',h.startupMs==null?'Not measured':Math.round(h.startupMs)+' ms'],['Starts this session',h.starts],['Buffer events',h.stalls],['Buffer time',Math.round(h.stallMs/1000)+' s'],['Recovery attempts',h.recoveries],['Playback errors',h.errors]];
  values.push(['IPTV feeds cooling down',Object.entries(sportHistory(Date.now())).filter(([key,r])=>key.split(':').length===2&&r.until>Date.now()).length]);
  for(const [name,r] of Object.entries(webPlayers?.health?.()||{}))values.push([name,(r.ok||0)+' starts · '+(r.errors||0)+' errors'+(r.ms?' · last start '+r.ms+' ms':'')]);
  pg.innerHTML='<div class="lib"><button class="btn" id="health-back" >Back to Library</button><h1>Playback health</h1><p>Local measurements for this session. No stream addresses or account credentials.</p><div class="lgrp">'+values.map(([k,v])=>'<div class="lrow"><span class="lt"><b>'+esc(k)+'</b><small>'+esc(v)+'</small></span></div>').join('')+'</div></div>';
  $('#health-back',pg).onclick=()=>go('library');
}
function openTitle(type, id, play) {
  const page = $('#page'), focused = document.activeElement?.closest?.('[data-id]');
  navStack.push({ tab: current, arg: currentArgs, scroll: page?.scrollTop || 0,
    focusId: focused?.dataset.id || id, focusType: focused?.dataset.type || type });
  go('detail', { type, id, play: !!play });
}
function goBack() {
  const prev = navStack.pop();
  if (!prev) return go('home');
  const page = $('#page');
  const result = go(prev.tab, prev.arg), epoch = pageEpoch;
  let cancelled = false;
  const restore = () => {
    if (cancelled || !page?.isConnected || pageEpoch !== epoch) return;
    const target = [...page.querySelectorAll('[data-id]')].find(el => el.dataset.id === prev.focusId && el.dataset.type === prev.focusType);
    page.scrollTop = prev.scroll;
    if (target) { target.focus({ preventScroll: true }); target.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' }); }
  };
  // The initial page can be drawn before its async shelves; restore when the requested card first arrives.
  const observer = new MutationObserver(() => {
    if (pageEpoch !== epoch) return observer.disconnect();
    if ([...page.querySelectorAll('[data-id]')].some(el => el.dataset.id === prev.focusId && el.dataset.type === prev.focusType)) {
      observer.disconnect(); restore();
    }
  });
  if (page) observer.observe(page, { childList: true, subtree: true });
  const cancel = () => { cancelled = true; observer.disconnect(); };
  page?.addEventListener('pointerdown', cancel, { once: true });
  page?.addEventListener('keydown', cancel, { once: true });
  Promise.resolve(result).then(() => {
    observer.disconnect();
    if (pageEpoch === epoch && page && !page.contains(document.activeElement)) restore();
  }).catch(() => observer.disconnect());
  setTimeout(() => { cancel(); page?.removeEventListener('pointerdown', cancel); page?.removeEventListener('keydown', cancel); }, 5000);
  return result;
}

// ------------------------------------------------------------------ home / Movies / TV Shows
const STAR = '<svg viewBox="0 0 24 24" width="12" height="12" aria-hidden="true"><path fill="currentColor" d="M12 2.5l2.9 6.2 6.6.7-5 4.6 1.4 6.6L12 17.3 6.1 20.6l1.4-6.6-5-4.6 6.6-.7z"/></svg>';
function cardHtml(m, type, opts = {}) {
  const tt = ttOf(m.id);
  if (!opts.poster && !opts.wide) {
    const t = (type || m.type) === 'series' ? 'series' : 'movie', img0 = posterOf(m), r = parseFloat(m.imdbRating);
    const y = String(m.releaseInfo || m.year || '').slice(0, 4), saved = acct.mylist.includes('stremio:' + m.id);
    return `<div class="card lmc${opts.rank ? ' rk' : ''}" data-type="${t}" data-id="${esc(m.id)}" title="${esc(m.name)}" tabindex="0">${opts.rank ? `<span class="lmrank" aria-hidden="true">${opts.rank}</span>` : ''}<div class="pv"><div class="ph">${esc(m.name)}</div>${img0 ? `<img loading="lazy" decoding="async" src="${esc(img0)}" onerror="this.remove()">` : ''}<span class="lmchip">${t === 'series' ? 'SERIES' : 'FILM'}</span><button class="lmadd${saved ? ' on' : ''}" aria-label="${saved ? 'In My List' : 'Save to My List'}"><i class=${saved ? 'ic-check' : 'ic-plus'}></i></button>${r > 0 ? `<span class="lmrt">${STAR}${r.toFixed(1)}</span>` : ''}</div><div class="lmt"><b>${esc(m.name)}</b><small>${y ? esc(y) + ' · ' : ''}${t === 'series' ? 'Series' : 'Movie'}</small></div></div>`;
  }
  if (!opts.poster) {
    const bg = m.background || (tt ? bgOf(tt) : posterOf(m));
    return `<div class="card nv" data-type="${esc(type || m.type)}" data-id="${esc(m.id)}" title="${esc(m.name)}" tabindex="0">${bg ? `<img loading="lazy" decoding="async" src="${esc(bg)}" onerror="this.remove()">` : ''}<i></i>${tt ? `<img class="nl" loading="lazy" decoding="async" src="${esc(logoOf(tt))}" onload="this.nextElementSibling.remove()" onerror="this.remove()">` : ''}<b class="nt">${esc(m.name)}</b></div>`;
  }
  const img = posterOf(m);
  return `<div class="card" data-type="${esc(type || m.type)}" data-id="${esc(m.id)}" title="${esc(m.name)}">
    <div class="ph">${esc(m.name)}</div>${img ? `<img loading="lazy" decoding="async" src="${esc(img)}" onerror="this.remove()">` : ''}${opts.top ? '<div class="tag10">TOP<br>10</div>' : ''}${opts.cap ? `<div class="pcap"><b>${esc(m.name)}</b><span>${esc(m.releaseInfo || m.year || '')}</span></div>` : ''}</div>`;
}
function rowHtml(title, inner, more, extraClass = '') {
  return `<section class="row${extraClass ? ' ' + extraClass : ''}"><h2><span class="sl">/</span>${esc(title)}${more ? `<a class="lmall" data-more="${esc(more)}" tabindex="0">See all</a>` : ''}</h2>
    <div class="strip"><button class="arrow l"><i class=ic-chevl></i></button><div class="track">${inner}</div><button class="arrow r"><i class=ic-chevr></i></button></div></section>`;
}
function wireRows(root) {
  root.querySelectorAll('.strip').forEach(s => {
    const t = $('.track', s);
    $('.arrow.l', s).onclick = () => t.scrollBy({ left: -t.clientWidth * 0.85 });
    $('.arrow.r', s).onclick = () => t.scrollBy({ left: t.clientWidth * 0.85 });
  });
  root.querySelectorAll('.lmadd').forEach(b => b.onclick = async ev => {
    ev.stopPropagation(); const c = b.closest('[data-id]'); if (!c) return;
    const on = await toggleMyList('stremio:' + c.dataset.id);
    b.classList.toggle('on', on); b.innerHTML = on ? '<i class=ic-check></i>' : '<i class=ic-plus></i>';
    toast(on ? 'Added to My List' : 'Removed from My List', 1800);
  });
  root.querySelectorAll('[data-id]').forEach(c => {
    if (!c.onclick) c.onclick = () => openTitle(c.dataset.type, c.dataset.id);
    if (c.classList.contains('card') && c.dataset.type) { c.tabIndex = 0; c.setAttribute('role','button'); }
    // A movie you rest on for a moment: its sources are looked up already, so Play starts at once
    if (!c.dataset.warmBound && c.dataset.type === 'movie' && /^tt\d+$/.test(c.dataset.id || '') && acct.addons.length && !WEB) {
      c.dataset.warmBound = '1';
      c.addEventListener('mouseenter', () => { clearTimeout(c.pf); c.pf = setTimeout(() => streamsFor({ type: 'movie', id: c.dataset.id }).catch(() => {}), 700); });
      c.addEventListener('mouseleave', () => clearTimeout(c.pf));
    }
  });
}

function heroHtml(m, type, idx, total) {
  const tt = ttOf(m.id);
  return `<div class="hero"><div class="bg" style="background-image:url('${esc(m.background || (tt ? bgOf(tt) : ''))}')"></div><div class="shade"></div>
    <div class="info">
      ${tt ? `<img class="logo" src="${esc(logoOf(tt))}" onerror="this.outerHTML='<h1 class=htitle>${esc(m.name).replace(/'/g, '&#39;')}</h1>'">` : `<h1 class="htitle">${esc(m.name)}</h1>`}
      <div class="meta">${m.imdbRating ? `` : ''}<span>${esc(m.releaseInfo || m.year || '')}</span>${(m.genres || []).slice(0, 2).map(g => `<span>${esc(g)}</span>`).join('')}</div>
      <p class="desc">${esc(m.description || '')}</p>
      <div class="btns"><button class="btn primary" id="hplay"><i class=ic-play></i>Play</button><button class="btn" id="hinfo">Details</button></div>
    </div>${total > 1 ? `<div class="dots">${Array.from({ length: total }, (_, i) => `<i class="${i === idx ? 'on' : ''}"></i>`).join('')}</div>` : ''}</div>`;
}
// Netflix: after a few seconds on the big picture the trailer fades in over it, muted, and loops
function trailerIn(hero, type, id, onPlay) {
  clearTimeout(trailerIn.t); trailerIn.on = false;
  // Only on the new app shell (0.3+): it sends the referrer YouTube needs; the old shell would show YouTube's error page
  if (!DL || store.get('trailers', true) === false || !hero) return;
  trailerIn.t = setTimeout(async () => {
    const m = await metaOf(type, id);
    const k = m && m.trailers && m.trailers[0] && String(m.trailers[0].source || '').replace(/[^\w-]/g, '');
    if (!k || !document.body.contains(hero) || !$('#player').classList.contains('hidden')) return;
    const f = document.createElement('iframe');
    f.className = 'trailer'; f.allow = 'autoplay; encrypted-media';
    f.src = `https://www.youtube-nocookie.com/embed/${k}?autoplay=1&mute=1&controls=0&modestbranding=1&playsinline=1&rel=0&iv_load_policy=3&disablekb=1&fs=0&showinfo=0`;
    $('.bg', hero).after(f);
    trailerIn.on = true; if (onPlay) onPlay();
    setTimeout(() => f.classList.add('on'), 1800);
    // Most trailers run about 2 minutes: fade back to the picture before YouTube's end screen shows
    setTimeout(() => { f.classList.remove('on'); trailerIn.on = false; setTimeout(() => f.remove(), 800); }, 95000);
  }, 4000);
}
function matchPct(m) { const r = parseFloat(m.imdbRating); return isNaN(r) ? 90 : Math.max(40, Math.min(99, Math.round(r * 9 + 12))); }

function continueRow() {
  if (!acct.watch.length) return '';
  return rowHtml('Continue Watching', acct.watch.slice(0, 20).map((w, i) => {
    const tt = ttOf(w.id); const pr = w.dur > 0 && !w.next ? Math.max(0, Math.min(100, Math.round(w.pos * 100 / w.dur))) : 0;
    const left = !w.next && w.dur > w.pos && w.pos >= 0 ? Math.ceil((w.dur - w.pos) / 60000) + ' min left' : '';
    const sub = [w.s || w.e ? `S${w.s} E${w.e}` : '', w.next ? 'Up next' : left].filter(Boolean).join(' · ');
    return `<div class="card wide cinema-resume" data-w="${i}" role="button" tabindex="0"><div class="cw-art"><div class="ph">${esc(w.title)}</div>${tt ? `<img loading="${i < 4 ? 'eager' : 'lazy'}" decoding="async" src="${esc(bgOf(tt).replace('/large/', '/medium/'))}" onerror="if(!this.dataset.p){this.dataset.p=1;this.src='${esc(posterOfId(tt))}'}else this.remove()">` : ''}${tt ? '<button class="cw-det" title="Details">Details</button>' : ''}</div>${pr ? `<div class="prog"><i style="width:${pr}%"></i></div>` : '<div class="cw-progress-spacer"></div>'}<div class="cap">${esc(w.title.replace(/\s*S\d+\s*E\d+\s*$/i, ''))}<div>${esc(sub)}</div></div></div>`;
  }).join(''), null, 'cw-shelf');
}
// Continue Watching entry → the request Play uses (same id, episode and saved spot as the title page's Resume)
function cwReq(w, tt) {
  const series = !!(w.s || w.e), name = String(w.title || '').replace(/\s*S\d+\s*E\d+\s*$/i, '');
  return series ? { type: 'series', id: tt, name, season: w.s, episode: w.e, start: w.next ? 0 : w.pos || 0 } : { type: 'movie', id: tt, name, start: w.pos || 0 };
}
const posterOfId = tt => `https://images.metahub.space/poster/medium/${tt}/img`;
function wireContinue(root) {
  // A click resumes right away (fresh sources for the same episode and spot, the source that worked first); Details opens
  // the title page. Up next starts the next episode from the beginning.
  root.querySelectorAll('[data-w]').forEach(c => warmVod(c, () => {
    const w = acct.watch[+c.dataset.w], id = w && ttOf(w.id);
    return id ? cwReq(w,id) : null;
  }));
  root.querySelectorAll('[data-w]').forEach(c => {
    c.onkeydown = ev => { if (ev.target === c && (ev.key === 'Enter' || ev.key === ' ')) { ev.preventDefault(); c.click(); } };
    c.onclick = ev => {
    const w = acct.watch[+c.dataset.w]; if (!w) return; const tt = ttOf(w.id);
    const series = !!(w.s || w.e);
    if (tt && ev.target.closest('.cw-det')) return openTitle(series ? 'series' : 'movie', tt);
    if (tt) return watch(cwReq(w, tt));
    if (w.url) play({ url: w.url, title: w.title, start: w.pos });
    };
  });
}

function handoff(pg) {
  if (handoff.done) return; handoff.done = true;
  const w = acct.watch[0]; const tt = w && ttOf(w.id);
  if (!w || !tt || w.next || !w.ts || Date.now() - w.ts > 60 * 60 * 1000 || (w.dur && w.pos > w.dur * 0.93)) return;
  const b = document.createElement('div'); b.className = 'handoff';
  const left = w.dur ? Math.max(1, Math.round((w.dur - w.pos) / 60000)) + ' min left' : '';
  b.innerHTML = `<img src="${esc(bgOf(tt))}" onerror="this.remove()"><div class="hx"><small>Keep watching on this ${HERE}</small><b>${esc(w.title)}</b><span>${esc(left)}</span></div><button class="btn primary"><i class=ic-play></i>Resume</button><button class="x" title="Close"><i class=ic-x></i></button>`;
  document.body.appendChild(b);
  setTimeout(() => b.classList.add('on'), 50);
  const close = () => { b.classList.remove('on'); setTimeout(() => b.remove(), 300); };
  $('.x', b).onclick = close; setTimeout(close, 8000);
  // Leaves as soon as you start browsing the rows below
  const pgEl = $('#page'); if (pgEl) pgEl.addEventListener('scroll', function f() { if (pgEl.scrollTop > 120) { close(); pgEl.removeEventListener('scroll', f); } });
  $('.btn', b).onclick = () => { close(); const series = w.s || w.e; watch({ type: series ? 'series' : 'movie', id: tt, name: w.title.replace(/\s*S\d+\s*E\d+\s*$/i, ''), season: w.s, episode: w.e, start: w.pos }); };
}

// Shows you are watching that got an episode in the last 7 days you have not seen yet (newest first). Each new episode
// is announced once as a Mac notification.
async function newEpisodes() {
  const pid = acct.profile && acct.profile.id;
  if (newEpisodes.p && newEpisodes.pid === pid && Date.now() - newEpisodes.t < 30 * 60 * 1000) return newEpisodes.p;
  newEpisodes.pid = pid; newEpisodes.t = Date.now();
  newEpisodes.p = (async () => {
    const seen = new Map();
    acct.watch.forEach(w => { const tt = ttOf(w.id); if (tt && (w.s || w.e) && !seen.has(tt)) seen.set(tt, w); });
    const week = Date.now() - 7 * 864e5;
    const out = (await Promise.all([...seen].slice(0, 15).map(async ([tt, w]) => {
      const m = await metaOf('series', tt); if (!m) return null;
      const fresh = (m.videos || []).filter(v => v.season > 0 && v.released && Date.parse(v.released) > week && Date.parse(v.released) <= Date.now()
        && (v.season > (w.s || 0) || (v.season === (w.s || 0) && v.episode > (w.e || 0))));
      if (!fresh.length) return null;
      const v = fresh.sort((a, b) => Date.parse(b.released) - Date.parse(a.released))[0];
      return { meta: Object.assign({}, m, { type: 'series', id: tt }), ep: v, at: Date.parse(v.released) };
    }))).filter(Boolean).sort((a, b) => b.at - a.at);
    if (!acct.profile || acct.profile.id !== pid) return [];
    const told = store.get('newEpTold:' + pid, []);
    out.forEach(x => {
      const k = `${x.meta.id}:${x.ep.season}:${x.ep.episode}`;
      if (told.includes(k) || !('Notification' in window)) return;
      told.push(k);
      try { const n = new Notification(`New episode: ${x.meta.name}`, { body: `S${x.ep.season} E${x.ep.episode}${x.ep.name ? ' · ' + x.ep.name : ''}`, silent: false }); n.onclick = () => openTitle('series', x.meta.id); } catch (e) {}
    });
    store.set('newEpTold:' + pid, told.slice(-300));
    return out;
  })().catch(() => []);
  return newEpisodes.p;
}
// Checked every hour too, so the notification comes while the app is open
setInterval(() => { if (acct.watch.length) newEpisodes(); }, 60 * 60 * 1000);

// ------------------------------------------------------------------ Watching now: what the other profiles are playing (table fof_presence)
function profileMenu(switchProfile){
  if(document.getElementById('profileMenu'))return;
  const bg=document.createElement('div');bg.id='profileMenu';bg.className='sheet-bg';
  bg.innerHTML='<div class="sheet"><button class="sx" aria-label="Close">×</button><small class="kick">Profile</small><h2>'+esc(acct.profile.name)+'</h2><select class="field" aria-label="Watch together"></select><div class="gtools"></div></div>';
  const select=bg.querySelector('select'),actions=bg.querySelector('.gtools');
  acct.profiles.filter(p=>p.id!==acct.profile.id).forEach(p=>select.add(new Option(p.name,p.id)));
  select.hidden=!select.length;select.onchange=()=>drawPin();select.after(pin);
  const key=e=>{if(e.key==='Escape'){e.stopImmediatePropagation();dismiss();}};
  const dismiss=bg.dismissProfile=()=>{pin.remove();bg.remove();document.removeEventListener('keydown',key,true);$('#me').focus();};
  bg.onclick=e=>{if(e.target===bg||e.target.closest('.sx'))dismiss();};
  document.addEventListener('keydown',key,true);
  const add=(name,fn)=>{const b=document.createElement('button');b.className='btn';b.textContent=name;b.onclick=()=>{dismiss();fn();};actions.appendChild(b);};
  add('Switch profile',switchProfile);
  add('Sign out',signOut);
  add(sharing()?'Turn on private viewing':'Share viewing status',()=>$('#shr').click());
  add('Guests',guestPassSheet);add('Playback health',()=>go('health'));
  document.body.appendChild(bg);drawPin();requestAnimationFrame(()=>{bg.classList.add('on');bg.querySelector('.sx').focus();});
}
let presAt = 0;
const shareKey = () => 'shareWatching:' + (acct.profile ? acct.profile.id : '');
const sharing = () => acct.shareW != null ? acct.shareW : store.get(shareKey(), true);
function presenceBeat(it, P, D) {
  const now = Date.now(); if (now - presAt < 25000 || !acct.profile || !sharing() || P < 5 || P > D * 0.95) return; presAt = now;
  const tt = it.req && ttOf('stremio:' + it.req.id);
  sb('/rest/v1/fof_presence?on_conflict=profile_id', { method: 'POST', headers: { Prefer: 'resolution=merge-duplicates,return=minimal' }, body: {
    profile_id: acct.profile.id, avatar: activeSignal(), party: '', name: String(acct.profile.name || '').slice(0, 40), item_id: ('stremio:' + it.req.id).slice(0, 300), title: String(it.req.name || '').slice(0, 200),
    season: it.req.season || 0, ep: it.req.episode || 0, pos_ms: Math.round(P * 1000), dur_ms: Math.round(D * 1000), img: tt ? bgOf(tt) : '',
    device: NATIVE ? 'iPhone' : 'Mac', updated_at: new Date().toISOString() } }).catch(() => {});
}
// Pinned profile and targeted invitations before a title has been chosen.
// These expire independently of playback. A real party still owns its own invitation.
let pinOwner = null, pinBusy = false, idleAt = 0, pinRows = [], pinSignal = '', pinSeen = '', pinTimer;
const pin = document.createElement('button');
pin.id = 'presence-pin';
pin.hidden = true;

const pinStyle = document.createElement('style');
pinStyle.textContent = `
#presence-pin{position:static;-webkit-app-region:no-drag;
 display:flex;align-items:center;gap:9px;min-height:38px;max-width:calc(100vw - 148px);background:rgba(20,20,26,.94);border:1px solid #ffffff26;
 box-shadow:0 4px 16px #0003;border-radius:28px;color:white;padding:6px 13px;font:600 13px/1.25 system-ui;cursor:pointer}
#presence-pin[hidden],body:has(#player:not(.hidden):not(.mini)) #presence-pin{display:none}
#presence-pin:disabled{cursor:default;color:#c6c6ce}
#presence-pin i{flex:none;width:8px;height:8px;border-radius:50%;background:#91919c}
#presence-pin.online i{background:#54e3a0;box-shadow:0 0 0 3px #54e3a01c}
#presence-pin span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
#presence-pin b{background:white;color:#18181c;border-radius:20px;padding:6px 11px;font-weight:700}
#presence-pin:focus-visible{outline:2px solid white;outline-offset:3px}
@media(max-width:600px){#presence-pin{font-size:12px;gap:6px;padding:5px 9px}#presence-pin b{padding:5px 8px}}
`;
document.head.appendChild(pinStyle);
function resetPin(profile) {
  document.getElementById?.('me')?.classList.remove('hasInvite');
  clearTimeout(pinTimer); pin.hidden = true; pinOwner = profile; pinOnline = pinExpanded = false;
  pinRows = []; pinSignal = pinSeen = ''; idleAt = presAt = 0;
  if (profile) pollPin();
}
function signalFor(value, id, now) {
  const [kind, stamp, to] = String(value || '').split(':');
  return to === id && ['together','ready'].includes(kind) && Math.abs(now - Number(stamp)) < 90000 ? kind : '';
}
function activeSignal() {
  return signalFor(pinSignal, pinSignal.split(':')[2], Date.now()) ? pinSignal : '';
}
async function idleBeat() {
  if (!pinOwner || !sharing() || document.hidden || Date.now()-idleAt < 30000 || Date.now()-presAt < 25000) return;
  idleAt = Date.now();
  await sb('/rest/v1/fof_presence?on_conflict=profile_id', {method:'POST',headers:{Prefer:'resolution=merge-duplicates,return=minimal'},
    body:{profile_id:pinOwner.id,name:String(pinOwner.name || '').slice(0,40),avatar:activeSignal(),party:'',
      item_id:'',title:'',img:'',season:0,ep:0,pos_ms:0,dur_ms:0,device:NATIVE?'iPhone':'Mac',updated_at:new Date().toISOString()}});
}
let pinExpanded = false, pinOnline = false;
function drawPin() {
  const me = pinOwner, now = Date.now();
  if (!me || me !== acct.profile) { pin.hidden = true; return; }
  const incoming = pinRows.find(r => Math.abs(now - Date.parse(r.updated_at)) < 75000 && signalFor(r.avatar,me.id,now) && r.avatar !== pinSeen);
  document.getElementById?.('me')?.classList.toggle('hasInvite',!!incoming);
  const select=document.querySelector?.('#profileMenu select');
  const target = acct.profiles.find(p => p.id !== me.id && (!select || String(p.id)===select.value));
  const row = incoming || (target && pinRows.find(r => r.profile_id === target.id));
  if (!incoming && (!target || (!select && acct.profiles[0]?.id !== me.id))) { pin.hidden = true; return; }
  const age = row ? now - Date.parse(row.updated_at) : Infinity;
  const online = age >= -75000 && age < 75000;
  const kind = online && incoming ? signalFor(row.avatar,me.id,now) : '';
  const name = String(incoming ? row.name : target?.name || '').slice(0,40);
  if (!name) { pin.hidden = true; return; }
  if (online && !pinOnline) {
    pinExpanded = true; clearTimeout(pinTimer);
    pinTimer = setTimeout(() => { pinExpanded = false; drawPin(); },8000);
  }
  pinOnline = online;
  const mins = Math.floor(age/60000);
  const last = !Number.isFinite(age) || mins<0 ? 'Offline' : 'Seen ' + (mins<60 ? mins+'m' : mins<1440 ? Math.floor(mins/60)+'h' : Math.floor(mins/1440)+'d') + ' ago';
  const status = kind === 'ready' ? 'is ready' : kind ? 'invited you' : online ? (pinExpanded && innerWidth>600 ? 'just came online' : 'Online') : last;
  const action = kind === 'ready' ? 'OK' : kind ? 'Accept' : 'Invite';
  pin.hidden = false; pin.disabled = !online; pin.className = online ? 'online' : '';
  pin.title = online ? action + ' · ' + name : name + ' · ' + status;
  pin.innerHTML = '<i></i><span>'+esc(name)+(kind || status.startsWith('just')?' ':' · ')+status+'</span>' +
    (online && (kind || pinExpanded || select) ? '<b>'+action+'</b>' : '');
  pin.onclick = async () => {
    if (!online || pinOwner !== me || Date.now()-Date.parse(row.updated_at)>=75000) return;
    if (kind === 'ready') { pinSeen = row.avatar; drawPin(); return; }
    if (!sharing()) return toast('Turn on Sharing to send an invitation');
    if (cur) return toast('Close the mini player to invite while browsing');
    pinSignal = (kind ? 'ready:' : 'together:') + Date.now() + ':' + row.profile_id;
    idleAt = presAt = 0;
    try {
      await idleBeat();
      if (me !== pinOwner) return;
      if (kind) pinSeen = row.avatar;
      toast(kind ? 'Accepted · Pick a title together' : 'Invitation sent to '+name);
      pinExpanded = false; drawPin();
    } catch { pinSignal = ''; toast('Could not send. Try again.'); }
  };
}
async function pollPin() {
  const me = pinOwner;
  if (!me || GUEST || document.hidden || pinBusy) return;
  pinBusy = true;
  try {
    await idleBeat().catch(() => {});
    const rows = await sb('/rest/v1/fof_presence?select=*&order=updated_at.desc');
    if (me === pinOwner) pinRows = (rows || []).filter(r => r.profile_id !== me.id);
  } catch {} finally {
    pinBusy = false;
    if (me === pinOwner) { drawPin(); if (current === 'home') drawWatchNow(); }
    else if (pinOwner) pollPin();
  }
}
setInterval(pollPin,10000);
document.addEventListener('visibilitychange', () => { if (!document.hidden) pollPin(); });

function drawWatchNow() {
  const box = $('#watchnow'); if (!box) return;
  const w = pinRows.find(r => r.item_id && Date.now()-Date.parse(r.updated_at)<75000);
  if (!$('#watchnow')) return;
  if (!w) { box.innerHTML = ''; return; }
  const tt = ttOf(w.item_id), img = w.img || (tt ? bgOf(tt) : '');
  const left = w.dur_ms > w.pos_ms ? Math.round((w.dur_ms - w.pos_ms) / 60000) : 0, pr = w.dur_ms ? Math.min(100, Math.round(w.pos_ms * 100 / w.dur_ms)) : 0;
  const ini = esc(String(w.name || '?').slice(0, 1).toUpperCase());
  box.innerHTML = `<div class="wnb"><span class="wnav">${ini}</span><div class="wnart" style="${img ? `background-image:url('${esc(img)}')` : ''}"><i style="width:${pr}%"></i></div>
    <div class="wntx"><small><b class="wndot"></b>${esc(w.name)} is watching now${w.device ? ' · ' + esc(w.device) : ''}</small><h3>${esc(w.title)}</h3><span>${[w.season || w.ep ? `S${w.season} E${w.ep}` : '', left ? left + ' min left' : ''].filter(Boolean).join(' · ')}</span></div>
    ${tt ? `<button class="btn primary" id="wnjoin"><i class=ic-play></i>Join ${esc(w.name)}</button>` : '<span class="wnna">Opens on the TV</span>'}</div>`;
  const j = $('#wnjoin'); if (j) j.onclick = () => openTitle(w.season || w.ep ? 'series' : 'movie', tt);
}
(function wnStyle() {
  const st = document.createElement('style');
  st.textContent = `#watchnow:empty{display:none}.wnb{display:flex;align-items:center;gap:22px;margin:14px 48px 6px;padding:16px 22px;border-radius:18px;background:rgba(20,26,38,.8);border:1px solid #ffffff14}
.wnav{width:64px;height:64px;border-radius:50%;background:#d0527a;border:3px solid #fff;display:flex;align-items:center;justify-content:center;font-size:26px;font-weight:900;flex:none}
.wnart{width:190px;height:107px;border-radius:12px;background:#2a2440 center/cover;position:relative;overflow:hidden;flex:none}.wnart i{position:absolute;left:0;bottom:0;height:4px;background:#E50914}
.wntx{flex:1;min-width:0}.wntx small{color:#ccc;font-size:14px;display:flex;align-items:center;gap:8px}.wndot{width:10px;height:10px;border-radius:50%;background:#E50914;display:inline-block}
@media (max-width:700px){.rail .shr{display:none!important}}.rail .shr{color:#9a9a9a}.rail .shr.off{color:#555}.rail .shr.off svg{opacity:.5}
.wntx h3{margin:3px 0;font-size:28px;font-weight:900;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.wntx span{color:#bbb;font-size:15px}.wnna{color:#999;font-size:14px}
@media (max-width:600px){.wnb{margin:10px 14px;gap:12px;padding:12px;flex-wrap:wrap}.wnav{width:44px;height:44px;font-size:18px}.wnart{width:120px;height:68px}.wntx h3{font-size:19px}.wnb .btn{width:100%}}`;
  document.head.appendChild(st);
})();

// Provider collections use informational TMDB US subscription availability only.
const HOME_PROVIDERS = Object.freeze([
  {id:8,name:'Netflix',accent:'#e85d67'}, {id:9,name:'Prime Video',accent:'#64c9e9'},
  {id:350,name:'Apple TV+',accent:'#e4e2eb'}, {id:337,name:'Disney+',accent:'#87a8fa'},
  {id:1899,name:'HBO Max',accent:'#b8a5f5'}, {id:15,name:'Hulu',accent:'#79dca5'},
  {id:531,name:'Paramount+',accent:'#8faefb'}, {id:386,name:'Peacock',accent:'#f0cf82'},
  {id:43,name:'STARZ',accent:'#d8e4ef'}
]);
let providerCredential = null;
const providerLists = new Map();
const providerController = new Set();
function clearProviderCatalog() {
  providerCredential = null;
  providerLists.clear();
  for (const controller of providerController) controller.abort();
  providerController.clear();
}
function providerTilesHtml() {
  return rowHtml('Streaming services', HOME_PROVIDERS.map(service => `<button class="fof-provider-tile" data-id="provider:${service.id}" data-type="provider" data-provider="${service.id}" style="--service-accent:${service.accent}" aria-label="Browse ${esc(service.name)}"><span>${esc(service.name)}</span></button>`).join(''), null, 'provider-shelf');
}
function openProvider(service, button) {
  if (!HOME_PROVIDERS.some(s => s.id === service)) return;
  navStack.push({ tab:current,arg:currentArgs,scroll:$('#page')?.scrollTop || 0,focusId:button.dataset.id,focusType:'provider' });
  go('provider',{service, kind:'movie'});
}
function wireProviderTiles(pg) {
  pg.querySelectorAll('[data-provider]').forEach(b => b.onclick = () => openProvider(Number(b.dataset.provider), b));
}
const PROVIDER_GENRES = Object.freeze({
  movie:[['Action',28],['Comedy',35],['Drama',18],['Thriller',53],['Romance',10749],['Science fiction',878],['Animation',16],['Documentary',99],['Family',10751],['Horror',27],['Crime',80],['Adventure',12],['Fantasy',14],['Mystery',9648]],
  tv:[['Action & adventure',10759],['Comedy',35],['Drama',18],['Crime',80],['Mystery',9648],['Sci-fi & fantasy',10765],['Animation',16],['Documentary',99],['Family',10751],['Reality',10764]]
});
function providerCollections(kind) {
  if (!Object.prototype.hasOwnProperty.call(PROVIDER_GENRES,kind)) return [];
  return [{id:'popular',title:'Top 10 by popularity',rank:true},{id:'trending',title:'Trending this week'},{id:'new',title:'Recent releases'},{id:'rated',title:'Highly rated'},...PROVIDER_GENRES[kind].map(([title,id])=>({id:'genre-'+id,title}))];
}
function providerPath(service, kind, collection='popular', page=1, today=new Date().toISOString().slice(0,10)) {
  if (!HOME_PROVIDERS.some(s => s.id === service) || !['movie','tv'].includes(kind) ||
      !Number.isInteger(page) || page<1 || page>20 || !/^\d{4}-\d{2}-\d{2}$/.test(today)) return null;
  if (!providerCollections(kind).some(s=>s.id===collection) || collection==='trending') return null;
  let sort='popularity.desc', filters='';
  if (collection==='new') {
    const date=kind==='tv'?'first_air_date':'primary_release_date';
    sort=date+'.desc'; filters='&'+date+'.lte='+today+'&vote_count.gte=15';
  } else if (collection==='rated') {
    sort='vote_average.desc'; filters='&vote_count.gte=100';
  } else if (collection.startsWith('genre-')) {
    filters='&with_genres='+collection.slice(6);
  }
  return 'discover/'+kind+'?watch_region=US&with_watch_providers='+service+'&with_watch_monetization_types=flatrate&include_adult=false&sort_by='+sort+'&language=en-US&page='+page+filters;
}
function providerResultRows(data, kind) {
  const seen = new Set();
  return (Array.isArray(data?.results) ? data.results : []).filter(m => m && m.adult !== true && Number.isSafeInteger(m.id) && m.id > 0 && !seen.has(m.id) && seen.add(m.id)).map(m => ({
    id:m.id, name:String((kind === 'tv' ? m.name : m.title) || '').trim().slice(0,180),
    year:String((kind === 'tv' ? m.first_air_date : m.release_date) || '').slice(0,4),
    poster:typeof m.poster_path === 'string' && /^\/[A-Za-z0-9_.-]+$/.test(m.poster_path) ? 'https://image.tmdb.org/t/p/w342'+m.poster_path : '',
    rating:Number.isFinite(m.vote_average) && m.vote_average > 0 && m.vote_average <= 10 ? m.vote_average.toFixed(1) : ''
  })).filter(m => m.name).slice(0,20);
}
async function sharedProviderRequest(path, signal) {
  // Metadata only: use the existing owner or guest session, never account secrets or playback settings.
  const profile=acct.profile?.id,guest=GUEST,epoch=sessionEpoch;
  if(!profile)throw Error('no active profile');
  const auth=guest?ANON:await token();
  if(signal?.aborted||acct.profile?.id!==profile||GUEST!==guest||sessionEpoch!==epoch)throw Error('session changed');
  const response=await fetch(SB+'/functions/v1/fof-provider-metadata',{
    method:'POST',headers:{apikey:ANON,Authorization:'Bearer '+auth,'Content-Type':'application/json'},
    body:JSON.stringify(guest?{path,guestToken:guest.token}:{path,profileId:profile}),
    credentials:'omit',cache:'no-store',redirect:'error',referrerPolicy:'no-referrer',signal
  });
  if(!response.ok)throw Error('household catalog unavailable');
  const data=await response.json();
  if(signal?.aborted||acct.profile?.id!==profile||GUEST!==guest||sessionEpoch!==epoch)throw Error('session changed');
  return data;
}
async function providerMetadata(path, credential) {
  // Fixed metadata host, no cookies, redirects, account config, URL credentials or persistent token.
  if (!credential || credential !== providerCredential) throw new Error('not connected');
  const controller = new AbortController(); providerController.add(controller);
  const timer = setTimeout(()=>controller.abort(),10000);
  try {
    let result;
    if(credential?.shared===true){
      if(credential.profile!==acct.profile?.id)throw Error('session changed');
      result=await sharedProviderRequest(path,controller.signal);
    }else{
      const response = await fetch('https://api.themoviedb.org/3/'+path,{headers:{Authorization:'Bearer '+credential},credentials:'omit',cache:'no-store',redirect:'error',referrerPolicy:'no-referrer',signal:controller.signal});
      if (!response.ok) throw new Error('metadata request failed');
      result = await response.json();
    }
    if (credential !== providerCredential) throw new Error('session changed');
    return result;
  } finally { clearTimeout(timer); providerController.delete(controller); }
}
async function providerResults(service, kind, credential, collection='popular', page=1) {
  if (credential!==providerCredential || !providerCollections(kind).some(s=>s.id===collection) || !providerPath(service,kind,'popular',page)) return [];
  const cacheKey=service+':'+kind+':'+collection+':'+page;
  const cached=providerLists.get(cacheKey);
  if(cached && Date.now()-cached.at<30*60000) return cached.rows;
  let rows;
  if(collection==='trending'){
    // TMDB weekly trending is global, not a service's own audience chart. Match only titles
    // returned by the selected US subscription catalog, keeping the weekly trending order.
    const [weekly,...pages]=await Promise.all([
      providerMetadata('trending/'+kind+'/week?language=en-US',credential),
      ...[1,2].map(n=>providerResults(service,kind,credential,'popular',n))
    ]);
    const available=new Set(pages.flat().map(m=>m.id));
    rows=providerResultRows(weekly,kind).filter(m=>available.has(m.id));
  }else{
    const path=providerPath(service,kind,collection,page);
    if(!path)return [];
    const response=await providerMetadata(path,credential);
    rows=providerResultRows(response,kind);
    rows.hasNext=Number.isInteger(response?.total_pages)?page<response.total_pages:rows.length===20;
  }
  if(credential===providerCredential){
    if(providerLists.size>=120)providerLists.delete(providerLists.keys().next().value);
    providerLists.set(cacheKey,{at:Date.now(),rows});
  }
  return rows;
}
function providerCard(m, collection, rank=0) {
  return `<button class="provider-poster card" data-id="tmdb:${m.id}" data-type="provider-title:${esc(collection)}" aria-label="${esc(m.name)}"><span class="provider-art"><span>${esc(m.name)}</span>${m.poster ? `<img loading="lazy" decoding="async" src="${esc(m.poster)}" alt="" onerror="this.remove()">` : ''}${rank?`<strong class="provider-rank" aria-hidden="true">${rank}</strong>`:''}</span><b>${esc(m.name)}</b><small>${esc(m.year)}${m.rating ? ' · ★ '+esc(m.rating) : ''}</small></button>`;
}
async function renderProvider(pg, args) {
  const service=HOME_PROVIDERS.find(s=>s.id===args?.service);
  if(!service)return go('home');
  const kind=args.kind==='tv'?'tv':'movie', epoch=pageEpoch, profile=acct.profile?.id;
  const collections=providerCollections(kind);
  const chosen=collections.find(s=>s.id===args.collection && s.id!=='trending');
  const valid=()=>pg.isConnected&&current==='provider'&&pageEpoch===epoch&&acct.profile?.id===profile;
  const goCollection=(id,source)=>{
    navStack.push({tab:current,arg:currentArgs,scroll:pg.scrollTop||0,focusId:source.dataset.id,focusType:source.dataset.type});
    go('provider',{service:service.id,kind,collection:id});
  };
  pg.innerHTML=`<section class="provider-page" style="--service-accent:${service.accent}"><header class="provider-header"><button class="btn" id="provider-back" aria-label="${chosen?'Back to service':'Back to Home'}">‹ ${chosen?esc(service.name):'Home'}</button><h1>${esc(service.name)}</h1><p>US subscription catalog · Availability varies</p></header><div class="provider-tabs" aria-label="Catalog type"><button data-kind="movie" aria-pressed="${kind==='movie'}">Movies</button><button data-kind="tv" aria-pressed="${kind==='tv'}">Series</button></div><div class="provider-genre-nav" aria-label="Browse by genre">${collections.filter(s=>s.id.startsWith('genre-')).map(s=>`<button data-collection="${s.id}" data-id="collection:${s.id}" data-type="provider-collection" aria-pressed="${chosen?.id===s.id}">${esc(s.title)}</button>`).join('')}</div><div id="provider-results"></div><p class="provider-credit">Catalog metadata: TMDB · Availability: JustWatch · Rankings use TMDB data, not service viewing charts; weekly trends match titles from the first two popularity pages. Browsing does not grant streaming access.</p></section>`;
  $('#provider-back',pg).onclick=()=>goBack();
  pg.querySelectorAll('[data-kind]').forEach(b=>b.onclick=()=>go('provider',{service:service.id,kind:b.dataset.kind,collection:chosen?.id==='new'||chosen?.id==='rated'||chosen?.id==='popular'?chosen.id:undefined}));
  pg.querySelectorAll('[data-collection]').forEach(b=>b.onclick=()=>goCollection(b.dataset.collection,b));
  const box=$('#provider-results',pg);
  const setup=message=>{
    box.innerHTML=`<div class="provider-state"><h2>${message?'Catalog unavailable':'Connect catalog metadata'}</h2><p>${esc(message||'Household catalog is not available. You can use your own TMDB API read access token for this session; it is never saved or shared with other profiles.')}</p><form id="provider-connect"><label for="provider-token">TMDB API read access token</label><input id="provider-token" type="password" autocomplete="off" spellcheck="false" required maxlength="4096"><button class="btn primary" type="submit">Connect for this session</button></form></div>`;
    $('#provider-connect',box).onsubmit=e=>{
      e.preventDefault();if(!valid())return;
      const input=$('#provider-token',box), credential=input.value.trim();input.value='';
      if(!/^[A-Za-z0-9._~+\/=-]{16,4096}$/.test(credential)){setup('Enter a valid TMDB API read access token.');return;}
      clearProviderCatalog();providerCredential=credential;
      go('provider',{service:service.id,kind,collection:chosen?.id});
    };
  };
  if(!providerCredential){
    box.innerHTML='<p class="provider-loading" role="status">Connecting to household catalog…</p>';
    const controller=new AbortController();providerController.add(controller);
    const timer=setTimeout(()=>controller.abort(),10000);
    try {
      const status=await sharedProviderRequest('status',controller.signal);
      if(!valid())return;
      if(status?.connected===true&&!providerCredential)providerCredential={shared:true,profile};
    }catch{/* Existing personal session connection is still available. */}
    finally{clearTimeout(timer);providerController.delete(controller);}
    if(!valid())return;
  }
  const credential=providerCredential;
  if(!credential){setup();return;}
  const active=()=>valid()&&providerCredential===credential;
  const footer='<p id="provider-status" role="status"></p>'+(credential.shared===true
    ?'<p class="provider-credit">Connected to household catalog.</p>'
    :'<button class="provider-disconnect" id="provider-disconnect">Disconnect catalog metadata</button>');
  let opening=false;
  const wireCards=root=>root.querySelectorAll('[data-type^="provider-title:"]').forEach(b=>b.onclick=async()=>{
    if(opening||!active())return;opening=true;b.setAttribute('aria-busy','true');
    const status=$('#provider-status',box);status.textContent='Looking up title details…';
    try{
      const id=Number(b.dataset.id.slice(5));if(!Number.isSafeInteger(id)||id<1)return;
      const ext=await providerMetadata(kind+'/'+id+'/external_ids',credential);
      if(!active())return;
      const tt=typeof ext.imdb_id==='string'&&/^tt\d+$/.test(ext.imdb_id)?ext.imdb_id:'';
      if(!tt){status.textContent='No verified title match is available.';return;}
      b.focus({preventScroll:true});currentArgs={...currentArgs,focusShelf:b.dataset.type.split(':')[1]};openTitle(kind==='tv'?'series':'movie',tt);
    }catch{if(active())status.textContent='Unable to look up this title. Try again.';}
    finally{opening=false;b.removeAttribute('aria-busy');}
  });
  const wireDisconnect=()=>{const b=$('#provider-disconnect',box);if(b)b.onclick=()=>{clearProviderCatalog();go('provider',{service:service.id,kind,collection:chosen?.id});};};
  if(chosen){
    box.innerHTML=`<h2 class="provider-browse-title">${esc(chosen.id==='popular'?'Browse catalog':chosen.title)}</h2><div class="provider-grid"></div><p class="provider-loading" role="status">Loading catalog…</p><button class="btn" id="provider-more" hidden>Load more</button>${footer}`;
    const grid=$('.provider-grid',box),loadBtn=$('#provider-more',box),notice=$('.provider-loading',box),seen=new Set();
    let page=1,busy=false;
    const more=async()=>{
      if(busy||!active())return;busy=true;loadBtn.disabled=true;notice.textContent='Loading catalog…';
      try{
        const rows=await providerResults(service.id,kind,credential,chosen.id,page);
        if(!active())return;
        const fresh=rows.filter(x=>!seen.has(x.id)&&seen.add(x.id));
        grid.insertAdjacentHTML('beforeend',fresh.map(m=>providerCard(m,chosen.id)).join(''));
        wireCards(grid);
        notice.textContent=seen.size?(fresh.length?'':'No more titles found.'):'No titles found. Try another genre.';
        page++;currentArgs={...currentArgs,loadedPages:page-1};loadBtn.hidden=!rows.hasNext||page>20;
      }catch{if(active()){notice.textContent='Could not load catalog. Try again.';loadBtn.hidden=false;loadBtn.textContent='Retry';}}
      finally{busy=false;loadBtn.disabled=false;if(active()&&notice.textContent!=='Could not load catalog. Try again.')loadBtn.textContent='Load more';}
    };
    loadBtn.onclick=more;wireDisconnect();await more();
    const restorePages=Math.min(20,Math.max(1,Number(args.loadedPages)||1));
    while(active()&&page<=restorePages&&!loadBtn.hidden&&loadBtn.textContent!=='Retry')await more();
    return;
  }
  const top=collections[0],restoreShelf=collections.find(s=>s.id===args.focusShelf&&s.id!==top.id),rest=collections.slice(1).filter(s=>s!==restoreShelf);
  box.innerHTML=`<div class="provider-hub">${collections.map(s=>`<section class="provider-feature" data-shelf="${s.id}"><div class="provider-feature-head"><h2>${esc(s.title)}</h2>${s.id==='trending'?'':`<button data-all="${s.id}" data-id="shelf:${s.id}" data-type="provider-collection">${s.id==='popular'?'Browse all':'See all'}</button>`}</div><div class="provider-shelf-content" aria-live="polite"><p class="provider-loading">Loading catalog…</p></div></section>`).join('')}</div>${footer}`;
  wireDisconnect();box.querySelectorAll('[data-all]').forEach(b=>b.onclick=()=>goCollection(b.dataset.all,b));
  const draw=async s=>{
    const shelf=box.querySelector('[data-shelf="'+s.id+'"]'),inner=$('.provider-shelf-content',shelf);
    if(!active())return;
    try{
      const rows=await providerResults(service.id,kind,credential,s.id);
      if(!active())return;
      const picks=rows.slice(0,s.rank?10:12);
      if(!picks.length){inner.textContent=s.id==='trending'?'No weekly trending matches in this catalog yet.':'No titles in this collection yet.';inner.classList.add('provider-empty');return;}
      inner.innerHTML=`<div class="provider-track">${picks.map((m,i)=>providerCard(m,s.id,s.rank?i+1:0)).join('')}</div><div class="provider-arrows"><button aria-label="Scroll ${esc(s.title)} left">‹</button><button aria-label="Scroll ${esc(s.title)} right">›</button></div>`;
      const track=$('.provider-track',inner),arrows=inner.querySelectorAll('.provider-arrows button');
      arrows[0].onclick=()=>track.scrollBy({left:-track.clientWidth*.85,behavior:'smooth'});
      arrows[1].onclick=()=>track.scrollBy({left:track.clientWidth*.85,behavior:'smooth'});
      wireCards(inner);
    }catch{if(active()){inner.innerHTML='<p class="provider-empty">Catalog temporarily unavailable.</p><button class="btn sm">Retry</button>';$('.btn',inner).onclick=()=>draw(s);}}
  };
  // First paint only needs the most popular collection. Other rows load one at a time when near the viewport.
  await draw(top);if(!active())return;if(restoreShelf)await draw(restoreShelf);if(!active())return;
  let queue=Promise.resolve();
  const enqueue=s=>{queue=queue.then(()=>active()?draw(s):undefined);};
  if(typeof IntersectionObserver==='function'){
    const observer=new IntersectionObserver(entries=>{
      if(!active()){observer.disconnect();return;}
      for(const entry of entries)if(entry.isIntersecting){observer.unobserve(entry.target);const s=rest.find(v=>v.id===entry.target.dataset.shelf);if(s)enqueue(s);}
    },{root:pg,rootMargin:'250px'});
    rest.forEach(s=>observer.observe(box.querySelector('[data-shelf="'+s.id+'"]')));
    // Detach observer as soon as another page replaces this hub.
    const cleanup=new MutationObserver(()=>{if(!active()){observer.disconnect();cleanup.disconnect();}});
    cleanup.observe(pg,{childList:true});
  }else rest.forEach(enqueue);
}

let homeEpoch=0;
async function renderHome(pg) {
  const epoch=++homeEpoch,pid=acct.profile && acct.profile.id;
  const valid=()=>pg.isConnected && current==='home' && epoch===homeEpoch && acct.profile && acct.profile.id===pid;
  pg.innerHTML = '<div class="spin"></div>';
  // The big picture opens on what you were watching (started, not finished, a real title)
  const rw = acct.watch.find(w => ttOf(w.id) && !w.next && w.dur > 0 && w.pos > 60000 && w.dur - w.pos > 120000);
  const rwType = rw && (rw.s || rw.e) ? 'series' : 'movie';
  const rwId = rw && ttOf(rw.id);
  const slides = [];
  let resumeMeta = null;
  if (rwId) metaOf(rwType, rwId).then(m => {
    resumeMeta = m;
    if (m && valid() && slides[0]?.w === rw) Object.assign(slides[0].m, m, {id: rwId, type:rwType});
  });
  // Resume does not depend on a third metadata request before first paint.
  const [mv, sr] = await Promise.all([catalog('movie'), catalog('series')]);
  const rm = rwId && (resumeMeta || cache.get(`${CM}/meta/${rwType}/${rwId}.json`)?.v?.meta || (rwType === 'series' ? sr : mv).find(m => m.id === rwId) || { id: rwId, name: rw.title, background: bgOf(rwId) });
  if (!valid()) return;
  const isTt = m => m && m.id && m.id.startsWith('tt');
  if (rm) slides.push({ m: Object.assign({ type: rwType }, rm, { id: ttOf(rw.id) }), w: rw });
  mv.filter(isTt).slice(0, 4).forEach(m => slides.push({ m: Object.assign({ type: 'movie' }, m), label: 'Popular movie' }));
  sr.filter(isTt).slice(0, 3).forEach(m => slides.push({ m: Object.assign({ type: 'series' }, m), label: 'Popular series' }));
  const seen = new Set(acct.watch.map(w=>ttOf(w.id)).filter(Boolean));
  const takeUnique=(l,n)=>l.filter(m=>m.id && !seen.has(m.id)).slice(0,n).filter(m=>{if(seen.has(m.id))return false;seen.add(m.id);return true;});
  const topM = mv.filter(isTt).slice(0, 10), topS = sr.filter(isTt).slice(0, 10);
  const ranked = [...new Set([...topM,...topS].map(m=>m.id))]; ranked.forEach(id=>seen.add(id));
  const genreRows = [['Action', 'movie', 'Action'], ['Laugh Out Loud', 'movie', 'Comedy'], ['Binge-worthy Crime', 'series', 'Crime'], ['Sci-Fi & Fantasy', 'movie', 'Sci-Fi'], ['Edge-of-Your-Seat Thrillers', 'movie', 'Thriller'], ['Family Movie Night', 'movie', 'Family'], ['Drama Series', 'series', 'Drama'], ['Animation', 'movie', 'Animation']];
  pg.innerHTML = `${lmHeroHtml()}<div class="lm-body"><div class="lm-main">${continueRow()}${providerTilesHtml()}<div class="lm-toprow t10b">${rowHtml('Top 10 Movies', topM.map((m,k)=>cardHtml(m,'movie',{rank:k+1})).join(''))}</div><div class="lm-toprow t10b">${rowHtml('Top 10 Series', topS.map((m,k)=>cardHtml(m,'series',{rank:k+1})).join(''))}</div><div id="watchnow"></div><div id="livenow"></div><div id="newrow"></div><div id="mylistrow"></div><div id="picksrow"></div><div id="forurow"></div><div id="pickedrow"></div><div id="cinema-curated"></div>
    ${rowHtml('Popular Movies', takeUnique(mv, 30).map(m => cardHtml(m, 'movie')).join(''), 'movie')}
    ${rowHtml('Popular TV Shows', takeUnique(sr, 30).map(m => cardHtml(m, 'series')).join(''), 'series')}
    <div id="genres"></div></div>${webLook ? '' : lmSideHtml()}</div><div style="height:60px"></div>`;
  lmHeroWire(pg, slides);
  lmSideWire(pg, { movie: topM, series: topS });
  newEpisodes().then(l => { if (valid() && l.length && $('#newrow')) { $('#newrow').innerHTML = rowHtml('New Episodes This Week', l.map(x => cardHtml(x.meta, 'series')).join('')); wireRows($('#newrow')); } });
  if (acct.mylist.length) myListItems(30).then(l => { if (valid() && l.length && $('#mylistrow')) { $('#mylistrow').innerHTML = rowHtml('My List', l.map(m => cardHtml(m, m.type)).join('')); wireRows($('#mylistrow')); } });
  if (acct.onboard) forYouRows($('#forurow', pg), valid);
  if (GUEST) guestPicks().then(l => { if (valid() && l.length && $('#picksrow')) { $('#picksrow').innerHTML = rowHtml('Picked by Med', l.map(m => cardHtml(m, m.type)).join('')); wireRows($('#picksrow')); } });
  drawWatchNow();
  handoff(pg);
  wireProviderTiles(pg); wireRows(pg); wireContinue(pg);
  pg.querySelectorAll('[data-more]').forEach(s => s.onclick = () => go(s.dataset.more === 'movie' ? 'movies' : 'shows'));
  // Live games come after the rows are on screen (several score requests; never in the way of the first picture)
  setTimeout(() => { if (valid()) liveNowRow($('#livenow', pg), valid); }, 400);
  // Lower shelves load after first paint, not one request per service at startup.
  const year=String(new Date().getFullYear());
  (async()=>{
    for (const [label,type,id,extra] of [['Movies this year','movie','year','genre='+year],['Series this year','series','year','genre='+year],['Critically Acclaimed','movie','imdbRating',''],['Highly Rated Series','series','imdbRating','']]) {
      if(!valid())return;
      const list=takeUnique((await catalog(type,extra,id)).filter(isTt),20);
      if(!valid())return;
      if(list.length){ const shelf=$('#cinema-curated',pg); if(!shelf)return; shelf.insertAdjacentHTML('beforeend',rowHtml(label,list.map(m=>cardHtml(m,type)).join(''))); wireRows(shelf.lastElementChild); }
    }
  })().catch(()=>{});
  const watched=acct.watch.filter(w=>ttOf(w.id)).slice(0,4);
  const genres=await Promise.all(watched.map(w=>metaOf(w.s||w.e?'series':'movie',ttOf(w.id))));
  if(!valid())return;
  const counts=new Map();for(const g of genres.flatMap(x=>x && x.genres || []))counts.set(g,(counts.get(g)||0)+1);
  const best=[...counts.entries()].sort((a,b)=>b[1]-a[1])[0];
  if(best){const picks=await Promise.all(['movie','series'].map(type=>catalog(type,'genre='+encodeURIComponent(best[0]))));if(!valid())return;const l=takeUnique(picks.flat(),20);if(l.length){$('#pickedrow',pg).innerHTML=rowHtml('Picked for '+(acct.profile.name||'you'),l.map(m=>cardHtml(m,m.type)).join(''));wireRows($('#pickedrow',pg));}}
  for (const [title, type, g] of genreRows) {
    const l = await catalog(type, 'genre=' + encodeURIComponent(g));
    if (!valid() || !$('#genres')) return;
    const unique=takeUnique(l,30);
    if (unique.length) { $('#genres').insertAdjacentHTML('beforeend', rowHtml(title, unique.map(m => cardHtml(m, type)).join(''))); wireRows($('#genres').lastElementChild); }
  }
}

// ------------------------------------------------------------------ Lemovie look (Dec 2026): big picture, Top 10 panel, live games
function lmHeroHtml() {
  return `<section class="lmh" id="lmh"><div class="lmh-bg"></div><div class="lmh-bg"></div><div class="lmh-sh"></div>
    <div class="lmh-in"><span class="lmchip red" id="lmk"></span><div class="lmh-t" id="lmt"></div><div class="lmh-m" id="lmm"></div><div class="lmh-p" id="lmp"></div><p class="lmh-d" id="lmd"></p>
    <div class="lmh-b"><button class="sk pri" id="lmplay"></button><button class="sk" id="lminfo"><span>Details</span></button></div></div><div class="lmh-dots" id="lmdots"></div></section>`;
}
function lmHeroWire(pg, slides) {
  clearInterval(lmHeroWire.t);
  const root = $('#lmh', pg); if (!root || !slides.length) { if (root) root.remove(); return; }
  if(webLook){
    root.classList.add('hb');
    $('#lminfo',root).insertAdjacentHTML('beforebegin','<button id="fofSave" class="sk"></button>');
    const inf=$('#lminfo',root); inf.className='sk rnd'; inf.setAttribute('aria-label','Details'); inf.title='Details';
    inf.innerHTML='<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><circle cx="12" cy="12" r="9.2" fill="none" stroke="currentColor" stroke-width="1.9"/><path d="M12 10.8v5.6" stroke="currentColor" stroke-width="2.1" stroke-linecap="round"/><circle cx="12" cy="7.6" r="1.25" fill="currentColor"/></svg>';
  }
  const layers = [...root.querySelectorAll('.lmh-bg')]; let front = 0, i = 0, hold = false;
  $('#lmdots', root).innerHTML = slides.length > 1 ? slides.map((_, k) => `<button data-k="${k}" aria-label="Show title ${k + 1}"></button>`).join('') : '';
  const show = k => {
    i = (k + slides.length) % slides.length;
    const s = slides[i], m = s.m, tt = ttOf(m.id) || m.id, type = m.type === 'series' ? 'series' : 'movie';
    const bg = m.background || bgOf(tt);
    // The next picture is decoded before it fades in over the old one (two layers, only opacity changes)
    const im = new Image(); im.decoding = 'async';
    im.onload = im.onerror = () => { if (!root.isConnected || slides[i] !== s) return; const n = layers[1 - front]; n.style.backgroundImage = `url("${bg}")`; n.classList.add('on'); layers[front].classList.remove('on'); front = 1 - front; };
    im.src = bg;
    if(webLook){
      const save=$('#fofSave',root);
      save.textContent=acct.mylist.includes('stremio:'+tt)?'✓ In My List':'+ My List';
      save.onclick=async()=>{
        const on=await toggleMyList('stremio:'+tt);
        if(slides[i]===s)save.textContent=on?'✓ In My List':'+ My List';
      };
    }
    const rs = s.w || acct.watch.find(w => ttOf(w.id) === tt && !w.next);
    $('#lmk', root).textContent = s.w ? (s.w.s ? `Continue · S${s.w.s} E${s.w.e}` : 'Continue watching') : (s.label || (type === 'series' ? 'Series' : 'Movie'));
    const t = $('#lmt', root); t.textContent = '';
    const h = document.createElement('h1'); h.textContent = String(m.name || '').replace(/\s*S\d+\s*E\d+\s*$/i, '');
    t.appendChild(h);
    if (/^tt\d+$/.test(tt)) {
      const lg=document.createElement('img'); lg.alt=h.textContent; lg.className='cinema-title-logo'; lg.decoding='async';
      lg.onload=()=>{if(root.isConnected && slides[i]===s && h.parentNode===t)h.replaceWith(lg);};
      lg.src=m.logo || logoOf(tt);
    }
    const r = parseFloat(m.imdbRating);
    $('#lmm', root).innerHTML = webLook ? heroMetaB(m, type) : [String(m.releaseInfo || m.year || '').slice(0, 4), type === 'series' ? 'Series' : 'Movie', r > 0 ? `${STAR} ${r.toFixed(1)}` : '', (m.genres || [])[0] ? esc(m.genres[0]) : '', m.runtime ? esc(m.runtime) : ''].filter(Boolean).map(x => `<span>${x}</span>`).join('');
    const pr = rs && rs.dur > 0 && !rs.next ? Math.min(100, Math.round(rs.pos * 100 / rs.dur)) : 0;
    $('#lmp', root).innerHTML = pr ? `<i><b style="width:${pr}%"></b></i><span>${Math.max(1, Math.round((rs.dur - rs.pos) / 60000))} min left</span>` : '';
    $('#lmd', root).textContent = webLook ? heroSentences(m.description || '') : (m.description || '');
    $('#lmplay', root).innerHTML = `<span><i class=ic-play></i>${rs ? (rs.s ? `Resume S${rs.s} E${rs.e}` : 'Resume') : 'Play'}</span>`;
    if (rs) warmVod($('#lmplay', root), () => cwReq(rs,tt));
    $('#lmplay', root).onclick = () => rs ? watch(cwReq(rs, tt)) : openTitle(type, m.id, true);
    $('#lminfo', root).onclick = () => openTitle(type, m.id);
    root.querySelectorAll('#lmdots button').forEach((b, k) => b.classList.toggle('on', k === i));
    // No forced synchronous layout during carousel changes. The decoded backdrop alone fades in.
    $('.lmh-in', root).classList.add('in');
  };
  root.querySelectorAll('#lmdots button').forEach(b => b.onclick = () => show(+b.dataset.k));
  root.addEventListener('mouseenter', () => hold = true); root.addEventListener('mouseleave', () => hold = false);
  show(0);
  // Turns every 8 s while it is in view and the window is shown; waits while the pointer rests on it
  if (slides.length > 1) lmHeroWire.t = setInterval(() => {
    if (!root.isConnected) return clearInterval(lmHeroWire.t);
    if(root.matches(':focus-within')||window.matchMedia('(prefers-reduced-motion: reduce)').matches)return;
    if (hold || document.hidden || ($('#page') && $('#page').scrollTop > root.offsetHeight * 0.6) || !$('#player').classList.contains('hidden')) return;
    show(i + 1);
  }, 8000);
}
// Option B (Dec 2026): "2026 · Documentary · 2 h 55 min · ★ 7.9", same as the TV
function heroRuntime(v) {
  const n = parseInt(String(v || ''), 10); if (!(n > 0)) return '';
  return n >= 60 ? `${Math.floor(n / 60)} h${n % 60 ? ` ${n % 60} min` : ''}` : `${n} min`;
}
function heroMetaB(m, type) {
  const y = String(m.releaseInfo || m.year || '').slice(0, 4), r = parseFloat(m.imdbRating);
  const g = (m.genres || [])[0] || (type === 'series' ? 'Series' : 'Movie');
  const rt = type === 'series' ? '' : heroRuntime(m.runtime);
  return [y ? `<b>${esc(y)}</b>` : '', esc(g), rt, r > 0 ? `${STAR} ${r.toFixed(1)}` : ''].filter(Boolean).map(x => `<span>${x}</span>`).join('');
}
// Whole sentences up to max characters, the same rule as the TV (TitleText.sentences)
function heroSentences(s, max = 150) {
  const t = String(s).trim().replace(/\s+/g, ' '); if (t.length <= max) return t;
  let end = -1; for (const m of t.matchAll(/[.!?](?=\s|$)/g)) { if (m.index + 1 <= max) end = m.index + 1; else break; }
  if (end >= max / 3) return t.slice(0, end);
  const cut = t.slice(0, max - 1), sp = cut.lastIndexOf(' ');
  return (sp > max / 2 ? cut.slice(0, sp) : cut).replace(/[,;:\- ]+$/, '') + '…';
}
function lmSideHtml() {
  return `<aside class="lms"><div class="lmk">This week</div><h3>Top 10 on FOF</h3><div class="lms-tg"><button class="on" data-t="movie">Movies</button><button data-t="series">TV Shows</button></div><ol class="lms-l"></ol></aside>`;
}
function lmSideWire(pg, lists) {
  const side = $('.lms', pg); if (!side) return;
  const draw = t => {
    $('.lms-l', side).innerHTML = (lists[t] || []).map((m, k) => {
      const r = parseFloat(m.imdbRating), y = String(m.releaseInfo || m.year || '').slice(0, 4);
      return `<li class="lmr" data-type="${t}" data-id="${esc(m.id)}" tabindex="0"><b>${String(k + 1).padStart(2, '0')}</b><img loading="lazy" decoding="async" src="${esc(posterOf(m))}" alt=""><div><span>${esc(m.name)}</span><small>${[y ? esc(y) : '', r > 0 ? `${STAR} ${r.toFixed(1)}` : ''].filter(Boolean).join(' · ')}</small></div></li>`;
    }).join('');
    side.querySelectorAll('.lmr').forEach(el => el.onclick = () => openTitle(el.dataset.type, el.dataset.id));
  };
  side.querySelectorAll('.lms-tg button').forEach(b => b.onclick = () => { side.querySelectorAll('.lms-tg button').forEach(x => x.classList.toggle('on', x === b)); draw(b.dataset.t); });
  draw('movie');
}
async function liveNowRow(el, valid) {
  if (!el) return;
  const lists = await Promise.all(leaguesForSport('all').map(l => scoreboard(l[2]).then(gs => (gs || []).map(g => Object.assign(g, { league: l[1] }))).catch(() => [])));
  if (!valid() || !el.isConnected) return;
  const seen = new Set(), live = lists.flat().filter(g => g.state === 'in' && g.home && g.away && !seen.has(g.id) && seen.add(g.id)).slice(0, 12);
  if (!live.length) return;
  el.innerHTML = rowHtml('Live Now', live.map(g => `<div class="card lmlive" tabindex="0" data-sport="1"><div class="lml-k"><span class="lml-dot"></span>LIVE · ${esc(g.detail || '')}</div>${[g.away, g.home].map(t => `<div class="lml-t">${t.logo ? `<img loading="lazy" decoding="async" src="${esc(t.logo)}" alt="" onerror="this.style.visibility='hidden'">` : '<i></i>'}<span>${esc(t.short || t.name)}</span><b>${esc(t.score == null ? '' : t.score)}</b></div>`).join('')}<div class="lml-l">${esc(g.league || '')}${g.nets.length ? ' · ' + esc(g.nets.slice(0, 2).join(', ')) : ''}</div></div>`).join(''), null);
  wireRows(el);
  el.querySelectorAll('[data-sport]').forEach(c => c.onclick = () => go('sports'));
}

async function myListItems(max) {
  const ids = acct.mylist.map(ttOf).filter(Boolean).slice(0, max);
  const metas = [];
  for (let i = 0; i < ids.length; i += 8) metas.push(...await Promise.all(ids.slice(i, i + 8).map(async tt => (await metaOf('series', tt)) || (await metaOf('movie', tt)))));
  return metas.filter(Boolean);
}
async function renderMyList(pg) {
  const epoch = pageEpoch;
  pg.innerHTML = '<div class="search"><h1 style="font-size:40px;margin:0 0 24px">My List</h1><div class="grid" id="ml"><div class="spin" style="grid-column:1/-1"></div></div></div>';
  const l = await myListItems(120);
  if (pageEpoch !== epoch || current !== 'mylist' || !$('#ml')) return;
  $('#ml').innerHTML = l.length ? l.map(m => cardHtml(m, m.type, { poster: true })).join('') : '<div class="fof-state" style="grid-column:1/-1"><h2>Your list is empty</h2><p>Save movies and series from any title page. Your list follows your profile across devices.</p></div>';
  wireRows($('#ml'));
}

async function renderCategory(pg, type) {
  const epoch = pageEpoch;
  const name = type === 'movie' ? 'Movies' : 'TV Shows';
  pg.innerHTML = '<div class="spin"></div>';
  const top = await catalog(type);
  if (pageEpoch !== epoch || !pg.isConnected || current !== (type === 'movie' ? 'movies' : 'shows')) return;
  const m = top.find(x => x.id && x.id.startsWith('tt')) || top[0];
  const genres = type === 'movie' ? ['Action', 'Comedy', 'Drama', 'Thriller', 'Horror', 'Sci-Fi', 'Romance', 'Animation', 'Documentary', 'Family', 'Crime', 'Adventure']
    : ['Drama', 'Comedy', 'Crime', 'Action', 'Sci-Fi', 'Reality-TV', 'Animation', 'Documentary', 'Mystery', 'Fantasy'];
  pg.innerHTML = `${lmHeroHtml()}<div class="nvgen"><span class="nvname">${name}</span><button class="on" data-all="1">All</button>${genres.map(g => `<button data-g="${g}">${g}</button>`).join('')}</div>
    ${rowHtml(`Top ${name} Today`, top.slice(0, 10).map(x => cardHtml(x, type)).join(''))}
    ${rowHtml('Popular ' + name, top.slice(10, 40).map(x => cardHtml(x, type)).join(''))}<div id="genres"></div><div style="height:60px"></div>`;
  lmHeroWire(pg, top.filter(x => x.id && x.id.startsWith('tt')).slice(0, 6).map((x, i) => ({ m: Object.assign({ type }, x), label: `#${i + 1} in ${name} today` })));
  wireRows(pg);
  pg.querySelectorAll('.nvgen [data-g]').forEach(b => b.onclick = async () => {
    const g = b.dataset.g; pg.querySelectorAll('.nvgen button').forEach(x => x.classList.toggle('on', x === b));
    const l = await catalog(type, 'genre=' + encodeURIComponent(g));
    if (pageEpoch !== epoch || !b.isConnected || !b.classList.contains('on')) return;
    $('#genres').innerHTML = `<section class="search" style="padding-top:20px"><div class="grid"><h4>${esc(name)} · ${esc(g)}</h4>${l.map(x => cardHtml(x, type, { poster: true })).join('')}</div></section>`;
    wireRows($('#genres')); $('#genres').scrollIntoView({ behavior: 'smooth' });
  });
  const allTab = $('.nvgen [data-all]', pg);
  const shelves = new Map();
  const drawShelves = () => {
    if (!allTab?.classList.contains('on') || pageEpoch !== epoch) return;
    $('#genres',pg).innerHTML = [...shelves.values()].join('');
    wireRows($('#genres',pg));
  };
  if (allTab) allTab.onclick = () => {
    pg.querySelectorAll('.nvgen button').forEach(x => x.classList.toggle('on', x === allTab));
    drawShelves();
    pg.scrollTo ? pg.scrollTo({ top: 0, behavior: 'smooth' }) : window.scrollTo({ top: 0, behavior: 'smooth' });
  };
  for (const g of genres.slice(0, 8)) {
    const l = await catalog(type, 'genre=' + encodeURIComponent(g));
    if (pageEpoch !== epoch || !$('#genres') || current !== (type === 'movie' ? 'movies' : 'shows')) return;
    if (l.length) {
      const html = rowHtml(g, l.slice(0, 30).map(x => cardHtml(x, type)).join(''));
      shelves.set(g, html);
      if (allTab?.classList.contains('on')) { $('#genres').insertAdjacentHTML('beforeend', html); wireRows($('#genres').lastElementChild); }
    }
  }
}

// ------------------------------------------------------------------ title page
async function renderDetail(pg, { type, id, play }) {
  const epoch = pageEpoch;
  pg.innerHTML = '<div class="spin"></div>';
  const m = await metaOf(type, id);
  if (!pg.isConnected || epoch !== pageEpoch || current !== 'detail') return;
  if (!m) { pg.innerHTML = '<div class="search"><div class="fof-state"><h2>Title unavailable</h2><p>We could not load the title details. Your library has not changed.</p><button class="btn primary" id="retry-title">Try again</button></div></div>'; $('#retry-title',pg).onclick=()=>go('detail',{type,id,play}); return; }
  const seasons = type === 'series' ? [...new Set((m.videos || []).map(v => v.season).filter(s => s > 0))].sort((a, b) => a - b) : [];
  const resume = acct.watch.find(w => ttOf(w.id) === id);
  let season = resume && resume.s && seasons.includes(resume.s) ? resume.s : seasons[0];
  const runtime = m.runtime ? esc(m.runtime) : '';
  const kindWord = type === 'series' ? 'show' : 'movie';
  const yr = String(m.releaseInfo || m.year || '').slice(0, 4), rt = parseFloat(m.imdbRating);
  // Cast with photos when the catalog has them (app_extras), otherwise the names with initials
  const castL = ((m.app_extras && m.app_extras.cast) || []).filter(c => c && c.name).slice(0, 14);
  const castN = castL.length ? castL : (m.cast || []).slice(0, 14).map(n => ({ name: n }));
  const ini = n => String(n).split(/\s+/).map(w => w[0] || '').join('').slice(0, 2).toUpperCase();
  const facts = [['Rating', rt > 0 ? rt.toFixed(1) + ' / 10' : ''], ['Released', m.released ? new Date(m.released).getFullYear() : yr], ['Runtime', runtime],
    [type === 'series' ? 'Seasons' : 'Director', type === 'series' ? (seasons.length ? String(seasons.length) : '') : (m.director || []).slice(0, 2).join(', ')], ['Genres', (m.genres || []).slice(0, 3).join(', ')], ['Language', m.language || m.country || '']].filter(f => f[1]);
  pg.innerHTML = `<div class="detail lmd"><div class="hero"><div class="bg" style="background-image:url('${esc(m.background || bgOf(id))}')"></div><div class="shade"></div>
    <div class="info"><button class="btn gl round" id="back" title="Back" aria-label="Back"><i class=ic-chevl></i></button>
      <div class="dl"><div class="dr">
      <span class="lmchip red">${type === 'series' ? 'SERIES' : 'MOVIE'}</span>
      <img class="logo" src="${esc(m.logo || logoOf(id))}" onerror="this.outerHTML='<h1 class=htitle>${esc(m.name).replace(/'/g, '&#39;')}</h1>'">
      <div class="meta">${rt > 0 ? `<span class="rt">${STAR} ${rt.toFixed(1)}</span>` : ''}<span>${esc(yr)}</span>${runtime ? `<span>${runtime}</span>` : ''}${seasons.length ? `<span>${seasons.length} Season${seasons.length > 1 ? 's' : ''}</span>` : ''}</div>
      ${(m.genres || []).length ? `<div class="dgen">${esc(m.genres.slice(0, 3).join(' · '))}</div>` : ''}
      <p class="desc">${esc(m.description || '')}</p>
      <div class="btns"><button class="btn primary sk pri" id="dplay"><span><i class=ic-play></i>${resume ? (resume.s ? `Resume S${resume.s} E${resume.e}` : 'Resume') : (type === 'series' ? 'Play' : 'Watch now')}</span></button>${m.trailers && m.trailers.length ? '<button class="btn sk" id="trl"><span>Trailer</span></button>' : ''}<button class="btn sk" id="mlb"><span>${acct.mylist.includes('stremio:' + id) ? '<i class=ic-check></i>In My List' : '<i class=ic-plus></i>My List'}</span></button></div>
    </div></div></div></div>
    <nav class="dtabs"><a data-j="d-ov" class="on" tabindex="0">Overview</a>${type === 'series' ? '<a data-j="d-eps" tabindex="0">Episodes</a>' : ''}${castN.length ? '<a data-j="d-cast" tabindex="0">Cast</a>' : ''}<a data-j="more" tabindex="0">More like this</a></nav>
    ${type === 'series' ? `<div class="section epc" id="d-eps"><div class="epch"><h3><span class="sl">/</span>Episodes</h3>${seasons.length > 12 ? `<button class="sgall" id="sgall">All ${seasons.length} seasons</button>` : ''}</div><div class="seasons" id="seasons"></div><div class="sgrid" id="sgrid" hidden></div><div class="strip"><button class="arrow l"><i class=ic-chevl></i></button><div class="track" id="eplist"></div><button class="arrow r"><i class=ic-chevr></i></button></div><div class="epinfo" id="epinfo"></div></div>` : ''}
    <section class="dabout" id="d-ov"><div><h3>About this ${kindWord}</h3><p>${esc(m.description || 'No description yet.')}</p></div>${facts.length ? `<dl>${facts.map(([k, v]) => `<div><dt>${k}</dt><dd>${esc(v)}</dd></div>`).join('')}</dl>` : ''}</section>
    ${castN.length ? `<section class="dcastw" id="d-cast"><h3>Cast</h3><div class="dcast">${castN.map(c => `<div class="dc"><span class="dca">${c.photo ? `<img loading="lazy" decoding="async" src="${esc(c.photo)}" alt="" onerror="this.remove()">` : ''}${esc(ini(c.name))}</span><b>${esc(c.name)}</b>${c.character ? `<small>${esc(c.character)}</small>` : ''}</div>`).join('')}</div></section>` : ''}
    <div id="more"></div><div style="height:60px"></div></div>`;
  pg.querySelectorAll('.dtabs a').forEach(a => a.onclick = () => { const t = document.getElementById(a.dataset.j); pg.querySelectorAll('.dtabs a').forEach(x => x.classList.toggle('on', x === a)); if (t) t.scrollIntoView({ behavior: 'smooth', block: 'start' }); });
  $('#back').onclick = goBack;
  trailerIn($('.detail .hero', pg), type, id);
  // Instant Play: look up the sources of what Play would start (the movie, or the episode to resume / the first one)
  if (acct.addons.length || acct.playlist) {
    const ep = type === 'series' ? (resume && resume.s ? { season: resume.s, episode: resume.e } : (m.videos || []).filter(v => v.season === season).sort((a, b) => a.episode - b.episode)[0]) : null;
    if (type !== 'series' || ep) setTimeout(() => streamsFor({ type, id, season: ep && ep.season, episode: ep && ep.episode }).catch(() => {}), 300);
  }
  if (!GUEST && session) {   // the owner shares a title with every guest ("Picked by Med" on their Home)
    const sh = document.createElement('button'); sh.className = 'btn sk'; sh.id = 'shg';
    const label = on => `<span>${on ? 'Shared with guests' : 'Share with guests'}</span>`;
    ownerPicks().then(l => { sh.innerHTML = label(l.some(x => x.id === id)); });
    sh.innerHTML = label(false);
    sh.onclick = async () => { try { const on = await rpc('fof_pick_toggle', { p_id: id, p_type: type, p_name: m.name || '' }); ownerPicks.l = null; sh.innerHTML = label(on); toast(on ? 'Guests see it under Picked by Med' : 'Removed from Picked by Med', 2000); } catch (e) { toast('Could not share this title.'); } };
    $('#mlb').after(sh);
  }
  $('#mlb').onclick = async () => { const on = await toggleMyList('stremio:' + id); $('#mlb').innerHTML = on ? '<span><i class=ic-check></i>In My List</span>' : '<span><i class=ic-plus></i>My List</span>'; toast(on ? 'Added to My List' : 'Removed from My List', 1800); };
  if (m.trailers && m.trailers.length) $('#trl').onclick = () => window.open('https://www.youtube.com/watch?v=' + m.trailers[0].source);
  const epsOf = s => (m.videos || []).filter(v => v.season === s).sort((a, b) => a.episode - b.episode);
  // Same as the TV (layout C): seasons across the top, one row of wide episode cards with the title on the picture,
  // and the episode under the pointer described below. Opens at the episode you are on.
  const epDate = d => { const t = d ? new Date(d) : null; return t && !isNaN(t) ? t.toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' }) : ''; };
  const showInfo = v => {
    const isRes = resume && resume.s === v.season && resume.e === v.episode;
    $('#epinfo').innerHTML = `<div class="eit"><b>S${v.season} E${v.episode} · ${esc(v.name || v.title || 'Episode ' + v.episode)}</b><span>${esc(epDate(v.released))}${isRes && resume.dur ? ' · ' + Math.max(1, Math.round((resume.dur - resume.pos) / 60000)) + ' min left' : ''}</span></div><p>${esc(v.overview || v.description || '')}</p>`;
  };
  const drawSeason = () => {
    $('#seasons').innerHTML = seasons.map(s => `<button data-s="${s}" class="${s === season ? 'on' : ''}">Season ${s}</button>`).join('');
    const eps = epsOf(season);
    $('#eplist').innerHTML = eps.map(v => {
      const isRes = resume && resume.s === v.season && resume.e === v.episode;
      const pr = isRes && resume.dur ? Math.round(resume.pos * 100 / resume.dur) : 0;
      return `<div class="card nv ep2${isRes ? ' cur' : ''}${v.thumbnail ? ' ld' : ''}" data-e="${v.episode}" tabindex="0">${v.thumbnail ? `<img loading="lazy" decoding="async" src="${esc(v.thumbnail)}" onload="this.classList.add('in');this.parentNode.classList.remove('ld')" onerror="this.parentNode.classList.remove('ld');this.remove()">` : ''}<i></i>${isRes ? '<span class="epnow">Resume</span>' : ''}<b class="nt"><small>E${v.episode}</small> ${esc(v.name || v.title || 'Episode ' + v.episode)}</b>${pr ? `<div class="prog"><i style="width:${pr}%"></i></div>` : ''}</div>`;
    }).join('');
    document.querySelectorAll('#seasons button').forEach(b => b.onclick = () => { season = +b.dataset.s; drawSeason(); });
    const onTab = $('#seasons button.on');
    if (onTab) { const row = $('#seasons'); row.scrollLeft = Math.max(0, onTab.offsetLeft - row.clientWidth / 2 + onTab.offsetWidth / 2); }
    document.querySelectorAll('#eplist .ep2').forEach(e => {
      const v = eps.find(x => x.episode === +e.dataset.e);
      e.onclick = () => watch({ type, id, name: m.name, season, episode: +e.dataset.e, start: resume && resume.s === season && resume.e === +e.dataset.e ? resume.pos : 0 });
      warmVod(e, () => ({type,id,season,episode:+e.dataset.e}));
      e.onmouseenter = e.onfocus = () => showInfo(v);
    });
    const strip = $('.epc .strip'), t = $('#eplist');
    $('.arrow.l', strip).onclick = () => t.scrollBy({ left: -t.clientWidth * 0.85 });
    $('.arrow.r', strip).onclick = () => t.scrollBy({ left: t.clientWidth * 0.85 });
    const cur = $('#eplist .cur') || $('#eplist .ep2');
    if (cur) { t.scrollLeft = Math.max(0, cur.offsetLeft - 40); showInfo(eps.find(x => x.episode === +cur.dataset.e)); }
  };
  if (type === 'series' && seasons.length) drawSeason();
  // Long-running shows: every season in one grid (episode count, watched share, red underline on the season shown)
  if ($('#sgall')) $('#sgall').onclick = () => {
    const gEl = $('#sgrid');
    if (!gEl.hidden) { gEl.hidden = true; $('#sgall').classList.remove('on'); return; }
    gEl.innerHTML = seasons.map(sn => {
      const n = epsOf(sn).length;
      return `<button data-s="${sn}" class="${sn === season ? 'on' : ''}"><small>Season</small><b>${sn}</b><span>${n} episode${n === 1 ? '' : 's'}</span><i></i></button>`;
    }).join('');
    gEl.hidden = false; $('#sgall').classList.add('on');
    gEl.querySelectorAll('button').forEach(b => b.onclick = () => { season = +b.dataset.s; gEl.hidden = true; $('#sgall').classList.remove('on'); drawSeason(); });
  };
  if (webPlayers) {
    webPlayers.note(type,id,m);
    const settings = document.createElement('button');
    settings.className='btn sk';
    settings.innerHTML='<span>Playback sources</span>';
    settings.onclick=()=>webPlayers.panel(type,id);
    $('#mlb').after(settings);
  }
  $('#dplay').onclick = () => {
    if (type === 'series') { const s = resume && resume.s ? resume.s : season; const e = resume && resume.e ? resume.e : (epsOf(s)[0] || {}).episode || 1; watch({ type, id, name: m.name, season: s, episode: e, start: resume && !resume.next ? resume.pos : 0 }); }
    else watch({ type, id, name: m.name, start: resume ? resume.pos : 0 });
  };
  if (play) $('#dplay').click();
  // You Might Also Like: same first genre
  const g = (m.genres || [])[0];
  if (g) catalog(type, 'genre=' + encodeURIComponent(g)).then(l => {
    if (!$('#more')) return;
    $('#more').innerHTML = rowHtml('More Like This', l.filter(x => x.id !== id).slice(0, 24).map(x => cardHtml(x, type)).join(''));
    wireRows($('#more'));
  });
}

// ------------------------------------------------------------------ Your IPTV as a source for movies and shows (Xtream login)
// The provider's movie and series names are loaded once a day; a title matches only when the cleaned names are equal and
// the year fits (within one), the same rule the TV uses, so a wrong film never starts
const PV_ADDON = 'Your IPTV';
const pv = { idx: null, t: 0, p: null };
const PV_LANG = /^\s*(?:[\[|(]\s*)?([A-Za-z]{2,3})(?:\s*[\]|)])?\s*[-:|•]\s+/;
const pvKey = n => foldName(String(n || '').replace(PV_LANG, '').replace(/[(\[]\s*(?:19|20)\d{2}\s*[)\]]/g, ' ')
  .replace(/\b(4k|uhd|fhd|hd|sd|hevc|h\.?265|x265|multi|vostfr|dual|1080p|720p|2160p)\b/gi, ' ').replace(/&/g, ' and '));
const pvYear = (name, f) => +((String(name).match(/[(\[]\s*((?:19|20)\d{2})\s*[)\]]/) || [])[1] || (String(f || '').match(/\b(?:19|20)\d{2}\b/) || [])[0] || 0) || null;
function providerIndex() {
  const xt = iptvHere() && xtreamOf(acct.playlist); if (!xt) return Promise.resolve(null);
  const who = xt.base + '|' + xt.user;
  if (pv.idx && pv.who === who && Date.now() - pv.t < 24 * 3600 * 1000) return Promise.resolve(pv.idx);
  if (pv.p && pv.who === who) return pv.p;
  pv.who = who;
  const api = `${xt.base}/player_api.php?username=${encodeURIComponent(xt.user)}&password=${encodeURIComponent(xt.pass)}`;
  const get = a => fetch(api + '&action=' + a, { referrerPolicy: 'no-referrer' }).then(r => r.json()).catch(() => []);
  pv.p = Promise.all([get('get_vod_streams'), get('get_series')]).then(([mv, sr]) => {
    const m = new Map(), add = (k, e) => { if (!m.has(k)) m.set(k, []); m.get(k).push(e); };
    (Array.isArray(mv) ? mv : []).forEach(e => e.name && e.stream_id && add('m:' + pvKey(e.name), { id: e.stream_id, ext: e.container_extension || 'mp4', name: e.name, year: pvYear(e.name, e.year || e.releaseDate || e.release_date) }));
    (Array.isArray(sr) ? sr : []).forEach(e => e.name && e.series_id && add('s:' + pvKey(e.name), { id: e.series_id, name: e.name, year: pvYear(e.name, e.year || e.releaseDate || e.release_date) }));
    if (m.size) { pv.idx = m; pv.t = Date.now(); } pv.p = null; return pv.idx;
  });
  return pv.p;
}
function pvPick(c, year) {
  const other = year && c.some(x => x.year && Math.abs(x.year - year) > 1);
  const ok = c.filter(x => !year || (!x.year && !other) || (x.year && Math.abs(x.year - year) <= 1));
  const en = x => { const l = (x.name.match(PV_LANG) || [])[1]; return !l || /^(en|us|uk|eng)$/i.test(l) ? 0 : 1; };
  return ok.sort((a, b) => en(a) - en(b) || (a.year === year ? 0 : 1) - (b.year === year ? 0 : 1))[0] || null;
}
async function providerSource(req) {
  const xt = iptvHere() && xtreamOf(acct.playlist); const tt = ttOf(req.id); if (!xt || !tt) return null;
  const series = req.type === 'series';
  const [idx, m] = await Promise.all([providerIndex(), metaOf(series ? 'series' : 'movie', tt)]);
  if (!idx || !m || !m.name) return null;
  const year = pvYear('', m.year || m.releaseInfo);
  const hit = pvPick(idx.get((series ? 's:' : 'm:') + pvKey(m.name)) || [], year); if (!hit) return null;
  const base = { addon: PV_ADDON, addonName: PV_ADDON, quality: '', size: '', risky: false, title: '' };
  if (!series) return Object.assign(base, { url: `${xt.base}/movie/${xt.user}/${xt.pass}/${hit.id}.${hit.ext}`, name: PV_ADDON + ' · ' + hit.name, file: hit.name });
  const info = await getJson(`${xt.base}/player_api.php?username=${encodeURIComponent(xt.user)}&password=${encodeURIComponent(xt.pass)}&action=get_series_info&series_id=${hit.id}`).catch(() => null);
  const ep = info && info.episodes && (info.episodes[req.season] || info.episodes[String(req.season)] || []).find(e => +e.episode_num === +req.episode);
  if (!ep) return null;
  const label = `${hit.name} S${req.season}E${req.episode}`;
  return Object.assign(base, { url: `${xt.base}/series/${xt.user}/${xt.pass}/${ep.id}.${ep.container_extension || 'mp4'}`, name: PV_ADDON + ' · ' + label, file: label });
}

// ------------------------------------------------------------------ addon streams (account addons, like the TV's Sources)
// Asked ahead when a title page opens, so Play has its sources at once (kept 10 minutes, one lookup at a time)
const streamCache = new Map();
function streamsFor(req) {
  const k = [req.type, req.id, req.season || 0, req.episode || 0, acct.profile?.id, acct.playlist, acct.addons.join(';')].join('|');
  const c = streamCache.get(k);
  if (c && Date.now() - c.t < 10 * 60 * 1000) return c.p;
  const q = streamsNow(req);
  const p = q.then(l => { if (!l.length && !q.full.done) q.full.then(f => { if (!f.length) streamCache.delete(k); }); return l; });
  streamCache.set(k, { t: Date.now(), p });
  // When every addon has answered, later requests (the Sources panel) get the complete list
  q.full.then(f => { q.full.done = true; const e = streamCache.get(k); if (e && e.p === p && f.length) e.p = Promise.resolve(f); else if (!f.length) streamCache.delete(k); });
  return p;
}
// The source that played last time for a title or episode goes first (same addon and file)
const cidOf = r => r.type === 'series' ? `${r.id}:${r.season}:${r.episode}` : r.id;
const srcKey = s => (s.addonName || '') + '|' + (s.file || s.title || '').slice(0, 80);
function rememberSource(req, s) { if (!req || !s) return; const m = store.get('goodSrc', {}); m[cidOf(req)] = srcKey(s); const ks = Object.keys(m); if (ks.length > 300) delete m[ks[0]]; store.set('goodSrc', m); }
// Quick answer: the source that worked last time at once, a source the Mac plays well after 1.5 s, or anything at 6 s; the list is used;
// slower addons keep coming in the background and complete the cached list for "Sources"
function streamsNow(req) {
  const { type, id, season, episode } = req;
  const sid = type === 'series' ? `${id}:${season}:${episode}` : id;
  const all = [], t0 = Date.now();
  const good = store.get('goodSrc', {})[cidOf(req)];
  // DragonStreams is the main source for movies and shows, then Your IPTV, then every other addon
  const isDragon = s => s.addon !== PV_ADDON && (s.dragon || /dragon/i.test((s.addon || '') + ' ' + (s.name || '')));
  const rank = s => (isDragon(s) ? 1000 : s.addon === PV_ADDON ? 500 : 0) + (good && srcKey(s) === good ? 100 : 0) + (s.risky ? 0 : 10) + ({ '4K': 3, '1080p': 4, '720p': 2, 'SD': 1 }[s.quality] || 0) + (/\.mp4\b|mp4\)/i.test(s.name + s.title) ? 1 : 0);
  const sorted = () => all.slice().sort((a, b) => rank(b) - rank(a));
  const tidy = s => {
    const t = (s.name + ' ' + s.title);
    s.quality = /2160|\b4k\b|uhd/i.test(t) ? '4K' : /1080/.test(t) ? '1080p' : /720/.test(t) ? '720p' : /480|sd\b/i.test(t) ? 'SD' : '';
    s.size = (t.match(/(\d+(?:[.,]\d+)?)\s?(GB|MB)/i) || [''])[0].replace(',', '.');
    s.file = (s.title.split('\n').map(x => x.trim()).find(x => /\.(mkv|mp4|avi|ts|m4v|webm)\b/i.test(x)) || s.title.split('\n')[0] || '').replace(/^[^\w\[]+/, '').slice(0, 140);
    // The Mac plays H.264 MP4/MKV well; HEVC/x265, AV1 and some MKV audio often not
    s.risky = NATIVE ? false : /hevc|x265|h\.?265|\bav1\b|dolby ?vision|\bdv\b|truehd|atmos|dts/i.test(t);
    s.addonName = s.name.split(/\s{2,}|\|/)[0].trim().slice(0, 40);
    return s;
  };
  let done = false, resolve;
  const quick = new Promise(r => resolve = r);
  const finish = () => { if (!done) { done = true; resolve(sorted()); } };
  const known = () => good && all.some(s => srcKey(s) === good);
  const ready = () => all.some(s => !s.risky && s.quality && s.quality !== 'SD');
  // Start order: DragonStreams the moment it answers; when it has nothing, Your IPTV; only then other addons.
  // Every addon is asked at the same time, so nothing waits on a slower one in turn.
  const dragonBases = acct.addons.filter(isDragonAddon);
  let dragonLeft = dragonBases.length, iptvDone = !xtreamOf(acct.playlist) || !iptvHere();
  const hasDragon = () => all.some(isDragon), hasIptv = () => all.some(s => s.addon === PV_ADDON);
  const check = () => {
    if (done) return;
    const el = Date.now() - t0;
    if (hasDragon()) return finish();                              // DragonStreams answered: start now
    if (dragonLeft > 0 && el < 12000) return;                      // still waiting for DragonStreams (12 s at most, as on the TV)
    if (hasIptv()) return finish();                                // no DragonStreams copy: your IPTV
    if (!iptvDone && el < 8000) return;                            // IPTV lookup still running
    if (known() || ready() || (el > 3000 && all.length)) finish(); // other addons
  };
  const tick = setInterval(check, 150);
  providerSource(req).then(s => { if (s) all.push(s); }).catch(() => {}).finally(() => { iptvDone = true; check(); });
  const full = Promise.all(acct.addons.map(async base => {
    try {
      const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), 15000);
      const r = await fetch(`${base.replace(/\/manifest\.json$/, '').replace(/\/$/, '')}/stream/${type}/${encodeURIComponent(sid)}.json`, { signal: ctl.signal, credentials: 'omit', referrerPolicy: 'no-referrer' });
      clearTimeout(t);
      const j = await r.json();
      const addon = base.replace(/^https?:\/\//, '').split('/')[0];
      const candidates = retiredAddon(base) ? [] : (j.streams || []);
      for (const s of candidates) {
        if (!s.url || !/^https?:/.test(s.url) || retiredName(s.name) || failedVodHost.test(s.url)) continue;
        if ([s.url,s.title,s.description].some(v=>cncVerse.test(v))) continue;
        all.push(tidy({ dragon: webPlayers && isDragonAddon(base), url: s.url, name: (s.name || addon).replace(/\n/g, ' '), title: s.title || s.description || '', addon, headers: s.behaviorHints && s.behaviorHints.proxyHeaders && s.behaviorHints.proxyHeaders.request }));
      }
    } catch (e) {}
    if (dragonBases.includes(base)) { dragonLeft--; check(); }
  }).concat([new Promise(r => { const w = setInterval(() => { if (iptvDone) { clearInterval(w); r(); } }, 150); })])).then(() => { clearInterval(tick); finish(); return sorted(); });
  quick.full = full;
  return quick;
}

async function sources(req) {
  const bg = document.createElement('div'); bg.className = 'sheet-bg';
  const label = req.type === 'series' ? `${req.name} · S${req.season} E${req.episode}` : req.name;
  const skel = '<div class="skel"></div>'.repeat(6);
  bg.innerHTML = `<div class="sheet"><button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Sources</small><h2>${esc(label)}</h2><div class="sub">Looking…</div>${skel}</div>`;
  (document.fullscreenElement || document.body).appendChild(bg);
  requestAnimationFrame(() => bg.classList.add('on'));
  const shut = () => { bg.remove(); document.removeEventListener('keydown', close); };
  bg.onclick = e => { if (e.target === bg || e.target.closest('.sx')) shut(); };
  const close = e => { if (e.key === 'Escape') shut(); };
  document.addEventListener('keydown', close);
  if (GUEST && !webPlayers) { $('.sheet', bg).innerHTML = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Sources</small><h2>Update this app</h2><div class="sub">Guest playback needs the newest version of FOF TV.</div>`; return; }
  if (!acct.addons.length && !webPlayers) { $('.sheet', bg).innerHTML = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Sources</small><h2>No addons yet</h2><div class="sub">Add Stremio addons on the TV (Settings › Stremio addons). They come to this ${HERE} through your account.</div>`; return; }
  const list = await playbackChoices(req);
  if (!document.body.contains(bg)) return;
  if (!list.length) { $('.sheet', bg).innerHTML = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Sources</small><h2>${esc(label)}</h2><div class="sub">Nothing playable for this right now.</div>`; return; }
  $('.sheet', bg).innerHTML = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Sources</small><h2>${esc(label)}</h2><div class="sub">${list.length} available · best first</div>${list.map((s, i) => `<div class="src" data-i="${i}"><span class="q">${esc(s.quality || '—')}</span><div class="nm2"><b>${esc(s.addonName)}</b><small>${esc(s.file)}</small></div>${s.risky ? '<span class="warn" title="Uses a format this player often cannot play">may not play</span>' : ''}<span class="sz">${esc(s.size)}</span>${DL && canDownload(s.url) ? `<button class="dl" data-d="${i}" title="Download to watch offline">&#x2B73;</button>` : ''}</div>`).join('')}`;
  const details=document.createElement('button');details.className='btn';details.textContent='Show file details';
  const files=bg.querySelectorAll('.nm2 small');files.forEach(el=>el.hidden=true);
  details.onclick=()=>{const show=files[0]?.hidden;files.forEach(el=>el.hidden=!show);details.textContent=show?'Hide file details':'Show file details';};
  $('.sub',bg).append(' ',details);
  if(cur?.req && cidOf(req)===cidOf(cur.req) && cur.list){
    const active=cur.list[cur.idx];
    const selected=list.findIndex(s=>s.webPlayer ? s.webPlayer===active?.webPlayer : s.url===active?.url);
    if(selected>=0){
      const row=bg.querySelector('[data-i="'+selected+'"]');
      row?.setAttribute('aria-current','true');
      if(row) $('.sz',row).textContent='Playing';
    }
  }
  bg.querySelectorAll('.dl').forEach(b => b.onclick = e => {
    e.stopPropagation(); const s = list[+b.dataset.d];
    DL.start(s.url, label, req.id); b.disabled = true; b.innerHTML = '<i class=ic-check></i>';
    toast('Downloading “' + label + '” – see Downloads', 2600);
  });
  bg.querySelectorAll('.src').forEach(el => el.onclick = () => { shut(); if(el.hasAttribute('aria-current'))return;
    const position=cur?.req&&cidOf(req)===cidOf(cur.req)?(webPlayers?.active?Math.round((webPlayers.snapshot?.()?.position||0)*1000):recoveryPosition(cur,V)):0;
    play({ url: list[+el.dataset.i].url, title: req.name, sub: req.type === 'series' ? `S${req.season} E${req.episode}` : '', start: position || req.start || 0, list, idx: +el.dataset.i, req }); });
}

// Play: straight into the player – the title's picture while the best source is found and started (no list)
let startTok = 0;
async function watch(req) {
  if (castTV) return castTitle(req);   // connected to a TV: the TV plays it
  if (!acct.addons.length && !webPlayers) return sources(req);
  const tok = ++startTok;
  const tt = String(req.id).split(':')[0];
  const sub = req.type === 'series' ? `Season ${req.season} · Episode ${req.episode}` : '';
  if (cur && !cur.live) saveResume(true);
  stopEngines(); cur = null; msg(''); clearScoreBar(); playTok++;
  clearTimeout(trailerIn.t); document.querySelectorAll('iframe.trailer').forEach(f => f.remove()); trailerIn.on = false;
  clearInterval(endOfTitle.t); const pe = $('#pl-end'); if (pe) pe.remove();
  $('#player').classList.remove('mini', 'hidden');
  $('#pl-title').textContent = req.name || ''; $('#pl-sub').textContent = sub;
  $('#pl-src').classList.add('hidden');
  starting(true, { bg: /^tt\d+$/.test(tt) ? bgOf(tt) : '', title: req.name, sub, note: 'Getting it ready' });
  const list = await playbackChoices(req, true);
  if (tok !== startTok || $('#player').classList.contains('hidden')) return;
  if (!list.length) {
    if (webPlayers) {
      closePlayer();
      if (GUEST) { toast('This one is not available right now. Try another title.', 3200); return; }
      toast('No playable source found. Check your providers and title ID.');
      webPlayers.panel(req.type,req.id);
    } else starting(true, { note: 'Nothing playable for this right now', stop: true });
    return;
  }
  starting(true, { note: 'Starting' + (list[0].quality ? ' · ' + list[0].quality : '') });
  play({ url: list[0].url, title: req.name, sub, start: req.start || 0, list, idx: 0, req, keepStart: true });
}
function starting(on, o = {}) {
  const el = $('#pl-start');
  if (!on) { el.classList.add('hidden'); return; }
  if (o.bg !== undefined) { const im = $('img', el); im.classList.remove('in'); if (o.bg) { im.onload = () => im.classList.add('in'); im.src = o.bg; } else im.removeAttribute('src'); }
  if (o.title !== undefined) $('h1', el).textContent = o.title || '';
  if (o.sub !== undefined) $('.ps-sub', el).textContent = o.sub || '';
  if (o.note !== undefined) $('.ps-note', el).textContent = o.note;
  el.classList.toggle('stopped', !!o.stop);
  el.classList.remove('hidden');
}

const canDownload = u => /^https?:/.test(u) && !/\.m3u8(\?|$)|\/live\//i.test(u);

// Downloads page: progress while downloading, then play offline, show in Finder or delete
let dlList = [];
if (DL) DL.onChange(l => { dlList = l; if (current === 'downloads' && $('#page')) drawDownloads($('#page')); });
function renderDownloads(pg) { drawDownloads(pg); DL.list(); }
function drawDownloads(pg) {
  const mb = b => b > 0 ? (b > 1e9 ? (b / 1e9).toFixed(1) + ' GB' : Math.round(b / 1e6) + ' MB') : '';
  pg.innerHTML = `<div class="search"><h1 style="font-size:40px;margin:0 0 8px">Downloads</h1><div style="color:var(--grey);margin-bottom:26px">Saved in Movies › Fof TV. They play without internet.</div>
    ${dlList.length ? dlList.map(d => {
      const tt = ttOf(d.id); const pr = d.size > 0 ? Math.round(d.got * 100 / d.size) : 0;
      return `<div class="dlrow" data-k="${esc(d.key)}"><div class="dlimg">${tt ? `<img loading="lazy" decoding="async" src="${esc(bgOf(tt))}" onerror="this.remove()">` : ''}</div>
        <div class="dlx"><b>${esc(d.title)}</b><span>${d.state === 'running' ? `Downloading · ${pr}% of ${mb(d.size)}` : d.state === 'done' ? mb(d.size || d.got) : 'Download failed'}</span>${d.state === 'running' ? `<div class="prog"><i style="width:${pr}%"></i></div>` : ''}</div>
        ${d.state === 'done' ? '<button class="btn primary" data-a="play"><i class=ic-play></i>Play</button><button class="btn" data-a="show">Show</button>' : ''}
        <button class="btn" data-a="${d.state === 'running' ? 'cancel' : 'del'}">${d.state === 'running' ? 'Cancel' : 'Delete'}</button></div>`;
    }).join('') : '<div class="empty" style="padding:30px 0">Nothing downloaded yet. On a title, pick a source and press the download arrow next to it.</div>'}</div>`;
  pg.querySelectorAll('.dlrow button').forEach(b => b.onclick = () => {
    const d = dlList.find(x => x.key === b.closest('.dlrow').dataset.k); if (!d) return;
    const a = b.dataset.a;
    if (a === 'play') play({ url: 'file://' + d.file.split('/').map(encodeURIComponent).join('/'), title: d.title, sub: 'Downloaded' });
    else if (a === 'show') DL.show(d.key);
    else if (a === 'cancel') DL.cancel(d.key);
    else if (a === 'del') DL.remove(d.key);
  });
}

// ------------------------------------------------------------------ live TV (account playlist: Xtream or M3U)
const live = { loaded: false, cats: [], chans: [], cat: null, xt: null };
function xtreamOf(u) {
  try { const x = new URL(u); const user = x.searchParams.get('username'), pass = x.searchParams.get('password');
    if (user && pass) return { base: x.origin, user, pass }; } catch (e) {}
  return null;
}
const PPV_CATEGORY = /\bppv\b|\bpay[\s._-]*per[\s._-]*view\b|\bpayperview\b/i;
const EVENT_CATEGORY = /\bppv\b|\bpay[\s._-]*per[\s._-]*view\b|\bpayperview\b|\bboxing\b|\bufc\b|\bmma\b|\bwwe\b|\bwrestling\b|\b(?:live|special|main)[\s._-]+events?\b/i;
const EVENT_PPV_ID = '__fof_pay_per_view__';
async function loadLive() {
  if (live.loaded || !acct.playlist) return;
  const xt = xtreamOf(acct.playlist); live.xt = xt;
  if (xt) {
    const api = `${xt.base}/player_api.php?username=${encodeURIComponent(xt.user)}&password=${encodeURIComponent(xt.pass)}`;
    const [cats, chans] = await Promise.all([fetch(api + '&action=get_live_categories').then(r => r.json()), fetch(api + '&action=get_live_streams').then(r => r.json())]);
    live.cats = (cats || []).map(c => ({ id: String(c.category_id), name: c.category_name }));
    live.chans = (chans || []).map(c => ({ name: c.name, logo: c.stream_icon, cat: String(c.category_id), sid: c.stream_id, url: `${xt.base}/live/${xt.user}/${xt.pass}/${c.stream_id}.ts` }));
  } else {
    const txt = await fetch(acct.playlist, { referrerPolicy: 'no-referrer' }).then(r => r.text());
    const lines = txt.split(/\r?\n/); const cats = new Map();
    live.chans = [];
    for (let i = 0; i < lines.length; i++) {
      const l = lines[i]; if (!l.startsWith('#EXTINF')) continue;
      const url = (lines[i + 1] || '').trim(); if (!url || url.startsWith('#')) continue;
      if (/\/(movie|series)\//.test(url)) continue;
      const g = (l.match(/group-title="([^"]*)"/) || [])[1] || 'Other';
      const logo = (l.match(/tvg-logo="([^"]*)"/) || [])[1] || '';
      const name = l.split(',').slice(1).join(',').trim();
      if (!cats.has(g)) cats.set(g, { id: g, name: g });
      live.chans.push({ name, logo, cat: g, url });
    }
    live.cats = [...cats.values()];
  }
  const counts = {}; live.chans.forEach(c => counts[c.cat] = (counts[c.cat] || 0) + 1);
  live.cats = live.cats.filter(c => counts[c.id]).map(c => Object.assign(c, { n: counts[c.id] }));
  // "My categories" (account setting, also used by every TV): only those show here
  live.catsAll = live.cats;
  try { const r = await sb('/rest/v1/fof_account_config?select=settings'); live.keep = ((r && r[0] && r[0].settings && r[0].settings.live_cats) || []).filter(Boolean); } catch (e) { live.keep = []; }
  if (live.keep.length) { const k = new Set(live.keep); live.cats = live.cats.filter(c => k.has(c.name)); }
  // Aggregate only actual provider PPV groups; retain original group IDs and channels.
  live.ppvIds = new Set(live.cats.filter(c => PPV_CATEGORY.test(c.name)).map(c => c.id));
  live.loaded = true;
}
// "My categories": pick the provider categories this household uses. Saved in the account, so every TV reads only
// these (small TVs cannot hold a full provider list) and the Live TV list here shows only these.
function myCategories(pg) {
  const all = live.catsAll || live.cats, chosen = new Set(live.keep?.length ? live.keep : all.map(c => c.name));
  // Suggested: sports and news only (local stations and entertainment made the list long and the TVs slow)
  const SUGGEST = /sport|espn|nba|wnba|nfl|ncaa|college|premier|epl|bundesliga|champions|uefa|la ?liga|serie a|ligue 1|mls|soccer|\bnews\b/i;
  const bg = document.createElement('div'); bg.className = 'sheet-bg'; bg.style.zIndex = 95;
  const draw = f => {
    const list = all.filter(c => !f || foldName(c.name).includes(foldName(f)));
    $('#mcl', bg).innerHTML = list.map(c => `<label class="mcrow" style="display:flex;align-items:center;gap:12px;padding:10px 4px;border-bottom:1px solid #1f1f1f;cursor:pointer"><input type="checkbox" data-n="${esc(c.name)}" ${chosen.has(c.name) ? 'checked' : ''} style="width:20px;height:20px;accent-color:#E50914"><span style="flex:1">${esc(c.name)}</span><small style="color:#888">${c.n || ''}</small></label>`).join('');
    bg.querySelectorAll('#mcl input').forEach(i => i.onchange = () => { if (i.checked) chosen.add(i.dataset.n); else chosen.delete(i.dataset.n); $('#mcn', bg).textContent = chosen.size + ' chosen'; });
  };
  bg.innerHTML = `<div class="sheet" style="display:flex;flex-direction:column"><button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Live TV</small><h2>My categories</h2>
    <div class="sub">Choose which provider categories are shown across your devices.</div>
    <div style="display:flex;gap:8px;margin:10px 0"><input id="mcf" placeholder="Find a category" style="flex:1;height:38px;background:#1a1a1a;border:1px solid #333;border-radius:6px;color:#fff;padding:0 12px">
    <button class="btn" id="mcs" style="height:38px;padding:0 12px;font-size:14px">Suggested</button><button class="btn" id="mcc" style="height:38px;padding:0 12px;font-size:14px">Show all</button></div>
    <div id="mcl" style="flex:1;overflow-y:auto;min-height:200px"></div>
    <div style="display:flex;align-items:center;gap:12px;padding-top:12px"><span id="mcn" style="flex:1;color:#aaa">${chosen.size + ' chosen'}</span><button class="btn primary" id="mcsave" style="height:42px;padding:0 20px">Save</button></div></div>`;
  document.body.appendChild(bg); requestAnimationFrame(() => bg.classList.add('on'));
  bg.onclick = e => { if (e.target === bg || e.target.closest('.sx')) bg.remove(); };
  draw('');
  $('#mcf', bg).oninput = e => draw(e.target.value);
  $('#mcs', bg).onclick = () => { chosen.clear(); all.forEach(c => { if (EVENT_CATEGORY.test(c.name) || (SUGGEST.test(c.name) && !/local|backup|multi|replay|radio/i.test(c.name))) chosen.add(c.name); }); draw($('#mcf', bg).value); $('#mcn', bg).textContent = chosen.size + ' chosen'; };
  $('#mcc', bg).onclick = () => { all.forEach(c => chosen.add(c.name)); draw($('#mcf', bg).value); $('#mcn', bg).textContent = 'All categories'; };
  $('#mcsave', bg).onclick = async () => {
    if (!all.some(c => chosen.has(c.name))) { toast('Keep at least one category visible.', 3500); return; }
    const selected = all.every(c => chosen.has(c.name)) ? [] : [...chosen].sort();
    const b = $('#mcsave', bg); b.disabled = true; b.textContent = 'Saving…';
    try {
      const r = await sb('/rest/v1/fof_account_config?select=settings');
      const settings = Object.assign({}, (r && r[0] && r[0].settings) || {}, { live_cats: selected });
      await sb('/rest/v1/fof_account_config?on_conflict=account_id', { method: 'POST', body: { settings }, headers: { Prefer: 'resolution=merge-duplicates,return=minimal' } });
      live.keep = selected; live.loaded = false; bg.remove();
      toast(selected.length ? 'Saved. Your TVs load only these ' + selected.length + ' categories from their next start.' : 'Saved. Your TVs load all categories again.', 5000);
      renderLive(pg);
    } catch (e) { b.disabled = false; b.textContent = 'Save'; toast('Not saved: ' + String(e.message || e).slice(0, 80), 5000); }
  };
}

// Guide: what is on now and next for each channel (Xtream short EPG, titles are base64), cached 10 minutes
const epg = new Map();
// Guide titles: modifier and superscript letters some providers add ("ᴸᶦᵛᵉ", "ᴺᴱᵂ") are dropped
const cleanTxt = t => String(t || '').replace(/[\u02B0-\u02FF\u1D2C-\u1DBF\u2070-\u209F\u00B9\u00B2\u00B3]+/g, ' ').replace(/\s+/g, ' ').trim();
const b64 = t => { let v; try { v = decodeURIComponent(escape(atob(t || ''))); } catch (e) { v = t || ''; } return cleanTxt(v); };
async function epgOf(c) {
  if (!live.xt || !c.sid) return null;
  const hit = epg.get(c.sid); if (hit && Date.now()-hit.t<(hit.v?600000:45000) && (!hit.v?.now||hit.v.now.end>Date.now()/1000)) return hit.v;
  const api = `${live.xt.base}/player_api.php?username=${encodeURIComponent(live.xt.user)}&password=${encodeURIComponent(live.xt.pass)}`;
  let v = null;
  try {
    const ctl = new AbortController(), timeout = setTimeout(()=>ctl.abort(),4000);
    const j = await fetch(`${api}&action=get_short_epg&stream_id=${c.sid}&limit=3`, { referrerPolicy: 'no-referrer', signal: ctl.signal }).then(r => r.json()).finally(()=>clearTimeout(timeout));
    const now = Date.now() / 1000;
    const l = (j.epg_listings || []).map(e => ({ title: b64(e.title), start: +e.start_timestamp, end: +e.stop_timestamp })).filter(e => e.end > now).sort((a, b) => a.start - b.start);
    if(l.length)v={now:l.find(e=>e.start<=now&&e.end>now)||null,next:l.find(e=>e.start>now)||null};
  } catch (e) {}
  epg.set(c.sid, { t: Date.now(), v });
  return v;
}
const hm = ts => new Date(ts * 1000).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
async function fillGuide(list, root) {
  const queue = list.slice(0, 120).map((c, i) => [c, i]);
  const worker = async () => { while (queue.length) { const [c, i] = queue.shift(); const v = await epgOf(c); const el = root.querySelector(`[data-i="${i}"] .epg`); if (!el || !v?.now) continue;
    const pct = Math.max(0, Math.min(100, (Date.now() / 1000 - v.now.start) * 100 / (v.now.end - v.now.start)));
    el.innerHTML = `<div class="nowt">${esc(v.now.title)}</div><div class="bar"><i style="width:${pct}%"></i></div>${v.next ? `<div class="nextt">Next ${hm(v.next.start)} · ${esc(v.next.title)}</div>` : ''}`; } };
  await Promise.all(Array.from({ length: 6 }, worker));
}

// "US: TNT East HD" → "TNT East": a channel's name as a wordmark when it has no logo (same as the TV)
const chMark = n => (String(n || '').replace(/^\s*(\[[^\]]{1,6}\]|\|?[A-Z]{2,3}\s*[:|\-]\|?)\s*/, '').replace(/\s*\b(FHD|UHD|HD|SD|4K|HEVC|H265|RAW|\(.*?\))\s*$/i, '').trim() || String(n || '')).slice(0, 28);
async function renderLive(pg) {
  const epoch = pageEpoch;
  if (!acct.playlist) { pg.innerHTML = '<div class="empty"><h2 style="color:#fff">Live TV</h2>No playlist in your account yet. Sign in to the same account on the TV with your IPTV playlist set; it syncs here automatically.</div>'; return; }
  pg.innerHTML = '<div class="spin"></div>';
  try { await loadLive(); } catch (e) {
    if (epoch !== pageEpoch || current !== 'live') return;
    // Phone web app: most IPTV providers only answer plain http and do not allow web pages to read them
    const why = WEB && !relay.on && /^http:/.test(acct.playlist) ? 'Live TV plays here while Fof TV is open on your Mac. Open it there, then reload this page.' : `Your playlist could not be loaded (${esc(e.message)}).`;
    pg.innerHTML = `<div class="empty">${why}</div>`; return;
  }
  if (current !== 'live' || epoch !== pageEpoch || !pg.isConnected) return;
  const ppvIds = live.ppvIds || new Set();
  const displayCats = ppvIds.size ? [{ id: EVENT_PPV_ID, name: 'Pay Per View (PPV)', n: live.cats.filter(c => ppvIds.has(c.id)).reduce((n, c) => n + c.n, 0) }, ...live.cats.filter(c=>!ppvIds.has(c.id))] : live.cats;
  if(ppvIds.has(live.cat))live.cat=EVENT_PPV_ID;
  if (!displayCats.some(c => c.id === live.cat)) live.cat = (displayCats.find(c => /sport/i.test(c.name)) || displayCats[0] || {}).id;
  pg.innerHTML = `<div class="livepage"><div class="cats"><input id="lf" placeholder="Find a category"><div class="viewsw"><button id="vg" class="${store.get('liveView', 'grid') === 'grid' ? 'on' : ''}">Channels</button><button id="vl" class="${store.get('liveView', 'grid') === 'guide' ? 'on' : ''}">Guide</button></div><button id="mycats" class="mycats" title="Choose which categories your TVs load">My categories${live.keep && live.keep.length ? ' (' + live.keep.length + ')' : ''}</button><div id="cl"></div></div><div class="chgrid ${store.get('liveView', 'grid') === 'guide' ? 'guide' : ''}" id="cg"></div></div>`;
  $('#vg').onclick = () => { store.set('liveView', 'grid'); renderLive(pg); };
  $('#mycats').onclick = () => myCategories(pg);
  $('#vl').onclick = () => { store.set('liveView', 'guide'); renderLive(pg); };
  const drawCats = f => {
    $('#cl').innerHTML = displayCats.filter(c => !f || foldName(c.name).includes(foldName(f))).map(c => `<button data-c="${esc(c.id)}" class="${c.id === live.cat ? 'on' : ''}">${esc(noEmoji(c.name))}<span>${c.n}</span></button>`).join('');
    document.querySelectorAll('#cl button').forEach(b => b.onclick = () => { live.cat = b.dataset.c; drawCats(f); drawChans(); });
  };
  const drawChans = () => {
    const l = live.chans.filter(c => live.cat === EVENT_PPV_ID ? ppvIds.has(c.cat) : c.cat === live.cat).slice(0, 600);
    if (store.get('liveView', 'grid') === 'grid') return drawSplit(l);
    $('#cg').classList.remove('lvsplit');
    $('#cg').innerHTML = l.map((c, i) => `<div class="ch" data-i="${i}"><div class="live">LIVE</div><div class="lg">${c.logo ? `<img loading="lazy" decoding="async" src="${esc(c.logo)}" onerror="this.outerHTML='<b>${esc(chMark(c.name)).replace(/'/g, '&#39;')}</b>'">` : `<b>${esc(chMark(c.name))}</b>`}</div><div class="nm">${esc(c.name)}</div><div class="epg"></div></div>`).join('');
    fillGuide(l, $('#cg'));
    document.querySelectorAll('#cg .ch').forEach(el => el.onclick = () => { stopPreview(); const c = l[+el.dataset.i]; play({ url: c.url, title: c.name, sub: 'Live TV', live: true, zap: l, zi: +el.dataset.i }); });
    // The channel's own color from its logo, and a muted preview after resting on a card for a moment
    document.querySelectorAll('#cg .ch').forEach(el => {
      const img = $('.lg img', el);
      if (img) { const tint = () => { const c = logoColor(img); if (c) $('.lg', el).style.background = `linear-gradient(180deg, ${c}, transparent)`; }; img.complete ? tint() : img.addEventListener('load', tint, { once: true }); }
      if (store.get('liveView', 'grid') === 'grid') {
        el.onmouseenter = () => { clearTimeout(previewT); previewT = setTimeout(() => startPreview(el, l[+el.dataset.i]), 1200); };
        el.onmouseleave = () => { clearTimeout(previewT); stopPreview(); };
      }
    });
    $('#cg').scrollTop = 0;
  };
  const drawSplit = l => {
    $('#cg').classList.add('lvsplit');
    $('#cg').innerHTML = `<div class="lvlist">${l.map((c, i) => `<div class="lvr" data-i="${i}" tabindex="0"><div class="lvlg">${c.logo ? `<img loading="lazy" decoding="async" src="${esc(c.logo)}" onerror="this.outerHTML='<b>${esc(chMark(c.name)).replace(/'/g, '&#39;')}</b>'">` : `<b>${esc(chMark(c.name))}</b>`}</div><div class="lvt"><b>${esc(c.name)}</b><div class="epg"></div></div></div>`).join('')}</div><div class="lvpanel" id="lvp"></div>`;
    fillGuide(l, $('#cg'));
    const pick = i => {
      const c = l[i]; if (!c) return; live.selCh = c.url;
      $('#cg').querySelectorAll('.lvr').forEach(el => el.classList.toggle('sel', +el.dataset.i === i));
      stopPreview(); clearTimeout(previewT);
      $('#lvp').innerHTML = `<div class="lvbig"><div class="lg">${c.logo ? `<img src="${esc(c.logo)}">` : `<b>${esc(chMark(c.name))}</b>`}</div><div class="lvon" id="lvon"><span class="live">LIVE</span><b>${esc(c.name)}</b></div></div><div class="lvnext" id="lvnx"></div><button class="btn primary" id="lvplay"><i class=ic-play></i>Watch</button>`;
      $('#lvplay').onclick = () => { stopPreview(); play({ url: c.url, title: c.name, sub: 'Live TV', live: true, zap: l, zi: i }); };
      epgOf(c).then(e => {
        if (live.selCh !== c.url || !$('#lvon')) return;
        const now = e && e.now, nx = e && e.next;
        if (now) $('#lvon').innerHTML = `<span class="live">LIVE</span><b>${esc(now.title || c.name)}</b><small>${esc(c.name)} · ${hm(now.start)}–${hm(now.end)}</small>`;
        $('#lvnx').innerHTML = '<small>UP NEXT</small>' + (nx ? hm(nx.start) + ' · ' + esc(nx.title) : 'No guide data for this channel');
      }).catch(() => {});
      if (HOVER) previewT = setTimeout(() => { if (live.selCh === c.url && $('#lvp .lvbig')) startPreview($('#lvp .lvbig'), c); }, 1200);
    };
    $('#cg').querySelectorAll('.lvr').forEach(el => {
      const i = +el.dataset.i;
      el.onclick = () => { stopPreview(); play({ url: l[i].url, title: l[i].name, sub: 'Live TV', live: true, zap: l, zi: i }); };
      if (HOVER) el.onmouseenter = () => { clearTimeout(drawSplit.h); drawSplit.h = setTimeout(() => pick(i), 250); };
    });
    pick(Math.max(0, l.findIndex(c => c.url === live.selCh)));
    $('#cg').scrollTop = 0;
  };
  $('#lf').oninput = e => drawCats(e.target.value.toLowerCase().trim());
  drawCats(''); drawChans();
}

// Average color of a logo (colorful pixels count more), as a deep tone for the card's top
function logoColor(img) {
  try {
    const c = document.createElement('canvas'); c.width = c.height = 24; const x = c.getContext('2d'); x.drawImage(img, 0, 0, 24, 24);
    const d = x.getImageData(0, 0, 24, 24).data; let r = 0, g = 0, b = 0, w = 0;
    for (let i = 0; i < d.length; i += 4) { if (d[i + 3] < 40) continue; const mx = Math.max(d[i], d[i + 1], d[i + 2]), mn = Math.min(d[i], d[i + 1], d[i + 2]); const s = mx ? (mx - mn) / mx : 0; const wt = 0.05 + s * s * mx / 255; r += d[i] * wt; g += d[i + 1] * wt; b += d[i + 2] * wt; w += wt; }
    if (!w) return null; r /= w; g /= w; b /= w;
    if (Math.max(r, g, b) - Math.min(r, g, b) < 25) return null;
    const k = 120 / Math.max(r, g, b); return `rgba(${Math.round(r * k)},${Math.round(g * k)},${Math.round(b * k)},.75)`;
  } catch (e) { return null; }
}
let previewT = null, preview = null;
function startPreview(el, c) {
  stopPreview();
  if (!$('#player').classList.contains('hidden') || !window.Hls || !Hls.isSupported()) return;
  const xt = /\/live\/[^/]+\/[^/]+\/\d+\.ts(\?|$)/.test(c.url);
  const u = xt ? c.url.replace(/\.ts(\?|$)/, '.m3u8$1') : c.url;
  if (!/m3u8/i.test(u)) return;
  const v = document.createElement('video'); v.className = 'pv'; v.muted = true; v.playsInline = true;
  const h = new Hls({ maxBufferLength: 8, enableWorker: true });
  h.loadSource(u); h.attachMedia(v);
  h.on(Hls.Events.ERROR, (e, d) => { if (d.fatal) stopPreview(); });
  v.oncanplay = () => { v.play().catch(() => {}); v.classList.add('on'); };
  ($('.lg', el) || el).appendChild(v);
  preview = { h, v };
}
function stopPreview() { if (!preview) return; try { preview.h.destroy(); } catch (e) {} preview.v.remove(); preview = null; }

// ------------------------------------------------------------------ sports (ESPN scoreboards, like the TV's Sports)
const LEAGUES = [
  // Basketball, NFL and soccer's top leagues and cups.
  ['nba', 'NBA', 'basketball/nba'], ['wnba', 'WNBA', 'basketball/wnba'], ['nfl', 'NFL', 'football/nfl'],
  ['epl', 'Premier League', 'soccer/eng.1'], ['ucl', 'Champions League', 'soccer/uefa.champions'], ['laliga', 'La Liga', 'soccer/esp.1'],
  ['bund', 'Bundesliga', 'soccer/ger.1'], ['seriea', 'Serie A', 'soccer/ita.1'], ['ligue1', 'Ligue 1', 'soccer/fra.1'],
  ['uel', 'Europa League', 'soccer/uefa.europa'], ['mls', 'MLS', 'soccer/usa.1'],
  // Same leagues as the TV app (Dec 2026): PSV, Benfica, Celtic, Galatasaray, Club America and the cups were missing here
  ['uecl', 'Conference League', 'soccer/uefa.europa.conf'], ['ned', 'Eredivisie', 'soccer/ned.1'], ['por', 'Liga Portugal', 'soccer/por.1'],
  ['sco', 'Scottish Premiership', 'soccer/sco.1'], ['tur', 'Süper Lig', 'soccer/tur.1'], ['bel', 'Belgian Pro League', 'soccer/bel.1'],
  ['champ', 'Championship', 'soccer/eng.2'], ['facup', 'FA Cup', 'soccer/eng.fa'], ['eflcup', 'Carabao Cup', 'soccer/eng.league_cup'],
  ['cdr', 'Copa del Rey', 'soccer/esp.copa_del_rey'], ['coppa', 'Coppa Italia', 'soccer/ita.coppa_italia'], ['pokal', 'DFB-Pokal', 'soccer/ger.dfb_pokal'],
  ['cdf', 'Coupe de France', 'soccer/fra.coupe_de_france'], ['mex', 'Liga MX', 'soccer/mex.1'], ['ksa', 'Saudi Pro League', 'soccer/ksa.1'],
  ['bra', 'Brasileirão', 'soccer/bra.1'], ['arg', 'Liga Profesional', 'soccer/arg.1'], ['nwsl', 'NWSL', 'soccer/usa.nwsl'],
  ['boxing', 'Boxing', 'boxing/feed']
];
const SPORT_TABS = [['all', 'All'], ['basketball', 'Basketball'], ['soccer', 'Soccer'], ['nfl', 'Football'], ['boxing', 'Boxing']];
const sportForLeague = l => l[2].startsWith('basketball/') ? 'basketball' : l[2].startsWith('soccer/') ? 'soccer' : l[2].startsWith('football/') ? 'nfl' : l[2] === 'boxing/feed' ? 'boxing' : '';
const leaguesForSport = sport => LEAGUES.filter(l => sport === 'all' || sportForLeague(l) === sport);
const normalizeSportPick = pick => SPORT_TABS.some(([k]) => k === pick) ? pick : sportForLeague(LEAGUES.find(l => l[0] === pick) || ['', '', '']) || (pick === 'ncaaf' ? 'nfl' : 'all');
let sportPick = normalizeSportPick(store.get('sport', 'all'));

// Boxing: authorized account guide plus optional normalized HTTPS schedule endpoint.
// Never include provider credentials in the feed URL; keep any API key on the feed server.
const BOXING_TAG = /\b(boxing|boxen|pugilism)\b/i;
const NOT_BOXING = /\b(ufc|mma|wwe|wrestling|kickboxing|replay|highlights|recap|classic|encore|tba|tbd)\b/i;
const boxingPairKey = (a,b) => [foldName(a),foldName(b)].sort().join('|');
function boxingFighter(x) {
  const name = String(x && x.name || '').trim();
  return {name, short:name, nick:name, city:'', abbr:'', logo:/^https:\/\//.test(x && x.photo || '') ? x.photo : '', color:'', record:''};
}
function parseBoxingFeed(payload, now = Date.now()) {
  const events = payload && Array.isArray(payload.events) ? payload.events : [];
  return events.flatMap(e => {
    if (!e || !e.a || !e.b) return [];
    const id = String(e.id || ''), away = boxingFighter(e.a), home = boxingFighter(e.b);
    const start = /(?:Z|[+-]\d{2}:\d{2})$/i.test(String(e.start||'')) ? Date.parse(e.start) : NaN, state = {scheduled:'pre',live:'in',final:'post'}[String(e.status || '').toLowerCase()];
    if (!id || !away.name || !home.name || away.name === home.name || !state || !Number.isFinite(start) || start < now-86400000 || start > now+30*86400000) return [];
    return [{id:'boxing:'+id, name:away.name+' vs '+home.name,date:new Date(start).toISOString(),state,detail:state==='in'?'Live':state==='post'?'Final':'Scheduled',home,away,nets:[],path:'boxing/feed',lk:'boxing',league:'Boxing',card:String(e.card || '')}];
  });
}
function parseBoxingGuide(title, scope, start, end, now = Date.now()/1000) {
  const label = String(title || '').trim(), text = label+' '+scope;
  if (!Number.isFinite(start) || !Number.isFinite(end) || end<=now || start>now+48*3600 || !BOXING_TAG.test(text) || NOT_BOXING.test(text)) return null;
  const names = label.replace(/^.*?\bboxing\s*[:|-]\s*/i,'').split(/\s+(?:vs\.?|v\.)\s+/i).map(s=>s.trim());
  if (names.length!==2 || names.some(n=>n.length<3||n.length>70||!/\p{L}/u.test(n)) || names[0]===names[1]) return null;
  const [a,b]=names;
  return {id:'guide:'+boxingPairKey(a,b)+'|'+Math.floor(start/3600),name:a+' vs '+b,date:new Date(start*1000).toISOString(),state:start<=now?'in':'pre',detail:start<=now?'On now · TV guide':'Scheduled · TV guide',away:boxingFighter({name:a}),home:boxingFighter({name:b}),nets:[],path:'boxing/feed',lk:'boxing',league:'Boxing',guideStart:start,guideEnd:end,guideUrls:[]};
}
function safeBoxingUrl(s) {
  if (!String(s || '').trim()) return '';
  try { const u=new URL(String(s).trim()); return u.protocol==='https:' && !u.username && !u.password && !u.search && !u.hash ? u.href : ''; } catch(e) {return '';}
}
let boxingMemo = {url:null, at:0, games:[]}, boxingFlight = null;
async function boxingSchedule() {
  if (boxingFlight) return boxingFlight;
  if (Date.now()-boxingMemo.at<120000) return boxingMemo.games.filter(g=>!g.guideEnd || g.id.startsWith('boxing:') || g.guideEnd>Date.now()/1000);
  boxingFlight = (async () => {
    let url = '';
    try { const rows=await sb('/rest/v1/fof_account_config?select=settings'); url=safeBoxingUrl(rows?.[0]?.settings?.boxing_feed_url); } catch(e) {}
    if (boxingMemo.url===url && Date.now()-boxingMemo.at<120000) return boxingMemo.games;
    let listed=[];
    if (url) {
      try { const ctl=new AbortController(), timer=setTimeout(()=>ctl.abort(),8000); const j=await fetch(url,{signal:ctl.signal,credentials:'omit',referrerPolicy:'no-referrer'}).then(r=>{if(!r.ok)throw Error('schedule unavailable');return r.json()}).finally(()=>clearTimeout(timer)); listed=parseBoxingFeed(j); } catch(e) { if(boxingMemo.url===url) listed=boxingMemo.games.filter(g=>g.id.startsWith('boxing:')&&g.state!=='in'); }
    }
    const guide=[];
    try {
      await loadLive();
      const cats=new Map((live.catsAll||live.cats||[]).map(c=>[String(c.id),c.name]));
      const candidate=(live.chans||[]).map(c=>({c,scope:c.name+' '+(cats.get(String(c.cat))||'')})).filter(x=>x.c.sid && (BOXING_TAG.test(x.scope)||/\bppv\b|pay[\s-]*per[\s-]*view/i.test(x.scope))&&!NOT_BOXING.test(x.scope)).sort((a,b)=>Number(BOXING_TAG.test(b.scope))-Number(BOXING_TAG.test(a.scope))).slice(0,24);
      const workers=Array.from({length:4},async()=>{while(candidate.length){const {c,scope}=candidate.shift();const p=await epgOf(c);for(const e of [p?.now,p?.next]){if(!e)continue;const g=parseBoxingGuide(e.title,scope,e.start,e.end);if(g){g.guideUrls=[c.url];guide.push(g);}}}});
      await Promise.all(workers);
    } catch(e) {}
    const byId=new Map();
    for(const g of guide){const old=byId.get(g.id);if(old){old.guideUrls=[...new Set([...old.guideUrls,...g.guideUrls])];}else byId.set(g.id,g);}
    for(const g of listed){const k=boxingPairKey(g.away.name,g.home.name), match=[...byId.values()].find(x=>boxingPairKey(x.away.name,x.home.name)===k&&Math.abs(Date.parse(x.date)-Date.parse(g.date))<8*3600000);if(match){g.guideUrls=match.guideUrls;g.guideStart=match.guideStart;g.guideEnd=match.guideEnd;byId.delete(match.id);}byId.set(g.id,g);}
    const games=[...byId.values()].sort((a,b)=>Date.parse(a.date)-Date.parse(b.date));
    boxingMemo={url,at:Date.now(),games};return games;
  })().finally(()=>{boxingFlight=null;});
  return boxingFlight;
}
async function boxingFeedSettings(pg) {
  let old='';try{const r=await sb('/rest/v1/fof_account_config?select=settings');old=safeBoxingUrl(r?.[0]?.settings?.boxing_feed_url);}catch(e){}
  const bg=document.createElement('div');bg.className='sheet-bg';bg.innerHTML='<div class="sheet"><button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Sports</small><h2>Boxing schedule</h2><div class="sub">Your TV guide is checked automatically. Optionally connect your authorized HTTPS JSON schedule endpoint for more fights. Keep provider API keys on your server.</div><input id="boxfeed" type="url" placeholder="https://your-server.example/boxing.json" style="width:100%;padding:12px;margin:12px 0"><div id="boxerr" class="sub"></div><button id="boxsave" class="btn primary">Save</button></div>';
  document.body.appendChild(bg);requestAnimationFrame(()=>bg.classList.add('on'));$('#boxfeed',bg).value=old;
  bg.onclick=e=>{if(e.target===bg||e.target.closest('.sx'))bg.remove();};
  $('#boxsave',bg).onclick=async()=>{const raw=$('#boxfeed',bg).value.trim(),url=safeBoxingUrl(raw);if(raw&&!url){$('#boxerr',bg).textContent='Use an HTTPS URL without credentials, query or fragment.';return;}const b=$('#boxsave',bg);b.disabled=true;try{const r=await sb('/rest/v1/fof_account_config?select=settings');const settings=Object.assign({},r?.[0]?.settings||{},{boxing_feed_url:url});await sb('/rest/v1/fof_account_config?on_conflict=account_id',{method:'POST',body:{settings},headers:{Prefer:'resolution=merge-duplicates,return=minimal'}});boxingMemo={url:null,at:0,games:[]};bg.remove();if(current==='sports')renderSports(pg);}catch(e){$('#boxerr',bg).textContent='Could not save the schedule URL.';b.disabled=false;}};
}
async function scoreboard(path, live) {
  if (path === 'boxing/feed') return boxingSchedule();
  // live: a fresh answer past ESPN's edge cache (2-second step), for the score loop while games are on
  const u = `https://site.api.espn.com/apis/site/v2/sports/${path}/scoreboard`;
  // Live answers are not kept in the page cache (a new address every 2 s would pile up in memory)
  // Every game of the day, not ESPN's short default list (college football shows only featured games without groups=80)
  const q = '?limit=300' + (/college-football/.test(path) ? '&groups=80' : '') + (/mens-college-basketball/.test(path) ? '&groups=50' : '');
  const once = () => live ? fetch(u + q + '&_=' + Math.floor(Date.now() / 2000), { credentials: 'omit', referrerPolicy: 'no-referrer' }).then(r => r.ok ? r.json() : null).catch(() => null)
    : getJson(u + q, 45 * 1000).catch(() => null);
  // A phone on a weak connection lost whole leagues when one request failed: one retry, then the last good answer
  let j = await once();
  if (!j && !live) { await new Promise(r => setTimeout(r, 800)); j = await once(); }
  const key = 'sb:' + path;
  if (j && j.events) { if (!live) try { localStorage.setItem(key, JSON.stringify({ t: Date.now(), j })); } catch (e) {} }
  else if (!live) { try { const old = JSON.parse(localStorage.getItem(key) || 'null'); if (old && Date.now() - old.t < 6 * 3600 * 1000) j = old.j; } catch (e) {} }
  return ((j && j.events) || []).map(e => {
    const c = (e.competitions || [])[0] || {};
    const t = side => { const x = (c.competitors || []).find(k => k.homeAway === side) || {}; const tm = x.team || {};
      return { name: tm.displayName || '', short: tm.shortDisplayName || tm.name || '', nick: tm.name || '', city: tm.location || '', abbr: tm.abbreviation || '', logo: tm.logo || '', color: tm.color || '', record: ((x.records || [])[0] || {}).summary || '', score: x.score, win: x.winner }; };
    const st = (e.status && e.status.type) || {};
    const nets = [...new Set([...(c.broadcasts || []).flatMap(b => b.names || []), ...((c.geoBroadcasts || []).map(g => g.media && g.media.shortName).filter(Boolean))])];
    return { id: e.id, name: e.name, date: e.date, state: st.state, detail: st.shortDetail || st.detail || '', home: t('home'), away: t('away'), nets, path, venue: c.venue?.fullName || '' };
  });
}

const HOVER = matchMedia('(hover: hover)').matches;
const teamCol = c => c ? '#' + String(c).replace('#', '') : '#2a3142';
// Matchup artwork is derived exclusively from feed team identities, not unverified venue photos.
const sportArtColor = c => /^[0-9a-f]{6}$/i.test(String(c || '').replace(/^#/, '')) ? teamCol(c) : '#2a3142';
const sportTime = g => new Date(g.date).toLocaleString([], { weekday: 'short', hour: 'numeric', minute: '2-digit' });
const sportHeading = g => g.state === 'in' ? 'Live now' : g.state === 'post' ? 'Final' : 'Upcoming';
function sportMark(t, eager = false) {
  return `<span class="sport-mark"><span aria-hidden="true">${esc(t.abbr || (t.short || '').slice(0,3))}</span>${t.logo ? `<img alt="" loading="${eager ? 'eager' : 'lazy'}" decoding="async" src="${esc(t.logo)}" onerror="this.remove()">` : ''}</span>`;
}
function spCard(g, i, compact = false) {
  const live = g.state === 'in', post = g.state === 'post';
  const when = live ? g.detail : post ? 'Final' : sportTime(g);
  const row = t => `<div class="spt">${sportMark(t, compact)}<span class="tn">${esc(t.short || t.name)}<small>${esc(t.record || '')}</small></span>${g.lk !== 'boxing' && g.state !== 'pre' ? `<b>${esc(t.score || '0')}</b>` : ''}</div>`;
  return `<div class="spc ${compact ? 'sport-compact' : 'sport-match-card'}" style="--away:${sportArtColor(g.away.color)};--home:${sportArtColor(g.home.color)}" data-g="${i}" data-game="${esc(g.id)}" tabindex="0" role="button" aria-label="${esc((compact ? 'Feature ' : 'Open ') + g.away.name + ' vs ' + g.home.name)}"><div class="spl">${live ? '<span class="live">LIVE</span>' : ''}<span>${esc(g.league || '')}</span></div><div class="spteams">${row(g.away)}${row(g.home)}</div><div class="sps"><b>${esc(when)}</b><small>${esc(g.nets.join(' · '))}</small></div></div>`;
}
function spPanel(g) {
  const p = $('#spp'); if (!p) return;
  stopPreview();
  const live = g.state === 'in';
  p.innerHTML = `<div class="spbig sport-hero" style="--away:${sportArtColor(g.away.color)};--home:${sportArtColor(g.home.color)}">
    <div class="sport-hero-copy"><div class="sport-eyebrow">${live ? '<span class="live">LIVE NOW</span>' : esc(sportHeading(g))}<span>${esc(g.league || '')}</span></div>
    <h2>${[g.away, g.home].map((t,i) => `<span class="spr">${i ? '<span class="sport-vs">vs</span>' : ''}${esc(t.name || t.short)}${g.state !== 'pre' && g.lk !== 'boxing' ? `<b>${esc(t.score || '0')}</b>` : ''}</span>`).join('')}</h2>
    <div class="spw"><b>${esc(live ? g.detail : g.state === 'post' ? 'Final' : sportTime(g))}</b><span id="spch">${esc([g.venue, ...g.nets].filter(Boolean).join(' · '))}</span></div>
    <div class="sport-actions"><button class="btn primary" id="spwatch"><i class=ic-play></i>${live ? 'Watch live' : 'Game options'}</button>${live ? '<button class="btn" id="spoptions">Game options</button>' : ''}${live && !GUEST && !NATIVE && acct.playlist ? '<button class="btn" id="spmulti">+ Multi-view</button>' : ''}</div></div>
    <div class="sport-hero-marks">${sportMark(g.away,true)}<span aria-hidden="true">vs</span>${sportMark(g.home,true)}</div>
  </div>`;
  $('#spwatch').onclick = () => { stopPreview(); quickGame(g); };
  if ($('#spoptions')) $('#spoptions').onclick = () => watchGame(g);
  const multiButton = $('#spmulti');
  if (multiButton) multiButton.onclick = async () => {
    // Same existing playlist and exact-match requirement as Quick Watch; never start a guessed feed.
    const request = ++gameRequest, epoch = pageEpoch, viewer = acct.profile;
    multiButton.disabled = true;
    try {
      await loadLive(); const list = await matchFeeds(g);
      if (request !== gameRequest || epoch !== pageEpoch || acct.profile !== viewer || !multiButton.isConnected || GUEST || g.state !== 'in') return;
      if (!sameGameFeed(list[0])) return watchGame(g, null, list);
      multiAdd(list[0].url, g.away.short + ' vs ' + g.home.short, chShort(list[0].name));
    } catch (_) { if (multiButton.isConnected) toast('Could not find the game for Multi-view'); }
    finally { multiButton.disabled = false; }
  };
  // No speculative stream/decoder starts while the user browses the matchups.
}
// ------------------------------------------------------------------ pinned channels on the Sports page (ESPN and NBA TV to start)
const pinList = () => acct.sportPins || store.get('sportPins', ['name:ESPN', 'name:NBA TV']);
const pinSave = l => { acct.sportPins = l; store.set('sportPins', l); saveProfile(files => setStr(files, 'fof_sport', 'pins', l.join('\n'))).catch(() => {}); };
const pinBase = t => String(t || '').toLowerCase().replace(/^\s*[a-z]{2,3}\s*[:|\-]\s*/, '').replace(/[\[(].*?[\])]/g, ' ')
  .replace(/\b(fhd|uhd|hd|sd|4k|hevc|h265|1080p?|720p?|50fps|60fps)\b/g, ' ').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim();
const pinScore = t => { t = t.toLowerCase(); let s = 0; if (/^\s*(us|usa)\s*[:|\-]/.test(t)) s += 2; if (/\b(fhd|1080)/.test(t)) s += 1; else if (/\bhd\b/.test(t)) s += .5; if (/\b(backup|raw|plus|alt)\b/.test(t)) s -= 1; return s; };
function pinResolve(p) {
  const chans = (live && live.chans) || [];
  if (p.startsWith('url:')) return chans.find(c => c.url === p.slice(4)) || null;
  if (p.startsWith('id:')) return null;   // a TV's own channel id: that TV only
  const want = pinBase(p.slice(5));
  return chans.filter(c => pinBase(c.name) === want).sort((a, b) => pinScore(b.name) - pinScore(a.name))[0] || null;
}
const pinLabel = (p, c) => p.startsWith('name:') ? (p.slice(5) === p.slice(5).toLowerCase() ? p.slice(5).toUpperCase() : p.slice(5)) : (c ? c.name : 'Channel');
const pinCol = n => /espn/i.test(n) ? '#c8102e' : /nba/i.test(n) ? '#1d428a' : /nfl/i.test(n) ? '#013369' : /fox/i.test(n) ? '#003f7d' : '#2a3142';
function pinPanel(x, el) {
  const p = $('#spp'); if (!p) return;
  stopPreview(); renderSports.sel = null;
  $('#sg').querySelectorAll('.spc,.pinc').forEach(e => e.classList.toggle('sel', e === el));
  const col = pinCol(x.c ? x.c.name : x.p); setGlow(col, col);
  p.innerHTML = `<div class="spbig"><div class="spbg"><div style="background:linear-gradient(160deg,${col},#0c1018)">${x.c && x.c.logo ? `<img src="${esc(x.c.logo)}">` : ''}</div></div><div class="lg" id="spv"></div>
    <div class="spsc"><div><div class="spr">${esc(pinLabel(x.p, x.c))}</div></div><div class="spw"><b>Pinned channel</b></div></div></div>
    <div class="spinfo"><div><small>Channel</small>${esc(x.c ? x.c.name : 'Not in your playlist')}</div><div><small>Pinned</small>Click to watch · <i class=ic-x></i> to unpin</div>${x.c ? '<button class="btn primary" id="spwatch"><i class=ic-play></i>Watch</button>' : ''}</div>`;
  if (x.c) {
    $('#spwatch').onclick = () => { stopPreview(); play({ url: x.c.url, title: x.c.name, live: true }); };
  }
}
function pinPicker(done) {
  const bg = document.createElement('div'); bg.className = 'sheet-bg';
  const chans = ((live && live.chans) || []).filter(c => /sport|espn|nba|nfl|nhl|mlb|fox|tnt|tbs|dazn|bein|sky/i.test(c.name + ' ' + (c.cat || '')));
  bg.innerHTML = `<div class="sheet"><button class="sx" title="Close"><i class=ic-x></i></button><h2>Pin a channel</h2><input class="pinq" placeholder="Search channels" style="width:100%;padding:10px 14px;border-radius:10px;border:1px solid #333;background:#141a26;color:#fff;font-size:15px;margin:8px 0 12px"><div class="chlist"></div></div>`;
  document.body.appendChild(bg);
  const close = () => bg.remove();
  bg.onclick = e => { if (e.target === bg || e.target.closest('.sx')) close(); };
  const draw = q => {
    const l = (q ? ((live && live.chans) || []).filter(c => c.name.toLowerCase().includes(q.toLowerCase())) : chans).slice(0, 80);
    $('.chlist', bg).innerHTML = l.map((c, i) => `<div class="src" data-i="${i}">${c.logo ? `<img loading="lazy" decoding="async" src="${esc(c.logo)}" onerror="this.style.visibility='hidden'">` : ''}<div class="nm2"><b>${esc(c.name)}</b></div></div>`).join('') || '<div class="sub">No channels match.</div>';
    bg.querySelectorAll('.src').forEach(el => el.onclick = () => { const c = l[+el.dataset.i]; const ps = pinList(), pin = 'name:' + pinBase(c.name); if (!ps.some(x => x.toLowerCase() === pin)) pinSave(ps.concat(pin)); close(); done(); });
  };
  $('.pinq', bg).oninput = e => draw(e.target.value.trim());
  draw('');
}

// ------------------------------------------------------------------ background glow (Option A): the colors of what is selected
const glowCache = {};
function glowDark(hex, k) {
  const m = String(hex || '').replace('#', '').match(/^([0-9a-f]{6})$/i); if (!m) return null;
  const n = parseInt(m[1], 16); const r = (n >> 16) & 255, g = (n >> 8) & 255, b = n & 255;
  return `rgb(${Math.round(r * k)},${Math.round(g * k)},${Math.round(b * k)})`;
}
function setGlow(a, b) {
  const s = document.body.style;
  // Lemovie look (Dec 2026): plain black behind every screen. The glow repainted the whole window on each change.
  s.removeProperty('--g1'); s.removeProperty('--g2'); return;
  if (!a) { s.removeProperty('--g1'); s.removeProperty('--g2'); return; }
  s.setProperty('--g1', glowDark(a, .62) || a); s.setProperty('--g2', glowDark(b || a, .45) || b || a);
}
// Mood color of an artwork: read at 16×16, colorful pixels count more; deep tone (no bright tint behind text)
function glowArt(url) {
  return setGlow(null);
  if (!url) return setGlow(null);
  if (glowCache[url] !== undefined) return glowCache[url] ? setGlow(glowCache[url]) : setGlow(null);
  const im = new Image(); im.crossOrigin = 'anonymous';
  im.onload = () => {
    try {
      const c = document.createElement('canvas'); c.width = c.height = 16; const x = c.getContext('2d'); x.drawImage(im, 0, 0, 16, 16);
      const d = x.getImageData(0, 0, 16, 16).data; let r = 0, g = 0, b = 0, w = 0;
      for (let i = 0; i < d.length; i += 4) { const mx = Math.max(d[i], d[i + 1], d[i + 2]), mn = Math.min(d[i], d[i + 1], d[i + 2]); const sat = mx ? (mx - mn) / mx : 0; const wt = .05 + sat * sat * mx / 255; r += d[i] * wt; g += d[i + 1] * wt; b += d[i + 2] * wt; w += wt; }
      const hex = '#' + [r / w, g / w, b / w].map(v => Math.round(Math.min(255, v * 1.1)).toString(16).padStart(2, '0')).join('');
      glowCache[url] = hex; setGlow(hex);
    } catch (e) { glowCache[url] = ''; setGlow(null); }
  };
  im.onerror = () => { glowCache[url] = ''; setGlow(null); };
  im.src = url;
}

// ------------------------------------------------------------------ phone second screen (Option B): the game on the TV, a remote, other games
function tvRemoteHtml(idx) {
  if (!castTV || castTV.dlna) return '';
  const g = idx.find(x => x.id === store.get('castGame', ''));
  return `<div class="tvr"><div class="tvr-top" style="${g ? `background:linear-gradient(90deg,${teamCol(g.away.color)},${teamCol(g.home.color)})` : ''}">
    ${g ? `<b>${esc(g.away.short)}</b><div class="tvr-mid"><span id="tvr-sc">${esc((g.away.score || 0) + ' – ' + (g.home.score || 0))}</span><small id="tvr-dt">${esc(g.state === 'post' ? 'Final' : g.detail)}</small></div><b>${esc(g.home.short)}</b>`
      : `<div class="tvr-mid"><small>Tap “Watch on TV” on any game</small></div>`}</div>
    <div class="tvr-on"><span class=livedot></span>Playing on ${esc(castTV.name)}</div>
    <div class="tvr-btns"><button data-c="pause"><i class=ic-pause></i>Pause</button><button data-c="skip" data-v="-10"><i class=ic-back10></i>10s</button><button data-c="vol" data-v="-1">Vol &#x2212;</button><button data-c="vol" data-v="1">Vol +</button></div>
    <div class="tvr-h">OTHER GAMES · TAP TO SWITCH THE TV</div></div>`;
}
function tvRemoteWire() {
  document.querySelectorAll('.tvr [data-c]').forEach(b => b.onclick = () => castSend({ t: 'ctl', c: b.dataset.c, v: b.dataset.v || '' }));
}
async function tvWatchGame(g) {
  try { await loadLive(); } catch (e) {}
  const list = await matchFeeds(g), c = list[0];
  if (!sameGameFeed(c)) return watchGame(g);   // no sure channel: the sources sheet lets you pick
  store.set('castGame', g.id);
  if (await castLive({ url: c.url, title: c.name, zap: list, zi: 0 })) renderSports($('#page'));
}
(function tvrStyle() {
  const st = document.createElement('style');
  st.textContent = `.tvr{margin:0 0 14px}.tvr-top{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:14px 16px;border-radius:18px;background:#141a26}
.tvr-top b{font-size:16px;flex:1}.tvr-top b:last-child{text-align:right}.tvr-mid{display:flex;flex-direction:column;align-items:center}.tvr-mid span{font-size:28px;font-weight:900}.tvr-mid small{font-size:12px;color:#eee}
.tvr-on{font-size:12px;color:#7be39a;margin:8px 2px}.tvr-btns{display:flex;gap:8px}.tvr-btns button{flex:1;height:44px;border-radius:14px;border:0;background:#ffffff14;color:#fff;font-weight:800;font-size:14px;cursor:pointer}.tvr-btns button:first-child{background:#fff;color:#000}
.tvr-h{font-size:11px;letter-spacing:1px;color:#888;font-weight:800;margin:14px 2px 0}
.spc{position:relative}.tvgo{position:absolute;right:10px;bottom:10px;z-index:2;border:0;border-radius:12px;background:#fff;color:#000;font-weight:800;font-size:12px;padding:7px 11px;cursor:pointer}`;
  document.head.appendChild(st);
})();

// Live games always belong to Live Now, including followed teams and NFL games.
function sportsGroups(all, isFollowed) {
  const mine = all.filter(g => g.state === 'pre' && isFollowed(g));
  return [['Live Now', all.filter(g => g.state === 'in')], ['Your Teams', mine], ['Coming Up', all.filter(g => g.state === 'pre' && !mine.includes(g)).sort((a, b) => new Date(a.date) - new Date(b.date))], ['Final', all.filter(g => g.state === 'post')]];
}

async function renderSports(pg) {
  const epoch = pageEpoch, draw = (renderSports.draw = (renderSports.draw || 0) + 1);
  const valid = () => current === 'sports' && epoch === pageEpoch && draw === renderSports.draw;
  if (acct.playlist) loadLive().catch(() => {});
  pg.innerHTML = `<div class="sports"><h1>Sports</h1><div class="chips">${SPORT_TABS.map(([k, l]) => `<button data-k="${k}" class="${k === sportPick ? 'on' : ''}">${l}</button>`).join('')}</div>${sportPick === "boxing" && !GUEST ? '<button class="btn" id="boxsettings">Boxing schedule settings</button>' : ""}<div id="sg"><div class="spin"></div></div></div>`;
  if ($('#boxsettings',pg)) $('#boxsettings',pg).onclick=()=>boxingFeedSettings(pg);
  pg.querySelectorAll('.chips button').forEach(b => b.onclick = () => { sportPick = b.dataset.k; store.set('sport', sportPick); renderSports(pg); });
  const scores=document.createElement('button'); scores.className='score-toggle'; const scoreKey='hideScores:'+acct.profile?.id;
  const showScores=hide=>{document.body.classList.toggle('noScores',hide);scores.textContent=hide?'Scores hidden':'Scores visible';scores.setAttribute('aria-pressed',String(hide));scores.setAttribute('aria-label',hide?'Show scores':'Hide scores');};
  showScores(!!store.get(scoreKey,true));scores.onclick=()=>{const hide=!document.body.classList.contains('noScores');store.set(scoreKey,hide);showScores(hide);renderSports(pg).then(()=>$('.score-toggle',pg)?.focus({preventScroll:true}));};
  $('.chips',pg).appendChild(scores);
  const selectedSport = sportPick;
  const ls = leaguesForSport(selectedSport);
  const lists = await Promise.all(ls.map(async l => {
    const request = scoreboard(l[2]);
    let gs;
    if (l[0] === 'boxing' && selectedSport === 'all') {
      gs = await Promise.race([request, new Promise(resolve=>setTimeout(()=>resolve(null),1800))]);
      if (gs === null) {
        gs = boxingMemo.games;
        request.then(()=>{if(valid()&&sportPick==='all')renderSports(pg);}).catch(()=>{});
      }
    } else gs = await request;
    return (gs||[]).map(g=>Object.assign(g,{league:l[1],lk:l[0]}));
  }));
  if (!valid() || !$('#sg') || selectedSport !== sportPick) return;
  const seen = new Set(); const all = lists.flat().filter(g => !seen.has(g.id) && seen.add(g.id));
  const groups = sportsGroups(all, g => followed(teamKey(g, g.home)) || followed(teamKey(g, g.away)));
  let n = 0; const idx = [];
  // Pins need the channel list: never hold the games back for it, draw again once it is there
  if (!live.loaded && acct.playlist && !renderSports.wait) { renderSports.wait = 1; loadLive().then(() => { renderSports.wait = 0; if (valid()) renderSports(pg); }).catch(() => { renderSports.wait = 0; }); }
  const pins = pinList().map(p => ({ p, c: pinResolve(p) }));
  const pinHtml = GUEST ? "" : `<h3 class="spsec">Your Channels</h3>${pins.map((x, i) => `<div class="pinc" data-p="${i}" tabindex="0"><span class="pinlg" style="background:${pinCol(x.c ? x.c.name : x.p)}">${x.c && x.c.logo ? `<img src="${esc(x.c.logo)}" onerror="this.remove()">` : ''}<b>${esc(pinLabel(x.p, x.c))}</b></span><div class="pinnm"><b>${esc(pinLabel(x.p, x.c))}</b><small>${x.c ? esc(x.c.name) : live.loaded ? 'Not in your playlist' : 'Finding channel…'}</small></div><button class="pinx" title="Unpin"><i class=ic-x></i></button></div>`).join('')}<button class="pinadd">+ Pin a channel</button>`;
  const emptyBoxing = selectedSport === 'boxing' && !all.length ? '<div class="fof-state"><h2>No boxing matches found</h2><p>Refresh your TV guide or configure a boxing schedule feed.</p></div>' : '';
  const groupHtml = (h, l, compact = false) => l.length ? `<section class="sports-group"><h3 class="spsec">${(h === 'Live Now' || h === 'On now' || h === 'More live games') ? '<i></i>' : ''}${h}<small>${l.length} ${l.length === 1 ? 'game' : 'games'}</small></h3><div class="sports-grid">${l.map(g => { idx.push(g); return spCard(g, n++, compact); }).join('')}</div></section>` : '';
  const liveGames = groups[0][1].slice().sort((a,b) => Number(followed(teamKey(b,b.home)) || followed(teamKey(b,b.away))) - Number(followed(teamKey(a,a.home)) || followed(teamKey(a,a.away))));
  const liveHtml = groupHtml('On now', liveGames.slice(0,5), true);
  const listHtml = emptyBoxing + groupHtml('More live games', liveGames.slice(5)) + groups.slice(1).filter(([h]) => h !== 'Final' || !store.get(scoreKey,true)).map(([h,l]) => groupHtml(h,l)).join('') + pinHtml;
  if (!listHtml && !liveHtml) { $('#sg').innerHTML = '<div class="fof-state"><h2>No games today</h2><p>Choose another league to see more upcoming games.</p></div>'; return; }
  // Split view (same as the TV): games on the left, the selected one large on the right
  const keep = renderSports.sel;
  $('#sg').innerHTML = tvRemoteHtml(idx) + `<div class="cinema-sports-top"><div class="sppanel" id="spp"></div><div class="cinema-live">${liveHtml || '<div class="fof-state"><h2>No live games right now</h2><p>Explore the upcoming schedule below.</p></div>'}</div></div><div class="cinema-sports-bottom">${listHtml}</div>`;
  tvRemoteWire(idx);
  const pick = i => {
    const g = idx[i]; if (!g || !valid()) return;
    if (renderSports.sel === g.id && $('#spwatch', pg)) return;
    renderSports.sel = g.id;
    $('#sg').querySelectorAll('.spc').forEach(el => {
      const selected = +el.dataset.g === i;
      el.classList.toggle('sel', selected);
      if (el.classList.contains('sport-compact')) el.setAttribute('aria-pressed', String(selected));
    });
    spPanel(g);
  };
  if (castTV && !castTV.dlna) $('#sg').querySelectorAll('.spc').forEach(el => {
    const g = idx[+el.dataset.g]; if (!g || g.state === 'post') return;
    const b = document.createElement('button'); b.className = 'tvgo'; b.textContent = 'Watch on TV';
    b.onclick = ev => { ev.stopPropagation(); tvWatchGame(g); };
    el.appendChild(b);
  });
  $('#sg').querySelectorAll('.spc').forEach(el => {
    const compact = el.classList.contains('sport-compact');
    el.onclick = () => {
      if (!valid()) return;
      if (compact) { pick(+el.dataset.g); if (!HOVER) $('#spp')?.scrollIntoView({block:'nearest',behavior:'instant'}); return; }
      stopPreview(); quickGame(idx[+el.dataset.g]);
    };
    if (compact) el.onfocus = () => { if (valid()) pick(+el.dataset.g); };
    el.onkeydown = ev => { if (ev.target === el && (ev.key === 'Enter' || ev.key === ' ')) { ev.preventDefault(); el.click(); } };
  });
  $('#sg').querySelectorAll('.pinc').forEach(el => {
    const x = pins[+el.dataset.p];
    el.onclick = e => {
      if (e.target.closest('.pinx')) { e.stopPropagation(); pinSave(pinList().filter(p => p !== x.p)); renderSports(pg); return; }
      if (x.c) { stopPreview(); play({ url: x.c.url, title: x.c.name, live: true, zap: pins.map(y => y.c).filter(Boolean), zi: 0 }); }
    };
    if (HOVER) el.onmouseenter = () => { clearTimeout(renderSports.h); renderSports.h = setTimeout(() => pinPanel(x, el), 250); };
  });
  if ($('.pinadd', $('#sg'))) $('.pinadd', $('#sg')).onclick = () => pinPicker(() => renderSports(pg));
  const kept = idx.findIndex(g => g.id === keep);
  pick(kept >= 0 ? kept : Math.max(0, idx.findIndex(g => g.state === 'in')));
  // Live scores every 3 s, written into the cards and the big panel in place (no redraw: hover and the preview keep going)
  renderSports.idx = idx; clearInterval(renderSports.live);
  renderSports.live = setInterval(async () => {
    if (current !== 'sports' || !$('#sg')) { clearInterval(renderSports.live); return; }
    const L = renderSports.idx || [], paths = [...new Set(L.filter(g => g.state === 'in').map(g => g.path))];
    if (!paths.length || document.hidden || !valid() || renderSports.refreshing) return;
    renderSports.refreshing = true;
    let fresh = {};
    try { (await Promise.all(paths.map(p => scoreboard(p, true)))).flat().forEach(g => fresh[g.id] = g); }
    catch (_) { return; }
    finally { renderSports.refreshing = false; }
    if (!valid()) return;
    L.forEach((g, i) => {
      const f = fresh[g.id]; if (!f) return;
      Object.assign(g.home, { score: f.home.score }); Object.assign(g.away, { score: f.away.score }); g.detail = f.detail; g.state = f.state;
      if (store.get('castGame', '') === g.id && $('#tvr-sc')) $('#tvr-sc').textContent = `${f.away.score || 0} – ${f.home.score || 0}`, $('#tvr-dt') && ($('#tvr-dt').textContent = f.state === 'post' ? 'Final' : f.detail);
      const el = $('#sg') && $('#sg').querySelector(`.spc[data-g="${i}"]`); if (!el) return;
      const bs = el.querySelectorAll('.spt b'); if (bs[0]) bs[0].textContent = f.away.score || '0'; if (bs[1]) bs[1].textContent = f.home.score || '0';
      const w = el.querySelector('.sps b'); if (w) w.textContent = f.state === 'post' ? 'Final' : f.detail;
      if (renderSports.sel === g.id && $('#spp')) {
        const ps = $('#spp').querySelectorAll('.spr b'); if (ps[0]) ps[0].textContent = f.away.score || '0'; if (ps[1]) ps[1].textContent = f.home.score || '0';
        const pw = $('#spp').querySelector('.spw b'); if (pw) pw.textContent = f.state === 'post' ? 'Final' : f.detail;
      }
    });
  }, 3000);
  clearTimeout(renderSports.t);
  const refresh = () => {
    if (!valid()) return;
    if (document.hidden || pg.scrollTop > 120 || $('#sg')?.contains(document.activeElement)) {
      renderSports.t = setTimeout(refresh, 15000); return;
    }
    renderSports(pg);
  };
  renderSports.t = setTimeout(refresh, 60000);
}

// Channels in the playlist that carry a game: the teams' own channels first, then the national network
const NET_ALIASES = { CBSSN:['cbssn','cbs sports network'], 'ESPN': ['espn'], 'ESPN2': ['espn2', 'espn 2'], 'ABC': ['abc'], 'TNT': ['tnt'], 'TBS': ['tbs'], 'NBA TV': ['nba tv', 'nbatv'], 'FOX': ['fox'], 'FS1': ['fs1', 'fox sports 1'], 'CBS': ['cbs'], 'NBC': ['nbc'], 'Peacock': ['peacock'], 'Prime Video': ['prime', 'amazon'], 'NFL Network': ['nfl network'], 'NHL Network': ['nhl network'], 'MLB Network': ['mlb network'], 'truTV': ['trutv', 'tru tv'], 'USA Net': ['usa network'], 'SEC Network': ['sec network'], 'ACC Network': ['acc network'], 'Big Ten Network': ['big ten', 'btn'] };
// Fold letters that accent-stripping misses ("Bodø/Glimt" → "bodo glimt", "Malmö" → "malmo", "Æ" → "ae")
function foldName(s) { return String(s || '').toLowerCase().replace(/ø/g, 'o').replace(/æ/g, 'ae').replace(/œ/g, 'oe').replace(/ß/g, 'ss')
  .replace(/[đð]/g, 'd').replace(/ł/g, 'l').replace(/ı/g, 'i').replace(/þ/g, 'th').normalize('NFD').replace(/[\u0300-\u036f]/g, '')
  .replace(/[^a-z0-9]+/g, ' ').trim(); }
// Words too common to name a team on their own (a club's own city is only ambiguous when two clubs share it)
const TEAM_GENERIC = new Set(['club', 'city', 'united', 'real', 'athletic', 'atletico', 'sporting', 'inter', 'borussia', 'olympique', 'racing', 'dynamo', 'dinamo', 'rovers', 'wanderers', 'albion', 'county', 'town', 'west', 'north', 'south', 'east', 'saint', 'red', 'star', 'young', 'boys', 'the', 'and', 'madrid', 'milan', 'manchester', 'london', 'glasgow', 'sheffield', 'bristol', 'munich', 'lisbon']);
// NFL team feeds can be grouped by category ID (Xtream) or group-title (M3U).
const NFL_ALIASES = [['jax','jac'],['lar','la','stl'],['lac','sd'],['was','wsh'],['tb','tam'],['lv','las','oak'],['kc','kcc'],['sf','sfo'],['ne','nwe'],['gb','gnb'],['no','nor'],['ari','arz']];
function nflCodes(t) {
  const a = foldName(t.abbr);
  return a.length >= 2 && a.length <= 4 ? NFL_ALIASES.find(x => x.includes(a)) || [a] : [];
}
function nflNames(t) {
  const n = foldName(t.name);
  return [...new Set([n, n.split(' ').pop()])].filter(x => x && x.length >= 3);
}
function nflRejected(s) {
  return /\b(nba|wnba|nhl|mlb|ncaa\w*|college football|cfl|ufl|replay|replays|recap|recaps|highlights|radio|pregame|postgame|redzone|red zone|no event|no game|off air|offline)\b/.test(foldName(s));
}
function nflMatch(g, title) {
  if (nflRejected(title)) return false;
  const n = ' ' + foldName(title) + ' ', h = nflNames(g.home), a = nflNames(g.away);
  if (h.some(k => !a.includes(k) && n.includes(' ' + k + ' ')) && a.some(k => !h.includes(k) && n.includes(' ' + k + ' '))) return true;
  const hc = nflCodes(g.home), ac = nflCodes(g.away);
  return [...String(title).matchAll(/(?<![a-z0-9])([a-z]{2,4})\s*(?:@|at|vs\.?|v\.?|-)\s*([a-z]{2,4})(?![a-z0-9])/gi)].some(m => {
    const x = m[1].toLowerCase(), y = m[2].toLowerCase();
    return (hc.includes(x) && ac.includes(y)) || (ac.includes(x) && hc.includes(y));
  });
}
function nflTeamFeed(g, c) {
  const group = ((live.cats || []).find(x => String(x.id) === String(c.cat)) || {}).name || c.cat || '';
  const label = c.name + ' ' + group;
  if (!/\b(nfl|sunday ticket)\b/.test(foldName(label)) || nflRejected(label)) return false;
  const noise = new Set('us usa nfl sunday ticket team teams tv channel feed live hd fhd uhd sd 4k 1080p 720p 60fps 50fps hevc backup alt vip premium'.split(' '));
  const clean = foldName(c.name).split(' ').filter(w => !noise.has(w) && !/^\d{1,3}$/.test(w)).join(' ');
  const h = [...nflNames(g.home), ...nflCodes(g.home)].includes(clean), a = [...nflNames(g.away), ...nflCodes(g.away)].includes(clean);
  return h !== a;
}
function sportRejected(g, title) {
  const n = foldName(title);
  if (/\b(replays?|recaps?|highlights|classic games?|encore|radio|red\s?zone|whiparound|pre\s?game|post\s?game|no (event|game|match)|off air|offline)\b/.test(n)) return true;
  const tags = n.match(/\b(nba|wnba|nfl|nhl|mlb|mls|ncaaf|ncaab)\b/g) || [];
  return tags.some(t => t !== g.lk);
}
// Local, bounded league history. No URLs or playlist credentials in the health table.
function sportFeedKey(g, url) {
  let h = 2166136261;
  for (const ch of String(url)) h = Math.imul(h ^ ch.charCodeAt(0), 16777619);
  return g.lk + ':' + (h >>> 0).toString(36);
}
function sportHistory(now) {
  const data = store.get('sportHealth1', {});
  return Object.fromEntries(Object.entries(data || {}).filter(([, r]) =>
    r && Number.isFinite(r.quality) && now >= r.at && now - r.at < 7 * 86400000));
}
function observeGame(c, value, now = Date.now()) {
  if (!c || !c.live || !c.game || !c.url || (typeof navigator !== 'undefined' && navigator.onLine === false)) return;
  const rows = sportHistory(now), key = sportFeedKey(c.game, c.url), old = rows[key];
  rows[key] = { at: now, quality: Math.max(-12, Math.min(12, Math.trunc((old?.quality || 0) * 2 / 3) + value)),
    until: value === -6 ? now + 600000 : value > 0 ? 0 : old?.until || 0 };
  store.set('sportHealth1', Object.fromEntries(Object.entries(rows).sort((a,b) => b[1].at - a[1].at).slice(0,240)));
}
function rankGameFeeds(g, out, now = Date.now()) {
  const rows = sportHistory(now);
  for (const c of out) {
    const row = rows[sportFeedKey(g, c.url)];
    c.cooling = (row?.until || 0) > now || (rows[sportFeedKey(g,c.url)+':'+g.id]?.until||0)>now;
    c.health = row?.quality || 0;
  }
  return out.sort((a,b) => Number(b.exact) - Number(a.exact) ||
    Number(a.cooling) - Number(b.cooling) || b.sc - a.sc || b.health - a.health);
}
function isItalianInter(g,t){
  return (g.lk==='seriea'||g.path==='soccer/ita.1'||g.league==='Serie A') &&
    [t.name,t.short].some(x=>/^(fc )?(inter milan|internazionale( milano)?|inter milano|inter)$/.test(foldName(x)));
}
function gameChannels(g, inputs=live.chans) {
  const norm = s => ' ' + foldName(s) + ' ';
  const has = (n, w) => { const k = foldName(w); return k.length > 2 && n.includes(' ' + k + ' '); };
  const league = { nba: 'nba', wnba: 'wnba', nfl: 'nfl', nhl: 'nhl', mlb: 'mlb', ncaaf: 'ncaa', ncaab: 'ncaa' }[g.lk] || '';
  const nets = (g.nets||[]).flatMap(n => NET_ALIASES[n] || [n]).map(foldName).filter(Boolean);   // "Paramount+" → "paramount"
  const out = [];
  // Event channels ("DAZN 59: Tenerife vs. Barcelona @ 22 Nov") must name both teams and, when dated, the game's day –
  // otherwise old or unrelated events ("Sunderland vs Hull City @ 8 Sep", "Barcelona: Coppa Shell") showed up and never started
  const MON = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'];
  const gd = new Date(g.date), gDay = gd.getDate(), gMon = gd.getMonth();
  // Event titles often shorten a club ("LASK" for "LASK Linz", "Bodø/Glimt" for "FK Bodø/Glimt"): a distinctive word of the
  // name counts too, unless both teams share it. Both teams and the date must still match, so other games stay out.
  const words = t => new Set([t.name, t.short, t.nick].flatMap(x => foldName(x).split(' ')).filter(w => w.length >= 4 && !/^\d+$/.test(w) && !TEAM_GENERIC.has(w)));
  const hw = words(g.home), aw = words(g.away);
  const own = { home: [...hw].filter(w => !aw.has(w)), away: [...aw].filter(w => !hw.has(w)) };
  const teamHit = (n, t) => isItalianInter(g,t) ?
    / (inter|internazionale) /.test(n)&&!/(?: inter (miami|turku|baku|de limeira)| ac milan )/.test(n) :
    has(n, t.nick) || has(n, t.short) || has(n, t.name) || (t.city && t.nick && has(n, t.city + ' ' + t.nick))
    || (!['nba','wnba','nhl','mlb'].includes(g.lk)&&own[t === g.home ? 'home' : 'away'].some(w => n.includes(' ' + w + ' ')));
  inputs.forEach(c => {
    if (sportRejected(g, c.name)) return;
    if (g.lk === 'boxing' && /\b(ufc|mma|wwe|wrestling|kickboxing)\b/i.test(c.name)) return;
    const n = norm(c.name); let sc = 0;
    const lower = String(c.name || '').toLowerCase();
    const dm = lower.match(/\b(\d{1,2})\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\b/) || lower.match(/\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+(\d{1,2})\b/);
    const iso=lower.match(/\b(20\d\d)-(\d\d)-(\d\d)\b/);
    if(iso && (+iso[1]!==gd.getFullYear()||+iso[2]!==gMon+1||+iso[3]!==gDay))return;
    const isEvent = !!dm || !!iso || (/[a-z]\s*[–—-]\s*[a-z]/i.test(c.name)&&teamHit(n,g.home)&&teamHit(n,g.away)) || / vs?\.? | v | @ | at |: .+ [-–—] /i.test(' ' + c.name + ' ');
    if (isEvent) {
      if (dm) {
        const day = +(/\d/.test(dm[1]) ? dm[1] : dm[2]), mon = MON.indexOf((/\d/.test(dm[1]) ? dm[2] : dm[1]).slice(0, 3));
        const year=lower.slice(dm.index+dm[0].length).match(/^[, ]+(20\d\d)\b/);
        if (day !== gDay || mon !== gMon || (year && +year[1]!==gd.getFullYear())) return;
      }
      if (g.lk === 'nfl' ? !nflMatch(g, c.name) : !(teamHit(n, g.home) && teamHit(n, g.away))) return;
      sc = 12;
    } else if (g.lk === 'boxing') {
      const guide = (g.guideUrls || []).includes(c.url) && Number(g.guideEnd) > Date.now()/1000;
      if (!guide && !(teamHit(n, g.home) && teamHit(n, g.away))) return;
      sc = 12;
    } else if (g.lk === 'nfl') {
      if (nflRejected(c.name)) return;
      if (nflMatch(g, c.name)) sc = 12;
      else if (nflTeamFeed(g, c)) sc = 10;
    } else for (const t of [g.home, g.away]) {
      // Without a league tag (soccer): only a channel that is just the team ("Hull City", "Barça TV"), not a long show title
      if (!league && chMark(c.name).length > (t.name || t.short).length + 10) continue;
      if (has(n, t.nick) && (!league || n.includes(' ' + league + ' ') || t.nick.split(' ').length > 1)) sc = Math.max(sc, 10);
      else if (has(n, t.name)) sc = Math.max(sc, 9);
    }
    if (g.lk === 'boxing' && sc !== 12) return;
    if(!sc){
      const clean=n.trim().replace(/^(?:us|usa) /,'').replace(/(?: (?:hd|fhd|sd|uhd|4k|1080p|720p|60fps|backup|hevc))+$/g,'');
      if(nets.includes(clean))sc=5;
    }
    if (!sc) return;
    const exact = sc === 12;
    if (/\b(fhd|hd|1080)\b/.test(n)) sc += 0.5;
    if (/\b(4k|uhd)\b/.test(n)) sc += 0.3;
    if (/\b(backup|raw|plus)\b/.test(n)) sc -= 0.4;
    if (/\bradio\b/.test(n)) sc -= 6;   // audio only: after every TV channel
    if(exact && nets.some(k=>has(n,k)))sc+=1;
    out.push(Object.assign({}, c, { sc, exact }));
  });
  const seen = new Set();
  return rankGameFeeds(g, out).filter(c => !seen.has(c.url) && seen.add(c.url)).slice(0, 30);
}
// Channel name without the provider's date and time ("NBA 02: Nets vs. Hornets @ 28 Nov 05:58 PM ET" → "NBA 02: Nets vs. Hornets")
const chShort = n => String(n || '').replace(/\s*@\s*\d{1,2}\s+[A-Za-z]{3,9}\.?\s+\d{1,2}:\d{2}\s*([AP]M)?\s*[A-Z]{0,4}\s*$/i, '').trim();
// A click on a game plays its best channel at once (the one that worked last time first); the full list stays one
// click away (Sources in the player, or the game's sheet when nothing matches or the game has not started)
function guideVerdict(g,title){
  if(!title)return 0;
  if(sportRejected(g,title)||/\b(tba|to be announced|channel closed|currently unavailable|no signal|no broadcast|no live event|paid program|signoff)\b/i.test(title)||/\b(no programming|sign off|paid programming|movie marathon|test card)\b/i.test(title))return -1;
  if(gameChannels(g,[{name:title,url:'guide'}]).some(sameGameFeed))return 1;
  return /\s(?:vs?\.?|at|@|–|—|-)\s/i.test(title)?-1:0;
}
async function matchFeeds(g){
  const candidates=gameChannels(g).filter(c=>!c.cooling&&c.url);
  const checks=await Promise.all(candidates.slice(0,10).map(async c=>{
    if(g.state!=='in'||!c.sid||!live.xt)return c.exact?c:null;
    const guide=await Promise.race([epgOf(c).catch(()=>null),new Promise(r=>setTimeout(()=>r(null),c.exact?600:1050))]);
    const verdict=guideVerdict(g,guide?.now?.title);
    if(verdict<0||(!c.exact&&!verdict))return null;
    return {...c,exact:true,guideMatch:verdict===1};
  }));
  return checks.filter(Boolean).sort((a,b)=>Number(b.guideMatch||false)-Number(a.guideMatch||false));
}
let gameRequest=0;
async function quickGame(g) {
  if(g.state!=='in')return watchGame(g);
  const request=++gameRequest,screen=current,viewer=acct.profile;
  const valid=()=>request===gameRequest&&screen===current&&acct.profile===viewer;
  if(GUEST){const l=await sportsBiteFor(g).catch(()=>[]);if(!valid())return;return l.length?guestGame(g,l,0):watchGame(g);}
  try {await loadLive();}catch{}
  if(!valid())return;
  const list=await matchFeeds(g);
  if(!valid())return;
  // A team channel or a network alone does not prove it carries this game: only a feed naming both teams starts by itself
  if (!list.length || !sameGameFeed(list[0])) return watchGame(g,null,list);
  if (castTV) store.set('castGame', g.id);
  playGame(g, list, 0);
}
// Same-game feeds: event channels that name both teams (and, when dated, the game's day) – see gameChannels (sc 12)
const sameGameFeed = c => !!c && c.exact === true;
const GAME_TRIES = 3;   // at most this many same-game feeds are tried automatically per start
function playGame(g, list, i, o = {}) {
  const c = list[i];
  play(Object.assign({ url: c.url, title: `${g.away.short}${g.lk === 'boxing' ? ' vs ' : ' at '}${g.home.short}`, sub: chShort(c.name) + (g.detail ? ' · ' + g.detail : ''), live: true, zap: list, zi: i, game: g, tried: [c.url] }, o));
}
// Guests watch games through SportsBite (public schedule API with embeddable players; no key). The game picked on the
// Sports screen is matched to a SportsBite fixture by both teams, then plays inside FOF TV. Owners keep their IPTV.
const SB_API = 'https://sportsbite.org/api/schedule';
function scheduleMatch(g,rows){
  const norm=s=>foldName(s).replace(/\b(?:fc|afc|cf|sc)\b/g,' ').replace(/\s+/g,' ').trim();
  const names=t=>{
    const all=[t.name,t.nick,t.short].map(norm).filter(x=>x.length>2&&!TEAM_GENERIC.has(x));
    if(isItalianInter(g,t))all.push('inter','internazionale','inter milano');
    return [...new Set(all)];
  };
  const h=names(g.home),a=names(g.away);
  const hit=(list,n)=>list.some(x=>x===n||(x!=='inter'&&n.endsWith(' '+x)));
  const matches=rows.filter(r=>{
    if(!r||/ended|finished|cancelled|postponed|final/i.test(r.status||'')||sportRejected(g,r.title))return false;
    const raw=r.start_time||r.startTime||r.start_timestamp||r.starts_at;
    const ts=Number(raw)>1000000000 ? +raw*(+raw<1e12?1000:1) : Date.parse(raw);
    if(Number.isFinite(ts)&&Math.abs(ts-Date.parse(g.date))>90*60000)return false;
    const sides=r.teams?.home?.name&&r.teams?.away?.name?[r.teams.home.name,r.teams.away.name]:String(r.title||'').split(/\s+(?:vs?\.?|at|@|-|–)\s+/i);
    const [x,y]=sides.map(norm);
    return sides.length===2&&x!==y&&((hit(h,x)&&hit(a,y))!==(hit(a,x)&&hit(h,y)));
  });
  return matches.length===1?matches[0]:null;
}
async function sportsBiteEvents(date) {
  const day = new Date(date || Date.now()).toISOString().slice(0, 10);
  const pages = Promise.all([1, 2].map(p => getJson(`${SB_API}?date=${day}&limit=100&page=${p}`, 60 * 1000).catch(() => null)));
  const live = await getJson(`${SB_API}?status=live&limit=100`, 60 * 1000).catch(() => null);
  const seen = new Set();
  return [live, ...await pages].flatMap(j => (j && j.events) || []).filter(e => e && !seen.has(e.id) && seen.add(e.id));
}
async function sportsBiteFor(g) {
  const e=scheduleMatch(g,await sportsBiteEvents(g.date));
  if (!e) return [];
  const ok = u => /^https:\/\/embed\.sportsbite\.org\//.test(u || '');
  const list = (e.streams || []).filter(x => ok(x.embed_url)).map((x, i) => ({ url: x.embed_url, name: 'SportsBite ' + (i + 1), detail: [x.quality, x.language].filter(Boolean).join(' · ') }));
  if (!list.length && ok(e.embed_url)) list.push({ url: e.embed_url, name: 'SportsBite 1', detail: '' });
  return list.filter((x,i)=>list.findIndex(y=>y.url===x.url)===i);
}
// Separate from the channel rankings. Never pass an embed URL to the IPTV player.
function backupFixture(g, rows) {
  const category = ({nba:'basketball',wnba:'basketball',nfl:'football',boxing:'combat'})[g.lk] ||
    (g.path?.startsWith('soccer/') ? 'soccer' : '');
  if (!category || g.state !== 'in') return null;
  const norm = v => String(v || '').normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase()
    .replace(/[^a-z0-9]+/g,' ').replace(/\b(fc|afc|cf|sc)\b/g,' ').replace(/\s+/g,' ').trim();
  const names = t => [t.name,t.short,t.nick].map(norm).filter(n => n.length>=3);
  const home = names(g.home), away = names(g.away);
  const hit = rows.filter(r => {
    if (r?.category !== category || !/^[a-zA-Z0-9_-]{1,180}$/.test(r.stream_key || '')) return false;
    if (!(Math.abs(Number(r.match_timestamp)*1000 - new Date(g.date).getTime()) <= 45*60000)) return false;
    const sides = String(r.name).split(/\s+(?:vs?\.?|at|@|-|–)\s+/i).map(norm);
    if (sides.length!==2 || sides[0]===sides[1]) return false;
    const [a,b]=sides;
    return (home.includes(a)&&away.includes(b)) !== (away.includes(a)&&home.includes(b));
  });
  return hit.length===1 ? hit[0] : null;
}
function backupFeeds(event, sources) {
  const out = [], seen = new Set();
  for (const src of sources) {
    if (src?.live !== true || typeof src.url !== 'string' ||
        !/^https:\/\/(?:strmfree\.st|strmfree\.pk|streamfree\.top)\/embed\/[a-z0-9_-]+\/[a-zA-Z0-9_-]+$/.test(src.url)) continue;
    const path = new URL(src.url).pathname;
    const base = '/embed/'+event.category+'/'+event.stream_key;
    if (!path.startsWith(base) || !/^(?:(?:480|720|1080|2160)p\d*|4k\d*)?$/i.test(path.slice(base.length)) || seen.has(path)) continue;
    seen.add(path);
    out.push({url:src.url,name:'StreamFree '+(out.length+1),detail:/^(SD|HD|FHD|4K)$/.test(src.quality)?src.quality:'Live'});
    if(out.length===5) break;
  }
  return out;
}
async function liveBackups(g) {
  const api='https://strmfree.pk/api/v1/';
  const catalog=await getJson(api+'streams',60000);
  const event=backupFixture(g,catalog.streams);
  if(!event)return [];
  const result=await getJson(api+'sources/'+event.stream_key,20000);
  return result.stream_key===event.stream_key ? backupFeeds(event,result.sources) : [];
}
function addBackupPicker(g, panel, close, empty) {
  if(g.state!=='in')return;
  const row=document.createElement('div');
  row.className='gtools';
  const button=document.createElement('button');
  button.className='btn';
  button.textContent='Find live backups';
  row.append(button);panel.append(row);
  button.onclick=async()=>{
    if(button.disabled)return;
    button.disabled=true;button.textContent='Checking live backups…';
    let timer;
    try {
      const list=await Promise.race([liveBackups(g),new Promise((_,reject)=>{timer=setTimeout(reject,6500);})]);
      if(!row.isConnected)return;
      if(!list.length){button.textContent='No matching live backup · Retry';return;}
      row.replaceChildren();
      list.forEach((src,i)=>{
        const b=document.createElement('button'); b.className='btn';
        b.textContent=src.name+' · '+src.detail;
        b.onclick=()=>{close();guestGame(g,list,i);};
        row.append(b);
      });
      if(window.FofTV && document.activeElement===document.body)row.firstChild.focus();
    } catch {button.textContent='Backups unavailable · Retry';}
    finally {clearTimeout(timer);button.disabled=false;}
  };
  if(empty)button.click();
}
// The provider owns its video controls. Float just the two FOF actions above
// the frame and leave the centre, cast buttons and transport row unobstructed.
// Older iPhone shells update app.js alone. Keep their existing header
// buttons wired until the matching player script arrives in a new IPA.
if (typeof window.frameActions !== 'function') {
  window.frameActions = (box,back,pick,next)=>{
    const head=box.querySelector('header'), menu=document.createElement('details');
    head.className='screenBar';
    back.className='screenBack';
    back.setAttribute('aria-label','Back');
    back.textContent='‹';
    menu.className='screenMenu';
    menu.innerHTML='<summary>Sources</summary><div class="screenPanel"></div>';
    menu.querySelector('div').append(next,pick);
    head.replaceChildren(back,menu);
  };
}
function guestGame(g, list, i) {
  closePlayer();
  if (window.FofTV && window.FofTV.play) { window.FofTV.play(list[i].url); watchGame(g); return; }   // TV: full screen in FOF TV
  const box = document.createElement('div'); box.className = 'fofFrame sbFrame';
  box.innerHTML = '<header><button>‹ Back</button><b></b><button>Next server</button><button>Sources</button></header><iframe title="Live game" allow="autoplay; fullscreen; picture-in-picture; encrypted-media" allowfullscreen referrerpolicy="no-referrer"></iframe>';
  const [back, next, pick] = box.querySelectorAll('button');
  pick.onclick = () => watchGame(g,{list,url:list[i].url});
  $('b', box).textContent = `${g.away.short}${g.lk === 'boxing' ? ' vs ' : ' at '}${g.home.short} · ${list[i].name}`;
  back.onclick = closePlayer;
  next.disabled = list.length < 2;
  next.onclick = () => guestGame(g, list, (i + 1) % list.length);
  frameActions(box,back,pick,next,list[i].name,g.away.short+' vs '+g.home.short);
  $('iframe', box).src = list[i].url;
  $('#player').classList.remove('mini', 'hidden');
  $('#player').append(box);
}
// A channel drawer is a view over the live player. Only a new selection
// starts playback. Closing the drawer must never tear down a decoder.
function channelDrawer(bg) {
  const player=$('#player');
  const overVideo=!player.classList.contains('hidden');
  if(overVideo)bg.classList.add('overVideo');
  const previous=document.activeElement;
  (document.fullscreenElement || document.body).appendChild(bg);
  const close=()=>{
    document.removeEventListener('keydown',keys,true);
    bg.remove();
    if(previous?.isConnected && previous!==document.body)previous.focus({preventScroll:true});
    if(overVideo)poke();
  };
  const keys=e=>{
    if(!bg.isConnected){document.removeEventListener('keydown',keys,true);return;}
    if(e.key==='Escape'){
      e.preventDefault();e.stopImmediatePropagation();close();
    }else if((e.key==='Enter'||e.key===' ') && e.target.matches('.src[data-i]')){
      e.preventDefault();e.stopImmediatePropagation();e.target.click();
    }
  };
  document.addEventListener('keydown',keys,true);
  bg.onclick=e=>{if(e.target===bg||e.target.closest('.sx'))close();};
  bg.dismissChannels=close;
  return close;
}
function liveChannels(item) {
  const list=item.zap;
  if(!list?.length)return;
  const bg=document.createElement('div');
  bg.className='sheet-bg';
  bg.innerHTML='<div class="sheet wl" role="dialog" aria-label="Channels"><button class="sx" aria-label="Close channels"><i class="ic-x"></i></button><small class="kick">Live TV</small><h2>Channels</h2><input class="channelFilter" type="search" placeholder="Search channels" aria-label="Search channels"><div class="chlist"></div></div>';
  const close=channelDrawer(bg);
  const filter=$('.channelFilter',bg), rows=$('.chlist',bg);
  let limit=100;
  const draw=()=>{
    const q=filter.value.trim().toLowerCase();
    const html=[];
    let count=0;
    list.forEach((ch,i)=>{
      const name=String(ch.name||'Channel '+(i+1));
      if(!name.toLowerCase().includes(q))return;
      const now=ch.url===cur?.url;
      if(count++>=limit&&!now)return;
      const row='<div class="src" role="button" tabindex="0" data-i="'+i+'"'+(now?' aria-current="true"':'')+'><div class="nm2"><b>'+esc(name)+'</b></div>'+(now?'<span class="wl-c">Playing</span>':'')+'</div>';
      if(now)html.unshift(row);else html.push(row);
    });
    rows.innerHTML=html.join('')||'<p>No matching channels</p>';
    if(count>limit)rows.insertAdjacentHTML('beforeend','<button class="btn" data-more>Show more channels</button>');
  };
  rows.onclick=e=>{
    if(e.target.closest('[data-more]')){limit+=100;draw();return;}
    const row=e.target.closest('[data-i]');if(!row)return;
    const i=+row.dataset.i,ch=list[i];
    close();
    if(!ch||cur?.url===ch.url)return;
    play({url:ch.url,title:ch.name,sub:'Live TV',live:true,zap:list,zi:i});
  };
  filter.oninput=()=>{limit=100;draw();};draw();
  if(!TVMODE && !matchMedia('(pointer: coarse)').matches)filter.focus({preventScroll:true});
}
async function watchGame(g, playing = null, checked = null) {
  const bg = document.createElement('div'); bg.className = 'sheet-bg';
  const head = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">${esc(g.league || 'Watch')}</small><h2>${esc(g.away.short)}${g.lk === 'boxing' ? ' vs ' : ' at '}${esc(g.home.short)}</h2>`;
  bg.innerHTML = `<div class="sheet">${head}<div class="sub">Finding channels…</div>${'<div class="skel"></div>'.repeat(5)}</div>`;
  const close = channelDrawer(bg);
  const backups=g.state==='in'?sportsBiteFor(g).catch(()=>[]):Promise.resolve([]);
  if (!GUEST && !checked) { try { await loadLive(); } catch (e) {} }
  const list = GUEST ? (playing?.list || await backups).slice() : checked || await matchFeeds(g);
  const currentUrl=()=>playing && (cur?.live ? cur.url : playing.url);
  if (!document.body.contains(bg)) return;
  const currentIndex=list.findIndex(c=>c.url===currentUrl());
  if(currentIndex>0)list.unshift(list.splice(currentIndex,1)[0]);
  const live = g.state === 'in', pre = g.state === 'pre';
  const side = (t, dir) => `<div class="wh-t" style="background:linear-gradient(${dir},${teamCol(t.color)},${teamCol(t.color)}33)"><span class="wh-lg">${t.logo ? `<img src="${esc(t.logo)}" onerror="this.style.visibility='hidden'">` : esc(t.abbr || '')}</span><b>${esc(t.short || t.name)}</b><small>${esc(t.record || '')}</small></div>`;
  const mid = `<div class="wh-m">${live ? '<span class="live">LIVE</span>' : ''}<b>${pre ? esc(new Date(g.date).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })) : esc((g.away.score || '0') + ' – ' + (g.home.score || '0'))}</b><small>${esc([live ? g.detail : g.state === 'post' ? 'Final' : new Date(g.date).toLocaleDateString([], { weekday: 'short', month: 'short', day: 'numeric' }), g.nets.length ? 'On ' + g.nets.join(', ') : ''].filter(Boolean).join(' · '))}</small></div>`;
  const why = c => GUEST ? esc(c.detail || 'Plays in FOF TV') : c.guideMatch ? 'TV guide match' : 'Both teams listed';
  $('.sheet', bg).classList.add('wl');
  $('.sheet', bg).innerHTML = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">${esc(g.league || 'Watch')}</small><div class="wh">${side(g.away, '135deg')}${mid}${side(g.home, '225deg')}</div>` +
    (list.length ? `<div class="wl-h">Sources <small>${list.length} found · best first</small></div><div class="chlist">${list.map((c, i) => `<div class="src" data-i="${i}" tabindex="0"><span class="wl-lg">${c.logo ? `<img loading="lazy" decoding="async" src="${esc(c.logo)}" onerror="this.remove()">` : ''}</span><div class="nm2"><b>${esc(chShort(c.name))}</b><small>${why(c)}</small></div><span class="wl-cs"></span></div>`).join('')}</div>`
      : `<div class="sub">${GUEST ? (pre ? 'Servers open about 30 minutes before the game starts.' : 'No stream for this game right now. Try again in a few minutes.') : !acct.playlist ? 'Add your IPTV playlist to watch games.' : 'No matching IPTV listing right now.'}</div>`);
  if(playing){
    const row=bg.querySelector('.src[data-i="0"]');
    if(row&&list[0].url===currentUrl()){
      row.setAttribute('aria-current','true');
      $('.wl-cs',row).innerHTML='<span class="wl-c">Playing</span>';
    }
    $('.sx',bg).focus({preventScroll:true});
  }
  bg.querySelectorAll('.src').forEach(el => el.onclick = () => { const i = +el.dataset.i; const same=list[i].url===currentUrl(); close(); if(same)return; if (GUEST) return guestGame(g, list, i); if (castTV) store.set('castGame', g.id); playGame(g, list, i); });
  // Follow a team (its games first, a score bar while you watch something else, a notification when they start),
  const tools = document.createElement('div'); tools.className = 'gtools';
  const teamBtn = t => `<button class="btn" data-team="${esc(teamKey(g, t))}">${followed(teamKey(g, t)) ? '<i class=ic-star></i>Following ' : '<i class=ic-staro></i>Follow '}${esc(t.short)}</button>`;
  tools.innerHTML = teamBtn(g.away) + teamBtn(g.home) +
    `<button class="btn" data-sco="1">Score in player: ${scoreOverlayOn() ? 'On' : 'Off'}</button>`;
  tools.querySelector('[data-sco]').onclick = ev => { store.set('scoreOverlay', !scoreOverlayOn()); ev.currentTarget.textContent = 'Score in player: ' + (scoreOverlayOn() ? 'On' : 'Off'); };
  $('.sheet', bg).appendChild(tools);
  if(!GUEST&&live){
    const section=document.createElement('div');section.className='gtools';
    $('.sheet',bg).insertBefore(section,tools);
    const show=async task=>{
      section.textContent='Checking SportsBite…';
      const options=await task;
      if(!bg.isConnected)return;
      section.replaceChildren();
      const add=(label,click)=>{const b=document.createElement('button');b.className='btn';b.textContent=label;b.onclick=click;section.appendChild(b);};
      if(!options.length)add('Retry SportsBite',()=>show(sportsBiteFor(g).catch(()=>[])));
      options.forEach((c,i)=>add([c.name,c.detail,c.url===currentUrl()?'Playing':''].filter(Boolean).join(' · '),()=>{
        close();if(c.url!==currentUrl())guestGame(g,options,i);
      }));
    };
    show(backups);
    if(playing&&cur?.game?.id===g.id&&cur.live){
      const wrong=document.createElement('button');wrong.className='btn';wrong.textContent='Wrong game';
      const item=cur;
      wrong.onclick=()=>{close();if(cur!==item)return;
        const rows=sportHistory(Date.now());
        rows[sportFeedKey(g,item.url)+':'+g.id]={quality:-12,at:Date.now(),until:Date.now()+21600000};
        store.set('sportHealth1',rows);fail('Wrong game','stream');
      };
      tools.appendChild(wrong);
    }
  }
  addBackupPicker(g, $('.sheet', bg), close, !list.length);
  tools.querySelectorAll('[data-team]').forEach(b => b.onclick = () => { toggleFollow(b.dataset.team); close(); watchGame(g,playing); });
  if (cur && cur.live && !$('#player').classList.contains('hidden') && list.length) {
    bg.querySelectorAll('.src').forEach(el => {
      if(el.getAttribute('aria-current')==='true')return;
      const b = document.createElement('button'); b.className = 'corner'; b.textContent = 'In the corner'; b.title = 'Play this game small in the corner of what you are watching';
      b.onclick = ev => { ev.stopPropagation(); close(); const c = list[+el.dataset.i]; startCorner(c.url, `${g.away.short} at ${g.home.short}`); };
      el.appendChild(b);
    });
  }
}

// ------------------------------------------------------------------ game day: followed teams, score bar, notifications
// Followed teams: the account's favorite teams (synced with the TVs)
const teamKey = (g, t) => favKey(t.name);
const followed = k => (acct.favTeams || []).includes(k);
function toggleFollow(k) {
  const was = followed(k);
  followTeam(k, null).then(() => { pollTeams(); });
  acct.favTeams = was ? (acct.favTeams || []).filter(x => x !== k) : (acct.favTeams || []).concat(k);
  toast(was ? 'Unfollowed' : 'Following – you get a notification when their games start', 2400);
}
let teamGames = [];
async function pollTeams() {
  const ts = acct.favTeams || []; if (!ts.length) { teamGames = []; return; }
  const lists = await Promise.all(LEAGUES.map(l => scoreboard(l[2]).then(gs => gs.map(g => Object.assign(g, { league: l[1], lk: l[0] })))));
  const mine = lists.flat().filter(g => followed(teamKey(g, g.home)) || followed(teamKey(g, g.away)));
  const prev = new Map(teamGames.map(g => [g.id, g.state]));
  const told = store.get('startTold', []);
  mine.forEach(g => {
    if (g.state === 'in' && prev.get(g.id) !== 'in' && !told.includes(g.id)) {
      told.push(g.id);
      try { const n = new Notification(`${g.away.short} at ${g.home.short} is on`, { body: `${g.league}${g.nets.length ? ' · ' + g.nets.join(', ') : ''} · ${g.detail}` }); n.onclick = () => watchGame(g); } catch (e) {}
    }
  });
  store.set('startTold', told.slice(-100));
  teamGames = mine;
}
setInterval(pollTeams, 90 * 1000); setTimeout(pollTeams, 5000);
// Score in the player (top right): off by default (no spoilers over episodes, movies, loading or errors). When switched on
// it shows only the game that is playing; every new play, Back or close cancels it, and a late answer cannot bring it back.
const scoreOverlayOn = () => !!store.get('scoreOverlay', false);
let scoreTok = 0;
function clearScoreBar() { scoreTok++; clearTimeout(clearScoreBar.t); const b = $('#scorebar'); if (b) b.remove(); }
function scoreGame() { return cur && cur.live && cur.game && scoreOverlayOn() && !$('#player').classList.contains('hidden') ? cur.game : null; }
function drawScoreBar() {
  const g = scoreGame(); if (!g || g.state !== 'in') { const b = $('#scorebar'); if (b) b.remove(); return; }
  let bar = $('#scorebar');
  if (!bar) { bar = document.createElement('div'); bar.id = 'scorebar'; $('#player').appendChild(bar); }
  bar.innerHTML = `<div class="sb"><span class="live">LIVE</span><img src="${esc(g.away.logo)}" onerror="this.remove()"><b>${esc(g.away.score || '0')}</b><span>–</span><b>${esc(g.home.score || '0')}</b><img src="${esc(g.home.logo)}" onerror="this.remove()"><small>${esc(g.detail)}</small></div>`;
}
function startScoreBar() {
  clearScoreBar();
  const g = scoreGame(); if (!g) return;
  const tok = scoreTok;
  const tick = async () => {
    if (tok !== scoreTok) return;
    const f = g.path ? ((await scoreboard(g.path, true).catch(() => [])) || []).find(x => x.id === g.id) : null;
    if (tok !== scoreTok || scoreGame() !== g) return;   // the user moved on while the answer was on its way
    if (f) { g.home.score = f.home.score; g.away.score = f.away.score; g.detail = f.detail; g.state = f.state; }
    drawScoreBar();
    clearScoreBar.t = setTimeout(tick, 15000);
  };
  tick();
}

// Second game in the corner (muted); click it to swap it with the big picture
let corner = null;
function startCorner(url, title) {
  stopCorner();
  const xt = /\/live\/[^/]+\/[^/]+\/\d+\.ts(\?|$)/.test(url);
  const u = xt ? url.replace(/\.ts(\?|$)/, '.m3u8$1') : url;
  const box = document.createElement('div'); box.id = 'corner';
  box.innerHTML = `<video muted playsinline></video><div class="ct">${esc(title)}<button title="Close"><i class=ic-x></i></button></div>`;
  $('#player').appendChild(box);
  const v = $('video', box);
  if (window.Hls && Hls.isSupported() && /m3u8/i.test(u)) { const h = new Hls({ maxBufferLength: 20, enableWorker: true }); h.loadSource(u); h.attachMedia(v); corner = { h, url, title }; }
  else { v.src = url; corner = { url, title }; }
  v.play().catch(() => {});
  $('button', box).onclick = e => { e.stopPropagation(); stopCorner(); };
  box.onclick = () => { const c = corner, main = cur; stopCorner(); if (main && main.live) startCorner(main.url, main.title); play({ url: c.url, title: c.title, sub: c.title, live: true }); };
}
function stopCorner() { if (!corner) return; try { corner.h && corner.h.destroy(); } catch (e) {} const b = $('#corner'); if (b) b.remove(); corner = null; }

// ------------------------------------------------------------------ search
function renderSearch(pg) {
  pg.innerHTML = `<div class="search"><div class="q">${ICONS.search.replace('<svg', '<svg width="30" height="30"')}<input id="sq" aria-label="Search movies, series and channels" placeholder="Search movies, series and channels" autocomplete="off" type="search"></div><div id="srec"></div><div class="grid" id="sr"></div></div>`;
  const inp = $('#sq'); if (!matchMedia('(hover: none)').matches) inp.focus();
  let t;
  // Searches are remembered on Enter or when a result is opened, never while typing (that saved "inse", "dipl" …)
  inp.oninput = () => { clearTimeout(t); const v = inp.value.trim(); t = setTimeout(() => runSearch(v), 300); };
  inp.onkeydown = e => { if (e.key === 'Enter' && inp.value.trim().length >= 2) { rememberSearch(inp.value.trim()); inp.blur(); } };
  drawRecent();
  runSearch('');
}
// Remembered searches: kept until removed, synced with the account (same list as the TVs: fof_search)
function searchList() { return acct.searches || []; }
function drawRecent() {
  const box = $('#srec'); if (!box) return;
  const all = searchList(), low = all.map(x => x.toLowerCase());
  const l = all.filter((x, i) => !low.some((y, j) => j !== i && y.length > low[i].length && y.startsWith(low[i]))).slice(0, 12);
  box.innerHTML = l.length ? `<div class="rch">${l.map((x, i) => `<span class="rc"><button data-rq="${i}">${esc(x)}</button><button class="rx" data-rx="${i}" aria-label="Remove"><i class=ic-x></i></button></span>`).join('')}</div>` : '';
  box.querySelectorAll('[data-rq]').forEach(b => b.onclick = () => { const v = l[+b.dataset.rq]; $('#sq').value = v; runSearch(v); rememberSearch(v); });
  box.querySelectorAll('[data-rx]').forEach(b => b.onclick = () => forgetSearch(l[+b.dataset.rx]));
}
function setSearches(fn) {
  acct.searches = fn(searchList().slice()); drawRecent();
  saveProfile(files => { const cur = (strOf(files, 'fof_search', 'hist') || '').split('\n').filter(Boolean); setStr(files, 'fof_search', 'hist', fn(cur).join('\n')); });
}
function rememberSearch(q) {
  q = String(q || '').trim(); if (q.length < 2) return;
  setSearches(l => { l = l.filter(x => x.toLowerCase() !== q.toLowerCase()); if (l[0] && (q.toLowerCase().startsWith(l[0].toLowerCase()) || l[0].toLowerCase().startsWith(q.toLowerCase()))) l.shift(); l.unshift(q); return l.slice(0, 60); });
}
function forgetSearch(q) { setSearches(l => l.filter(x => x.toLowerCase() !== q.toLowerCase())); }
(function srchStyle() {
  const st = document.createElement('style');
  st.textContent = `#srec .rch{display:flex;flex-wrap:wrap;gap:8px;margin:4px 0 14px}.rc{display:inline-flex;border-radius:20px;overflow:hidden;background:#1b2030}
.rc button{border:0;background:none;color:#ddd;font-size:14px;padding:7px 4px 7px 14px;cursor:pointer}.rc .rx{padding:7px 12px 7px 8px;color:#888;font-size:12px}.rc .rx:hover{color:#fff;background:#c8102e}.rc button:not(.rx):hover{color:#fff}
.card .pcap{position:absolute;left:0;right:0;top:100%;padding-top:6px}.card .pcap b{display:block;font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.card .pcap span{color:#999;font-size:12px}
#sr .card:has(.pcap){margin-bottom:44px;overflow:visible}#sr .card:has(.pcap) img{border-radius:inherit}
.sbest{grid-column:1/-1;display:flex;align-items:center;gap:22px;margin-bottom:8px}.sbest .card.nv{width:420px}.sbi b{display:block;font-size:26px}.sbi span{color:#aaa;font-size:15px}
@media (max-width: 820px){.sbest{flex-direction:column;align-items:flex-start}.sbest .card.nv{width:100%}}
@media (max-width: 820px){#srec .rch{flex-wrap:nowrap;overflow-x:auto;scrollbar-width:none;margin:2px -14px 12px;padding:0 14px}#srec .rch::-webkit-scrollbar{display:none}.rc{flex:none}}`;
  document.head.appendChild(st);
})();
async function runSearch(q) {
  const box = $('#sr'); if (!box) return;
  if (!live.loaded && acct.playlist) loadLive().catch(() => {});
  if (q.length < 2) {
    const l = await catalog('movie');
    if (!box.isConnected || current !== 'search' || ($('#sq')||{}).value?.trim() !== q) return;
    box.innerHTML = `<h4>Popular now</h4>` + l.slice(0, 18).map(m => cardHtml(m, 'movie', { poster: true })).join(''); wireRows(box); return;
  }
  let [mv, sr] = await Promise.all([catalog('movie', 'search=' + encodeURIComponent(q)), catalog('series', 'search=' + encodeURIComponent(q))]);
  if (!box.isConnected || current !== 'search' || ($('#sq') || {}).value?.trim() !== q) return;
  // Best match first: same name, then names starting with it, then a whole word of it, then Cinemeta's order
  const fq = foldName(q), score = m => { const n = foldName(m.name); return n === fq ? 4 : n.startsWith(fq) ? 3 : (' ' + n + ' ').includes(' ' + fq + ' ') ? 2 : n.includes(fq) ? 1 : 0; };
  const rank = l => l.map((m, i) => [m, score(m), i]).sort((a, b) => b[1] - a[1] || a[2] - b[2]).map(x => x[0]);
  sr = rank(sr); mv = rank(mv);
  const best = [...sr.slice(0, 1).map(m => [m, 'series']), ...mv.slice(0, 1).map(m => [m, 'movie'])].filter(([m]) => score(m) >= 3).sort((a, b) => score(b[0]) - score(a[0]))[0];
  const bestH = best ? `<h4>Best match</h4><div class="sbest">${cardHtml(best[0], best[1])}<div class="sbi"><b>${esc(best[0].name)}</b><span>${esc([best[1] === 'series' ? 'TV Show' : 'Movie', best[0].releaseInfo || best[0].year].filter(Boolean).join(' · '))}</span></div></div>` : '';
  const ch = live.loaded ? live.chans.filter(c => (' ' + foldName(c.name) + ' ').includes(foldName(q))).slice(0, 24) : [];
  const liveH = ch.length ? '<h4>Live TV</h4>' + ch.map((c, i) => `<div class="ch" data-ci="${i}"><div class="live">LIVE</div><div class="lg">${c.logo ? `<img src="${esc(c.logo)}" onerror="this.remove()">` : `<b>${esc(c.name.slice(0, 2))}</b>`}</div><div class="nm">${esc(c.name)}</div></div>`).join('') : '';
  // The kind of the best match comes first (searching a show shows TV Shows first, a movie Movies first)
  const secS = sr.length ? '<h4>TV Shows</h4>' + sr.slice(0, 24).map(m => cardHtml(m, 'series', { poster: true, cap: true })).join('') : '';
  const secM = mv.length ? '<h4>Movies</h4>' + mv.slice(0, 24).map(m => cardHtml(m, 'movie', { poster: true, cap: true })).join('') : '';
  box.innerHTML = ((bestH + (best && best[1] === 'movie' ? secM + secS : secS + secM)) || '') + liveH || `<div class="fof-state" style="grid-column:1/-1"><h2>No matches</h2><p>We couldn’t find “${esc(q)}”. Try a different title, shorter search or spelling.</p></div>`;
  wireRows(box);
  box.querySelectorAll('.card,[data-ci]').forEach(el => el.addEventListener('click', () => rememberSearch(q), true));
  box.querySelectorAll('[data-ci]').forEach(el => el.onclick = () => { const c = ch[+el.dataset.ci]; play({ url: c.url, title: c.name, sub: 'Live TV', live: true, zap: ch, zi: +el.dataset.ci }); });
}

// ------------------------------------------------------------------ iPhone: VLC for formats Apple's player cannot open
// .mkv / .avi / .webm (most addon movie files) play in a native VLC player; when it closes, the spot is saved as
// usual and Next Episode / Continue Watching keep working. Other formats stay in Apple's player (AirPlay, PiP).
const vlcFor = url => /\.(mkv|avi|webm|wmv|flv)(\?|#|$)/i.test(String(url || '').split('?')[0]) || /\.(mkv|avi)\b/i.test(String(url || ''));
async function playVlc(item, startS) {
  const nat = window.Capacitor.Plugins && window.Capacitor.Plugins.FofNative;
  if (!nat || !nat.playVlc) return fail('This source does not play on the iPhone (format). Trying the next one.');
  if (cur && !cur.live) saveResume(true);
  trackIntroSource(item);
  cur = item; window.__fofNativePlaying = true; stopEngines(); starting(false); $('#player').classList.add('hidden');
  try {
    const captionId = String(Date.now()) + ':' + Math.random();
    const ctl = new AbortController(), timer = setTimeout(()=>ctl.abort(),15000);
    const offset=Number(store.get(captionOffsetKey(item),0))||0;
    const ep=episodeSkipIdentity(item.req);
    const playing = nat.playVlc({ url: item.url, title: item.title || '', sub: item.sub || '', start: startS != null ? startS : (item.start || 0) / 1000, captionId, captions: captionsOn(), captionOffset: offset, introImdb: canUseEpisodeMarkers(item) ? ep?.id || '' : '', introSeason: ep&&ep.season||0, introEpisode: ep&&ep.episode||0 });
    if (captionsOn() && typeof nat.setVlcCaptions === 'function') lookupEnglish(item,ctl.signal).then(cues=>{
      if(cur===item && cues.length) return nat.setVlcCaptions({captionId,cuesJson:JSON.stringify(cues)});
    }).catch(()=>{});
    let r; try { r = await playing; } finally { ctl.abort();clearTimeout(timer); }
    if (cur!==item) return;
    if (r && typeof r.captions==='boolean') store.set(captionKey(),r.captions);
    if (r && Number.isFinite(r.captionOffset)) store.set(captionOffsetKey(item),r.captionOffset);
    if (r && r.duration > 0) saveResume(true, r.position, r.duration);
    // TV button in the VLC player: continue this on the TV from the same spot
    if (r && r.tv && item.req) {
      const send = () => castTitle(Object.assign({}, item.req, { name: item.req.name || item.title, start: Math.round((r.position || 0) * 1000) }));
      cur = null; if (castTV) send(); else castPick(send); return;
    }
    if (r && r.failed) { if (!item.recoveredOnce && r.position>0) {toast('Reconnecting from your position…');return play(Object.assign({},item,{start:Math.round(r.position*1000),recoveredOnce:true}));} if (item.list && item.idx + 1 < item.list.length) { toast('Source did not start – trying the next one'); return play(Object.assign({}, item, { url: item.list[item.idx + 1].url, idx: item.idx + 1, recoveredOnce:false, start: r.position > 0 ? Math.round(r.position * 1000) : item.start })); } toast('This one will not start right now. Try Sources on the title page.', 4000); }
  } catch (e) { toast('Could not open the player: ' + String(e.message || e).slice(0, 60)); }
  finally { if (cur === item || !cur) window.__fofNativePlaying = false; }
  if (cur === item) cur = null;
}

// ------------------------------------------------------------------ Play on TV
// Pick one of the account's TVs; from then on Play, episodes and channels start on that TV (its own sources and
// player, full quality) and this screen becomes the remote. Commands go through the account: fof_cast_send
// (docs/supabase/cast.sql); the TV app picks them up within a few seconds while it is open.
let castTV = store.get('castTV', null);   // remembered: Play keeps going to that TV until you disconnect
let castZap = null;   // channel list of the last channel sent, for CH+ / CH- on the remote bar
const TV_ICON = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/></svg>';
(function castStyle() {
  const st = document.createElement('style');
  st.textContent = `
#castbar{position:fixed;left:50%;transform:translateX(-50%);bottom:calc(24px + env(safe-area-inset-bottom));z-index:46;display:flex;align-items:center;gap:6px;background:#181818;border:1px solid #2a2a2a;border-radius:12px;padding:8px 10px 8px 14px;box-shadow:0 10px 30px rgba(0,0,0,.6);max-width:calc(100% - 24px)}
#castbar .nm{font-size:13px;color:#bbb;margin-right:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:170px}#castbar .nm b{color:#fff;display:block;font-size:14px}
#castbar button{min-width:40px;padding:0 6px;font-weight:700;font-size:15px;height:40px;border-radius:8px;border:0;background:transparent;color:#fff;font-size:17px;cursor:pointer}#castbar button:active{background:#333}
.tvpick{display:flex;align-items:center;gap:14px;padding:14px 8px;margin:0 -8px;border-radius:8px;cursor:pointer}.tvpick:hover{background:#222}.tvpick small{display:block;color:#888;font-size:13px;margin-top:2px}
@media (max-width: 820px), (hover: none) and (pointer: coarse){#castbar{bottom:calc(76px + env(safe-area-inset-bottom));left:10px;right:10px;transform:none;max-width:none;flex-wrap:wrap;justify-content:space-between;gap:2px;padding:10px 8px}#castbar .nm{flex-basis:100%;max-width:none;margin:0 6px 4px}#castbar .nm b{display:inline;margin-right:6px}#castbar button{min-width:34px;padding:0 4px;font-size:14px}}`;
  document.head.appendChild(st);
})();
function castButton() {
  const bar = $('#castbar');
  if (!castTV) { if (bar) bar.remove(); return; }
  if (bar) return;
  const b = document.createElement('div'); b.id = 'castbar';
  b.innerHTML = `<div class="nm"><b>${esc(castTV.name)}</b>Playing on TV</div><button data-c="skip" data-v="-10" title="Back 10 s"><i class=ic-back10></i></button><button data-c="pause" title="Play / Pause"><i class=ic-pause></i></button><button data-c="skip" data-v="10" title="Forward 10 s"><i class=ic-fwd10></i></button><button data-z="-1" title="Channel down">CH&#x2212;</button><button data-z="1" title="Channel up">CH+</button><button data-c="vol" data-v="-1" title="Quieter">&#x2212;</button><button data-c="vol" data-v="1" title="Louder">+</button><button data-c="stop" title="Stop"><i class=ic-stop></i></button><button class="x" title="Disconnect"><i class=ic-x></i></button>`;
  b.querySelectorAll('[data-c]').forEach(x => x.onclick = () => castSend({ t: 'ctl', c: x.dataset.c, v: x.dataset.v || '' }));
  b.querySelector('.x').onclick = () => { castTV = null; store.del('castTV'); castButton(); toast('Playing here again', 1800); };
  b.querySelectorAll('[data-z]').forEach(x => x.onclick = () => {
    if (!castZap || !castZap.list.length) return toast('Start a channel first', 1800);
    castZap.i = (castZap.i + +x.dataset.z + castZap.list.length) % castZap.list.length;
    const c = castZap.list[castZap.i]; castLive({ url: c.url, title: c.name, zap: castZap.list, zi: castZap.i });
  });
  document.body.appendChild(b);
}
async function castPick(onPicked) {
  const bg = document.createElement('div'); bg.className = 'sheet-bg';
  bg.style.zIndex = 95;   // above the player (80): the TV list also opens from the player's TV button
  bg.innerHTML = `<div class="sheet"><button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Play on TV</small><h2>Choose a TV</h2><div class="sub">Looking for your TVs…</div></div>`;
  document.body.appendChild(bg); requestAnimationFrame(() => bg.classList.add('on'));
  const shut = () => bg.remove();
  bg.onclick = e => { if (e.target === bg || e.target.closest('.sx')) shut(); };
  let tvs = [];
  try { tvs = ((await sb('/rest/v1/fof_devices?select=id,name,kind,app_version,last_seen,revoked&revoked=eq.false&order=last_seen.desc')) || []).filter(d => /TV|Android/i.test(d.kind || '') && !/app/i.test(d.kind || '')); } catch (e) {}
  // Every reinstall or new sign-in on a TV registers a new device: show each TV once, its most recent sign-in
  const seen = new Set(); tvs = tvs.filter(d => { const k = (d.name || d.kind || '').toLowerCase(); if (seen.has(k)) return false; seen.add(k); return true; });
  // Play on TV came with TV version 1.3.220
  const tvOld = d => { const m = /^1\.3\.(\d+)/.exec(d.app_version || ''); return m ? +m[1] < 220 : false; };
  // TVs hidden on this device (a box you no longer use)
  const hidden = store.get('hiddenTVs', []);
  const shown = tvs.filter(d => !hidden.includes((d.name || d.kind || '').toLowerCase()));
  // AirPlay TVs (Fire TV, Samsung, Apple TV …): this list cannot see them, Apple's AirPlay menu can
  const canAir = !!((window.fof && window.fof.airplay) || NATIVE);
  const airBtn = () => $('#pl-airmac') || $('#pl-air');
  const sh = $('.sheet', bg); if (!sh) return;
  sh.innerHTML = `<button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">Play on TV</small><h2>Choose a TV</h2>` +
    (canAir ? `<div class="tvpick" data-air="1"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 17H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-1"/><path d="M12 15l5 6H7z" fill="currentColor"/></svg><div><b>AirPlay TVs</b><small>Med's Fire TV, Samsung and any other AirPlay TV</small></div></div>` : '') +
    (shown.length ? `<div class="sub" style="margin-top:14px">With Fof TV on the TV (Fof TV has to be open there)</div>` + shown.map(d => { const i = tvs.indexOf(d); return `<div class="tvpick" data-i="${i}">${TV_ICON}<div style="flex:1"><b>${esc(d.name || d.kind)}</b><small>${esc(d.kind)}${tvOld(d) ? ' · update Fof TV on this TV first' : ''}${castTV && castTV.id === d.id ? ' · connected' : ''}</small></div><button class="hidetv" data-h="${i}" title="Hide this TV" style="color:#888;font-size:13px;padding:6px 8px">Hide</button></div>`; }).join('') : '') +
    (window.fof && window.fof.smartTv ? `<div class="sub" style="margin-top:14px">Smart TVs on your Wi-Fi (the TV plays it itself, even with this app closed)</div><div id="smarttvs"><div class="sub" style="opacity:.7">Looking for TVs…</div></div>` : '') +
    (castTV ? `<div class="tvpick" data-i="-1"><span style="width:22px;text-align:center"><i class=ic-x></i></span><div><b>Play on this ${esc(HERE)}</b></div></div>` : '') +
    (hidden.length ? `<div class="sub" style="margin-top:14px"><a href="#" id="unhide" style="color:#aaa">Show hidden TVs (${hidden.length})</a></div>` : '') +
    (!shown.length && !canAir ? `<div class="sub">No TV is signed in to your account yet. Sign in to Fof TV on the TV (Settings › Account), then try again.</div>` : '');
  sh.querySelectorAll('.hidetv').forEach(b => b.onclick = ev => {
    ev.stopPropagation(); const d = tvs[+b.dataset.h], k = (d.name || d.kind || '').toLowerCase();
    store.set('hiddenTVs', [...new Set([...hidden, k])]);
    if (castTV && castTV.id === d.id) { castTV = null; store.del('castTV'); castButton(); }
    shut(); castPick(onPicked);
  });
  if (window.fof && window.fof.smartTv) window.fof.smartTv.find().then(list => {
    const box = $('#smarttvs', sh); if (!box) return;
    box.innerHTML = list.length ? list.map((d, i) => `<div class="tvpick" data-s="${i}">${TV_ICON}<div><b>${esc(d.name)}</b><small>${esc([d.maker, d.model].filter(Boolean).join(' '))}${castTV && castTV.id === d.id ? ' · connected' : ''}</small></div></div>`).join('')
      : '<div class="sub" style="opacity:.7">No smart TV answered. Is it on and on the same Wi-Fi?</div>';
    box.querySelectorAll('[data-s]').forEach(el => el.onclick = () => {
      const d = list[+el.dataset.s]; shut();
      castTV = { id: d.id, name: d.name, dlna: true }; store.set('castTV', castTV); castButton();
      if (onPicked) return onPicked();
      toast('Connected to ' + d.name + '. Press Play on anything.', 2600);
    });
  });
  const un = $('#unhide', sh); if (un) un.onclick = ev => { ev.preventDefault(); store.del('hiddenTVs'); shut(); castPick(onPicked); };
  sh.querySelectorAll('.tvpick:not([data-s])').forEach(el => el.onclick = () => {
    shut();
    if (el.dataset.air) {
      // AirPlay goes through the player (it hands the stream to Apple's player / QuickTime)
      if (castTV) { castTV = null; store.del('castTV'); castButton(); }
      if (cur && !$('#player').classList.contains('hidden') && airBtn()) return airBtn().click();
      return toast('Start a channel, game or movie, then press the TV button in the player and pick AirPlay TVs', 4500);
    }
    const i = +el.dataset.i;
    castTV = i < 0 ? null : { id: tvs[i].id, name: tvs[i].name || tvs[i].kind };
    if (castTV) store.set('castTV', castTV); else store.del('castTV');
    castButton();
    if (castTV && onPicked) return onPicked();
    toast(castTV ? 'Connected to ' + castTV.name + '. Press Play on anything.' : 'Playing here again', 2600);
  });
}
async function castSend(cmd) {
  if (!castTV) return false;
  if (castTV.dlna) {
    const tv = window.fof && window.fof.smartTv; if (!tv) { toast('Smart TVs work from the Mac app'); return false; }
    if (cmd.t === 'ctl') { const r = await tv.control(castTV.id, cmd.c, cmd.v); if (r && !r.ok) toast('TV: ' + r.err); return !!(r && r.ok); }
    const r = await tv.play(castTV.id, cmd.url, cmd.title, cmd.pos || 0);
    if (r && r.ok === false) { toast(castTV.name + ' could not play it: ' + String(r.err || '').slice(0, 80), 6000); return false; }
    if (r && r.relayed) setTimeout(() => toast('Playing through this Mac – keep it awake while you watch this one', 6000), 3200);
    return true;
  }
  try {
    const r = await rpc('fof_cast_send', { p_to: castTV.id, p_cmd: cmd });
    if (r && r.err) { toast(r.err); return false; }
    return true;
  } catch (e) {
    toast(/404|PGRST202|fof_cast_send/.test(String(e.message)) ? 'Play on TV is not switched on for your account yet.' : 'Could not reach the TV (' + String(e.message).slice(0, 40) + ')');
    return false;
  }
}
async function castTitle(req) {
  const tt = String(req.id).split(':')[0];
  if (!/^tt\d+$/.test(tt)) { toast('This title can only play here.'); return false; }
  const label = req.type === 'series' ? `${req.name} S${req.season} E${req.episode}` : req.name;
  // Smart TV: it needs the stream itself, so this device picks the source (best first) and hands over the link
  if (castTV.dlna) {
    toast('Finding the best source for ' + label + '…', 3000);
    let list = []; try { list = await streamsFor(Object.assign({}, req, { id: tt })); } catch (e) {}
    for (const src of list.slice(0, 3)) {
      if (await castSend({ url: src.url, title: label, pos: Math.max(0, Math.round((req.start || 0) / 1000)) })) { toast('Playing ' + label + ' on ' + castTV.name, 3000); return true; }
    }
    if (!list.length) toast('No source found for ' + label, 4000);
    return false;
  }
  if (await castSend({ t: 'play', id: 'stremio:' + tt, kind: req.type === 'series' ? 'series' : 'movie', title: req.name || '', s: req.season || 0, e: req.episode || 0, pos: Math.max(0, Math.round(req.start || 0)) })) {
    toast('Starting ' + label + ' on ' + castTV.name, 3000); return true;
  }
  return false;
}
async function castLive(item) {
  if (item.zap && item.zap.length) castZap = { list: item.zap, i: item.zi || 0 };
  const m = /\/live\/[^/]+\/[^/]+\/(\d+)(\.\w+)?(\?|$)/.exec(item.url || '');
  if (await castSend({ t: 'live', sid: m ? m[1] : '', name: item.title || '', url: item.url, title: item.title || '' })) { toast('Switching ' + castTV.name + ' to ' + (item.title || 'the channel'), 2600); return true; }
  return false;
}

// ------------------------------------------------------------------ player (hls.js for HLS, mpegts.js for live .ts, native for mp4/webm/mkv)
const V = $('#video'); let hls = null, mts = null, cur = null, idleT = null, playTok = 0;
const playbackHealth={starts:0,startupMs:null,stalls:0,stallMs:0,recoveries:0,errors:0};
let playStartedAt=0, firstPicture=false, stallAt=0;
function finishStall(){if(stallAt){playbackHealth.stallMs+=performance.now()-stallAt;stallAt=0;}}
V.addEventListener('waiting',()=>{if(cur&&firstPicture&&!V.paused&&!V.seeking&&!stallAt){stallAt=performance.now();playbackHealth.stalls++;observeGame(cur, -2);}});
V.addEventListener('playing',()=>{finishStall();if(cur&&!firstPicture&&playStartedAt){firstPicture=true;playbackHealth.startupMs=performance.now()-playStartedAt;observeGame(cur, playbackHealth.startupMs <= 3000 ? 3 : 1);}});
V.addEventListener('pause',finishStall);
// Shared subtitles: use embedded English first, otherwise look up exact movie/episode metadata.
// Network lookup never blocks playback. All cues are plain text, never injected as HTML.
const ccButton = document.createElement('button');
ccButton.className = 'pl-pill hidden'; ccButton.type = 'button'; ccButton.title = 'English captions'; ccButton.textContent = 'CC';
$('#pl-src').before(ccButton);
const ccTiming = document.createElement('button');
ccTiming.className = 'pl-pill hidden'; ccTiming.type = 'button'; ccTiming.textContent = 'CC timing';
ccButton.after(ccTiming);
const ccLayer = document.createElement('div');
ccLayer.style.cssText = 'position:absolute;left:8%;right:8%;bottom:10%;text-align:center;white-space:pre-line;pointer-events:none;color:white;font-weight:600;font-size:clamp(18px,3vw,34px);line-height:1.25;text-shadow:0 2px 4px black,0 0 5px black;z-index:4';
ccLayer.setAttribute('aria-live','off'); $('#player').appendChild(ccLayer);
let subtitleCues = [], subtitleRequest = null, subtitleGeneration = 0, subtitleStatus = '', subtitleOffset = 0;
const captionKey = () => 'englishCaptions:' + (acct.profile ? acct.profile.id : '');
const captionsOn = () => store.get(captionKey(), store.get('englishCaptions', true));
function subtitleIdentity(req) {
  const id = String(req && req.id || '').match(/^tt\d{5,}$/);
  if (!id) return '';
  if (req.type === 'movie') return 'movie/' + id[0];
  if (req.type === 'series' && +req.season > 0 && +req.episode > 0) return 'series/' + id[0] + ':' + +req.season + ':' + +req.episode;
  return '';
}
function parseSubtitleCues(text) {
  const stamp = s => { const m = s.match(/(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{1,3})/); return m ? (+(m[1] || 0)*3600 + +m[2]*60 + +m[3])*1000 + +m[4].padEnd(3,'0') : NaN; };
  const out = [];
  for (const block of String(text || '').replace(/^\uFEFF/,'').replace(/\r/g,'').split(/\n\s*\n/)) {
    const lines = block.split('\n'), i = lines.findIndex(x => x.includes('-->'));
    if (i < 0) continue;
    const [a,b] = lines[i].split('-->'), start = stamp(a), end = stamp(b);
    const line = lines.slice(i+1).join('\n').replace(/<[^>]*>|\{\\[^}]*\}/g,'').trim();
    if (Number.isFinite(start) && Number.isFinite(end) && start >= 0 && end > start && line) out.push({start,end,text:line.slice(0,1000)});
    if (out.length >= 12000) break;
  }
  return out.sort((a,b)=>a.start-b.start);
}
function subtitleRank(s, hint) {
  const release = [s.subtitleFileName,s.movieReleaseName,s.releaseGroup,s.releaseFormat].join(' ').toLowerCase();
  const words = new Set(String(hint || '').toLowerCase().match(/[a-z0-9]{3,}/g) || []);
  return (s.m==='h'?1000:0)+[...new Set(release.match(/[a-z0-9]{3,}/g) || [])].filter(w=>words.has(w)).length;
}
function openSubtitleHash(size, head, tail) {
  if (!Number.isSafeInteger(size)||size<131072||head.byteLength!==65536||tail.byteLength!==65536)return null;
  let h=BigInt(size);
  for(const bytes of [head,tail]){
    const v=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
    for(let i=0;i<bytes.byteLength;i+=8)h=BigInt.asUintN(64,h+v.getBigUint64(i,true));
  }
  return h.toString(16).padStart(16,'0');
}
async function fingerprintSubtitleFile(url, signal) {
  // No extra requests for HLS, live channels, unknown media, or local files. Require exact 206 range responses.
  if(!/^https?:\/\//i.test(url||'')||!/\.(mp4|mkv|avi|webm|m4v)(?:[?#]|$)/i.test(url))return null;
  async function range(start,end,expectedSize){
    const r=await fetch(url,{headers:{Range:'bytes='+start+'-'+end},signal,credentials:'omit',referrerPolicy:'no-referrer'});
    const m=(r.headers.get('content-range')||'').match(/^bytes (\d+)-(\d+)\/(\d+)$/);
    if(r.status!==206||!m||+m[1]!==start||+m[2]!==end||(expectedSize&&+m[3]!==expectedSize)||+r.headers.get('content-length')>65536){
      if(r.body)await r.body.cancel().catch(()=>{});return null;
    }
    if(!r.body||!r.body.getReader)return null;
    const rd=r.body.getReader(),bytes=new Uint8Array(65536);let pos=0;
    try{for(;;){const x=await rd.read();if(x.done)break;if(pos+x.value.length>65536)return null;bytes.set(x.value,pos);pos+=x.value.length;}}
    finally{await rd.cancel().catch(()=>{});rd.releaseLock();}
    return pos===65536?{bytes,size:+m[3]}:null;
  }
  const head=await range(0,65535);if(!head||!Number.isSafeInteger(head.size)||head.size<131072)return null;
  const tail=await range(head.size-65536,head.size-1,head.size);if(!tail)return null;
  const hash=openSubtitleHash(head.size,head.bytes,tail.bytes);
  return hash?{hash,size:head.size}:null;
}
async function lookupEnglish(item, signal) {
  const key = subtitleIdentity(item.req); if (!key) return [];
  const hint = item.list && item.list[item.idx] && item.list[item.idx].file;
  const base='https://opensubtitles-v3.strem.io/subtitles/'+key;
  const request=async(extra='')=>{
    const r=await fetch(base+extra+'.json',{signal,credentials:'omit',referrerPolicy:'no-referrer'});
    if(!r.ok)return [];
    const j=await r.json();return Array.isArray(j.subtitles)?j.subtitles:[];
  };
  // Metadata lookup starts immediately; fingerprint lookup has its own short budget and never blocks the video.
  const fpCtl=new AbortController(),abort=()=>fpCtl.abort();signal.addEventListener('abort',abort,{once:true});
  const timer=setTimeout(abort,3500);
  const fp=fingerprintSubtitleFile(item.url,fpCtl.signal).catch(()=>null).finally(()=>{clearTimeout(timer);signal.removeEventListener('abort',abort);});
  const general=request().catch(()=>[]);
  const hash=await fp;
  const exact=hash?await request('/videoHash='+hash.hash+'&videoSize='+hash.size).catch(()=>[]):[];
  const seen=new Set(),list=[...exact,...await general].filter(s=>/^(en|eng)([-_]|$)/i.test(s.lang||'')&&/^https:\/\//i.test(s.url||'')&&!seen.has(s.url)&&seen.add(s.url))
    .sort((a,b)=>subtitleRank(b,hint)-subtitleRank(a,hint)).slice(0,3);
  for(const s of list){
    try{
      const f=await fetch(s.url,{signal,credentials:'omit',referrerPolicy:'no-referrer'});
      if(!f.ok||+f.headers.get('content-length')>2000000){if(f.body)await f.body.cancel().catch(()=>{});continue;}
      const body=await f.text();if(body.length>2000000)continue;
      const cues=parseSubtitleCues(body);if(cues.length)return cues;
    }catch(e){if(signal.aborted)throw e;}
  }
  return [];
}
function embeddedEnglish() {
  return Array.from(V.textTracks || []).filter(t => t.kind === 'subtitles' || t.kind === 'captions')
    .find(t => /^(en|eng)([-_]|$)/i.test(t.language || '') || /\benglish\b/i.test(t.label || ''));
}
function updateEmbeddedCaptions() {
  const english = embeddedEnglish(), vod = cur && !cur.live && cur.req;
  const enabled = captionsOn();
  ccButton.classList.toggle('hidden', !vod);
  if (!vod) return;
  for (const track of Array.from(V.textTracks || []).filter(t=>t.kind==='subtitles'||t.kind==='captions')) {
    const mode = enabled && track === english ? 'showing' : 'disabled';
    if (track.mode !== mode) track.mode = mode;
  }
  ccButton.setAttribute('aria-pressed', String(enabled));
  ccButton.textContent = !enabled ? 'CC Off' : english || subtitleCues.length ? 'CC On' : subtitleStatus === 'loading' ? 'CC …' : 'CC —';
  ccButton.title = subtitleStatus === 'missing' && !english ? 'No English subtitles found' : 'English captions';
  ccTiming.classList.toggle('hidden', !enabled || !!english || !subtitleCues.length);
  if (!enabled || english || !subtitleCues.length) ccLayer.textContent = '';
}
function captionOffsetKey(item) {
  const source = item.list && item.list[item.idx];
  return 'ccOffset:' + (acct.profile ? acct.profile.id : '') + ':' + subtitleIdentity(item.req) + ':' + String(source && source.file || '').slice(0,100);
}
function startSubtitles(item) {
  clearSubtitles();
  if (!item || item.live || !item.req) return;
  const gen = subtitleGeneration;
  subtitleOffset = Number(store.get(captionOffsetKey(item),0)) || 0;
  if (!captionsOn()) { updateEmbeddedCaptions(); return; }
  subtitleStatus = 'loading'; updateEmbeddedCaptions();
  const ctl = subtitleRequest = new AbortController();
  const timer = setTimeout(()=>ctl.abort(),15000);
  const captions = webPlayers ? webPlayers.captions(item,ctl.signal) : lookupEnglish(item,ctl.signal);
  captions.then(cues=>{
    if (gen !== subtitleGeneration || cur !== item) return;
    subtitleCues = cues; subtitleStatus = cues.length ? 'ready' : 'missing'; updateEmbeddedCaptions();
  }).catch(()=>{ if(gen===subtitleGeneration && cur===item){subtitleStatus='missing';updateEmbeddedCaptions();} }).finally(()=>clearTimeout(timer));
}
function clearSubtitles() {
  subtitleGeneration++; if (subtitleRequest) subtitleRequest.abort(); subtitleRequest=null;
  subtitleCues=[]; subtitleStatus=''; ccLayer.textContent=''; ccTiming.classList.add('hidden');
}
function subtitleTextAt(cues, ms) {
  // Binary-search the last started cue and include any overlapping previous cues.
  let lo=0,hi=cues.length;
  while(lo<hi){const mid=(lo+hi)>>>1;if(cues[mid].start<=ms)lo=mid+1;else hi=mid;}
  const lines=[];
  for(let i=lo-1;i>=0 && i>=lo-32;i--) if(cues[i].end>ms) lines.unshift(cues[i].text);
  return lines.join('\n');
}
setInterval(()=>{
  if(!cur||cur.live||!subtitleCues.length||!captionsOn()||embeddedEnglish()||$('#player').classList.contains('hidden')) return;
  const text=subtitleTextAt(subtitleCues,pT()*1000-subtitleOffset);
  if(ccLayer.textContent!==text)ccLayer.textContent=text;
},100);
ccButton.onclick = () => {
  const enabled=!captionsOn(); store.set(captionKey(),enabled);
  if(enabled && cur && !subtitleCues.length && !embeddedEnglish()) startSubtitles(cur);
  else updateEmbeddedCaptions();
};
ccTiming.onclick = () => {
  if(!cur)return;
  const sheet=document.createElement('div');sheet.className='sheet-bg on';
  sheet.innerHTML='<div class="sheet"><button class="sx" aria-label="Close">×</button><h2>Subtitle timing</h2><p>Adjust dialogue timing without restarting playback.</p><div class="btns"><button class="btn" data-step="-500">−0.5 s</button><button class="btn" data-step="500">+0.5 s</button><button class="btn" data-step="0">Reset</button></div><p id="cc-offset"></p></div>';
  const item=cur, label=sheet.querySelector('#cc-offset'), refresh=()=>{label.textContent=(subtitleOffset/1000).toFixed(1)+' s';};
  sheet.querySelectorAll('[data-step]').forEach(btn=>btn.onclick=()=>{if(cur!==item){sheet.remove();return;}const step=+btn.dataset.step;subtitleOffset=step?Math.max(-60000,Math.min(60000,subtitleOffset+step)):0;store.set(captionOffsetKey(item),subtitleOffset);refresh();});
  sheet.onclick=e=>{if(e.target===sheet||e.target.closest('.sx'))sheet.remove();};(document.fullscreenElement || document.body).appendChild(sheet);refresh();
};
if (V.textTracks && V.textTracks.addEventListener) {
  V.textTracks.addEventListener('addtrack', updateEmbeddedCaptions);
  V.textTracks.addEventListener('removetrack', updateEmbeddedCaptions);
}
V.addEventListener('loadedmetadata', updateEmbeddedCaptions);
// Intro/recap controls share validated episode markers; a manual seek never becomes metadata.
function cleanSkipWindow(raw,durationMs,kind) {
  if(!raw||raw.start_ms==null||raw.end_ms==null||!Number.isFinite(durationMs)||durationMs<=0)return null;
  const start=Number(raw.start_ms),end=Number(raw.end_ms),confidence=raw.confidence==null?1:Number(raw.confidence);
  if(!Number.isFinite(start)||!Number.isFinite(end)||!Number.isFinite(confidence)||confidence<0.7||confidence>1||start<0||end>durationMs||end-start<5000||end-start>(kind==='recap'?240000:180000)||start>durationMs*(kind==='recap'?0.35:0.5))return null;
  return {kind,start,end};
}
function episodeSkipIdentity(req) {
  return req&&req.type==='series'&&/^tt\d+$/.test(req.id||'')&&Number.isInteger(+req.season)&&+req.season>0&&Number.isInteger(+req.episode)&&+req.episode>0?{id:req.id,season:+req.season,episode:+req.episode}:null;
}
function activeSkipWindow(windows,pos) { return windows.find(w=>pos>=w.start&&pos<w.end-1000)||null; }
const introPill=document.createElement('button');
introPill.className='fof-intro-pill hidden';introPill.type='button';introPill.setAttribute('aria-label','Skip intro');
$('#player').appendChild(introPill);
let introLookup=null,introWindows=[],introItem=null,introDuration=0,introUndo=null;
let introEpisodeKey='', introPrimaryUrl='';
function trackIntroSource(item) {
  const ep=episodeSkipIdentity(item.req);
  const key=ep ? `${ep.id}:${ep.season}:${ep.episode}` : '';
  if(key!==introEpisodeKey){introEpisodeKey=key;introPrimaryUrl=item.url;}
}
function canUseEpisodeMarkers(item) { return !!introEpisodeKey && introPrimaryUrl===item.url; }
function resetIntro() {
  if(introLookup)introLookup.abort();introLookup=null;introWindows=[];introItem=null;introDuration=0;introUndo=null;
  introPill.classList.add('hidden');
}
function updateIntro() {
  if(!cur||cur.live||cur.remux||!episodeSkipIdentity(cur.req)||$('#player').classList.contains('hidden')||$('#player').classList.contains('mini')||!Number.isFinite(V.duration)||V.seeking){introPill.classList.add('hidden');return;}
  const w=activeSkipWindow(introWindows,V.currentTime*1000);
  const undo=introUndo&&Date.now()<introUndo.until;
  introPill.textContent=w?(w.kind==='recap'?'Skip Recap':'Skip Intro'):undo?'Undo skip':'';
  introPill.setAttribute('aria-label',introPill.textContent);
  introPill.classList.toggle('hidden',!w&&!undo);
}
async function fetchIntroWindows(item) {
  const ep=episodeSkipIdentity(item.req),duration=V.duration;
  if(!ep||!Number.isFinite(duration)||duration<=0||item!==cur)return;
  if(introItem===item&&Math.abs(introDuration-duration)<3)return;
  if(introLookup)introLookup.abort();
  introItem=item;introDuration=duration;introWindows=[];introUndo=null;
  if(!canUseEpisodeMarkers(item)){updateIntro();return;}
  const ctl=introLookup=new AbortController(),timeout=setTimeout(()=>ctl.abort(),8000);
  try{
    const params=new URLSearchParams({imdb_id:ep.id,season:ep.season,episode:ep.episode,duration:Math.round(duration)});
    const r=await fetch('https://api.skipdb.tv/api/segments?'+params,{signal:ctl.signal,credentials:'omit',referrerPolicy:'no-referrer'});
    if(!r.ok)return;
    const j=await r.json(),g=j.segments||j;
    if(cur!==item||introLookup!==ctl)return;
    introWindows=['recap','intro'].map(k=>cleanSkipWindow(g[k],V.duration*1000,k)).filter(Boolean);
    updateIntro();
  }catch(e){}finally{clearTimeout(timeout);}
}
introPill.onclick=()=>{
  if(!cur||cur!==introItem||V.seeking)return;
  const w=activeSkipWindow(introWindows,V.currentTime*1000);
  if(w&&w.end<=V.duration*1000){introUndo={pos:V.currentTime,until:Date.now()+12000};V.currentTime=w.end/1000;updateIntro();setTimeout(updateIntro,12000);}
  else if(introUndo&&Date.now()<introUndo.until){const at=introUndo.pos;introUndo=null;V.currentTime=at;updateIntro();}
};
V.addEventListener('loadedmetadata',()=>{if(cur&&!cur.remux)fetchIntroWindows(cur);});
V.addEventListener('durationchange',()=>{if(cur&&!cur.remux)fetchIntroWindows(cur);});
V.addEventListener('timeupdate',updateIntro);
V.addEventListener('seeked',updateIntro);
function stopEngines() { webPlayers?.stop(); document.querySelectorAll('.sbFrame').forEach(f => f.remove()); resetIntro(); clearSubtitles(); clearTimeout(V.wt); clearTimeout(V.sndT); if (hls) { hls.destroy(); hls = null; } if (mts) { try { mts.destroy(); } catch (e) {} mts = null; } V.removeAttribute('src'); V.load(); }
function msg(t) { const m = $('#pl-msg'); if (!t) return m.classList.add('hidden'); m.textContent = t; m.classList.remove('hidden'); }
function play(item) {
  if (castTV && item.live && !item.here) return castLive(item);
  if (NATIVE && !item.live && !item.list?.[item.idx]?.webPlayer && vlcFor(item.url)) return playVlc(item);
  if (cur && !cur.live) saveResume(true);
  clearInterval(endOfTitle.t); const pe = $('#pl-end'); if (pe) pe.remove();
  clearTimeout(trailerIn.t); document.querySelectorAll('iframe.trailer').forEach(f => f.remove()); trailerIn.on = false;
  finishStall(); playbackHealth.starts++; playStartedAt=performance.now(); firstPicture=false;
  trackIntroSource(item);
  webPlayers?.stop();
  const volume=store.get('volume:'+acct.profile?.id,1);
  if(Number.isFinite(volume)&&volume>=0&&volume<=1){try{V.volume=volume;}catch{}$('#pl-vol').value=volume;}
  cur = item; window.__fofNativePlaying = false; playTok++; stopEngines(); msg(''); frozenFor = 0; reconnects = 0; lastT = -1; vodWait = 0; vodFrozenFor = 0; vodLast = -1; lastSave = 0;
  if (!item.keepStart) starting(false);
  $('#player').classList.remove('mini');
  $('#player').classList.remove('hidden');
  $('#pl-title').textContent = item.title || ''; $('#pl-sub').textContent = item.sub || '';
  $('#pl-src').classList.toggle('hidden', !(item.list && item.list.length > 1) && !item.zap);
  $('#pl-src').textContent = item.zap ? 'Channels' : 'Sources';
  ccButton.classList.add('hidden');
  const tok = playTok;
  V.onloadedmetadata = () => {
    if (tok === playTok && !item.remux && item.start > 0 && isFinite(V.duration)) V.currentTime = Math.min(Math.max(0, V.duration - 1), Math.max(0, item.start / 1000 - 5));
  };
  const selected = item.list?.[item.idx];
  if (webPlayers && selected?.webPlayer) {
    V.onerror = null;
    poke();
    return webPlayers.launch(item, selected);
  }
  startEngine(item, item.url, 0);
  directLayout(item);
  startSubtitles(item);
  startScoreBar();
  V.onerror = () => { if (tok === playTok && !hls && !mts) fail('This source does not play on the ' + HERE + ' (format). Trying the next one.'); };
  poke();
}
// Live: HLS (.m3u8) through hls.js first – it keeps a buffer and recovers from network hiccups far better than raw
// .ts – then raw .ts through mpegts.js with a 1 MB cushion. Never chase the live edge (that caused the stalls).
function startEngine(item, url, attempt) {
  const xtLive = item.live && /\/live\/[^/]+\/[^/]+\/\d+\.ts(\?|$)/.test(url);
  const isHls = /\.m3u8(\?|$)/i.test(url) || /m3u8/i.test(url) || (xtLive && attempt === 0);
  const hlsUrl = xtLive && attempt === 0 ? url.replace(/\.ts(\?|$)/, '.m3u8$1') : url;
  const isTs = /\.ts(\?|$)/i.test(url) || (item.live && !isHls);
  const tok = playTok;
  if (WEB && relay.on && !item.live && relay.ffmpeg && needsRemux(url)) return startRemux(item, url);
  delete item.remux;
  const R = u => WEB && relay.on && (/^http:/i.test(u) || isHls || isTs) ? relayLink('s', u) : u;
  if (isHls && window.Hls && Hls.isSupported()) {
    const h = hls = new Hls({ enableWorker: true, capLevelToPlayerSize:true, startLevel:-1, lowLatencyMode: false, liveSyncDurationCount: 4, maxBufferLength: 40, maxMaxBufferLength: 90, backBufferLength: 30,
      manifestLoadingMaxRetry: 4, levelLoadingMaxRetry: 6, fragLoadingMaxRetry: 8, fragLoadingRetryDelay: 600 });
    let netRetries = 0;
    h.loadSource(R(hlsUrl)); h.attachMedia(V);
    h.on(Hls.Events.ERROR, (e, d) => {
      if (!d.fatal || tok !== playTok || h !== hls) return;   // an engine from an older start: ignore it
      if (d.type === Hls.ErrorTypes.NETWORK_ERROR && netRetries++ < 2) return h.startLoad();
      if (d.type === Hls.ErrorTypes.MEDIA_ERROR && netRetries++ < 2) return h.recoverMediaError();
      if (xtLive && attempt === 0) { stopEngines(); return startEngine(item, url, 1); }   // provider has no HLS: plain .ts
      fail('This stream does not start.', 'stream');
    });
  } else if (isTs && window.mpegts && mpegts.isSupported()) {
    mts = mpegts.createPlayer({ type: 'mpegts', isLive: !!item.live, url: R(url) }, {
      enableWorker: true, enableStashBuffer: true, stashInitialSize: 1024 * 1024, liveBufferLatencyChasing: false,
      autoCleanupSourceBuffer: true, autoCleanupMaxBackwardDuration: 60, autoCleanupMinBackwardDuration: 30, lazyLoad: false });
    const m = mts; m.attachMediaElement(V); m.load();
    m.on(mpegts.Events.ERROR, () => { if (tok === playTok && m === mts) fail('This channel does not start right now.', 'stream'); });
  } else V.src = NATIVE ? hlsUrl : R(url);
  V.play().catch(() => {});
}
// Website + Mac relay: files a browser cannot play (.mkv, .avi, addon links without an .mp4/.m3u8 name) are remuxed by
// the Mac from a start second. The page keeps the real timeline: position = remux.base + video time, length from /probe;
// a seek starts the remux again at the new second.
const needsRemux = u => !/\.(mp4|m4v|mov|webm|m3u8)(\?|$)/i.test(u) && !/m3u8/i.test(u);
async function startRemux(item, url) {
  const tok = playTok;
  const base = Math.max(0, Math.round((item.start || 0) / 1000) - (item.seekExact ? 0 : 5));
  const known = item.remux && item.remux.src === url ? item.remux.dur : 0;
  item.remux = { src: url, base, dur: known };
  if (!known) {
    const p = await fetch(relayLink('probe', url), { credentials: 'omit', referrerPolicy: 'no-referrer' }).then(r => r.json()).catch(() => null);
    if (tok !== playTok) return;
    item.remux.dur = p && p.dur > 0 ? p.dur : 0;
  }
  V.src = relayLink('mkv', url, '&t=' + base);
  V.play().catch(() => {});
}
const rx = () => cur && cur.remux;
const pT = () => V.currentTime + (rx() ? rx().base : 0);
const pD = () => rx() && rx().dur ? rx().dur : V.duration;
let seekWant = null, seekT = 0;
function seekTo(sec) {
  if (!rx()) { V.currentTime = Math.max(0, sec); return; }
  seekWant = Math.max(0, Math.min(sec, pD() - 2));
  cinemaTimes(seekWant, pD(), false);
  clearTimeout(seekT);
  seekT = setTimeout(() => { const c = cur; if (!c || !c.remux || seekWant == null) return; const at = seekWant; seekWant = null;
    play(Object.assign({}, c, { start: Math.round(at * 1000), seekExact: true, keepStart: true, remembered: c.remembered })); }, 450);
}

// Movies and episodes: a source that has not started after 20 s goes to the next one; one that played for a minute is
// remembered for that title (it goes first next time)
let vodWait = 0, vodFrozenFor = 0, vodLast = -1;
function recoveryPosition(item, video) {
  const p = Number(video.currentTime) + (item.remux ? item.remux.base : 0);
  return Number.isFinite(p) && p > 0 ? Math.round(p * 1000) : Math.max(0, Number(item.start) || 0);
}
setInterval(() => {
  if (!cur || cur.live || webPlayers?.active || $('#player').classList.contains('hidden') || document.hidden) { vodWait = 0; vodFrozenFor = 0; vodLast = -1; return; }
  if (cur.list && !cur.remembered && V.currentTime > 60) { cur.remembered = true; rememberSource(cur.req, cur.list[cur.idx]); }
  if (firstPicture && V.currentTime > 1 && !V.paused && !V.seeking && !V.ended) {
    vodFrozenFor = Math.abs(V.currentTime - vodLast) < 0.05 && V.readyState < 3 ? vodFrozenFor + 2 : 0;
    vodLast = V.currentTime;
    if (vodFrozenFor >= (cur.list?.[cur.idx+1]&&!cur.noFallback?8:14)) {
      vodFrozenFor = 0;
      if (!cur.recoveredOnce) {
        const it = Object.assign({}, cur, { start: recoveryPosition(cur, V), recoveredOnce: true, remembered: false });
        playbackHealth.recoveries++; toast('Reconnecting from your position…'); return play(it);
      }
      if (!cur.list || cur.idx + 1 >= cur.list.length || cur.noFallback) V.pause();
      return fail('Playback stalled. Try another source.');
    }
  } else { vodFrozenFor = 0; vodLast = -1; }
  if ((firstPicture && V.currentTime > 1) || V.paused && V.readyState >= 2) { vodWait = 0; return; }
  vodWait += 2;
  if (vodWait >= (!firstPicture && cur.list?.[cur.idx+1] && !cur.noFallback && !cur.remux ? 6 : 14)) { vodWait = 0; fail('This source does not start.'); }
}, 2000);

// Live watchdog: a channel frozen for 12 s reconnects by itself (up to 3 times in a row)
let lastT = -1, frozenFor = 0, reconnects = 0;
setInterval(() => {
  if (document.hidden || navigator.onLine===false || !cur || !cur.live || (V.paused && (!cur.game||firstPicture)) || $('#player').classList.contains('hidden')) { frozenFor = 0; return; }
  if (Math.abs(V.currentTime - lastT) < 0.05) frozenFor += 2; else { frozenFor = 0; if (V.currentTime > 30) reconnects = 0; }
  lastT = V.currentTime;
  if (cur.game && navigator.onLine !== false && V.currentTime < 0.1 && frozenFor >= 7) { frozenFor = 0; return fail('The feed did not start.', 'stream'); }   // a game feed with no picture: next same-game feed now
  if (frozenFor >= 8 && cur.game && navigator.onLine !== false && nextGameFeed(cur) != null) {
    frozenFor = 0;
    return fail('The feed froze.', 'stream');
  }
  if (frozenFor >= 12 && reconnects < 3) { reconnects++; frozenFor = 0; toast('Reconnecting the channel…'); const it = cur; stopEngines(); startEngine(it, it.url, 0); }
  else if (frozenFor >= 12 && cur.game) { frozenFor = 0; reconnects = 0; fail('The feed froze.', 'stream'); }
}, 2000);

// Next same-game feed for a live game, or null: only feeds that name both teams, each tried once, at most GAME_TRIES
function nextGameFeed(c) {
  if (!c || !c.live || !c.game || !c.zap) return null;
  const tried = c.tried || [c.url];
  if (tried.length >= GAME_TRIES) return null;
  const i = c.zap.findIndex(x => sameGameFeed(x) && !x.cooling && !tried.includes(x.url));
  return i < 0 ? null : i;
}
function gameFailMsg(c) {
  const wrap = $('#pl-msg');
  wrap.innerHTML = `${esc((c.tried || []).length > 1 ? `None of the ${c.tried.length} feeds for this game played.` : 'The matched feed for this game did not play.')}<div style="margin-top:12px;display:flex;gap:10px;justify-content:center"><button class="btn primary" id="pl-retry">Retry</button><button class="btn" id="pl-pick">Choose a channel</button></div>`;
  wrap.classList.remove('hidden');
  const g = c.game;
  $('#pl-retry').onclick = () => { const l = c.zap, i = l.findIndex(x => x.url === c.tried[0]); playGame(g, l, Math.max(0, i)); };
  $('#pl-pick').onclick = () => watchGame(g);
}
function fail(t, kind) {
  // A direct source can reject before the fallback catalogue finishes.
  if (!firstPicture && cur?.list?.pendingWeb && !cur.list[cur.idx+1] && !cur.noFallback) {
    const token = playTok, item = cur;
    item.list.pendingWeb.then(() => {
      if (cur === item && token === playTok && !firstPicture) fail(t, kind);
    });
    return;
  }
  playbackHealth.errors++; finishStall();
  if (webPlayers && cur?.list?.[cur.idx]?.dragon) webPlayers.record('DragonStreams',false);
  if (cur && cur.live && cur.game) {
    if (navigator.onLine === false) return gameFailMsg(cur);
    observeGame(cur, -6);
    const n = nextGameFeed(cur);
    if (n != null) {
      const c = cur, tried = (c.tried || [c.url]).concat(c.zap[n].url);
      toast(`Feed did not play – trying another feed for this game (${tried.length} of ${Math.min(GAME_TRIES, c.zap.filter(sameGameFeed).length)})`, 3500);
      return playGame(c.game, c.zap, n, { tried });
    }
    gameFailMsg(cur);
    if(!document.querySelector('.sheet-bg'))return watchGame(cur.game);
    return;
  }
  // Next source automatically, like the TV's failover
  if (cur && cur.list && cur.idx + 1 < cur.list.length && !cur.noFallback) { const n = cur.idx + 1; const starting_ = !$('#pl-start').classList.contains('hidden'); if (starting_) starting(true, { note: 'Trying another copy' }); else toast('Source did not start – trying the next one'); return play(Object.assign({}, cur, { url: cur.list[n].url, idx: n, keepStart: starting_, start: recoveryPosition(cur, V), recoveredOnce: false, remembered: false })); }
  if (!$('#pl-start').classList.contains('hidden')) return starting(true, { note: 'This one will not start right now. Try Sources on the title page.', stop: true });
  msg(t);
}
function closePlayer() { gameRequest++;videoOptions.open=false; finishStall(); startTok++; playTok++; starting(false); stopCorner(); clearScoreBar(); saveResume(true); if (document.pictureInPictureElement) document.exitPictureInPicture().catch(() => {}); stopEngines(); cur = null; $('#player').classList.add('hidden'); if (document.fullscreenElement) document.exitFullscreen(); }
function fmt(s) { if (!isFinite(s)) return 'LIVE'; s = Math.floor(s); const h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), x = s % 60; return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(x).padStart(2, '0'); }
function poke() {
  const player = $('#player');
  player.classList.remove('idle'); updateIntro(); clearTimeout(idleT);
  idleT = setTimeout(() => {
    const tv = document.body.classList.contains('tv');
    if (!V.paused && !videoOptions.open && (tv || !$('#pl-ui :focus-visible'))) {
      if (tv && $('#pl-ui').contains(document.activeElement)) document.activeElement.blur();
      player.classList.add('idle');
    }
    updateIntro();
  }, 3000);
}
function cinemaTimes(position, duration, live) {
  if (!live && $('#player').classList.contains('cinemaDirect')) {
    const remaining = Math.max(0, duration - position);
    $('#pl-time').textContent = fmt(position);
    cinemaRemaining.textContent = '\u2212' + fmt(remaining);
    cinemaEnd.textContent = duration > 0 ? 'Ends at ' + new Date(Date.now() + remaining / (V.playbackRate || 1) * 1000)
      .toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }) : '';
    if (duration > 0) {
      $('#pl-seek').setAttribute('aria-valuemax', String(Math.floor(duration)));
      $('#pl-seek').setAttribute('aria-valuenow', String(Math.floor(Math.max(0, Math.min(position, duration)))));
      $('#pl-seek').setAttribute('aria-valuetext', fmt(position) + ' of ' + fmt(duration));
    }
  } else {
    $('#pl-time').innerHTML = live ? '<span class=livedot></span>Live' : fmt(position) + ' <span class=tsep>/</span> ' + fmt(duration);
    cinemaRemaining.textContent = cinemaEnd.textContent = '';
  }
}
V.ontimeupdate = () => {
  saveResume(false);
  const d = pD(), p = seekWant != null ? seekWant : pT();
  const live = !isFinite(d) || (cur && cur.live);
  $('#pl-seek').style.visibility = live ? 'hidden' : 'visible';
  cinemaTimes(p, d, live);
  if (!live && d > 0) {
    $('#pl-pos').style.width = (p / d * 100) + '%'; $('#pl-knob').style.left = (p / d * 100) + '%';
    if (V.buffered.length) $('#pl-buf').style.width = Math.min(100, (V.buffered.end(V.buffered.length - 1) + (rx() ? rx().base : 0)) / d * 100) + '%';
  }
};
function cinemaPlayLabel() {
  const label = V.paused ? 'Play' : 'Pause';
  $('#pl-play').innerHTML = '<i class="ic-' + label.toLowerCase() + '"></i><span class="cinema-label">' + label + '</span>';
  $('#pl-play').setAttribute('aria-label', label);
}
V.onplay = () => { cinemaPlayLabel(); msg(''); poke(); };
V.onpause = () => { cinemaPlayLabel(); poke(); };
V.onwaiting = () => { clearTimeout(V.wt); V.wt = setTimeout(() => { if (V.readyState < 3 && cur) msg('Loading…'); }, 1500); };
V.onplaying = () => { clearTimeout(V.wt); msg(''); starting(false); };
// No sound: Chrome plays the picture of some MKV files but cannot decode their audio (AC3, E-AC3, DTS) and stays
// silent. A few seconds in, if no audio has been decoded, move on to the next source from the same spot.
V.addEventListener('playing', () => {
  const it = cur; clearTimeout(V.sndT);
  if (webPlayers && it?.list?.[it.idx]?.dragon && !it.loggedWebStart) {
    it.loggedWebStart=true;
    webPlayers.record('DragonStreams',true,performance.now()-playStartedAt);
  }
  if (!it || it.live || NATIVE || V.webkitAudioDecodedByteCount == null) return;
  V.sndT = setTimeout(() => {
    if (cur !== it || V.paused || V.muted || V.currentTime < 3 || V.webkitAudioDecodedByteCount > 0) return;
    if (it.list && it.idx + 1 < it.list.length && !it.noFallback) {
      toast('No sound on this source – switching to the next one', 3500);
      const n = it.idx + 1; play(Object.assign({}, it, { url: it.list[n].url, idx: n, start: Math.round(pT() * 1000) }));
    } else toast('This source has no sound here. Try another one in Sources.', 4500);
  }, 5000);
});
$('#pl-play').onclick = () => V.paused ? V.play() : V.pause();
$('#pl-rw').onclick = () => seekTo((seekWant != null ? seekWant : pT()) - 10);
$('#pl-ff').onclick = () => seekTo((seekWant != null ? seekWant : pT()) + 10);
$('#pl-vol').oninput = e => { V.volume = +e.target.value; store.set('volume:'+acct.profile?.id,V.volume); };
function checkpointPlayer(){
  if(!cur||cur.live)return;
  const snap=webPlayers?.snapshot?.();
  if(snap?.duration>0)saveResume(true,snap.position,snap.duration);
  else if(!webPlayers?.active&&firstPicture)saveResume(true);
}
window.addEventListener('pagehide',checkpointPlayer);
document.addEventListener('visibilitychange',()=>{if(document.hidden)checkpointPlayer();});
V.addEventListener('pause',()=>{if(!V.ended&&!V.seeking)checkpointPlayer();});
// Mac: AirPlay through Apple's QuickTime Player (the Mac shell opens the stream there; its AirPlay button lists the TVs)
(function macAirPlay() {
  if (!window.fof || !window.fof.airplay) return;
  const b = document.createElement('button'); b.id = 'pl-airmac'; b.className = 'pl-icon'; b.title = 'AirPlay (opens in QuickTime)';
  b.innerHTML = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 17H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-1"/><path d="M12 15l5 6H7z" fill="currentColor"/></svg>';
  b.onclick = () => {
    if (!cur || !cur.url) return;
    // Live: the provider's HLS link (QuickTime cannot play raw .ts); movies and episodes: the source as it is
    const u = cur.live ? cur.url.replace(/(\/live\/[^/]+\/[^/]+\/\d+)\.ts(\?|$)/, '$1.m3u8$2') : cur.url;
    if (!cur.live && /\.(mkv|avi)(\?|$)/i.test(u)) toast('This source is .mkv, which QuickTime may not play. Try another source if it does not start.', 5000);
    toast('Opening for AirPlay…', 2500);
    // Pause here only once the stream is open in QuickTime/Safari (older Mac shells return nothing: keep playing)
    Promise.resolve(window.fof.airplay(u)).then(r => {
      if (r && r.ok) { V.pause(); toast(r.app === 'Safari' ? 'Opened in Safari: click the AirPlay icon in the video and pick your TV' : 'Opened in QuickTime: click the AirPlay icon (bottom right) and pick your TV', 7000); }
      else if (r) toast('AirPlay could not open (' + (r.err || 'unknown') + '). Use the TV button instead.', 7000);
      else toast('Update the Mac app to use AirPlay (Fof TV 0.5.1)', 5000);
    }).catch(e => toast('AirPlay could not open: ' + String(e.message || e).slice(0, 80), 6000));
  };
  $('#pl-full').before(b);
})();
(function multiviewButton() {
  if (NATIVE) return;
  const b = document.createElement('button'); b.id = 'pl-multi'; b.className = 'pl-icon'; b.title = 'Add to Multiview (up to 4 games)';
  b.innerHTML = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="8" height="8" rx="1"/><rect x="13" y="3" width="8" height="8" rx="1"/><rect x="3" y="13" width="8" height="8" rx="1"/><path d="M17 13v8M13 17h8"/></svg>';
  b.onclick = () => { if (!cur || !cur.live) return toast('Multiview is for live channels and games', 2500); const it = cur; closePlayer(); multiAdd(it.url, it.title, it.sub); };
  $('#pl-full').before(b);
})();
const multi = [];
function releaseMultiTile(t){try{if(t._h)t._h.destroy();}catch(e){}const v=$('video',t);if(v){v.pause();v.removeAttribute('src');v.load();}}
function multiAdd(url, title, sub) {
  if (multi.some(m => m.url === url)) return multiDraw();
  if (multi.length >= 4) { toast('Multiview holds 4 games. Close one first.', 3000); return multiDraw(); }
  multi.push({ url, title, sub }); multiDraw();
}
function multiDraw() {
  let box = $('#multi');
  if (!multi.length) { if (box) { box.querySelectorAll('div[data-u]').forEach(releaseMultiTile); box.remove(); } const mb = $('#multibar'); if (mb) mb.remove(); return; }
  if (!box) {
    box = document.createElement('div'); box.id = 'multi';
    box.style.cssText = 'position:fixed;inset:0;z-index:82;background:#000;display:grid;gap:4px;padding:0';
    document.body.appendChild(box);
  }
  const n = multi.length; box.style.gridTemplateColumns = n === 1 ? '1fr' : '1fr 1fr'; box.style.gridTemplateRows = n <= 2 ? '1fr' : '1fr 1fr';
  // Keep tiles that are still there (no restart), add new ones, drop closed ones
  [...box.children].forEach(t => { if (!multi.some(m => m.url === t.dataset.u)) { releaseMultiTile(t); t.remove(); } });
  multi.forEach((m, i) => {
    let t = [...box.children].find(x => x.dataset.u === m.url);
    if (!t) {
      t = document.createElement('div'); t.dataset.u = m.url;
      t.style.cssText = 'position:relative;background:#111;overflow:hidden;outline:4px solid transparent;outline-offset:-4px;cursor:pointer';
      t.innerHTML = `<video muted playsinline style="width:100%;height:100%;object-fit:contain"></video><div style="position:absolute;left:10px;top:8px;right:44px;font-size:13px;font-weight:700;text-shadow:0 1px 3px #000">${esc(m.title)}<span style="display:block;font-weight:500;color:#bbb">${esc(m.sub || '')}</span></div><button class="mx" title="Close" style="position:absolute;right:8px;top:6px;width:30px;height:30px;border-radius:50%;background:rgba(0,0,0,.6);color:#fff;font-size:15px"><i class=ic-x></i></button>`;
      box.appendChild(t);
      const v = $('video', t), xt = /\/live\/[^/]+\/[^/]+\/\d+\.ts(\?|$)/.test(m.url), u = xt ? m.url.replace(/\.ts(\?|$)/, '.m3u8$1') : m.url;
      if (window.Hls && Hls.isSupported() && /m3u8/i.test(u)) { const h = new Hls({ maxBufferLength: 12, enableWorker: true }); h.loadSource(u); h.attachMedia(v); t._h = h; } else v.src = u;
      v.play().catch(() => {});
      $('.mx', t).onclick = e => { e.stopPropagation(); const k = multi.findIndex(x => x.url === m.url); if (k >= 0) multi.splice(k, 1); multiDraw(); };
      t.onclick = () => box.querySelectorAll('div[data-u]').forEach(o => { const on = o === t; $('video', o).muted = !on; o.style.outlineColor = on ? '#fff' : 'transparent'; let k = $('.snd', o); if (on && !k) { k = document.createElement('span'); k.className = 'snd'; k.textContent = 'Sound'; k.style.cssText = 'position:absolute;right:48px;top:8px;background:#E50914;color:#fff;font-weight:800;font-size:12px;padding:3px 8px;border-radius:5px'; o.appendChild(k); } else if (!on && k) k.remove(); });
      t.ondblclick = () => { const k = multi.findIndex(x => x.url === m.url); multi.splice(k, 1); multiDraw(); play({ url: m.url, title: m.title, sub: m.sub, live: true }); };
    }
  });
  if (!Array.from(box.querySelectorAll('video')).some(v=>!v.muted) && box.firstElementChild) box.firstElementChild.click();
  if (!$('#multibar')) {
    const bar = document.createElement('div'); bar.id = 'multibar';
    bar.style.cssText = 'position:fixed;right:14px;bottom:14px;z-index:83;display:flex;gap:8px';
    bar.innerHTML = '<button class="btn" id="mxadd" style="height:38px;padding:0 14px;font-size:14px">+ Add a game</button><button class="btn primary" id="mxall" style="height:38px;padding:0 14px;font-size:14px">Close Multiview</button>';
    document.body.appendChild(bar);
    $('#mxadd').onclick = () => { box.style.display = 'none'; bar.style.display = 'none'; toast('Pick a game or channel, then press Multiview in the player', 3500); go('sports'); };
    $('#mxall').onclick = () => { multi.splice(0); multiDraw(); };
  }
  box.style.display = 'grid'; $('#multibar').style.display = 'flex';
  if (!multi.length) $('#multibar').remove();
}

(function playerTvButton() {
  const b = document.createElement('button'); b.id = 'pl-tv'; b.className = 'pl-icon'; b.title = 'Play on TV'; b.innerHTML = TV_ICON;
  const send = async () => {
    if (!cur) return;
    const it = cur, at = isFinite(pD()) && !it.live ? pT() : 0;
    const ok = it.live ? await castLive(it) : (it.req ? await castTitle(Object.assign({}, it.req, { name: it.req.name || it.title, start: Math.round(at * 1000) })) : (toast('This one can only play here.'), false));
    if (ok) closePlayer();
  };
  b.onclick = () => castTV ? send() : castPick(send);
  $('#pl-full').before(b);
})();
$('#pl-full').onclick = () => NATIVE && V.webkitEnterFullscreen ? V.webkitEnterFullscreen() : document.fullscreenElement ? document.exitFullscreen() : $('#player').requestFullscreen();
// iPhone: AirPlay to an Apple TV or AirPlay TV, and a reminder before the 7-day signing runs out (SideStore renews it)
if (NATIVE) {
  V.setAttribute('x-webkit-airplay', 'allow');
  const air = document.createElement('button'); air.id = 'pl-air'; air.className = 'pl-icon'; air.title = 'AirPlay';
  air.innerHTML = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 17H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-1"/><path d="M12 15l5 6H7z" fill="currentColor"/></svg>';
  // The web player stops when the app goes to the background; Apple's own player keeps playing over AirPlay
  // (and in picture in picture) after Fof TV is closed, so AirPlay hands the stream over to it
  air.onclick = () => {
    const nat0 = window.Capacitor.Plugins && window.Capacitor.Plugins.FofNative;
    const src = cur && (V.currentSrc || V.src);
    if (!nat0 || !nat0.playNative || !src || /^blob:/.test(src)) { if (V.webkitShowPlaybackTargetPicker) V.webkitShowPlaybackTargetPicker(); return; }
    const at = isFinite(V.duration) && !(cur && cur.live) ? V.currentTime : 0;
    V.pause();
    nat0.playNative({ url: src, title: (cur && cur.title) || '', start: at, airplay: true }).catch(() => { V.play().catch(() => {}); });
  };
  $('#pl-full').before(air);
  const nat = window.Capacitor.Plugins && window.Capacitor.Plugins.FofNative;
  if (nat) nat.info().then(i => {
    if (!i || !i.expires) return;
    const left = (new Date(i.expires) - Date.now()) / 864e5; if (left > 2) return;
    const b = document.createElement('div');
    b.style.cssText = 'position:fixed;left:12px;right:12px;top:calc(10px + env(safe-area-inset-top));z-index:999;background:#141414;border:1px solid #e50914;border-radius:12px;padding:12px 14px;display:flex;align-items:center;gap:12px;font-size:14px';
    b.innerHTML = `<span style="flex:1">Fof TV needs a refresh ${left < 1 ? 'today' : 'in ' + Math.ceil(left) + ' days'} or it stops opening.</span><button class="btn primary" style="height:36px;padding:0 14px">Renew</button><button class="x" style="background:none;border:0;color:#aaa;font-size:18px"><i class=ic-x></i></button>`;
    b.querySelector('.btn').onclick = () => nat.openSideStore();
    b.querySelector('.x').onclick = () => b.remove();
    document.body.appendChild(b);
  }).catch(() => {});
}
$('#pl-back').onclick = closePlayer;
// Mini player: the video floats in a small macOS window above everything while you keep browsing
$('#pl-mini').onclick = async () => {
  try { await V.requestPictureInPicture(); $('#player').classList.add('mini'); } catch (e) { toast('The mini player is not available for this video.'); }
};
V.addEventListener('leavepictureinpicture', () => {
  if ($('#player').classList.contains('mini')) { $('#player').classList.remove('mini'); if (!V.paused && cur) poke(); else closePlayer(); }
});
V.onended = () => { saveResume(true); endOfTitle(); };
async function endOfTitle() {
  const it = cur; if (!it || it.live || !it.req) return;
  const req = it.req;
  const box = document.createElement('div'); box.id = 'pl-end'; $('#player').appendChild(box);
  const clear = () => { clearInterval(endOfTitle.t); box.remove(); };
  $('#pl-back').addEventListener('click', clear, { once: true });
  if (req.type === 'series') {
    const m = await metaOf('series', req.id);
    if (cur !== it || !box.isConnected) return clear();
    const nx = nextEpisode(m && m.videos, req.season, req.episode);
    if (nx) {
      let n = 8;
      box.innerHTML = `<div class="nextcard">${nx.thumbnail ? `<img src="${esc(nx.thumbnail)}" onerror="this.remove()">` : ''}<div><small>Next Episode</small><b>S${nx.season} E${nx.episode} · ${esc(nx.name || nx.title || '')}</b></div><button class="btn primary" id="nxgo"><i class=ic-play></i>Play in <span id="nxn">${n}</span></button><button class="btn" id="nxno">Cancel</button></div>`;
      const goNext = () => { clear(); watch({ type: 'series', id: req.id, name: req.name, season: nx.season, episode: nx.episode }); };
      $('#nxgo', box).onclick = goNext;
      $('#nxno', box).onclick = clear;
      endOfTitle.t = setInterval(() => { n--; const s = $('#nxn', box); if (s) s.textContent = n; if (n <= 0) { if (acct.onboard && acct.onboard.next === false) { clearInterval(endOfTitle.t); const s = $('#nxn', box); if (s) s.parentNode.textContent = 'Up next'; } else goNext(); } }, 1000);
      return;
    }
  }
  const m = await metaOf(req.type, req.id);
  if (cur !== it || !box.isConnected) return clear();
  const g = m && (m.genres || [])[0];
  const l = g ? (await catalog(req.type, 'genre=' + encodeURIComponent(g))).filter(x => x.id !== req.id).slice(0, 6) : [];
  if (cur !== it || !box.isConnected || !l.length) return clear();
  box.innerHTML = `<div class="morelike"><small>${esc(req.name)}</small><h2>More Like This</h2><div class="mlrow">${l.map(x => cardHtml(x, req.type, { poster: true })).join('')}</div></div>`;
  box.querySelectorAll('[data-id]').forEach(c => c.onclick = () => { clear(); closePlayer(); openTitle(c.dataset.type, c.dataset.id); });
}
// Direct playback uses one control row. Move existing buttons, retaining their
// handlers, platform support checks, timing adjustments and casting behaviour.
const videoOptions=document.createElement('details');
videoOptions.className='screenMenu directOptions';
videoOptions.innerHTML='<summary title="Playback settings" aria-label="Playback settings"><svg viewBox="0 0 24 24" width="23" height="23" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M3 6h5m4 0h9M3 12h11m4 0h3M3 18h3m4 0h11"/><circle cx="10" cy="6" r="2"/><circle cx="16" cy="12" r="2"/><circle cx="8" cy="18" r="2"/></svg></summary><div class="screenPanel"><small>PLAYBACK</small><div class="ccLook"><small>SUBTITLES</small><label>Size<select data-style="size"><option>Small</option><option>Medium</option><option>Large</option></select></label><label>Position<select data-style="position"><option>Low</option><option>Raised</option></select></label><label>Background<select data-style="background"><option>Shadow</option><option>Dark</option><option>Black</option></select></label></div></div>';
$('#pl-full').before(videoOptions);
$('.pl-top').append($('#pl-src'));
const optionPanel=$('.screenPanel',videoOptions);
const cnHeading = $('#pl-title').parentElement;
const cnMeta = document.createElement('div'); cnMeta.className = 'cn-meta';
const cinemaEnd = document.createElement('span'); cinemaEnd.id = 'pl-endtime'; cnMeta.append(cinemaEnd);
$('#pl-seek').before(cnMeta);
const cnTimes = document.createElement('div'); cnTimes.className = 'cn-times';
const cinemaRemaining = document.createElement('span'); cinemaRemaining.id = 'pl-remaining'; cnTimes.append(cinemaRemaining);
$('#pl-seek').after(cnTimes);
const cnMoreSummary = $('summary', videoOptions);
const cnDefaultSummary = cnMoreSummary.innerHTML;
const cnRow = $('.pl-row');
const cnGrow = $('.pl-row .grow');
const cnEpisode = document.createElement('label'); cnEpisode.className = 'cn-episodes'; cnEpisode.hidden = true;
const cnSelect = document.createElement('select'); cnSelect.setAttribute('aria-label', 'Choose episode');
cnEpisode.append(document.createTextNode('Episodes'), cnSelect); optionPanel.prepend(cnEpisode);
const cnExtras = ['pl-rw','pl-ff','pl-full'].map(id=>document.getElementById(id));
const cnLabels = ['Back 10 seconds','Forward 10 seconds','Full screen'];
cnExtras.forEach((btn,i)=>{const span=document.createElement('span');span.className='cn-extra-label';span.textContent=cnLabels[i];btn.append(span);});
const cnVolume = document.createElement('label'); cnVolume.className='cn-volume';
cnVolume.append(document.createTextNode('Volume')); optionPanel.append(cnVolume);
const cnSeek = $('#pl-seek');
cnSeek.setAttribute('role','slider');cnSeek.setAttribute('aria-label','Seek');cnSeek.setAttribute('aria-valuemin','0');
cnSeek.addEventListener('keydown',e=>{
  if(e.key!=='ArrowLeft'&&e.key!=='ArrowRight')return;
  if(!cur||cur.live)return;
  e.preventDefault(); e.stopPropagation(); const duration=pD();
  if(Number.isFinite(duration)&&duration>0)seekTo(Math.max(0,Math.min(duration,(seekWant!=null?seekWant:pT())+(e.key==='ArrowLeft'?-10:10))));
  poke();
});
function cinemaDirectLayout(isLive) {
  const player=$('#player');
  player.classList.toggle('cinemaDirect',!isLive);
  cnEpisode.hidden=true;
  cnSelect.replaceChildren();
  cinemaEnd.textContent=cinemaRemaining.textContent='';
  cnSeek.tabIndex=isLive?-1:0;
  cnSeek.setAttribute('aria-valuenow','0');cnSeek.setAttribute('aria-valuemax','0');
  if(!isLive){
    cnMeta.prepend(cnHeading); cnTimes.prepend($('#pl-time'));
    cnGrow.after(ccButton); ccButton.after($('#pl-src'));
    $('#pl-src').after(videoOptions);
    $('#pl-play').after($('#pl-next'));
    cnExtras.forEach(btn=>optionPanel.insertBefore(btn,$('.ccLook',optionPanel)));
    cnVolume.append($('#pl-vol')); cnVolume.hidden=false;
    cnMoreSummary.innerHTML='<span class="cn-dots" aria-hidden="true">···</span><span class="cinema-label">More</span>';
    cnMoreSummary.setAttribute('aria-label','More playback options'); cnMoreSummary.title='More playback options';
    if(!$('#pl-src').classList.contains('hidden')) $('#pl-src').innerHTML='<svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.7"><path d="m2 7 10-5 10 5-10 5zM2 12l10 5 10-5M2 17l10 5 10-5"/></svg><span class="cinema-label">Sources</span>';
  } else {
    $('.pl-top').append(cnHeading,$('#pl-src'));
    cnGrow.before($('#pl-time'));
    $('#pl-play').after(cnExtras[0],cnExtras[1],$('#pl-vol'));
    cnGrow.after($('#pl-next'),ccButton,videoOptions,cnExtras[2]);
    cnMoreSummary.innerHTML=cnDefaultSummary;cnMoreSummary.setAttribute('aria-label','Playback settings');cnMoreSummary.title='Playback settings';
    cnVolume.hidden=true;
  }
  cinemaPlayLabel();
}
for(const id of ['pl-mini','pl-tv','pl-air','pl-airmac','pl-multi']){
  const button=document.getElementById(id);
  if(!button)continue;
  button.append(document.createTextNode(({ 'pl-mini':'Picture in picture','pl-tv':'Play on TV','pl-air':'AirPlay','pl-airmac':'AirPlay via QuickTime','pl-multi':'Multiview'})[id]));
  optionPanel.insertBefore(button,$('.ccLook',optionPanel));
}
optionPanel.append(ccTiming);
ccButton.id='screenCC';
ccLayer.id='screenCaptions';
const captionStyleKey=()=>captionKey()+':appearance';
function applyCaptionLook(){
  const style=store.get(captionStyleKey(),{});
  const controls=optionPanel.querySelectorAll('select[data-style]');
  for(const el of controls)el.value=style[el.dataset.style]||({size:'Medium',position:'Low',background:'Shadow'})[el.dataset.style];
  const player=$('#player');
  player.style.setProperty('--cue-size',({Small:'clamp(16px,1.7vw,28px)',Large:'clamp(22px,3.1vw,54px)'})[style.size]||'clamp(18px,2.25vw,39px)');
  player.style.setProperty('--cue-bg',({Dark:'#000a',Black:'#000'})[style.background]||'transparent');
  player.style.setProperty('--cue-y',style.position==='Raised'?'24%':'9%');
  $('.ccLook',optionPanel).hidden=!!cur?.live;
}
optionPanel.onchange=e=>{
  const el=e.target;
  if(!el.dataset.style)return;
  const k=captionStyleKey();
  store.set(k,{...store.get(k,{}),[el.dataset.style]:el.value});
  applyCaptionLook();
};
videoOptions.ontoggle=()=>{if(videoOptions.open)applyCaptionLook();poke();};
optionPanel.addEventListener('click',e=>{if(e.target.closest('button'))videoOptions.open=false;},true);
document.addEventListener('pointerdown',e=>{if(videoOptions.open&&!videoOptions.contains(e.target))videoOptions.open=false;},true);
function directLayout(item){
  videoOptions.open=false;
  $('#player').classList.toggle('screenLive',!!item.live);
  cinemaDirectLayout(!!item.live);
  $('#pl-next').classList.add('hidden');
  applyCaptionLook();
  const req=item.req;
  if(item.live||req?.type!=='series')return;
  const caption='S'+req.season+' E'+req.episode;
  $('#pl-sub').textContent=caption;
  metaOf('series',req.id).then(m=>{
    if(cur!==item||!m?.videos)return;
    const episode=m.videos.find(v=>+v.season===+req.season&&+v.episode===+req.episode);
    const name=episode?.name||episode?.title;
    if(name)$('#pl-sub').textContent=caption+' · '+name;
    const eps=m.videos.filter(v=>+v.season>0&&+v.episode>0&&!(Date.parse(v.released)>Date.now()))
      .sort((a,b)=>a.season-b.season||a.episode-b.episode);
    cnSelect.replaceChildren(new Option('Choose episode',''));
    for(const ep of eps){
      const option=new Option('S'+ep.season+' E'+ep.episode+(ep.name?' · '+ep.name:''),ep.season+':'+ep.episode);
      if(+ep.season===+req.season&&+ep.episode===+req.episode){option.textContent+=' · Now playing';option.disabled=true;}
      cnSelect.add(option);
    }
    cnEpisode.hidden=eps.length<=1;
    cnSelect.onchange=()=>{
      if(cur!==item||!cnSelect.value)return;
      const [season,episode]=cnSelect.value.split(':').map(Number);
      videoOptions.open=false;
      watch({type:'series',id:req.id,name:req.name,season,episode});
    };
    const nx=nextEpisode(m.videos,req.season,req.episode);
    if(!nx||Date.parse(nx.released)>Date.now())return;
    const btn=$('#pl-next');
    btn.innerHTML='<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"><path d="M5 4v16l12-8zM20 4v16"/></svg><span class="cinema-label">Next episode</span>';
    btn.title='Next episode · S'+nx.season+' E'+nx.episode;
    btn.setAttribute('aria-label',btn.title);
    btn.onclick=()=>{if(cur===item)watch({type:'series',id:req.id,name:req.name,season:nx.season,episode:nx.episode});};
    btn.classList.remove('hidden');
  }).catch(()=>{});
}
$('#pl-seek').onclick = e => { const r = e.currentTarget.getBoundingClientRect(); const d = pD(); if (isFinite(d)) seekTo((e.clientX - r.left) / r.width * d); };
$('#pl-src').onclick = () => {
  if (!cur) return;
  if (cur.game) return watchGame(cur.game,cur.zap?.length ? {list:cur.zap,url:cur.url} : null);
  if (cur.zap) return liveChannels(cur);
  const c = cur, start = recoveryPosition(c, V); sources(Object.assign({}, c.req, { start }));
};
$('#player').addEventListener('mousemove', poke);
$('#pl-ui').addEventListener('focusin',poke);
$('#player').addEventListener('pointerdown',poke);
V.addEventListener('click', () => V.paused ? V.play() : V.pause());
V.addEventListener('dblclick', () => $('#pl-full').click());
document.addEventListener('keydown', e => {
  if (document.querySelector('.sheet-bg')) return;
  if (videoOptions.open && e.key==='Escape') { videoOptions.open=false; $('summary',videoOptions).focus(); return; }
  if(e.target.tagName==='SELECT'||(e.key===' '&&e.target.closest?.('#player button,#player summary')))return;
  if (webPlayers?.active) { if (e.key==='Escape') closePlayer(); return; }
  if ($('#player').classList.contains('hidden') || $('#player').classList.contains('mini') || e.target.tagName === 'INPUT') return;
  poke();
  if (e.key === ' ') { e.preventDefault(); V.paused ? V.play() : V.pause(); }
  else if (e.key === 'ArrowRight' && cur && !cur.zap) seekTo((seekWant != null ? seekWant : pT()) + 10);
  else if (e.key === 'ArrowLeft' && cur && !cur.zap) seekTo((seekWant != null ? seekWant : pT()) - 10);
  else if ((e.key === 'ArrowUp' || e.key === 'ArrowDown') && cur && cur.zap) {
    const n = (cur.zi + (e.key === 'ArrowUp' ? -1 : 1) + cur.zap.length) % cur.zap.length; const c = cur.zap[n];
    play({ url: c.url, title: c.name, sub: 'Live TV', live: true, zap: cur.zap, zi: n }); e.preventDefault();
  }
  else if (e.key === 'f' || e.key === 'F') $('#pl-full').click();
  else if (e.key === 'Escape') { if (document.fullscreenElement) document.exitFullscreen(); else closePlayer(); }
  else if (e.key === 'm' || e.key === 'M') V.muted = !V.muted;
});

// ------------------------------------------------------------------ guest: one shared passcode, checked by the server
// Guests get no account session. They see the public catalog and play through the external players only, so your
// profiles, My List, Live TV, DragonStreams and settings never load. Continue Watching stays on the guest's device.
async function guestRpc(name, args = {}) {
  const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), 8000);
  try {
    const r = await fetch(SB + '/rest/v1/rpc/' + name, { method: 'POST', signal: ctl.signal, headers: { apikey: ANON, Authorization: 'Bearer ' + ANON, 'Content-Type': 'application/json' }, body: JSON.stringify(args) });
    if (!r.ok) throw Error('Guest access is not available right now.');
    return r.json();
  } finally { clearTimeout(t); }
}
async function enterGuest(code) {
  const r = await guestRpc('fof_guest_enter', { p_code: String(code || '') });
  if (r && r.error === 'locked') throw Error('Too many tries. Wait 10 minutes and try again.');
  if (!r || !r.token) throw Error('That passcode is not right.');
  store.set('guest', { id: r.id, name: r.name, token: r.token });
  await startGuest(true);
}
async function leaveGuest() { GUEST = null; store.del('guest'); store.del('profile'); location.reload(); }
// Each guest has their own passcode, so the passcode says who they are: their name, their Continue Watching and the
// teams they follow come with them on every device (fof_guest_data). Removing a guest signs them out everywhere.
async function startGuest(hello) {
  const g = store.get('guest', null); if (!g || !g.token) { store.del('guest'); return showSignIn(); }
  const me = await guestRpc('fof_guest_me', { p_token: g.token }).catch(() => undefined);   // undefined: offline, keep watching
  if (me === null) { store.del('guest'); return showSignIn('Your guest passcode changed. Enter the new one.'); }
  if (me && me.name) g.name = me.name;
  GUEST = g; document.body.classList.add('guest');
  const profile = { id: 'g-' + g.id, name: g.name || 'Guest', slot: 0 };
  acct.addons = []; acct.playlist = ''; acct.profiles = [profile]; acct.pins = {};
  webPlayers = typeof WebSources !== 'undefined' ? WebSources : null;
  await openProfile(profile);
  if (acct.onboard && typeof acct.onboard.subs === 'boolean' && store.get(captionKey(),null)==null) store.set(captionKey(), acct.onboard.subs);
  if (acct.onboard && (acct.onboard.sports || []).length === 1) { sportPick = acct.onboard.sports[0]; store.set('sport', sportPick); }
  if (!acct.onboard) return showOnboarding();
  if (hello) toast('Hi, ' + profile.name, 2200);
}
async function guestPicks() { const l = await guestRpc('fof_picks').catch(() => []); return (l || []).filter(x => /^tt\d+$/.test(x.id)).map(x => ({ id: x.id, type: x.type, name: x.name })); }
async function ownerPicks() { if (!ownerPicks.l) ownerPicks.l = rpc('fof_picks').then(l => l || []).catch(() => []); return ownerPicks.l; }
async function guestData() { return (await guestRpc('fof_guest_get', { p_token: GUEST.token })) || {}; }

// ------------------------------------------------------------------ start
async function start() {
  await restoreSession();
  if (!session && store.get('guest', null)) return startGuest();
  if (!session) return showSignIn();
  $('#app').innerHTML = '<div class="center"><div class="spin"></div></div>';
  try {
    const who = await sb('/auth/v1/user');
    if (!await ownerIdentity(who)) {
      await forgetLogin();
      return showSignIn('This email is not the owner. Tap Guest and use the passcode.');
    }
    session.email = who.email;
    await loadAccount();
  }
  catch (e) { if (!session) return showSignIn();
    $('#app').innerHTML='<div class="center"><h2>Connection unavailable</h2><p>Your sign-in is saved. Reconnect to continue.</p><button class="btn primary" id="retry-account">Try again</button><button class="btn" id="leave-account">Sign out</button></div>';
    $('#retry-account').onclick=start; $('#leave-account').onclick=signOut; return;
  }
  const last = store.get('profile', null);
  const p = acct.profiles.find(x => x.id === last);
  if (p && !(acct.pins[p.id] && acct.pins[p.id].pin_set && !acct.pins[p.id].unlocked)) return openProfile(p);
  if (acct.profiles.length === 1 && !(acct.pins[acct.profiles[0].id] || {}).pin_set) return openProfile(acct.profiles[0]);
  showWho();
}
start();

// Shared sports favorites and onboarding team directory
const favKey = s => String(s || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/ø/g, 'o').replace(/æ/g, 'ae').replace(/ß/g, 'ss').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim();
function followTeam(key, t) {
  const on = !(acct.favTeams || []).includes(key);
  return saveProfile(files => {
    const ks = (strOf(files, 'ipvio_sportfavs', 'k') || '').split('|').filter(x => x && x !== key); if (on) ks.push(key);
    setStr(files, 'ipvio_sportfavs', 'k', ks.join('|'));
    const ls = (strOf(files, 'ipvio_sporthub', 't') || '').split('\n').filter(x => x && x.split('\t')[0] !== key);
    const cl = v => String(v || '').replace(/[\t\n]/g, ' ');
    if (on && t) ls.push([key, t.name, t.short, t.logo, t.path, t.id].map(cl).join('\t'));
    setStr(files, 'ipvio_sporthub', 't', ls.join('\n'));
  }).then(ok => { if (!ok) toast('Could not save to your account.'); return on; });
}
async function allTeams() {
  if (allTeams.cache) return allTeams.cache;
  // The main leagues ship with the app (teams.js): websites cannot read ESPN's team lists. Others are asked live.
  const built = typeof FOF_TEAMS !== 'undefined' ? FOF_TEAMS : [];
  const have = new Set(built.map(t => t.path)), seenT = new Set();
  const out = built.filter(t => !seenT.has(t.name + t.path) && seenT.add(t.name + t.path)).map(t => Object.assign({}, t));
  await Promise.all(LEAGUES.filter(l => !have.has(l[2])).map(async l => {
    const j = await getJson(`https://site.api.espn.com/apis/site/v2/sports/${l[2]}/teams?limit=400`, 24 * 3600 * 1000).catch(() => null);
    const ts = (((j && j.sports) || [])[0] || {}).leagues; for (const x of ((ts && ts[0] && ts[0].teams) || [])) {
      const t = x.team || {}; if (!t.displayName) continue;
      out.push({ name: t.displayName, short: t.shortDisplayName || t.displayName, logo: ((t.logos || [])[0] || {}).href || '', path: l[2], id: String(t.id || ''), league: l[1] });
    }
  }));
  return (allTeams.cache = out);
}

// ------------------------------------------------------------------ Nuvio look (same as the TV): billboard and wide cards
function bbHtml() { return '<div id="bb" class="bb"><div class="bbbg"></div><div class="bbin"><div class="bbk"></div><h1 class="bbt"></h1><div class="bbm"></div><p class="bbd"></p><div class="btns bbb"><button class="btn primary" id="bbplay"><i class=ic-play></i>Play</button><button class="btn" id="bbinfo">Details</button></div></div></div>'; }
function bbShow(m) {
  const b = $('#bb'); if (!b || !m) return;
  const tt = ttOf(m.id);
  $('.bbbg', b).style.backgroundImage = `url('${esc(m.background || (tt ? bgOf(tt) : ''))}')`;
  glowArt(m.background || (tt ? bgOf(tt) : ''));
  $('.bbk', b).textContent = '';
  const heading=$('.bbt',b);heading.textContent=m.name||'';
  if(tt){const logo=document.createElement('img');logo.alt=m.name||'';logo.onerror=()=>{if(heading.contains(logo))heading.textContent=m.name||'';};logo.src=logoOf(tt);heading.replaceChildren(logo);}
  $('.bbm', b).innerHTML = [m.genres && m.genres[0], m.runtime, m.releaseInfo || m.year].filter(Boolean).map(esc).join(' · ') + (m.imdbRating ? ` · IMDb ${esc(m.imdbRating)}` : '');
  $('.bbd', b).textContent = m.description || '';
  const type = m.type === 'series' ? 'series' : 'movie';
  const rs = acct.watch.find(w => ttOf(w.id) === tt);
  $('#bbplay', b).innerHTML = '<i class=ic-play></i>' + (rs ? (rs.s ? `Resume S${rs.s} E${rs.e}` : 'Resume') : 'Play');
  if (rs) warmVod($('#bbplay', b), () => cwReq(rs,tt));
  $('#bbplay', b).onclick = () => rs ? watch(cwReq(rs, tt)) : openTitle(type, m.id, true);
  $('#bbinfo', b).onclick = () => openTitle(type, m.id);
}
function bbWire(pg, first) {
  if (first) bbShow(first);
  let t = null;
  const on = async el => {
    const c = el.closest('[data-id]'); if (!c || !c.dataset.type) return;
    clearTimeout(t); t = setTimeout(async () => { const m = await metaOf(c.dataset.type, c.dataset.id); if (m) bbShow(Object.assign({ type: c.dataset.type }, m)); }, 220);
  };
  pg.addEventListener('mouseover', e => { if (e.target.closest && e.target.closest('.card.nv')) on(e.target); });
  pg.addEventListener('focusin', e => { if (e.target.closest && e.target.closest('.card.nv')) on(e.target); });
}
(function glowStyle() {
  const st = document.createElement('style');
  st.textContent = `@property --g1{syntax:'<color>';inherits:true;initial-value:#3a0b12}@property --g2{syntax:'<color>';inherits:true;initial-value:#161a2a}
body{--g1:#3a0b12;--g2:#161a2a;background:radial-gradient(ellipse 65% 75% at 82% 0%,var(--g1),transparent 70%),radial-gradient(ellipse 55% 60% at 4% 104%,var(--g2),transparent 70%),#0b0c10!important;transition:--g1 .9s,--g2 .9s}
.rail{background:rgba(0,0,0,.35)!important}
.pinc{display:flex;align-items:center;gap:14px;padding:10px 12px;border-radius:14px;background:#141a26;cursor:pointer;outline:3px solid transparent;flex:none;position:relative}
.pinc.sel,.pinc:hover{outline-color:#fff}.pinlg{width:86px;height:52px;border-radius:9px;flex:none;display:flex;align-items:center;justify-content:center;overflow:hidden}
.pinlg img{max-width:70px;max-height:40px;object-fit:contain}.pinlg img+b{display:none}.pinlg b{font-size:14px;font-weight:900;text-transform:uppercase}
.pinnm{flex:1;min-width:0}.pinnm b{display:block;font-size:17px}.pinnm small{display:block;color:#aaa;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pinx{flex:none;width:30px;height:30px;border-radius:50%;border:0;background:#ffffff14;color:#bbb;cursor:pointer;opacity:0}.pinc:hover .pinx{opacity:1}
.pinadd{flex:none;height:40px;border-radius:12px;border:1px dashed #ffffff33;background:none;color:#aaa;font-size:14px;cursor:pointer;margin-bottom:6px}.pinadd:hover{background:#fff;color:#000}
@media (hover:none){.pinx{opacity:1}}`;
  document.head.appendChild(st);
})();
(function wlStyle() {
  const st = document.createElement('style');
  st.textContent = `.sheet.wl{width:min(860px,96vw)}
.wh{display:flex;border-radius:16px;overflow:hidden;margin:8px 0 18px;min-height:150px}
.wh-t{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;padding:16px 8px;min-width:0}
.wh-t b{font-size:19px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:100%}.wh-t small{color:#ddd;font-size:13px}
.wh-lg{width:64px;height:64px;border-radius:50%;background:#0005;display:flex;align-items:center;justify-content:center;font-weight:900}.wh-lg img{width:46px;height:46px;object-fit:contain}
.wh-m{width:34%;max-width:240px;background:#0d1119;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;padding:10px;text-align:center}
.wh-m .live{position:static;margin:0}.wl-cs{display:flex;gap:8px;flex:none}
.wh-m b{font-size:40px;font-weight:900;white-space:nowrap}.wh-m small{color:#ccc;font-size:13px}
.wl-h{font-size:19px;font-weight:800;margin:0 0 10px}.wl-h small{font-size:13px;color:#999;font-weight:500;margin-left:6px}
.sheet-bg.overVideo{background:linear-gradient(90deg,transparent 28%,#0005 80%);backdrop-filter:none!important;-webkit-backdrop-filter:none!important;z-index:10006}
.overVideo .sheet.wl{width:min(465px,92vw);box-shadow:-12px 0 42px #0005;background:#101013f7}
.overVideo .sheet.wl .src[aria-current=true]{background:#ffffff12;border-color:#ffffff30}
.overVideo .sheet.wl .src[aria-current=true] .wl-c{color:#fff;background:#ba1632}
.overVideo .channelFilter{width:100%;border:1px solid #fff2;border-radius:12px;background:#fff1;color:white;padding:12px 16px;font-size:16px;margin:0 0 18px}
@media(max-width:660px){.sheet-bg.overVideo{align-items:flex-end}.overVideo .sheet.wl{max-height:64dvh!important;width:100%}}
.sheet.wl .chlist{display:flex;flex-direction:column;gap:8px}
.sheet.wl .src{display:flex;align-items:center;gap:14px;padding:11px 14px;border-radius:12px;background:#141a26;border:2px solid transparent;cursor:pointer}
.sheet.wl .src:hover,.sheet.wl .src:focus{background:#ffffff14;border-color:#fff;outline:none}
.wl-lg{width:54px;height:34px;flex:none;border-radius:7px;background:#232a38;display:flex;align-items:center;justify-content:center}.wl-lg img{max-width:46px;max-height:28px;object-fit:contain}
.sheet.wl .nm2{flex:1;min-width:0}.sheet.wl .nm2 b{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.wl-c{flex:none;font-size:12px;font-weight:700;padding:4px 9px;border-radius:11px;background:#ffffff18;color:#ccc;white-space:nowrap}
.wl-c.ok{background:#1e5a32;color:#7be39a}.wl-c.best{background:#E50914;color:#fff}
@media (max-width:600px){.wh{min-height:120px}.wh-m{width:38%}.wh-m b{font-size:24px}.sheet.wl .src{flex-wrap:wrap}.wl-cs{width:100%;padding-left:64px}.wh-lg{width:48px;height:48px}.wh-lg img{width:34px;height:34px}.wh-t b{font-size:15px}.sheet.wl .src{gap:10px;padding:10px}}`;
  document.head.appendChild(st);
})();
(function nvStyle() {
  const st = document.createElement('style');
  st.textContent = `
.card.nv{width:300px;aspect-ratio:16/9;border-radius:12px;background:#151a25;position:relative;overflow:hidden;flex:none;outline:3px solid transparent;transition:transform .12s}
.card.nv>img:first-child{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
.card.nv i{position:absolute;inset:0;background:linear-gradient(180deg,transparent 45%,#000c)}
.card.nv .nl{position:absolute;left:14px;bottom:12px;max-width:62%;max-height:42%;object-fit:contain;object-position:left bottom;filter:drop-shadow(0 0 1px #fffa) drop-shadow(0 0 1px #fff8) drop-shadow(0 2px 8px #000)}
.card.nv .nt{position:absolute;left:14px;right:14px;bottom:10px;font-size:19px;font-weight:800;text-shadow:0 2px 8px #000a;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.card.nv:hover,.card.nv:focus{outline-color:#fff;transform:scale(1.04)}
.card.nv.seeall{display:flex;align-items:center;justify-content:center;font-size:20px;font-weight:800;cursor:pointer;background:#1a1e28}
.bb{position:relative;height:min(46vh,460px);margin-bottom:-40px}
.bbbg{position:absolute;right:0;top:0;width:68%;height:100%;background:center/cover no-repeat;transition:background-image .3s}
.bbbg{-webkit-mask-image:linear-gradient(90deg,transparent 0,#000 38%),linear-gradient(0deg,transparent 0,#000 42%);-webkit-mask-composite:source-in;mask-image:linear-gradient(90deg,transparent 0,#000 38%),linear-gradient(0deg,transparent 0,#000 42%);mask-composite:intersect}
.bbbg:after{content:'';position:absolute;inset:0;background:linear-gradient(90deg,rgba(0,0,0,.35),transparent 50%)}
/* Series page, layout C refined (6 Dec 2026): one scrolling row of season text tabs with a red underline instead of wrapping pills (50+ seasons filled two rows), softer episode cards that lift, shimmer while a still loads, stills fade in */.epc .seasons{display:flex;flex-direction:row;flex-wrap:nowrap;gap:2px;width:auto;margin:2px -8px 10px;padding:0 8px;overflow-x:auto;scrollbar-width:none;scroll-behavior:smooth}.epc .seasons::-webkit-scrollbar{display:none}.epc .seasons button{position:relative;flex:none;padding:9px 14px 12px;border-radius:999px;background:transparent;color:#8e8e95;font-size:16px;font-weight:500;letter-spacing:.01em;white-space:nowrap;transition:color .18s var(--fof-ease),background-color .18s var(--fof-ease)}.epc .seasons button:after{content:"";position:absolute;left:22%;right:22%;bottom:3px;height:3px;border-radius:3px;background:#E50914;transform:scaleX(0);opacity:0;transition:transform .22s var(--fof-ease),opacity .22s var(--fof-ease)}.epc .seasons button.on{background:transparent;color:#fff;font-size:16px;font-weight:600}.epc .seasons button.on:after{transform:none;opacity:1}.epc .seasons button:hover,.epc .seasons button:focus-visible{background:#ffffff1f;color:#fff}.epc .seasons button.on:hover{background:#ffffff1f;color:#fff}.epch{display:flex;align-items:center;gap:16px}.epch h3{margin-right:0}.sgall{padding:7px 14px;border-radius:999px;background:#ffffff14;box-shadow:inset 0 0 0 1px #ffffff1f;color:#ddd;font-size:14px;font-weight:500;transition:background-color .18s var(--fof-ease),color .18s var(--fof-ease)}.sgall:hover,.sgall.on{background:#fff;color:#0b0b0d}.sgrid{display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:14px;margin:4px 0 22px;animation:bgIn .25s var(--fof-ease)}.sgrid button{position:relative;display:flex;flex-direction:column;align-items:flex-start;gap:2px;padding:14px 16px 16px;border-radius:12px;background:#ffffff0f;box-shadow:inset 0 0 0 1px #ffffff1a;text-align:left;transition:transform .22s var(--fof-ease),background-color .18s var(--fof-ease)}.sgrid small{color:#8e8e95;font-size:13px}.sgrid b{font-size:28px;font-weight:600;line-height:1.1}.sgrid span{color:#8e8e95;font-size:13px;margin-top:6px}.sgrid i{position:absolute;left:16px;right:16px;bottom:9px;height:3px;border-radius:3px;background:#ffffff1f}.sgrid .on i{background:#E50914}.sgrid button:hover{background:#fff;color:#0b0b0d;transform:scale(1.04)}.sgrid button:hover small,.sgrid button:hover span{color:#55555c}@media (max-width:600px){.sgrid{grid-template-columns:repeat(3,1fr);gap:10px}.sgrid b{font-size:22px}}.epc .ep2{width:320px;cursor:pointer;border-radius:12px;background:#17171b;box-shadow:inset 0 0 0 1px #ffffff14;transition:transform .28s var(--fof-ease),outline-color .18s}.epc .ep2.ld{background:linear-gradient(100deg,#17171b 30%,#232329 50%,#17171b 70%);background-size:220% 100%;animation:shimmer 1.3s linear infinite}.epc .ep2>img:first-child{opacity:0;transition:opacity .35s var(--fof-ease)}.epc .ep2>img.in{opacity:1}.epc .ep2:hover,.epc .ep2:focus{transform:scale(1.05)}.epc .ep2 .nt{font-size:17px}.epc .ep2 .nt small{color:#ccc;font-weight:700;margin-right:4px}
.epc .ep2.cur{outline-color:#E50914}.epnow{position:absolute;top:10px;left:10px;background:#E50914;color:#fff;font-size:12px;font-weight:800;padding:3px 8px;border-radius:5px}
.epc .ep2 .prog{position:absolute;left:0;right:0;bottom:0;height:4px;background:#fff4}.epc .ep2 .prog i{display:block;height:100%;background:#E50914}
.epinfo{max-width:900px;margin:14px 0 0;min-height:92px}.eit{display:flex;gap:14px;align-items:baseline;flex-wrap:wrap}.eit b{font-size:20px}.eit span{color:#aaa;font-size:15px}
.epinfo p{color:#ccc;font-size:16px;line-height:1.5;margin:6px 0 0;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
.epc .track{padding:12px 4px 16px}
.bbb{margin-top:16px}.bbb .btn{height:44px;padding:0 22px;font-size:16px}
.bbin{position:absolute;left:56px;top:44px;width:min(640px,55%)}
.bbk{color:#bbb;font-weight:700;letter-spacing:3px;font-size:14px}
.bbt{margin:6px 0 10px;font-size:52px;line-height:1.05}.bbt img{max-height:110px;max-width:440px;object-fit:contain;display:block}
.bbm{color:#ddd;font-size:16px}.imdb{background:#f5c518;color:#000;font-weight:800;padding:1px 6px;border-radius:4px;font-size:12px;margin-left:6px}
.bbd{color:#ddd;font-size:16px;line-height:1.45;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
.nvgen{position:relative;z-index:2;display:flex;gap:10px;flex-wrap:wrap;align-items:center;padding:56px 56px 0}
.nvgen .nvname{font-size:30px;font-weight:800;margin-right:10px}
.nvgen button{padding:8px 18px;border-radius:20px;border:2px solid #ffffff30;color:#ddd;font-weight:600}.nvgen button:hover,.nvgen button.on{background:#fff;color:#000;border-color:#fff}
.row{position:relative;z-index:1}
.spsplit{display:flex;gap:24px;align-items:flex-start}.splist{width:500px;flex:none;display:flex;flex-direction:column;gap:12px;max-height:calc(100vh - 210px);overflow:auto;padding:4px;scrollbar-width:none}
.spsec{display:flex;align-items:center;gap:8px;font-size:15px;letter-spacing:.5px;margin:10px 0 0}.spsec i{width:9px;height:9px;border-radius:50%;background:#E50914}.spsec small{margin-left:auto;color:#999;font-weight:500}
.spc{display:flex;border-radius:14px;overflow:hidden;background:#141a26;height:92px;cursor:pointer;outline:3px solid transparent;flex:none}.spc.sel,.spc:hover{outline-color:#5aa0ff}
.spl{width:52px;display:flex;align-items:center;justify-content:center;background:#0d1119;color:#bbb;font-size:11px;font-weight:800;text-align:center}
.spteams{flex:1;display:flex;flex-direction:column;min-width:0}.spt{flex:1;display:flex;align-items:center;gap:10px;padding:0 12px}.spt img,.spt .nolg{width:26px;height:26px;object-fit:contain}
.spt .tn{flex:1;font-weight:700;font-size:17px;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.spt small{display:block;font-size:11px;color:#ffffffaa;font-weight:500}.spt b{font-size:22px}
.sps{width:130px;padding:0 12px;display:flex;flex-direction:column;justify-content:center;background:#10151f;font-size:15px}.sps small{color:#999;font-size:11px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.sps .live{align-self:flex-start;position:static}
.sppanel{flex:1;min-width:0;position:sticky;top:0}.spbig{position:relative;aspect-ratio:16/9;border-radius:16px;overflow:hidden;background:#0c1018}
.spbg{position:absolute;inset:0;display:flex}.spbg>div{flex:1;display:flex;align-items:center;justify-content:center}.spbg img{width:38%;max-width:180px}
.spbig .lg{position:absolute;inset:0}.spbig video.pv{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;opacity:0;transition:opacity .4s}.spbig video.pv.on{opacity:1}
.spsc{position:absolute;left:0;right:0;bottom:0;display:flex;align-items:flex-end;padding:60px 24px 18px;background:linear-gradient(0deg,#000d,transparent)}.spsc>div:first-child{flex:1}
.spr{font-size:30px;font-weight:800}.spr b{margin-left:14px;font-size:36px}.spw{text-align:right;font-size:20px}.spw .live{position:static;display:inline-block}.spw b{display:block}
.spinfo{display:flex;gap:14px;margin-top:14px;align-items:stretch}.spinfo>div{flex:1;background:#141a26;border-radius:14px;padding:12px 16px;font-size:15px}.spinfo small{display:block;color:#999;font-weight:700;letter-spacing:1px;font-size:11px;margin-bottom:4px}
.chgrid.lvsplit{display:flex !important;gap:24px;align-items:flex-start;overflow:hidden}
.lvlist{width:460px;flex:none;display:flex;flex-direction:column;gap:10px;max-height:calc(100vh - 120px);overflow:auto;padding:4px;scrollbar-width:none}
.lvr{display:flex;gap:12px;align-items:center;background:#141a26;border-radius:12px;padding:10px;cursor:pointer;outline:3px solid transparent;flex:none}.lvr.sel,.lvr:hover{outline-color:#5aa0ff}
.lvlg{width:96px;height:56px;border-radius:8px;background:#0d1119;display:flex;align-items:center;justify-content:center;flex:none;overflow:hidden}.lvlg img{max-width:84%;max-height:80%;object-fit:contain}
.lvt{min-width:0;flex:1}.lvt>b{display:block;font-size:16px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.lvt .epg{font-size:12px;color:#aaa}
.lvpanel{flex:1;min-width:0;display:flex;flex-direction:column;gap:14px}.lvbig{position:relative;aspect-ratio:16/9;border-radius:16px;overflow:hidden;background:#0c1018}
.lvbig .lg{position:absolute;inset:0;display:flex;align-items:center;justify-content:center}.lvbig .lg img{max-width:30%;max-height:40%;object-fit:contain}.lvbig video.pv{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;opacity:0;transition:opacity .4s}.lvbig video.pv.on{opacity:1}
.lvon{position:absolute;left:0;right:0;bottom:0;padding:60px 22px 18px;background:linear-gradient(0deg,#000d,transparent)}.lvon b{display:block;font-size:28px;margin-top:6px}.lvon small{color:#ccc;font-size:15px}.lvon .live{position:static;display:inline-block}
.lvnext{background:#141a26;border-radius:14px;padding:12px 16px;font-size:15px;min-height:20px}.lvnext small{display:block;color:#999;font-weight:700;letter-spacing:1px;font-size:11px;margin-bottom:4px}
#lvplay,#spwatch{align-self:flex-start}
@media (max-width: 820px), (hover: none) and (pointer: coarse){
.card.nv{width:220px}.bb{height:300px;margin-bottom:-30px}.bbbg{width:100%;opacity:.55}.bbin{left:16px;right:16px;top:auto;bottom:50px;width:auto}.bbt{font-size:30px}.bbt img{max-height:64px;max-width:240px}.bbd{-webkit-line-clamp:2;font-size:14px}
.nvgen{padding:40px 14px 0;flex-wrap:nowrap;overflow-x:auto;scrollbar-width:none}.nvgen button{flex:none}.nvgen .nvname{font-size:22px;flex:none}
.spsplit{flex-direction:column-reverse}.splist{width:100%;max-height:none}.sppanel{position:static;width:100%}.spr{font-size:20px}.spr b{font-size:24px}.spinfo{flex-wrap:wrap}.spinfo>div{flex:1 1 100%}
.chgrid.lvsplit{flex-direction:column-reverse}.lvlist{width:100%;max-height:none}.lvon b{font-size:20px}}`;
  document.head.appendChild(st);
})();

(function whoStyle() {
  const st = document.createElement('style');
  st.textContent = `
.wv{overflow:hidden;background:#0b0d12}.wwall{position:absolute;inset:-80px;display:grid;grid-template-columns:repeat(6,1fr);gap:18px;transform:rotate(-6deg);opacity:.32;filter:blur(2px)}
.wwall div{aspect-ratio:16/9;border-radius:14px;background:#1a1e28 center/cover}
.wshade{position:absolute;inset:0;background:radial-gradient(ellipse at center,rgba(11,13,18,.55),#0b0d12 78%)}
.wv h1,.wv .tiles,.wv .wso{position:relative;z-index:1}.wv .wordmark{z-index:1}.wv h1{font-weight:800;font-size:56px}
.wv .tiles{gap:70px}.wv .tile .av{width:210px;height:210px;border-radius:50%;font-size:88px;outline:none;box-shadow:0 0 0 0 #fff;transition:transform .15s,box-shadow .15s}
.wv .tile:hover .av,.wv .tile:focus-visible .av{box-shadow:0 0 0 6px #fff,0 0 60px rgba(255,255,255,.3);transform:scale(1.05)}
.wv .tile{width:260px;color:#aaa}.wv .tile:hover,.wv .tile:focus-visible{color:#fff}.wv .wn{font-size:26px;font-weight:600}
.wv .wc{font-size:14px;color:#9a9a9a;max-width:260px;line-height:1.35;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;min-height:18px;margin-top:-6px;text-align:center}
.wso{margin-top:60px;color:#888;font-size:16px;letter-spacing:3px;text-transform:uppercase}.wso:hover{color:#fff}
@media (max-width: 820px), (hover: none) and (pointer: coarse){.wv .tiles{gap:26px}.wv .tile{width:150px}.wv .tile .av{width:130px;height:130px;font-size:56px}.wv h1{font-size:32px}.wwall{grid-template-columns:repeat(3,1fr)}.wv .wc{max-width:150px;font-size:12px}}`;
  document.head.appendChild(st);
})();

// ------------------------------------------------------------------ Premium look (B+): Apple-style type, glass, one icon set
// Loaded last so it settles every earlier style. Icons are drawn shapes (masks), never text characters or emoji, so they
// look the same on the Mac, the iPhone and the web app.
(function premiumStyle() {
  const S = 'stroke="#000" fill="none" stroke-linecap="round" stroke-linejoin="round"';
  const IC = {
    play: '<path d="M7.5 4.9v14.2c0 1 1.1 1.6 1.9 1.1l11.2-7.1c.8-.5.8-1.7 0-2.2L9.4 3.8c-.8-.5-1.9.1-1.9 1.1z"/>',
    pause: '<rect x="5.5" y="4" width="4.6" height="16" rx="1.5"/><rect x="13.9" y="4" width="4.6" height="16" rx="1.5"/>',
    back10: '<path d="M12 4V1.6L7.4 5l4.6 3.4V6a7 7 0 1 1-7 7H3a9 9 0 1 0 9-9z"/><text x="12" y="16.4" font-size="7.4" font-weight="700" text-anchor="middle" font-family="-apple-system,Helvetica,Arial,sans-serif">10</text>',
    fwd10: '<path transform="matrix(-1 0 0 1 24 0)" d="M12 4V1.6L7.4 5l4.6 3.4V6a7 7 0 1 1-7 7H3a9 9 0 1 0 9-9z"/><text x="12" y="16.4" font-size="7.4" font-weight="700" text-anchor="middle" font-family="-apple-system,Helvetica,Arial,sans-serif">10</text>',
    x: `<path d="M6.5 6.5l11 11M17.5 6.5l-11 11" ${S} stroke-width="2.4"/>`,
    plus: `<path d="M12 5v14M5 12h14" ${S} stroke-width="2.4"/>`,
    check: `<path d="M5 12.6l4.4 4.4L19 7.4" ${S} stroke-width="2.6"/>`,
    chevl: `<path d="M15 4.5 7.5 12l7.5 7.5" ${S} stroke-width="2.6"/>`,
    chevr: `<path d="M9 4.5l7.5 7.5L9 19.5" ${S} stroke-width="2.6"/>`,
    lock: `<rect x="5" y="10.5" width="14" height="10.5" rx="2.8"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5" ${S} stroke-width="2.2"/>`,
    star: '<path d="M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.4L12 17.3l-5.8 3.1 1.1-6.4-4.7-4.6 6.5-.9z" stroke="#000" stroke-width="1.2" stroke-linejoin="round"/>',
    staro: `<path d="M12 3.4l2.6 5.3 5.8.8-4.2 4.1 1 5.8L12 16.6l-5.2 2.8 1-5.8-4.2-4.1 5.8-.8z" ${S} stroke-width="1.9"/>`,
    stop: '<rect x="6" y="6" width="12" height="12" rx="2.6"/>',
    eye: '<path fill-rule="evenodd" d="M12 5c5.5 0 9.5 5.4 10.2 6.4.3.4.3.8 0 1.2C21.5 13.6 17.5 19 12 19S2.5 13.6 1.8 12.6a1 1 0 0 1 0-1.2C2.5 10.4 6.5 5 12 5zm0 3.5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7z"/>',
    pip: `<rect x="2.5" y="4.5" width="19" height="15" rx="3.2" ${S} stroke-width="2"/><rect x="11.5" y="11" width="7.5" height="6" rx="1.6"/>`,
    full: `<path d="M4 9V6.5A2.5 2.5 0 0 1 6.5 4H9M15 4h2.5A2.5 2.5 0 0 1 20 6.5V9M20 15v2.5a2.5 2.5 0 0 1-2.5 2.5H15M9 20H6.5A2.5 2.5 0 0 1 4 17.5V15" ${S} stroke-width="2.3"/>`,
    info: `<circle cx="12" cy="12" r="9" ${S} stroke-width="2"/><rect x="11" y="10.4" width="2" height="6.6" rx="1"/><circle cx="12" cy="7.5" r="1.3"/>`
  };
  const url = b => `url("data:image/svg+xml,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">${b}</svg>`)}")`;
  const icons = Object.entries(IC).map(([k, b]) => `.ic-${k}{-webkit-mask-image:${url(b)};mask-image:${url(b)}}`).join('\n');
  const st = document.createElement('style');
  st.id = 'premium';
  st.textContent = `${icons}
[class^="ic-"]{display:inline-block;width:1em;height:1em;flex:none;background:currentColor;vertical-align:-.14em;-webkit-mask-size:contain;mask-size:contain;-webkit-mask-repeat:no-repeat;mask-repeat:no-repeat;-webkit-mask-position:center;mask-position:center;font-style:normal}
.livedot{display:inline-block;width:7px;height:7px;border-radius:50%;background:#FF3B30;margin-right:6px;vertical-align:1px}
:root{--font:-apple-system,BlinkMacSystemFont,"SF Pro Text","SF Pro Display",Inter,system-ui,sans-serif;--ease:cubic-bezier(.2,.8,.2,1);--glass:rgba(30,30,32,.62);--hair:rgba(255,255,255,.1)}
html,body,button,input,select,textarea{font-family:var(--font)!important}
body{letter-spacing:-.003em}
h1,h2,h3,.htitle,.bbt,.who h1{letter-spacing:-.022em!important}
.kicker,.bbk,.sheet .kick,.handoff .hx small,.nextcard small,.spinfo small{letter-spacing:0!important;text-transform:none!important}
.bbk:empty,.kicker{display:none}
::selection{background:rgba(255,255,255,.25)}

/* Buttons: pills. White for the one main action, glass for the rest */
.btn{border-radius:999px!important;gap:8px;font-weight:600!important;letter-spacing:-.01em;transition:transform .2s var(--ease),background .2s,color .2s}
.btn [class^="ic-"]{font-size:.95em}
.btn:not(.primary){background:rgba(255,255,255,.14)!important;color:#fff!important;-webkit-backdrop-filter:blur(20px) saturate(160%);backdrop-filter:blur(20px) saturate(160%)}
.btn:not(.primary):hover{background:rgba(255,255,255,.24)!important}
.btn.primary{background:#fff!important;color:#000!important}
.btn.primary:hover{background:#fff!important;transform:scale(1.03)}
.btn.round{width:44px;height:44px!important;padding:0!important;justify-content:center;font-size:18px}
.btn-outline,.wso{border:0!important;border-radius:999px!important;letter-spacing:0!important;text-transform:none!important;background:rgba(255,255,255,.12)!important;color:#fff!important;padding:11px 26px!important;font-weight:600}

/* Sign in: a quiet glass card, soft fields, one white pill */
.signin{background:rgba(28,28,30,.72)!important;-webkit-backdrop-filter:blur(40px) saturate(180%);backdrop-filter:blur(40px) saturate(180%);border-radius:24px!important;box-shadow:inset 0 0 0 .5px var(--hair),0 30px 80px rgba(0,0,0,.5)}
.signin h1{font-weight:700!important;font-size:30px!important}
.field,.pin input{border:0!important;border-radius:12px!important;background:rgba(255,255,255,.08)!important;box-shadow:inset 0 0 0 .5px var(--hair)}
.field:focus,.pin input:focus{box-shadow:inset 0 0 0 2px rgba(255,255,255,.7)!important}
.btn-red{border-radius:999px!important;background:#fff!important;color:#000!important;font-weight:600!important}
.btn-red:hover{background:rgba(255,255,255,.88)!important}
.note{color:rgba(255,255,255,.5)!important}
.wordmark{letter-spacing:-.02em!important}
/* Menu: centered top bar on the Mac (like the Apple TV app), floating glass tab bar on phones */
.shell{display:block!important;position:relative}
.rail,.rail:hover{position:fixed!important;top:0;left:0;right:0;width:auto!important;height:64px;z-index:40;flex-direction:row!important;align-items:center;justify-content:space-between;gap:0!important;padding:0 72px 0 92px!important;border:0!important;background:transparent!important;-webkit-app-region:drag;transition:background .3s,box-shadow .3s;overflow:visible!important}
.rail.solid{background:rgba(12,12,14,.72)!important;-webkit-backdrop-filter:blur(30px) saturate(180%);backdrop-filter:blur(30px) saturate(180%);box-shadow:inset 0 -.5px 0 var(--hair)}
.rail .mark{width:auto!important;height:30px!important;margin:0!important;align-self:center!important;border-radius:7px}
.rail .tabs{position:absolute;left:50%;transform:translateX(-50%);display:flex;align-items:center;gap:2px;padding:4px;border-radius:999px;background:rgba(22,22,24,.55);box-shadow:inset 0 0 0 .5px rgba(255,255,255,.12);-webkit-backdrop-filter:blur(24px) saturate(170%);backdrop-filter:blur(24px) saturate(170%)}
.rail a{-webkit-app-region:no-drag;height:34px!important;margin:0!important;padding:0 15px!important;border-radius:999px!important;gap:0!important;font-size:14px!important;font-weight:600;color:rgba(255,255,255,.82)!important;background:transparent!important;transition:background .2s,color .2s}
.rail .tabs a svg{display:none}
.rail .tabs a span{opacity:1!important}
.rail .tabs a[data-k="search"]{order:99;padding:0 12px!important}
.rail .tabs a[data-k="search"] svg{display:block;width:17px;height:17px}
.rail .tabs a[data-k="search"] span,.rail .tabs a[data-k="library"]{display:none!important}
.rail .tabs a:hover{color:#fff!important;background:rgba(255,255,255,.1)!important}
.rail .tabs a.on{background:#fff!important;color:#000!important}
.rail .tend{display:flex;align-items:center;gap:6px;-webkit-app-region:no-drag}
.rail .tend a{padding:0 10px!important;height:36px!important;color:rgba(255,255,255,.75)!important}
.rail .tend a>span{display:none}
.rail .tend a svg{width:20px;height:20px}
.rail .tend a.off{opacity:.45}
.rail .me{margin:0!important;padding:0 4px!important}
.rail .me .av{width:32px!important;height:32px!important;border-radius:50%!important}
.rail .me .av span{opacity:1!important}
.detail .section .track{padding-left:0!important;padding-right:0!important}
.page{height:100vh!important}
.page:not([data-tab="home"]):not([data-tab="movies"]):not([data-tab="shows"]):not([data-tab="detail"]){padding-top:64px}
.livepage{height:calc(100vh - 64px)!important}

/* Billboard: full-bleed picture, the title big and quiet, one line of real facts */
.bb{height:min(80vh,780px)!important;margin-bottom:-90px!important}
.bbbg{width:100%!important;-webkit-mask-image:linear-gradient(0deg,transparent 0,#000 38%)!important;mask-image:linear-gradient(0deg,transparent 0,#000 38%)!important;transition:background-image .5s var(--ease)!important}
.bbbg:after{background:linear-gradient(180deg,rgba(0,0,0,.55) 0,transparent 170px),linear-gradient(90deg,rgba(0,0,0,.82) 0,rgba(0,0,0,.55) 30%,rgba(0,0,0,.15) 55%,transparent 72%)!important}
.bbm,.bbd,.meta,.desc,.cast{text-shadow:0 1px 14px rgba(0,0,0,.55)}
.bbin{top:auto!important;bottom:140px!important;left:64px!important;width:min(560px,48%)!important}
.bbt{font-size:56px!important;font-weight:700!important;line-height:1!important;margin:0 0 12px!important}
.bbt img{max-height:120px!important;max-width:420px!important}
.bbm{color:rgba(255,255,255,.66)!important;font-size:15px!important;font-weight:500}
.bbd{color:rgba(255,255,255,.82)!important;font-size:16px!important;line-height:1.45!important;-webkit-line-clamp:3!important}
.bbb{margin-top:20px!important;gap:10px!important}
.bbb .btn{height:46px!important;padding:0 24px!important;font-size:16px!important}
.nvgen{padding:110px 64px 0!important}
.nvgen .nvname{font-size:34px!important;font-weight:700!important;letter-spacing:-.025em}
.nvgen button{border:0!important;background:rgba(255,255,255,.1)!important;border-radius:999px!important;font-weight:600!important;color:rgba(255,255,255,.85)!important}
.nvgen button:hover,.nvgen button.on{background:#fff!important;color:#000!important}

/* Title page: same full-bleed picture, a round back button */
.detail .hero{margin:0!important;border-radius:0!important;height:86vh!important;min-height:560px!important}
.detail .hero .bg{-webkit-mask-image:linear-gradient(0deg,transparent 0,#000 30%);mask-image:linear-gradient(0deg,transparent 0,#000 30%)}
.detail .hero .shade{background:linear-gradient(180deg,rgba(0,0,0,.55) 0,transparent 170px),linear-gradient(90deg,rgba(0,0,0,.82) 0,rgba(0,0,0,.55) 30%,rgba(0,0,0,.15) 55%,transparent 72%)!important}
.detail .hero::after{content:'';position:absolute;left:0;right:0;bottom:-1px;height:42%;background:linear-gradient(0deg,#0b0c10 0,rgba(11,12,16,.85) 30%,transparent);pointer-events:none;z-index:1}
.detail .hero .info{z-index:2}
.detail .hero .info{left:64px!important;bottom:72px!important;max-width:580px!important}
.detail #back{position:fixed;top:10px;left:136px;z-index:41;margin:0!important}
.detail .hero{background:transparent!important}
.detail .section{margin-left:64px!important;margin-right:64px!important}.detail .section h3{margin-left:0!important}
#pl-seek[style*="hidden"]{display:none!important}
.htitle{font-weight:700!important;font-size:56px!important;line-height:1!important}
/* 6 Dec 2026 – Movies and TV Shows: genres as text tabs with the red underline (same as the season tabs) */
.nvgen{gap:2px!important;flex-wrap:nowrap!important;overflow-x:auto;scrollbar-width:none;padding-top:96px!important}.nvgen::-webkit-scrollbar{display:none}
.nvgen .nvname{display:none}
.nvgen button{position:relative;flex:none;background:transparent!important;border:0!important;border-radius:999px!important;padding:9px 16px 12px!important;color:#b4b4ba!important;font-size:17px;font-weight:500!important;transition:color .18s var(--fof-ease),background-color .18s var(--fof-ease)}
.nvgen button:after{content:"";position:absolute;left:24%;right:24%;bottom:3px;height:3px;border-radius:3px;background:#E50914;transform:scaleX(0);opacity:0;transition:transform .22s var(--fof-ease),opacity .22s var(--fof-ease)}
.nvgen button.on{color:#fff!important;font-weight:600!important;background:transparent!important}.nvgen button.on:after{transform:none;opacity:1}
.nvgen button:hover,.nvgen button:focus-visible{background:rgba(255,255,255,.12)!important;color:#fff!important}
/* 6 Dec 2026 – Sports, refined split view: calm dark rows, logos and scores, a quiet red dot for live, white focus,
   sports as text tabs with the red underline */
.sports .chips{display:flex;gap:2px!important;flex-wrap:nowrap;overflow-x:auto;scrollbar-width:none}.sports .chips::-webkit-scrollbar{display:none}
.sports .chips button{position:relative;flex:none;background:transparent!important;border:0!important;border-radius:999px;padding:9px 16px 12px!important;color:#b4b4ba!important;font-size:16px;font-weight:500}
.sports .chips button:after{content:"";position:absolute;left:24%;right:24%;bottom:3px;height:3px;border-radius:3px;background:#E50914;transform:scaleX(0);opacity:0;transition:transform .22s var(--fof-ease),opacity .22s var(--fof-ease)}
.sports .chips button.on{color:#fff!important;font-weight:600}.sports .chips button.on:after{transform:none;opacity:1}
.sports .chips button:hover{background:rgba(255,255,255,.12)!important;color:#fff!important}
.spc{background:#16161a!important;box-shadow:inset 0 0 0 1px #ffffff14;outline:0!important;border-radius:12px!important;transition:transform .25s var(--fof-ease),background-color .14s}
.spc .spt{background:transparent!important;color:inherit}
.spc .spl,.spc .sps{background:transparent!important}
.spc.sel,.spc:hover{background:#fff!important;color:#0b0b0d;transform:scale(1.02)}.spc.sel small,.spc:hover small,.spc.sel .spl,.spc:hover .spl{color:#55555c!important}
.spc .live{background:transparent!important;color:inherit!important;padding:0!important;font-weight:600}.spc .live:before,.spsc .live:before{content:"";display:inline-block;width:7px;height:7px;border-radius:50%;background:#E50914;margin-right:6px;vertical-align:1px}
.spsec{font-weight:600;letter-spacing:0!important;text-transform:none}
.spbig{border-radius:14px!important;box-shadow:inset 0 0 0 1px #ffffff14}
.spinfo>div{background:#16161a!important;box-shadow:inset 0 0 0 1px #ffffff14;border-radius:12px!important}
.spsc .live{background:transparent!important;padding:0!important}
/* 6 Dec 2026 – Who's watching: soft color wash of the focused profile, FOF TV kicker over the title, ring with a gap */
@property --wash{syntax:"<color>";inherits:true;initial-value:#2a2040}
.who.wv{--wash:#2a2040;transition:--wash .6s var(--fof-ease);background:#0b0b0d!important}
.wv .wwall{display:none!important}
.wv .wshade{background:radial-gradient(ellipse 70% 60% at 50% 45%,color-mix(in srgb,var(--wash) 55%,transparent),color-mix(in srgb,var(--wash) 14%,transparent) 55%,transparent 80%)!important}
.wv .wordmark{position:relative!important;top:auto!important;left:auto!important;color:rgba(255,255,255,.7)!important;font-size:15px!important;font-weight:600!important;letter-spacing:.2em!important;margin:0 0 8px}
.wv h1{font-weight:600!important;font-size:46px!important;letter-spacing:-.02em!important}
.wv .tile .av{transition:transform .32s var(--fof-ease),outline-color .18s;outline:4px solid transparent;outline-offset:7px}
.wv .tile:hover .av,.wv .tile:focus .av,.wv .tile:focus-visible .av{outline-color:#fff;transform:scale(1.08);box-shadow:none!important}
.wv .tile .av{margin-bottom:22px}
.wv .tile .wn{color:#9a9aa0;transition:color .18s}.wv .tile:hover .wn,.wv .tile:focus .wn{color:#fff;font-weight:600}
.wv .tile:focus{outline:none}
.wv .wso{background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.2);border-radius:999px;padding:10px 24px;color:#c9c9cf;letter-spacing:0;text-transform:none}
@media (max-width: 820px){.nvgen{padding-top:56px!important}.nvgen button{font-size:15px}.wv h1{font-size:30px!important}}
.meta{color:rgba(255,255,255,.66)!important;font-size:15px!important;font-weight:500;gap:0!important}
.meta span+span:before{content:'·';margin:0 7px;color:rgba(255,255,255,.4)}
.desc{color:rgba(255,255,255,.82)!important;font-size:16px!important}
.cast{color:rgba(255,255,255,.5)!important;font-size:13px!important}
.cast b{color:rgba(255,255,255,.7)!important;font-weight:600!important}

/* Rows and cards: soft corners, a calm lift with a white ring on hover/focus */
.row h2,.section h3{font-size:21px!important;font-weight:700!important;color:#fff!important;margin-left:64px!important}
.track{padding-left:64px!important;padding-right:64px!important;gap:14px!important}
.card,.card.nv{border-radius:12px!important;outline:0!important;box-shadow:0 0 0 0 transparent;transition:transform .35s var(--ease),box-shadow .35s var(--ease)!important}
.card:hover,.card:focus,.card.nv:hover,.card.nv:focus{transform:scale(1.045)!important;box-shadow:0 0 0 3px #fff,0 18px 40px rgba(0,0,0,.55)!important;z-index:3}
.card.nv .nt{font-weight:700!important;font-size:17px!important;letter-spacing:-.015em}
.card .prog{height:3px!important;background:rgba(255,255,255,.3)!important;left:12px!important;right:12px!important;bottom:9px!important}
.card .prog i{background:#fff!important}
.card .cw-det{border-radius:999px!important;background:rgba(30,30,32,.7)!important;-webkit-backdrop-filter:blur(16px);backdrop-filter:blur(16px);font-weight:600!important}
.tag10{display:none!important}
.arrow{width:44px!important;height:44px!important;border-radius:50%!important;background:rgba(30,30,32,.7)!important;-webkit-backdrop-filter:blur(20px);backdrop-filter:blur(20px);font-size:18px!important;display:flex!important;align-items:center;justify-content:center;color:#fff}

/* Sheets and toasts: frosted glass */
.sheet{background:rgba(24,24,26,.82)!important;-webkit-backdrop-filter:blur(40px) saturate(180%);backdrop-filter:blur(40px) saturate(180%);border:0!important;box-shadow:0 30px 80px rgba(0,0,0,.55)!important}
.sheet-bg .sheet{border-radius:22px!important;height:calc(100% - 24px)!important;margin:12px!important}
.sheet .kick{font-size:13px!important;font-weight:600!important;color:rgba(255,255,255,.5)!important}
.sheet .sx{background:rgba(255,255,255,.1)!important;width:32px!important;height:32px!important;font-size:13px!important;display:flex;align-items:center;justify-content:center;color:rgba(255,255,255,.8)!important}
.sheet .src{border-radius:12px!important;border-bottom-color:var(--hair)!important}
.sheet .src:hover{background:rgba(255,255,255,.07)!important}
#toast{border-radius:999px!important;background:rgba(36,36,38,.86)!important;-webkit-backdrop-filter:blur(30px);backdrop-filter:blur(30px);font-weight:500;box-shadow:0 12px 40px rgba(0,0,0,.5)!important}
.handoff,.nextcard{border-radius:20px!important;background:rgba(30,30,32,.78)!important;-webkit-backdrop-filter:blur(30px) saturate(170%);backdrop-filter:blur(30px) saturate(170%)}
.handoff .hx small,.nextcard small{color:rgba(255,255,255,.55)!important;font-weight:600!important;font-size:12px!important}
.handoff img,.nextcard img{border-radius:10px!important}

/* Player: controls on one floating glass panel, white progress, drawn icons */
#pl-ui .pl-top{background:linear-gradient(180deg,rgba(0,0,0,.6),transparent)}
#pl-back{font-size:0}#pl-back:before{content:'';display:inline-block;width:20px;height:20px;background:#fff;-webkit-mask:${url(IC.chevl)} center/contain no-repeat;mask:${url(IC.chevl)} center/contain no-repeat}
#pl-back{background:rgba(30,30,32,.55)!important;-webkit-backdrop-filter:blur(20px);backdrop-filter:blur(20px)}
#pl-title{font-weight:700!important;letter-spacing:-.02em}
.pl-bottom{margin:0 24px 24px;padding:14px 18px 10px!important;border-radius:24px;background:rgba(30,30,32,.55);-webkit-backdrop-filter:blur(30px) saturate(170%);backdrop-filter:blur(30px) saturate(170%);box-shadow:inset 0 0 0 .5px var(--hair)}
.pl-icon{font-size:24px!important;width:44px!important;height:44px!important;color:#fff}
.pl-icon:hover{background:rgba(255,255,255,.12)!important}
#pl-play{font-size:28px!important}
.pl-pill{border-radius:999px!important;background:rgba(255,255,255,.14)!important;font-weight:600!important;height:36px!important}
.pl-pill:hover{background:rgba(255,255,255,.26)!important;color:#fff!important}
#pl-pos,#pl-knob{background:#fff!important}
#pl-seek:before{height:4px!important;background:rgba(255,255,255,.22)!important}
#pl-buf{background:rgba(255,255,255,.32)!important}
#pl-time{font-variant-numeric:tabular-nums;color:rgba(255,255,255,.75);font-size:13px;font-weight:500}
#pl-time .tsep{color:rgba(255,255,255,.35)}
#pl-vol{accent-color:#fff}
.ps-line i{background:#fff!important}

/* Library (phones) */
.lib{padding:22px 16px 40px;max-width:720px;margin:0 auto}
.lib h1{font-size:34px;font-weight:700;margin:6px 4px 18px}
.lgrp{background:rgba(255,255,255,.07);border-radius:14px;overflow:hidden;margin-bottom:22px}
.lrow{display:flex;align-items:center;gap:14px;width:100%;padding:12px 16px;text-align:left;color:#fff}
.lrow+.lrow{box-shadow:inset 58px .5px 0 -58px var(--hair)}
.lrow+.lrow{border-top:.5px solid var(--hair)}
.lrow .li{width:30px;height:30px;border-radius:8px;background:rgba(255,255,255,.12);display:flex;align-items:center;justify-content:center;flex:none;overflow:hidden}
.lrow .li svg{width:18px;height:18px}.lrow .li [class^="ic-"]{font-size:17px}
.lrow .li.av>*{width:100%;height:100%;font-weight:700}
.lrow .lt{flex:1;min-width:0;display:flex;flex-direction:column}
.lrow .lt b{font-size:16px;font-weight:500}.lrow .lt small{font-size:13px;color:rgba(255,255,255,.5);margin-top:1px}
.lrow>.ic-chevr{font-size:14px;color:rgba(255,255,255,.35)}
.sw{width:50px;height:30px;border-radius:15px;background:rgba(255,255,255,.18);position:relative;flex:none;transition:background .2s}
.sw i{position:absolute;top:2px;left:2px;width:26px;height:26px;border-radius:50%;background:#fff;transition:transform .25s var(--ease);box-shadow:0 2px 6px rgba(0,0,0,.3)}
.sw.on{background:#34C759}.sw.on i{transform:translateX(20px)}

@media (min-width:821px) and (hover:hover){.rail .tabs a[data-k="library"]{display:none!important}}
@media (max-width:820px),(hover:none) and (pointer:coarse){
  .rail,.rail:hover{top:auto!important;left:12px!important;right:12px!important;bottom:calc(8px + env(safe-area-inset-bottom))!important;height:62px!important;padding:0 6px!important;border-radius:31px;background:rgba(28,28,30,.74)!important;-webkit-backdrop-filter:blur(30px) saturate(180%);backdrop-filter:blur(30px) saturate(180%);box-shadow:inset 0 0 0 .5px rgba(255,255,255,.12),0 10px 30px rgba(0,0,0,.45)!important}
  .rail .mark,.rail .tend{display:none!important}
  .rail .tabs{position:static;transform:none;width:100%;background:transparent;-webkit-backdrop-filter:none;backdrop-filter:none;padding:0;justify-content:space-around}
  .rail .tabs a{flex:1;flex-direction:column!important;justify-content:center;height:56px!important;padding:0!important;gap:2px!important;font-size:10px!important;font-weight:600;color:rgba(255,255,255,.48)!important;background:transparent!important}
  .rail .tabs a svg{display:block!important;width:24px!important;height:24px!important}
  .rail .tabs a span{display:block!important;font-size:10px!important}
  .rail .tabs a[data-k="search"]{order:99;padding:0!important}
  .rail .tabs a[data-k="shows"],.rail .tabs a[data-k="movies"],.rail .tabs a[data-k="mylist"],.rail .tabs a[data-k="downloads"]{display:none!important}
  .rail .tabs a[data-k="library"]{display:flex!important}
  .rail .tabs a[data-k="search"] span{display:block!important}
  body::after{content:"";position:fixed;left:0;right:0;bottom:0;height:calc(110px + env(safe-area-inset-bottom));background:linear-gradient(0deg,rgba(0,0,0,.85),transparent);pointer-events:none;z-index:39}
  #player:not(.hidden)~#toast{bottom:24px!important}
  .rail .tabs a.on,.rail .tabs a:hover{background:transparent!important;color:#fff!important}
  .rail .tabs a.on svg{filter:drop-shadow(0 0 10px rgba(255,255,255,.25))}
  .page,.page:not([data-tab="home"]):not([data-tab="movies"]):not([data-tab="shows"]):not([data-tab="detail"]){height:100%!important;padding-top:env(safe-area-inset-top)}
  .page{padding-bottom:calc(96px + env(safe-area-inset-bottom))!important}
  .livepage{height:auto!important}
  .bb{height:min(74vh,620px)!important;margin-bottom:-30px!important}
  .bbbg{opacity:1!important;-webkit-mask-image:linear-gradient(0deg,transparent 0,#000 46%)!important;mask-image:linear-gradient(0deg,transparent 0,#000 46%)!important}
  .bbbg:after{background:linear-gradient(0deg,rgba(0,0,0,.55) 0,transparent 55%)!important}
  .bbin{left:18px!important;right:18px!important;bottom:52px!important;width:auto!important}
  .bbt{font-size:36px!important}.bbt img{max-height:76px!important;max-width:78%!important}
  .bbm{font-size:13px!important}.bbd{display:none!important}
  .bbb{display:flex!important;flex-wrap:nowrap!important}
  .bbb #bbplay{flex:1;justify-content:center;height:48px!important;border-radius:14px!important;font-size:16px!important}
  .bbb #bbinfo{width:48px;height:48px!important;padding:0!important;border-radius:14px!important;font-size:0!important;justify-content:center}
  .bbb #bbinfo:before{content:'';width:22px;height:22px;background:#fff;-webkit-mask:${url(IC.info)} center/contain no-repeat;mask:${url(IC.info)} center/contain no-repeat}
  .nvgen{padding:calc(70px + env(safe-area-inset-top)) 16px 0!important}
  .nvgen .nvname{font-size:28px!important}
  .row h2,.section h3{font-size:19px!important;margin-left:16px!important}
  .track{padding-left:16px!important;padding-right:16px!important;gap:10px!important}
  .card:hover,.card:focus,.card.nv:hover,.card.nv:focus{transform:none!important;box-shadow:none!important}
  .card.nv{border-radius:10px!important}
  .detail .hero{height:auto!important;min-height:600px!important}
  .detail .hero .info{left:auto!important;bottom:auto!important;padding:300px 18px 24px!important;max-width:none!important}
  .detail .hero .shade{background:linear-gradient(0deg,#000 0,rgba(0,0,0,.4) 45%,transparent 70%)!important}
  .detail #back{left:14px;top:calc(10px + env(safe-area-inset-top))}
  .detail .section{margin-left:16px!important;margin-right:16px!important}
  .htitle{font-size:36px!important}
  .detail .btns{flex-wrap:nowrap}
  .detail #dplay{flex:1;justify-content:center;border-radius:14px!important;height:48px!important}
  .detail #mlb,.detail #trl{border-radius:14px!important;height:48px!important}
  .sheet-bg .sheet{border-radius:22px 22px 0 0!important;height:auto!important;margin:0!important}
  .pl-bottom{margin:0 10px calc(10px + env(safe-area-inset-bottom))!important;padding:12px 14px 8px!important}
  #toast{bottom:calc(92px + env(safe-area-inset-bottom))!important}
  .handoff{bottom:calc(84px + env(safe-area-inset-bottom))!important}
}`;
  document.head.appendChild(st);
})();

// ------------------------------------------------------------------ TV remote (Dec 2026)
// On the TV the guest screens run inside FOF TV's web view (its user agent ends in "FOFTV"). The remote's arrows move
// between cards and buttons, OK opens, Back closes what is open, and web players open in the TV's own full-screen
// player (window.FofTV), where OK pauses and Left/Right jump 10 s.
const TVMODE = /FOFTV/.test(navigator.userAgent);
if (TVMODE) {
  document.body.classList.add('tv');
  const focusables = () => [...document.querySelectorAll('button, summary, select, a[href], a[data-k], input, [tabindex="0"], .card, .spc, .src, .lrow')]
    .filter(e => { const r = e.getBoundingClientRect(); return r.width > 4 && r.height > 4 && !e.disabled && getComputedStyle(e).visibility !== 'hidden' && !e.closest('[hidden]'); })
    .filter(e => {
      const top = document.querySelector('.sheet-bg:last-of-type'); if(top)return top.contains(e);
      if(!$('#player').classList.contains('hidden')&&!$('#player').classList.contains('mini')){
        if(videoOptions.open)return optionPanel.contains(e)||e===cnMoreSummary;
        return $('#player').contains(e);
      }
      return true;
    });
  const centre = r => [r.left + r.width / 2, r.top + r.height / 2];
  function move(dir) {
    // Left/Right inside a row: the next card is the neighbour. Measuring every element on the page on each press forced
    // layout of off-screen rows too (and undid their content-visibility); the full search stays for everything else.
    const ac = document.activeElement, tr = ac && ac.parentElement && ac.parentElement.classList.contains('track') ? ac.parentElement : null;
    if (tr && (dir === 'ArrowRight' || dir === 'ArrowLeft') && !document.querySelector('.sheet-bg')) {
      const n = dir === 'ArrowRight' ? ac.nextElementSibling : ac.previousElementSibling;
      if (n && n.matches('.card, .spc, .src, .lrow, button, a[href], [tabindex="0"]')) {
        if (!n.hasAttribute('tabindex')) n.setAttribute('tabindex', '0');
        n.focus({ preventScroll: true }); n.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' }); return;
      }
    }
    const all = focusables(); if (!all.length) return;
    const cur = document.activeElement && all.includes(document.activeElement) ? document.activeElement : null;
    if (!cur) { const f = all.find(e => e.classList.contains('on')) || all[0]; if (!f.hasAttribute('tabindex')) f.setAttribute('tabindex', '0'); f.focus(); return; }
    const [cx, cy] = centre(cur.getBoundingClientRect());
    let best = null, bestScore = Infinity;
    for (const e of all) {
      if (e === cur) continue;
      const [x, y] = centre(e.getBoundingClientRect()), dx = x - cx, dy = y - cy;
      const ok = dir === 'ArrowRight' ? dx > 8 : dir === 'ArrowLeft' ? dx < -8 : dir === 'ArrowDown' ? dy > 8 : dy < -8;
      if (!ok) continue;
      const along = dir === 'ArrowLeft' || dir === 'ArrowRight' ? Math.abs(dx) : Math.abs(dy);
      const across = dir === 'ArrowLeft' || dir === 'ArrowRight' ? Math.abs(dy) : Math.abs(dx);
      const score = along + across * 3;
      if (score < bestScore) { bestScore = score; best = e; }
    }
    if (best) { if (!best.hasAttribute('tabindex')) best.setAttribute('tabindex', '0'); best.focus({ preventScroll: true }); best.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' }); }
  }
  document.addEventListener('keydown', e => {
    if (!document.querySelector('.sheet-bg') && webPlayers?.remote?.(e.key)) {
      e.preventDefault(); e.stopImmediatePropagation(); return;
    }
    if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT' || e.target===cnSeek) && (e.key === 'ArrowLeft' || e.key === 'ArrowRight')) return;
    if (/^Arrow/.test(e.key)) {
      e.preventDefault(); e.stopImmediatePropagation();
      if(!$('#player').classList.contains('hidden')&&!document.querySelector('.sheet-bg')){
        const idle=$('#player').classList.contains('idle');poke();
        if(idle&&$('#player').classList.contains('cinemaDirect')){$('#pl-play').focus({preventScroll:true});return;}
      }
      move(e.key);
    }
    else if (e.key === 'Enter' && document.activeElement && !/^(BUTTON|A|INPUT)$/.test(document.activeElement.tagName)) { e.preventDefault(); document.activeElement.click(); }
  }, true);
  // Back on the remote: close the top panel, then the player, then the title page. False: nothing left to close.
  window.fofBack = () => {
    const profile=document.getElementById('profileMenu');if(profile){profile.dismissProfile();return true;}
    const sheets = document.querySelectorAll('.sheet-bg'); if (sheets.length) { const sheet=sheets[sheets.length-1]; if(sheet.dismissChannels)sheet.dismissChannels();else sheet.remove(); return true; }
    if (!$('#player').classList.contains('hidden')) {
      if(videoOptions.open&&!webPlayers?.active){videoOptions.open=false;cnMoreSummary.focus();poke();return true;}
      if(!webPlayers?.remote?.('Back'))closePlayer();
      return true;
    }
    if (current === 'detail') { goBack(); return true; }
    if (current !== 'home') { go('home'); return true; }
    return false;
  };
}

// ------------------------------------------------------------------ first-time setup for guests (Dec 2026)
// Five questions on the first sign-in shape the guest's Home: who they watch with, moods, three favorites, teams, and
// two preferences. Saved with their guest profile (fof_onboard), so it follows them to every device.
const MOODS = [
  { k: 'edge', t: 'Edge of my seat', s: 'Thrillers, crime, action', row: 'Edge of your seat', g: ['Thriller', 'Crime', 'Action'], c: '#3a0d10', img: 'tt0468569' },
  { k: 'laugh', t: 'Make me laugh', s: 'Comedy, sitcoms', row: 'Something to laugh at', g: ['Comedy'], c: '#2b2410', img: 'tt0113118' },
  { k: 'true', t: 'True stories', s: 'Docs, biopics', row: 'True stories', g: ['Documentary', 'Biography'], c: '#0f2a24', img: 'tt8420184' },
  { k: 'mind', t: 'Mind-bending', s: 'Sci-fi, mysteries', row: 'Mind-bending', g: ['Sci-Fi', 'Mystery'], c: '#1a1630', img: 'tt1375666' },
  { k: 'feel', t: 'Feel-good', s: 'Romance, light dramas', row: 'Feel-good picks', g: ['Romance', 'Drama'], c: '#30131f', img: 'tt0454921' },
  { k: 'faith', t: 'Faith and family', s: 'Uplifting, all ages', row: 'Faith and family', g: ['Family', 'Animation'], c: '#142334', img: 'tt9471404' }
];
const ROOMS = [
  { k: 'me', t: 'Just me', s: 'Everything is on the table' },
  { k: 'partner', t: 'Me and my partner', s: 'Date-night picks rise to the top' },
  { k: 'family', t: 'The whole family', s: 'Family-friendly first, kids\' picks included' },
  { k: 'friends', t: 'Friends', s: 'Big games and group watches' }
];
const SPORTS = [
  { k: 'basketball', t: 'Basketball', s: 'NBA, WNBA', c: '#33190c', img: 'tt8009428' },
  { k: 'nfl', t: 'Football', s: 'NFL', c: '#0f1d33', img: 'tt0210945' },
  { k: 'soccer', t: 'Soccer', s: 'Premier League, Champions League and more', c: '#0f2a1a', img: 'tt10986410' },
  { k: 'boxing', t: 'Boxing and fights', s: 'Big fight nights', c: '#2e0e10', img: 'tt3076658' }
];
const teamSport = t => sportForLeague(['', '', t.path || '']);
const TEAM_PICKS = ['New York Knicks', 'Indiana Pacers', 'Los Angeles Lakers', 'Boston Celtics', 'Golden State Warriors', 'Indianapolis Colts', 'Dallas Cowboys', 'Kansas City Chiefs', 'Arsenal', 'Liverpool', 'Manchester United', 'Real Madrid', 'Barcelona', 'Paris Saint-Germain'];
function showOnboarding(edit) {
  const prev = acct.onboard || {};
  const st = { room: prev.room || 'me', moods: new Set(prev.moods || []), favs: new Map((prev.favs || []).map(f => [f.id, f])), teams: new Set(acct.favTeams || []), teamInfo: {}, sports: new Set(prev.sports || []), subs: prev.subs !== false, next: prev.next !== false };
  const name = (acct.profile && acct.profile.name) || 'there';
  const wrap = document.createElement('div'); wrap.className = 'onb';
  wrap.innerHTML = `<div class="onb-in"><div class="onb-top"><span class="onb-logo">FOF TV</span><div class="onb-dots">${'<i></i>'.repeat(6)}</div></div><div class="onb-body" id="ob"></div>
    <div class="onb-bar"><button class="onb-ghost" id="obb">Back</button><button class="onb-cta" id="obn">Continue</button></div></div>`;
  document.body.appendChild(wrap);
  let step = 0, posters = null, teams = null, q = '';
  const body = $('#ob', wrap);
  const head = (eb, h, sub) => `<p class="onb-eb">${eb}</p><h1>${h}</h1><p class="onb-sub">${sub}</p>`;
  async function draw() {
    wrap.querySelectorAll('.onb-dots i').forEach((d, i) => d.classList.toggle('on', i <= step));
    $('#obb', wrap).style.visibility = step ? 'visible' : 'hidden';
    $('#obn', wrap).textContent = step === 5 ? (edit ? 'Save' : 'Build my Home') : 'Continue';
    if (step === 0) {
      body.innerHTML = head(edit ? 'YOUR PICKS' : 'WELCOME, ' + esc(name.toUpperCase()), 'Who\'s usually watching with you?', 'We\'ll keep what we show right for the room.') +
        `<div class="onb-g2">${ROOMS.map(r => `<button class="onb-opt${st.room === r.k ? ' on' : ''}" data-r="${r.k}"><b>${esc(r.t)}</b><span>${esc(r.s)}</span></button>`).join('')}</div>`;
      body.querySelectorAll('[data-r]').forEach(b => b.onclick = () => { st.room = b.dataset.r; body.querySelectorAll('[data-r]').forEach(x => x.classList.toggle('on', x === b)); });
    } else if (step === 1) {
      body.innerHTML = head('YOUR TASTE', 'What do you reach for?', 'Pick any that sound like you.') +
        `<div class="onb-g3">${MOODS.map(m => `<button class="onb-mood onb-photo${st.moods.has(m.k) ? ' on' : ''}" data-m="${m.k}" style="background-color:${m.c};background-image:linear-gradient(180deg,rgba(0,0,0,.05) 20%,rgba(0,0,0,.82)),url('${bgOf(m.img)}')"><b>${esc(m.t)}</b><span>${esc(m.s)}</span></button>`).join('')}</div>`;
      body.querySelectorAll('[data-m]').forEach(b => b.onclick = () => { const k = b.dataset.m; st.moods.has(k) ? st.moods.delete(k) : st.moods.add(k); b.classList.toggle('on', st.moods.has(k)); });

    } else if (step === 2) {
      body.innerHTML = head('YOUR FAVORITES', 'Shows and movies you love.', 'Pick at least three. Search for anything that isn\'t here.') + '<input class="onb-search" id="obs" placeholder="Search shows and movies" autocomplete="off"><div class="onb-posters" id="obp"><div class="spin"></div></div>';
      if (!posters) {
        const [sr, mv] = await Promise.all([catalog('series'), catalog('movie')]);
        posters = []; for (let i = 0; i < 12; i++) { if (sr[i] && ttOf(sr[i].id)) posters.push(Object.assign({ type: 'series' }, sr[i])); if (mv[i] && ttOf(mv[i].id)) posters.push(Object.assign({ type: 'movie' }, mv[i])); }
        st.favs.forEach(f => { if (!posters.some(p => p.id === f.id)) posters.unshift({ id: f.id, name: f.name, type: f.type }); });
      }
      if (step !== 2) return;
      const box = $('#obp', body), sin = $('#obs', body);
      let shown = posters.slice(0, 24), seq = 0;
      sin.oninput = async () => {
        const n = sin.value.trim(), my = ++seq;
        if (n.length < 2) { shown = posters.slice(0, 24); return paint(); }
        const [mv, sr] = await Promise.all([catalog('movie', 'search=' + encodeURIComponent(n)), catalog('series', 'search=' + encodeURIComponent(n))]);
        if (my !== seq) return;
        shown = [...sr.map(x => Object.assign({ type: 'series' }, x)), ...mv.map(x => Object.assign({ type: 'movie' }, x))].filter(m => ttOf(m.id)).slice(0, 24);
        shown.forEach(m => { if (!posters.some(p => p.id === m.id)) posters.push(m); });
        paint();
      };
      const paint = () => {
      box.innerHTML = (shown.length ? '' : '<p class="onb-sub">Nothing by that name.</p>') + shown.map(m => `<button class="onb-post${st.favs.has(m.id) ? ' on' : ''}" data-p="${esc(m.id)}"><img loading="lazy" decoding="async" src="${esc(posterOf(m))}" alt="" onerror="this.remove()"><span>${esc(m.name)}</span></button>`).join('');
      box.querySelectorAll('[data-p]').forEach(b => b.onclick = () => {
        const m = posters.find(x => x.id === b.dataset.p); if (!m) return;
        if (st.favs.has(m.id)) st.favs.delete(m.id); else st.favs.set(m.id, { id: m.id, name: m.name, type: m.type });
        b.classList.toggle('on', st.favs.has(m.id));
      });
      };
      paint();
    } else if (step === 3) {
      body.innerHTML = head('YOUR SPORTS', 'Which sports do you watch?', 'We\'ll open Sports on what you follow.') +
        `<div class="onb-g2">${SPORTS.map(x => `<button class="onb-mood onb-photo${st.sports.has(x.k) ? ' on' : ''}" data-sp="${x.k}" style="background-color:${x.c};background-image:linear-gradient(180deg,rgba(0,0,0,.05) 20%,rgba(0,0,0,.82)),url('${bgOf(x.img)}')"><b>${esc(x.t)}</b><span>${esc(x.s)}</span></button>`).join('')}</div>`;
      body.querySelectorAll('[data-sp]').forEach(b => b.onclick = () => { const k = b.dataset.sp; st.sports.has(k) ? st.sports.delete(k) : st.sports.add(k); b.classList.toggle('on', st.sports.has(k)); });
    } else if (step === 4) {
      body.innerHTML = head('YOUR TEAMS', 'Who do you ride with?', 'Tap every team you follow. Their games go first in Sports and on your Home screen.') +
        '<input class="onb-search" id="obq" placeholder="Search any team" autocomplete="off"><div class="onb-teams" id="obt"><div class="spin"></div></div>';
      if (!teams) teams = await allTeams().catch(() => []);
      if (step !== 4) return;
      const box = $('#obt', body), inp = $('#obq', body);
      const inSport = t => !st.sports.size || st.sports.has(teamSport(t));
      const list = () => {
        const n = q.trim().toLowerCase();
        const chip = t => `<button class="onb-team${st.teams.has(favKey(t.name)) ? ' on' : ''}" data-k="${esc(favKey(t.name))}">${t.logo ? `<img src="${esc(t.logo)}" alt="" loading="lazy" onerror="this.style.visibility='hidden'">` : '<i></i>'}<span>${esc(t.short)}</span></button>`;
        let l, html;
        if (n.length >= 2) {
          const seenN = new Set(); l = teams.filter(t => (t.name.toLowerCase().includes(n) || (t.short || '').toLowerCase().includes(n)) && !seenN.has(t.name) && seenN.add(t.name)).slice(0, 30);
          html = l.length ? '<div class="onb-tgrid">' + l.map(chip).join('') + '</div>' : '<p class="onb-sub">No team by that name.</p>';
        } else {
          // Every team of the leagues for the chosen sports, league by league (no sport picked: NBA, NFL, Premier League)
          const want = st.sports.size ? [...st.sports] : ['basketball', 'nfl', 'soccer'];
          const order = [['basketball', 'NBA'], ['basketball', 'WNBA'], ['nfl', 'NFL'], ['soccer', 'Premier League'], ['soccer', 'Champions League'], ['soccer', 'La Liga'], ['soccer', 'Serie A'], ['soccer', 'Bundesliga'], ['soccer', 'Ligue 1'], ['soccer', 'MLS']]
            .filter(([sp, lg]) => want.includes(sp) && (st.sports.size || ['NBA', 'NFL', 'Premier League'].includes(lg)));
          const shown = new Set(); l = [];
          html = order.map(([, lg]) => {
            const ts = teams.filter(t => t.league === lg && !shown.has(t.name) && shown.add(t.name)); l.push(...ts);
            return ts.length ? `<div class="onb-lg">${esc(lg)}</div><div class="onb-tgrid">${ts.map(chip).join('')}</div>` : '';
          }).join('') || '<p class="onb-sub">Search for your teams above.</p>';
          if (st.sports.has('boxing') && st.sports.size === 1) html = '<p class="onb-sub">Fight nights show up in Sports. Search above if you also follow a team.</p>';
        }
        box.innerHTML = html;
        box.querySelectorAll('[data-k]').forEach(b => b.onclick = () => {
          const k = b.dataset.k, t = l.find(x => favKey(x.name) === k);
          if (st.teams.has(k)) st.teams.delete(k); else { st.teams.add(k); if (t) st.teamInfo[k] = t; }
          b.classList.toggle('on', st.teams.has(k));
        });
      };
      inp.value = q; inp.oninput = () => { q = inp.value; list(); }; list();
    } else {
      const sw = (k, t, s) => `<button class="onb-sw" data-s="${k}"><span><b>${t}</b><small>${s}</small></span><i class="onb-tg${st[k] ? ' on' : ''}"></i></button>`;
      body.innerHTML = head('HOW YOU WATCH', 'A couple of preferences.', 'You can change these any time from your profile.') +
        sw('subs', 'English subtitles on', 'Shows and movies start with English subtitles') + sw('next', 'Play the next episode', 'Rolls on after a short countdown');
      body.querySelectorAll('[data-s]').forEach(b => b.onclick = () => { const k = b.dataset.s; st[k] = !st[k]; $('.onb-tg', b).classList.toggle('on', st[k]); });
    }
    const f = body.querySelector('.on, button'); if (f && TVMODE) f.focus();
  }
  $('#obb', wrap).onclick = () => { if (step > 0) { step--; draw(); } };
  $('#obn', wrap).onclick = async () => {
    if (step < 5) { step++; draw(); return; }
    const b = $('#obn', wrap); b.disabled = true; b.textContent = 'Building your Home';
    const p = { v: 1, room: st.room, moods: [...st.moods], sports: [...st.sports], favs: [...st.favs.values()].slice(0, 6), subs: st.subs, next: st.next, at: Date.now() };
    const ok = await saveProfile(files => {
      setStr(files, 'fof_onboard', 'v', JSON.stringify(p));
      const ks = (strOf(files, 'ipvio_sportfavs', 'k') || '').split('|').filter(Boolean).filter(k => st.teams.has(k));
      st.teams.forEach(k => { if (!ks.includes(k)) ks.push(k); });
      setStr(files, 'ipvio_sportfavs', 'k', ks.join('|'));
      const cl = v => String(v || '').replace(/[\t\n]/g, ' ');
      const ls = (strOf(files, 'ipvio_sporthub', 't') || '').split('\n').filter(x => x && st.teams.has(x.split('\t')[0]));
      Object.entries(st.teamInfo).forEach(([k, t]) => { if (!ls.some(x => x.split('\t')[0] === k)) ls.push([k, t.name, t.short, t.logo, t.path, t.id].map(cl).join('\t')); });
      setStr(files, 'ipvio_sporthub', 't', ls.join('\n'));
    }).catch(() => false);
    if (!ok) { b.disabled = false; b.textContent = edit ? 'Save' : 'Build my Home'; toast('Could not save. Check the connection and try again.'); return; }
    store.set(captionKey(), st.subs);
    if (st.sports.size === 1) { sportPick = [...st.sports][0]; store.set('sport', sportPick); }
    wrap.classList.add('out'); setTimeout(() => wrap.remove(), 260);
    renderShell('home');
    toast(edit ? 'Your picks are saved' : 'Your Home is ready, ' + name, 2400);
  };
  draw();
}
function guestMenu() {
  const bg = document.createElement('div'); bg.className = 'sheet-bg';
  bg.innerHTML = `<div class="sheet"><button class="sx" title="Close"><i class=ic-x></i></button><small class="kick">FOF TV</small><h2>${esc(acct.profile.name)}</h2><div class="lgrp"><button class="lrow" id="gmp"><span class="lt"><b>Edit my picks</b><small>Who you watch with, moods, favorites and teams</small></span><i class=ic-chevr></i></button><button class="lrow" id="gmo"><span class="lt"><b>Sign out</b><small>Use your passcode to come back</small></span><i class=ic-chevr></i></button></div></div>`;
  document.body.appendChild(bg); requestAnimationFrame(() => bg.classList.add('on'));
  bg.onclick = e => { if (e.target === bg || e.target.closest('.sx')) bg.remove(); };
  $('#gmp', bg).onclick = () => { bg.remove(); showOnboarding(true); };
  $('#gmo', bg).onclick = () => leaveGuest();
  if (TVMODE) $('#gmp', bg).focus();
}
// Home rows built from the answers: the room first, then "Because you love" for two favorites, then up to three moods
async function forYouRows(el, valid) {
  const p = acct.onboard; if (!el || !p) return;
  const seen = new Set((p.favs || []).map(f => f.id));
  const uniq = l => l.filter(m => m && m.id && ttOf(m.id) && !seen.has(m.id) && seen.add(m.id));
  const jobs = [];
  if (p.room === 'family') jobs.push(['Family movie night', () => catalog('movie', 'genre=Family')]);
  if (p.room === 'partner') jobs.push(['Date night', () => catalog('movie', 'genre=Romance')]);
  (p.favs || []).slice(0, 2).forEach(f => jobs.push(['Because you love ' + f.name, async () => {
    const m = await metaOf(f.type, f.id); const g = m && (m.genres || [])[0];
    return g ? (await catalog(f.type, 'genre=' + encodeURIComponent(g))).map(x => Object.assign({ type: f.type }, x)) : [];
  }]));
  (p.moods || []).forEach(k => { const md = MOODS.find(x => x.k === k); if (md) jobs.push([md.row + (GUEST ? ' for ' + acct.profile.name : ''), async () => {
    const [a, b] = await Promise.all([catalog('movie', 'genre=' + encodeURIComponent(md.g[0])), catalog('series', 'genre=' + encodeURIComponent(md.g[0]))]);
    const out = []; for (let i = 0; i < 15; i++) { if (a[i]) out.push(Object.assign({ type: 'movie' }, a[i])); if (b[i]) out.push(Object.assign({ type: 'series' }, b[i])); } return out;
  }]); });
  const lists = await Promise.all(jobs.map(([, f]) => f().catch(() => [])));
  if (!valid() || !el.isConnected) return;
  el.innerHTML = jobs.map(([title], i) => { const l = uniq(lists[i]).slice(0, 20); return l.length ? rowHtml(title, l.map(m => cardHtml(m, m.type)).join('')) : ''; }).join('');
  wireRows(el);
}
