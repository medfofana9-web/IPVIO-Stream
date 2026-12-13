// Deterministic delays. No provider accounts, cookies or playback required.
const assert = require('node:assert/strict');
const vm = require('node:vm');
const src = require('node:fs').readFileSync(__dirname+'/../renderer/app.js','utf8');
const code=src.slice(src.indexOf('function playbackChoices('),src.indexOf('function warmVod('));
async function run(d,e,expected,first,fast=true) {
  let now=0, result, time;
  const tasks=[];
  const setTimeout=(fn,ms)=>{const task={fn,ms};tasks.push(task);return task;};
  const delayed=([ms,kind])=>new Promise((resolve,reject)=>setTimeout(()=>{
    if(kind==='error')reject(Error('offline'));
    else resolve(kind?[{url:kind}]:[]);
  },ms));
  const context={setTimeout,clearTimeout:t=>t.stop=true,cur:null,
    acct:{addons:['dragon']},streamsFor:()=>delayed(d), webPlayers:{choices:()=>delayed(e)}};
  vm.runInNewContext(code,context);
  context.playbackChoices({},fast).then(list=>{time=now;result=list;});
  while(tasks.length){
    tasks.sort((a,b)=>a.ms-b.ms);
    const t=tasks.shift(); if(t.stop) continue;
    now=t.ms;t.fn();await new Promise(setImmediate);
  }
  assert.equal(time,expected);
  assert.equal(result[0]?.url,first);
  assert.equal(result.length,[d,e].filter(x=>x[1]&&x[1]!=='error').length);
  assert.equal(result.pendingWeb,undefined);
}
(async()=>{
  await run([90,'dragon'],[2500,'web'],90,'dragon');
  await run([12000,'dragon'],[120,'web'],1600,'web');
  await run([1250,'dragon'],[10,'web'],1250,'dragon');
  await run([100,'error'],[105,'web'],105,'web');
  await run([1900,'dragon'],[120,null],1900,'dragon');
  await run([200,null],[100,null],200,undefined);
  await run([4000,'dragon'],[10,'web'],4000,'dragon',false);
  console.log('VOD priority, fallback timing, late sources and manual source selection passed');
})().catch(e=>{console.error(e);process.exitCode=1});

// An idle frame reporting 0 before it starts should not erase the user's saved time.
const web = require('node:fs').readFileSync(__dirname+'/../renderer/web-sources.js','utf8');
const data=new Map(), frame={contentWindow:{}},buttons=[{},{},{}];
let handler, picked;
const env={URL,frameActions(){},acct:{profile:{id:'test'}},store:{get:(k,d)=>data.get(k)||d,set:(k,v)=>data.set(k,v)},
  document:{head:{appendChild(){}},createElement:()=>({querySelector:q=>q==='iframe'?frame:{},querySelectorAll:()=>buttons})},
  starting(){},window:{addEventListener:(_,fn)=>handler=fn},$:()=>({append(){}}),performance:{now:()=>900},
  setInterval(){},subtitleIdentity:()=>true,saveResume(){},closePlayer(){},sources:req=>picked=req.start};
vm.runInNewContext(web.slice(0,web.indexOf('function frameActions('))+';this.ws=WebSources;',env);
const episode={type:'series',id:'tt01',season:1,episode:1,start:1160000};
env.ws.note('series','tt01',{tmdbId:10});
env.ws.record('CineSrc',false);
(async()=>{
  const list=await env.ws.choices(episode);
  assert.equal(list[0].webPlayer,'CineSrc');
  env.ws.launch({list,req:episode,start:episode.start,idx:0},list[0]);
  assert.equal(new URL(frame.src).searchParams.get('continueprompt'),'false');
  const tick=p=>handler({source:frame.contentWindow,origin:'https://cinesrc.st',data:{type:'cinesrc:timeupdate',currentTime:p,duration:3670}});
  tick(0);buttons[1].onclick();assert.equal(picked,1160000);
  tick(1161);buttons[1].onclick();assert.equal(picked,1161000);
  assert.equal((await env.ws.choices({...episode,episode:2}))[0].webPlayer,'CineSrc');
})().catch(e=>{console.error(e);process.exitCode=1});

// Verify the frame overlay preserves existing actions and can be revealed after inactivity.
const overlayCode=web.slice(web.indexOf('function frameActions('));
let timer;
const element=()=>({
  children:[],classList:{contains(){return false},remove(){},add(){}},
  querySelector(){return null},setAttribute(){},addEventListener(){},contains(){return false},
  append(...children){this.children.push(...children)},replaceChildren(){this.children=[]}
});
const header=element(),panel=element(),menu=element(),box=element(),wake=element();
const tags={strong:{},'.screenProvider':{}};
panel.querySelector=s=>tags[s];
menu.querySelector=()=>panel;
box.isConnected=true;
box.querySelector=s=>s==='header'?header:element();
let resting=false;
box.classList.add=()=>resting=true;box.classList.remove=()=>resting=false;
const overlay={document:{createElement:t=>t==='details'?menu:wake},clearTimeout(){},setTimeout(fn,ms){assert.equal(ms,3000);timer=fn;}};
vm.runInNewContext(overlayCode,overlay);
const back=element(),pick=element(),next=element();
overlay.frameActions(box,back,pick,next,'Provider','Example');
assert.equal(header.children[0],back);
assert.equal(header.children[1],menu);
assert.deepEqual(panel.children,[next,pick]);
assert.equal(tags['.screenProvider'].textContent,'Provider');
timer();assert.equal(resting,true);
wake.onpointerenter({pointerType:'mouse'});assert.equal(resting,false);
menu.open=true;timer();assert.equal(resting,false);
console.log('Player overlay actions, auto-hide, pointer reveal and menu checks passed');

const testUI=()=>{
  const nodes=new Map(), commands=[];
  function node(k){
    if(!nodes.has(k))nodes.set(k,{
      classList:{add(){},remove(){},toggle(){}},style:{setProperty(){}},
      setAttribute(){},addEventListener(){},append(){},insertBefore(){},
      querySelector:node,click(){this.onclick()}
    });
    return nodes.get(k);
  }
  const box=node('box'), f=node('iframe'), a={box,position:1160};
  f.contentWindow={postMessage:(msg,origin)=>commands.push([msg.command,...msg.args,origin])};
  let restored=false;
  const app={document:{createElement:node,addEventListener(){},removeEventListener(){}},
    fmt:String,setTimeout(){},clearTimeout(){},players:{CineSrc:'https://cinesrc.st'},active:a};
  vm.runInNewContext(web.slice(web.indexOf('  function cinema('),web.indexOf('  let active;')),app);
  const event=app.cinema(a,f,{title:'Example',req:{type:'movie'}},()=>restored=true);
  const click=key=>node('[data-action="'+key+'"]').click();
  event('play',{}); event('timeupdate',{currentTime:1160,duration:3670});
  click('toggle');click('forward');click('rewind');click('tracks');
  assert.deepEqual(commands,[['pause','https://cinesrc.st'],['seek',1170,'https://cinesrc.st'],['seek',1150,'https://cinesrc.st']]);
  assert.ok(restored);
  assert.equal(node('.cinemaSeek').value,1150);
  app.active=null;click('toggle');assert.equal(commands.length,3);
  const embedded=new URL(env.ws.link('CineSrc',{...episode,fofCinema:true},42));
  assert.equal(embedded.searchParams.get('controls'),'true');
  assert.equal(embedded.searchParams.get('color'),'#f51c38');
  assert.equal(embedded.searchParams.get('t'),'1160');
  assert.equal(new URL(env.ws.link('CineSrc',episode,42)).searchParams.has('controls'),false);
  console.log('Cinema commands, seek, original control fallback, resume and stale player checks passed');
};
testUI();

{
  const menu={open:false,addEventListener(){},querySelector:()=>({focus(){}}),querySelectorAll:()=>[]};
  const settings={hidden:true};
  const node={classList:{add(){},remove(){},contains(){return false}},
    insertBefore(){},append(){},setAttribute(){},addEventListener(){},
    querySelector:s=>s==='details'?menu:s==='.cinemaSettings'?settings:node,
    querySelectorAll:()=>[],contains:()=>false};
  const a={box:node,position:0};
  const app={active:a,players:{CineSrc:'https://cinesrc.st'},setTimeout(){},clearTimeout(){},
    document:{createElement:()=>node,addEventListener(){},removeEventListener(){}}};
  vm.runInNewContext(web.slice(web.indexOf('  function cinema('),web.indexOf('  let active;')),app);
  app.cinema(a,{}, {title:'Example',req:{type:'movie'}},()=>{});
  assert.equal(a.remote('ArrowUp'),true);
  assert.equal(menu.open,true);
  assert.equal(a.remote('Back'),true);
  assert.equal(menu.open,false);
  assert.equal(a.remote('Back'),false);
  console.log('TV remote closes Sources before exiting playback');
}

{
  const rules=src.slice(src.indexOf('const failedVodHost'),src.indexOf('const isDragonAddon'));
  const ctx={store:{get:()=>({})}};
  vm.runInNewContext(rules+';this.blocked=retiredAddon;this.host=failedVodHost;',ctx);
  assert(ctx.blocked('https://ST.111477.XYZ:443/manifest.json'));
  assert(ctx.blocked('st.111477.xyz'));
  assert(ctx.blocked('🎬CNC Verse 😮‍💨 720p • CNCVerse Bridge'));
  assert(ctx.blocked('https://cnc-verse.example/manifest.json'));
  assert(ctx.blocked('CNCVerse Bridge'));
  assert(!ctx.blocked('CineSrc'));
  assert(ctx.host.test('https://st.111477.xyz/movie.mp4'));
  assert(!ctx.blocked('https://st.111477.xyz.example.com'));
  assert(!ctx.blocked('https://st.111478.xyz'));
  assert(!ctx.blocked('DragonStreams'));
}
