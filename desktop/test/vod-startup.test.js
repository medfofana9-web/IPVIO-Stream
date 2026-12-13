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
const env={URL,acct:{profile:{id:'test'}},store:{get:(k,d)=>data.get(k)||d,set:(k,v)=>data.set(k,v)},
  document:{head:{appendChild(){}},createElement:()=>({querySelector:q=>q==='iframe'?frame:{},querySelectorAll:()=>buttons})},
  starting(){},window:{addEventListener:(_,fn)=>handler=fn},$:()=>({append(){}}),performance:{now:()=>900},
  setInterval(){},subtitleIdentity:()=>true,saveResume(){},closePlayer(){},sources:req=>picked=req.start};
vm.runInNewContext(web+';this.ws=WebSources;',env);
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
