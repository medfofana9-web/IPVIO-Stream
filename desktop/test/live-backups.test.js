const assert = require('node:assert/strict');
const fs = require('node:fs'), vm = require('node:vm');
const read = f => fs.readFileSync(__dirname+'/../renderer/'+f,'utf8');
const src=read('app.js');
const api = { URL, document:{createElement:()=>({}),head:{appendChild(){}}}, acct:{}, store:{get:(_,d)=>d}, subtitleIdentity:()=>true };
vm.runInNewContext(read('web-sources.js')+'\nthis.players=WebSources;',api);

// The retired sports websites must not be discovered, offered or allowed as embedded players.
const retired = /sportsbite|streamfree|strmfree|liveBackups|addBackupPicker|guestGame/i;
assert.doesNotMatch(src, retired);
assert.doesNotMatch(read('index.html'), retired);
const sheet = src.slice(src.indexOf('async function watchGame('),src.indexOf('// ------------------------------------------------------------------ game day:'));
assert.match(sheet,/GUEST \? \[\] :/);
assert.match(sheet,/Live sports playback requires your own signed-in IPTV account/);
assert.match(sheet,/Wrong game/);
assert.match(sheet,/if\(same\)return/);
assert.doesNotMatch(sheet,/iframe|onWeb|backups/i);

const root=__dirname+'/../../';
const android=root+'app/src/main/java/com/ipvio/stream/';
for(const file of ['SportSession.kt','SportWatch.kt','HouseholdGate.kt','PlayerScreen.kt']){
  assert.doesNotMatch(fs.readFileSync(android+file,'utf8'),retired);
}
assert.equal(fs.existsSync(android+'LiveBackup.kt'),false);
assert.doesNotMatch(fs.readFileSync(root+'web/build-watch.py','utf8'),retired);
const picker=fs.readFileSync(android+'SportSession.kt','utf8').split('fun GameStreamPicker(')[1];
assert.match(picker,/items\(streams.size/);
assert.match(picker,/onPick\(ch\)/);
assert.match(picker,/onWrongGame\(\)/);
assert.doesNotMatch(picker,/onWeb|backups/i);

// A guest can still view a matchup but never starts a stream or loads owner channels.
// An owner still auto-plays only a confirmed same-game IPTV channel.
const game={lk:'nba',state:'in',date:'2026-12-13T16:00:00Z',home:{short:'Lakers'},away:{short:'Pacers'}};
const calls=[];
const channel={name:'IPTV channel',url:'fixture-channel',exact:true};
const context={GUEST:true,current:'sports',acct:{profile:'fixture'},castTV:false,
  loadLive:async()=>{calls.push('load');}, matchFeeds:async()=>{calls.push('match');return [channel];},
  watchGame:(...args)=>{calls.push(['options',...args]);}, play:item=>calls.push(['play',item]),
  chShort:String,pregameOpen:()=>false};
vm.runInNewContext(src.slice(src.indexOf('let gameRequest='),src.indexOf('// The provider owns its video controls.')),context);
(async()=>{
  await context.quickGame(game);
  assert.equal(calls.length,1);
  assert.equal(calls[0][0],'options');
  context.GUEST=false;calls.length=0;
  await context.quickGame(game);
  assert.deepEqual(calls.slice(0,2),['load','match']);
  assert.equal(calls[2][0],'play');
  assert.equal(calls[2][1].url,channel.url);
  channel.exact=false;calls.length=0;
  await context.quickGame(game);
  assert.equal(calls[2][0],'options');
  console.log('Sports website retirement and IPTV fallback tests passed');
})().catch(e=>{console.error(e);process.exitCode=1});

// Movie source behavior is intentionally unchanged.
assert.equal(api.players.link('Videasy',{type:'movie'},11),'https://player.videasy.ws/embed/movie/11');
assert.equal(api.players.link('Videasy',{type:'series',season:2,episode:3},12),'https://player.videasy.ws/embed/tv/12/2/3');
assert.equal(api.players.link('Videasy',{type:'series',season:2,episode:0},12),null);
assert.equal(api.players.enabled().join(','),'CineSrc,Vidora,VidLink,VidFast,Videasy');
assert.ok(read('index.html').includes('https://player.videasy.ws'));

const main = fs.readFileSync(__dirname+'/../main.js','utf8');
const opens=[];
let popup, navigate;
vm.runInNewContext(main.slice(main.indexOf('  win.webContents.setWindowOpenHandler'), main.indexOf('  // A downloaded version')), {
  win:{webContents:{setWindowOpenHandler:fn=>popup=fn,on:(_,fn)=>navigate=fn}},
  shell:{openExternal:url=>opens.push(url)},safeWebUrl:url=>url,loadedDir:null
});
assert.equal(popup({url:'https://example.org/player'}).action,'deny');
let blocked=false;
navigate({preventDefault(){blocked=true}},'https://example.org/redirect');
assert.ok(blocked);
assert.equal(opens.length,0);
popup({url:'https://calendar.google.com/calendar/render?action=TEMPLATE'});
assert.equal(opens.length,1);

// CineSrc defaults to asking again when a start time is supplied.
for(const req of [{type:'movie'},{type:'series',season:1,episode:1}]) {
  const url=new URL(api.players.link('CineSrc',{...req,start:1160000},42));
  assert.equal(url.searchParams.get('continueprompt'),'false');
  assert.equal(url.searchParams.get('t'),'1160');
  assert.equal(url.searchParams.get('prioritize'),'true');
  assert.equal(new URL(api.players.link('CineSrc',req,42)).searchParams.has('t'),false);
  assert.equal(new URL(api.players.link('Vidora',{...req,start:1160000},42)).searchParams.get('startAt'),'1160');
}
