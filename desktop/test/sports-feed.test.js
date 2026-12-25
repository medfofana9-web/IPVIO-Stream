// Fixture test for the Mac app's game-feed matching and same-game failover (no network, no real feeds).
// Run: node desktop/test/sports-feed.test.js
const fs = require('fs'), path = require('path'), vm = require('vm'), assert = require('assert');
const src = fs.readFileSync(path.join(__dirname, '../renderer/app.js'), 'utf8');
const grab = re => { const m = src.match(re); if (!m) throw new Error('not found: ' + re); return m[0]; };
// Pull just the pure pieces out of the renderer
const code = [
  grab(/const NET_ALIASES = [^\n]+\n/),
  grab(/function foldName\(s\) [\s\S]*?\.trim\(\); \}\n/),
  grab(/const TEAM_GENERIC = [^\n]+\n/),
  grab(/const pregameOpen = [^\n]+\n/),
  grab(/const NFL_ALIASES = [^\n]+\n/),
  ...['nflCodes','nflNames','nflRejected','nflMatch','nflTeamFeed'].map(n => grab(new RegExp('function ' + n + '\\([^\\n]*\\) \\{[\\s\\S]*?\\n\\}\\n'))),
  grab(/function sportRejected\(g, title\) \{[\s\S]*?\n\}\n/),
  src.slice(src.indexOf('function sportFeedKey('), src.indexOf('function gameChannels(')),
  src.slice(src.indexOf('function gameChannels('), src.indexOf('// Channel name without')),
  src.slice(src.indexOf('function guideVerdict'),src.indexOf('let gameRequest')),
  src.slice(src.indexOf('function scheduleMatch'),src.indexOf('async function sportsBiteEvents')),
  grab(/const sameGameFeed = [^\n]+\n/),
  grab(/const GAME_TRIES = [^\n]+\n/),
  grab(/function nextGameFeed\(c\) \{[\s\S]*?\n\}\n/),
].join('\n');
let history = {};
const ctx = { store: { get: () => history, set: (_, data) => { history = data; } }, live: { chans: [] }, chMark: n => String(n), console, URL };
vm.createContext(ctx); vm.runInContext(code + '\nthis.gameChannels = gameChannels; this.nextGameFeed = nextGameFeed; this.sameGameFeed = sameGameFeed; this.pregameOpen = pregameOpen;', ctx);

const team = (name, short, nick, city, abbr) => ({ name, short, nick, city, abbr });
const g = { id: '401', lk: 'nba', nets: ['NBA TV'], date: '2026-11-28T00:30:00Z',
  away: team('Philadelphia 76ers', '76ers', '76ers', 'Philadelphia', 'PHI'), home: team('Houston Rockets', 'Rockets', 'Rockets', 'Houston', 'HOU') };
const d = new Date(g.date), day = d.getDate(), mon = d.toLocaleString('en', { month: 'short' });
ctx.live.chans = [
  { name: `NBA 05: 76ers vs. Rockets @ ${day} ${mon} 07:30 PM ET`, url: 'u:dead-first' },
  { name: `NBA 11: Philadelphia 76ers vs Houston Rockets @ ${day} ${mon} 07:30 PM ET`, url: 'u:backup' },
  { name: `NBA 02: 76ers vs. Rockets @ 3 Jan 07:30 PM ET`, url: 'u:replay' },          // old listing: another day
  { name: `NBA 07: Celtics vs. Knicks @ ${day} ${mon} 07:30 PM ET`, url: 'u:other-game' },
  { name: 'NBA: Philadelphia 76ers', url: 'u:team' },
  { name: 'US| NBA TV HD', url: 'u:net' },
];
const list = ctx.gameChannels(g);
const urls = list.map(c => c.url);
assert.ok(!urls.includes('u:replay'), 'replay of another day is not this game');
assert.ok(!urls.includes('u:other-game'), 'another game is never offered');
assert.strictEqual(JSON.stringify(list.filter(ctx.sameGameFeed).map(c => c.url).sort()), JSON.stringify(['u:backup', 'u:dead-first']));
assert.ok(!ctx.sameGameFeed(list.find(c => c.url === 'u:team')), 'team channel alone is not proof');

// Dead first feed → the playable same-game backup, then stop (never the team channel, network or another game)
const first = list.findIndex(c => c.url === 'u:dead-first');
const cur = { live: true, game: g, zap: list, url: list[first].url, tried: [list[first].url] };
const n = ctx.nextGameFeed(cur);
assert.strictEqual(list[n].url, 'u:backup');
cur.tried.push(list[n].url);
assert.strictEqual(ctx.nextGameFeed(cur), null, 'no more same-game feeds: stop and show Retry / Choose a channel');
// Not a game (plain channel, episode): no automatic feed change
assert.strictEqual(ctx.nextGameFeed({ live: true, zap: list, url: 'u:net' }), null);
console.log('sports-feed: all checks passed (' + list.length + ' candidates)');

 // Sport filters stay visible and only NFL belongs to the NFL category.
const tabCode = grab(/const LEAGUES = \[[\s\S]*?\n\];\n/) +
  grab(/const SPORT_TABS = [^\n]+\n/) + grab(/const sportForLeague = [^\n]+\n/) +
  grab(/const leaguesForSport = [^\n]+\n/) + grab(/const normalizeSportPick = [^\n]+\n/);
vm.runInContext(tabCode + '\nthis.tabs = SPORT_TABS; this.leaguesForSport = leaguesForSport; this.normalizeSportPick = normalizeSportPick;', ctx);
assert.strictEqual(JSON.stringify(ctx.tabs.map(t => t[1])), JSON.stringify(['All', 'Basketball', 'Soccer', 'Football', 'Boxing']));
assert.strictEqual(JSON.stringify(ctx.leaguesForSport('nfl').map(l => l[2])), JSON.stringify(['football/nfl']));
assert.ok(ctx.leaguesForSport('basketball').every(l => l[2].startsWith('basketball/')));
assert.ok(ctx.leaguesForSport('soccer').every(l => l[2].startsWith('soccer/')));
assert.strictEqual(ctx.normalizeSportPick('nba'), 'basketball');
assert.strictEqual(ctx.normalizeSportPick('epl'), 'soccer');
assert.strictEqual(ctx.normalizeSportPick('ncaaf'), 'nfl');
assert.strictEqual(ctx.normalizeSportPick('unknown'), 'all');
console.log('sports categories: all checks passed');

const groupsCode = grab(/function sportsGroups\(all, isFollowed\) \{[\s\S]*?\n\}\n/);
vm.runInContext(groupsCode + '\nthis.sportsGroups = sportsGroups;', ctx);
const fixtures = [
  { id: 'nfl-fav', lk: 'nfl', state: 'in' },
  { id: 'nfl-other', lk: 'nfl', state: 'in' },
  { id: 'nba-live', lk: 'nba', state: 'in' },
  { id: 'soccer-live', lk: 'epl', state: 'in' },
  { id: 'nfl-upcoming', lk: 'nfl', state: 'pre' },
  { id: 'nfl-final', lk: 'nfl', state: 'post' }
];
const groups = ctx.sportsGroups(fixtures, g => g.id === 'nfl-fav' || g.id === 'nfl-upcoming');
assert.strictEqual(groups[0][0], 'Live Now');
assert.strictEqual(JSON.stringify(groups[0][1].map(g => g.id)), JSON.stringify(['nfl-fav', 'nfl-other', 'nba-live', 'soccer-live']));
assert.strictEqual(JSON.stringify(groups[1][1].map(g => g.id)), JSON.stringify(['nfl-upcoming']));
assert.strictEqual(JSON.stringify(groups[3][1].map(g => g.id)), JSON.stringify(['nfl-final']));
console.log('mixed-sport Live Now: all checks passed');

const nfl = { id: 'nfl1', lk: 'nfl', nets: ['FOX'], date: '2026-12-06T21:05:00Z',
  home: team('Los Angeles Rams', 'Rams', 'Rams', 'Los Angeles', 'LAR'),
  away: team('Seattle Seahawks', 'Seahawks', 'Seahawks', 'Seattle', 'SEA') };
ctx.live.cats = [{ id: '77', name: 'USA | NFL Teams' }];
ctx.live.chans = [
  { name: 'NFL: SEA @ LA', url: 'nfl:codes' },
  { name: 'NFL: Rams vs Seahawks', url: 'nfl:event' },
  { name: 'USA | Rams FHD', cat: '77', url: 'nfl:home' },
  { name: 'SEA HD', cat: '77', url: 'nfl:away' },
  { name: 'NFL: Los Angeles Chargers', cat: '77', url: 'nfl:wrong-la' },
  { name: 'NFL: Rams vs Cardinals', cat: '77', url: 'nfl:wrong-event' },
  { name: 'NFL: Rams vs Seahawks Replay', url: 'nfl:replay' },
  { name: 'NFL RedZone', cat: '77', url: 'nfl:redzone' },
  { name: 'US | FOX', url: 'nfl:network' }
];
const nflList = ctx.gameChannels(nfl);
assert.strictEqual(JSON.stringify(nflList.filter(ctx.sameGameFeed).map(c => c.url).sort()), JSON.stringify(['nfl:codes','nfl:event']));
assert.ok(nflList.some(c => c.url === 'nfl:home' && !ctx.sameGameFeed(c)));
assert.ok(nflList.some(c => c.url === 'nfl:away' && !ctx.sameGameFeed(c)));
assert.ok(!nflList.some(c => ['nfl:wrong-la','nfl:wrong-event','nfl:replay','nfl:redzone'].includes(c.url)));
assert.ok(!ctx.sameGameFeed(nflList.find(c => c.url === 'nfl:network')));
console.log('NFL team category and same-game matching: all checks passed');

ctx.live.chans = [
  { name: 'NBA: 76ers vs Rockets Backup', url: 'safe:backup' },
  { name: 'NBA: 76ers vs Rockets FHD', url: 'safe:main' },
  { name: 'NBA: 76ers vs Rockets HD', url: 'safe:main' },
  { name: 'NBA: 76ers vs Rockets Replay', url: 'bad:replay' },
  { name: 'NFL: 76ers vs Rockets', url: 'bad:league' },
  { name: 'NBA: 76ers vs Rockets Highlights', url: 'bad:highlights' },
  { name: 'NBA: 76ers at Celtics', url: 'bad:match' }
];
const safe = ctx.gameChannels(g);
assert.strictEqual(JSON.stringify(safe.filter(ctx.sameGameFeed).map(c => c.url).sort()), JSON.stringify(['safe:backup','safe:main']));
assert.ok(ctx.sameGameFeed(safe.find(c => c.url === 'safe:backup')), 'quality penalties cannot invalidate exact identity');
assert.ok(!safe.some(c => c.url.startsWith('bad:')));
const soccer = { id:'s1', lk:'epl', nets:[], date:g.date, home:team('Arsenal','Arsenal','Arsenal','','ARS'), away:team('Chelsea','Chelsea','Chelsea','','CHE') };
ctx.live.chans = [{name:'EPL: Arsenal vs Chelsea',url:'good'}, {name:'EPL: Arsenal vs Chelsea Replay',url:'replay'}, {name:'EPL: Arsenal at Liverpool',url:'wrong'}];
assert.strictEqual(JSON.stringify(ctx.gameChannels(soccer).map(c=>c.url)), JSON.stringify(['good']));
console.log('all-sport wrong-game protections: all checks passed');

assert.strictEqual(JSON.stringify(ctx.leaguesForSport('boxing').map(l=>l[2])), JSON.stringify(['boxing/feed']));
const boxCode = ['BOXING_TAG','NOT_BOXING','boxingPairKey'].map(n=>grab(new RegExp('const '+n+' = [^\\n]+\\n'))).join('') +
  ['boxingFighter','parseBoxingFeed','parseBoxingGuide','safeBoxingUrl'].map(n=>grab(new RegExp('function '+n+'\\([^\\n]*\\) \\{[\\s\\S]*?\\n\\}\\n'))).join('');
vm.runInContext(boxCode+'\nthis.parseBoxingFeed=parseBoxingFeed;this.parseBoxingGuide=parseBoxingGuide;this.safeBoxingUrl=safeBoxingUrl;',ctx);
const now = Date.parse('2026-12-11T20:00:00Z');
const bout = {id:'42',a:{name:'Tyson Fury'},b:{name:'Anthony Joshua'},start:'2026-12-11T23:00:00Z',status:'scheduled'};
const cards = ctx.parseBoxingFeed({events:[bout,{...bout,id:'43',status:'live'},{...bout,id:'44',status:'cancelled'},{...bout,id:'45',start:'unknown'}]},now);
assert.strictEqual(cards.length,2);
assert.strictEqual(cards[0].state,'pre');
assert.strictEqual(cards[1].state,'in');
const t=now/1000;
assert.strictEqual(ctx.parseBoxingGuide('Boxing: Fury vs Joshua','PPV',t-100,t+100,t).detail,'On now · TV guide');
assert.strictEqual(ctx.parseBoxingGuide('Fury vs Joshua','PPV',t-100,t+100,t),null);
assert.strictEqual(ctx.parseBoxingGuide('Boxing: Fury vs Joshua Replay','Boxing',t-100,t+100,t),null);
assert.strictEqual(ctx.parseBoxingGuide('UFC: Fighter A vs Fighter B','Boxing',t-100,t+100,t),null);
assert.strictEqual(ctx.parseBoxingGuide('Boxing: Fury vs Joshua','PPV',t-200,t-100,t),null);
ctx.live.chans = [{name:'PPV: Fury vs Joshua',url:'fight'},{name:'PPV: Fury vs Joshua Replay',url:'replay'},{name:'PPV: Fury vs Usyk',url:'wrong'},{name:'PPV 1',url:'generic'},{name:'Tyson Fury',url:'single'},{name:'UFC Fury vs Joshua',url:'mma'}];
assert.strictEqual(JSON.stringify(ctx.gameChannels(cards[0]).map(c=>c.url)),JSON.stringify(['fight']));
console.log('boxing feed, guide, and exact bout matching: checks passed');

// An exact backup must beat a recently failed feed, regardless of the team's prior preference.
const sample = { live:true, game:g, url:'u:dead-first' };
const pool = () => [{url:sample.url, exact:true, sc:12}, {url:'u:backup', exact:true, sc:12}, {url:'u:guess', exact:false, sc:99}];
ctx.observeGame(sample, -6, now);
assert.strictEqual(ctx.rankGameFeeds(g,pool(),now+1)[0].url,'u:backup');
assert.strictEqual(ctx.rankGameFeeds({...g,lk:'nfl'},pool(),now+1)[0].url,sample.url);
assert.strictEqual(ctx.rankGameFeeds(g,pool(),now+600000)[1].cooling,false);
assert.strictEqual(ctx.rankGameFeeds(g,pool(),now+7*86400000)[0].url,sample.url);
assert(!JSON.stringify(history).includes(sample.url));
ctx.observeGame(sample,3,now+1);
assert(!ctx.rankGameFeeds(g,pool(),now+2).some(c => c.cooling));
ctx.navigator = {onLine:false};
const before = JSON.stringify(history);
ctx.observeGame(sample,-6,now+3);
assert.strictEqual(JSON.stringify(history),before);
ctx.navigator.onLine=true;
for(let i=0;i<260;i++) ctx.observeGame({...sample,url:'fixture'+i},3,now+4+i);
assert.strictEqual(Object.keys(history).length,240);
console.log('league recovery, expiry, offline and storage checks passed');

const ita={id:'ita',lk:'seriea',league:'Serie A',date:'2026-12-13T14:00:00Z',state:'in',nets:['CBSSN','Paramount+'],home:team('Internazionale','Inter Milan','Inter Milan','','INT'),away:team('Torino','Torino','Torino','','TOR')};
const good=['VGTV NO 04: Serie A Inter - Torino Dec 13 14:45 CET','Fubo Sports Network 05: Inter vs. Torino @ 13 Dec 09:00 AM ET','Paramount+ 05: Serie A: Inter vs. Torino @ 13 Dec 09:50 AM ET','Serie A 02: Inter vs. Torino @ 13 Dec 09:00 AM ET','TV2 Play DK 03: Serie A: Inter-Torino @ 13 Dec 02:45 PM Copenhagen','Kayo AU 37: Football Serie A Inter Milan v Torino @ Dec 13 11:53PM AEST'];
const bad=['Inter vs Torino @ 13 Dec 2025','Torino vs AC Milan','Inter Miami vs Torino','Juventus vs Torino','Inter vs Torino @ 12 Dec','Inter vs Torino 2026-12-12','Inter vs Torino replay','US: Paramount Network HD','US: Paramount+ Picks','Paramount Movie Channel Pluto'];
assert.equal(ctx.guideVerdict(ita,'No signal'),-1);
assert.equal(ctx.guideVerdict(ita,'Torino - Inter'),1);
assert.notEqual(ctx.guideVerdict(g,'Philadelphia Eagles vs Houston Texans'),1);
for(const name of good) assert.equal(ctx.guideVerdict(ita,name),1,name);
for(const name of bad)assert.notEqual(ctx.guideVerdict(ita,name),1,name);
assert.equal(ctx.scheduleMatch(ita,[{title:'Inter Miami vs Torino'},{title:'Torino vs Inter',start_time:ita.date}])?.title,'Torino vs Inter');
ctx.live.chans=[...good,...bad,'CBSSN'].map((name,i)=>({url:'channel'+i,name,sid:i+1}));
ctx.live.xt=true;ctx.setTimeout=()=>{};ctx.epgOf=async c=>({now:{title:c.name==='CBSSN'?'Torino vs Inter':c.name===good[0]?'Juventus vs Torino':''}});
ctx.matchFeeds(ita).then(list=>{
  assert.equal(list.length,6);
  assert.equal(list[0].name,'CBSSN');
  assert(!list.some(c=>bad.includes(c.name)||c.name===good[0]));
  console.log('Serie A, sports backups and guide conflict tests passed');
  // Warmups (T-316): Spurs at Knicks, listed start an hour away, score feed still "pre"
  const at = Date.now() + 3600000, sec = at / 1000;
  const nyk = { id: 'nyk', lk: 'nba', league: 'NBA', date: new Date(at).toISOString(), state: 'pre', detail: 'Scheduled', nets: ['ABC'],
    away: team('San Antonio Spurs', 'Spurs', 'Spurs', 'San Antonio', 'SA'), home: team('New York Knicks', 'Knicks', 'Knicks', 'New York', 'NY') };
  assert.equal(ctx.pregameOpen(nyk), true);
  assert.equal(ctx.pregameOpen(nyk, at + 12 * 60000), true, 'score feed late');
  assert.equal(ctx.pregameOpen(nyk, at - 3 * 3600000), false);
  assert.equal(ctx.pregameOpen({ ...nyk, detail: 'Postponed' }), false);
  assert.equal(ctx.pregameOpen({ ...nyk, state: 'post' }), false);
  ctx.live.chans = ['US: ABC HD', 'NBA: New York Knicks', 'NBA 03: Spurs vs. Knicks'].map((name, i) => ({ url: 'pre' + i, name, sid: i + 1 }));
  const show = (title, a, b) => ({ title, start: sec + a, end: sec + b });
  ctx.epgOf = async c => c.name.includes('ABC') ? { now: show('NBA Countdown', -7200, 0), next: show('NBA Basketball: Spurs at Knicks', 0, 9000) }
    : c.name.includes('New York') ? { now: show('Knicks Classics', -7200, 0), next: show('Lakers vs. Celtics', 0, 9000) } : null;
  return ctx.matchFeeds(nyk);
}).then(list => {
  assert.equal(JSON.stringify(list.map(c => c.url)), JSON.stringify(['pre0', 'pre2']), 'the guide at the start decides, a channel with another game stays out');
  assert(list.every(ctx.sameGameFeed));
  console.log('pregame sources: all checks passed');
}).catch(e=>{console.error(e);process.exitCode=1;});
