// Run with node desktop/test/presence-pin.test.js
const assert = require('node:assert/strict');
const vm = require('node:vm');
const src = require('node:fs').readFileSync(__dirname + '/../renderer/app.js','utf8');
assert(!src.includes('document.body.appendChild(pin)'));
assert(src.includes('select.after(pin)'));
const logic = src.slice(src.indexOf('let presAt ='), src.indexOf('function drawWatchNow()'));
const owner = {id:'a', name:'Owner'}, other = {id:'b', name:'Naya'};
const posts = [], rows = [];
const ctx = {
  acct:{profiles:[owner,other],profile:owner,shareW:true},
  document:{createElement:()=>({}),body:{appendChild(){}},head:{appendChild(){}},addEventListener(){}},
  NATIVE:false, GUEST:null, current:'home', cur:null, innerWidth:900, drawWatchNow(){}, esc:s=>s,
  setInterval(){},setTimeout(){},clearTimeout(){},toast(){},
  sb:async (url,req)=>req ? posts.push(req.body) : rows
};
const run = code => vm.runInNewContext(code,ctx);
run(logic+';pinOwner=acct.profile;');
(async()=>{
  const button = run('pin');
  await run('pollPin()');
  assert.equal(posts[0].item_id,'');
  assert.ok(button.disabled);
  rows.push({profile_id:'b',name:'Naya',updated_at:new Date().toISOString()});
  await run('pollPin()');
  assert.match(button.innerHTML,/Invite/);
  await button.onclick();
  assert.match(posts.at(-1).avatar,/^together:\d+:b$/);
  const signal=posts.at(-1).avatar;
  run('pinExpanded=false;drawPin()');
  assert.match(button.innerHTML,/Online/);
  rows[0].updated_at=new Date(Date.now()-120000).toISOString();
  await run('pollPin()');
  assert.match(button.innerHTML,/Seen 2m/);
  assert.ok(button.disabled);
  ctx.acct.profile=other;
  rows.splice(0,1,{profile_id:'a',name:'Owner',avatar:signal,updated_at:new Date().toISOString()});
  run('pinOwner=acct.profile;pinSignal="";');
  await run('pollPin()');
  assert.match(button.innerHTML,/Accept/);
  await button.onclick();
  assert.match(posts.at(-1).avatar,/^ready:\d+:a$/);
  assert.ok(button.hidden);
  assert.equal(run('signalFor("together:100:b","b",90100)'),'');
  assert.equal(run('signalFor("together:100:b","c",110)'),'');
  ctx.acct.shareW=false;
  const n=posts.length;
  await run('idleAt=0;pollPin()');
  assert.equal(posts.length,n);
  run('resetPin(null)');
  assert.ok(button.hidden);
  console.log('Presence, privacy, targeted invites, acceptance and expiry passed');
})().catch(e=>{ console.error(e);process.exitCode=1; });
