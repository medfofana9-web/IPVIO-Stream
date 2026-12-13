const assert = require('node:assert/strict');
const fs = require('node:fs'), vm = require('node:vm');
const read = f => fs.readFileSync(__dirname+'/../renderer/'+f,'utf8');
const src=read('app.js');
const api = { URL, document:{createElement:()=>({}),head:{appendChild(){}}}, acct:{}, store:{get:(_,d)=>d}, subtitleIdentity:()=>true };
vm.runInNewContext(src.slice(src.indexOf('function backupFixture'),src.indexOf('function addBackupPicker'))+
  read('web-sources.js')+'\nthis.players=WebSources;',api);
const game={lk:'nba',state:'in',date:'2026-12-13T16:00:00Z',home:{name:'Los Angeles Lakers',short:'Lakers'},away:{name:'Indiana Pacers',short:'Pacers'}};
const row={name:'Pacers at Lakers',category:'basketball',stream_key:'pacers-lakers',match_timestamp:Date.parse(game.date)/1000};
assert.equal(api.backupFixture(game,[row]),row);
assert.equal(api.backupFixture(game,[row,row]),null);
for(const diff of [{name:'Pacers vs Los Angeles Clippers'},{category:'football'},{stream_key:'../invalid'},{match_timestamp:row.match_timestamp+3600},{name:'Lakers vs Lakers'}])
  assert.equal(api.backupFixture(game,[{...row,...diff}]),null);
assert.equal(api.backupFixture({...game,state:'pre'},[row]),null);
const url='https://strmfree.st/embed/basketball/pacers-lakers1080p';
const good={url,live:true,quality:'HD'};
const feeds=api.backupFeeds(row,[good,good,{...good,url:url.replace('.st/','.pk/')},{...good,url:url+'2',live:false},
  {...good,url:url.replace('.st/','.st.example.com/')},{...good,url:url.replace('lakers','clippers')},{...good,url:url+'?dest=bad'}]);
assert.equal(feeds.length,1);assert.equal(feeds[0].url,url);
assert.equal(api.players.link('Videasy',{type:'movie'},11),'https://player.videasy.ws/embed/movie/11');
assert.equal(api.players.link('Videasy',{type:'series',season:2,episode:3},12),'https://player.videasy.ws/embed/tv/12/2/3');
assert.equal(api.players.link('Videasy',{type:'series',season:2,episode:0},12),null);
assert.equal(api.players.enabled().join(','),'CineSrc,Vidora,VidLink,VidFast,Videasy');
assert.ok(read('index.html').includes('https://player.videasy.ws'));
assert.ok(src.includes('await sportsBiteFor(g)'));
(async()=>{
  api.getJson=async u=>u.endsWith('/streams')?{streams:[row]}:{stream_key:row.stream_key,sources:[good]};
  assert.equal((await api.liveBackups(game))[0].url,url);
  api.getJson=async u=>u.endsWith('/streams')?{streams:[row]}:{stream_key:'different',sources:[good]};
  assert.equal((await api.liveBackups(game)).length,0);
  console.log('Live backup and movie fallback checks passed');
})().catch(e=>{console.error(e);process.exitCode=1});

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
