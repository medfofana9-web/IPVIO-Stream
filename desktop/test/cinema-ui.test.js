// Validate the Cinema presentation's bounded cache and navigation visibility contract.
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const src = fs.readFileSync(__dirname + '/../renderer/app.js', 'utf8');
const cacheCode = src.slice(src.indexOf('const cache = new Map(), pendingJson'), src.indexOf('const catalog ='));
let calls = 0, fail = false, now = 1;
const ctx = {
  Date: { now: () => now },
  fetch: async url => { calls++; if (fail) { fail = false; return { ok: false, status: 503 }; }
    return { ok: true, json: async () => ({ url, calls }) }; }
};
vm.runInNewContext(cacheCode + '\nthis.get = getJson; this.cache = cache; this.pending = pendingJson;', ctx);
(async () => {
  const [a, b] = await Promise.all([ctx.get('same'), ctx.get('same')]);
  assert.equal(calls, 1);
  assert.equal(a, b);
  assert.equal(await ctx.get('same'), a);
  now += 100;
  assert.notEqual(await ctx.get('same', 1), a);
  fail = true;
  await assert.rejects(ctx.get('retry'), /503/);
  assert.equal(ctx.pending.size, 0);
  await ctx.get('retry');
  for (let i = 0; i < 200; i++) await ctx.get('item' + i);
  assert.equal(ctx.cache.size, 192);
  assert.equal(ctx.cache.has('same'), false);
  const nav = src.match(/const NAV = [^;]+;/)[0];
  const guest = src.match(/const GUEST_HIDE = [^;]+;/)[0];
  const routes = vm.runInNewContext(nav + guest + 'NAV.filter(([k]) => !GUEST_HIDE.includes(k)).map(([k]) => k).join(",")', { DL: true });
  assert.equal(routes, 'home,movies,shows,sports,search');
  assert.match(src, /pageEpoch !== epoch.*current !== 'detail'|epoch !== pageEpoch.*current !== 'detail'/);
  console.log('Cinema navigation, stale-detail guard, bounded cache, request deduplication, expiry and retry passed');
})().catch(e => { console.error(e); process.exitCode = 1; });
