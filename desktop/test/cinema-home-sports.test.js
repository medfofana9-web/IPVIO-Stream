// Cinema Home and Sports presentation regression checks: actual renderer code.
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const src = fs.readFileSync(__dirname + '/../renderer/app.js', 'utf8');
const css = fs.readFileSync(__dirname + '/../renderer/web-sources.css', 'utf8');
const code = src.slice(src.indexOf('function continueRow()'), src.indexOf('// Continue Watching entry'));
const ctx = {acct:{watch:[
  {id:'stremio:tt12345',title:'Fixture Series S2 E4',s:2,e:4,pos:120000,dur:1200000},
  {id:'stremio:tt67890',title:'Fixture Movie',pos:300000,dur:900000,next:false},
  {id:'stremio:tt98765',title:'Next Episode',s:2,e:5,pos:600000,dur:600000,next:true}
]},ttOf:id=>id.replace('stremio:',''),bgOf:id=>'https://image.test/large/'+id,posterOfId:id=>'https://image.test/poster/'+id,esc:String,rowHtml:(title,html,more,cls)=>({title,html,cls})};
vm.runInNewContext(code+'\nthis.render=continueRow;',ctx);
const row=ctx.render();
assert.equal(row.cls,'cw-shelf');
assert.match(row.html,/S2 E4 · 18 min left/);
assert.match(row.html,/10 min left/);
assert.match(row.html,/S2 E5 · Up next/);
assert.match(row.html,/loading="eager" decoding="async"/);
assert.match(row.html,/image.test\/medium\/tt12345/);
assert.equal((row.html.match(/class="prog"/g)||[]).length,2);
assert.match(row.html,/tabindex="0"/);
const home=src.slice(src.indexOf('async function renderHome('),src.indexOf('function lmHeroHtml('));
assert.match(home,/Promise.all\(\[catalog\('movie'\), catalog\('series'\)\]\)/);
assert.ok(home.indexOf('${continueRow()}') < home.indexOf('${providerTilesHtml()}'));
assert.ok(home.indexOf('${providerTilesHtml()}') < home.indexOf("rowHtml('Top 10 Movies'"));
assert.ok(home.indexOf("rowHtml('Top 10 Movies'") < home.indexOf('id="livenow"'));
assert.match(home,/cardHtml\(m,'movie',\{rank:k\+1\}\)/);
assert.match(home,/wireProviderTiles\(pg\); wireRows\(pg\)/);
assert.match(home,/wireRows\(\$\('#genres'\)\.lastElementChild\)/);
const sports=src.slice(src.indexOf('async function renderSports('),src.indexOf('// Channels in the playlist that carry a game'));
assert.match(sports,/cinema-sports-top/);
assert.match(sports,/cinema-sports-bottom/);
assert.match(sports,/if \(!valid\(\)\) return;\s*L.forEach/);
assert.match(sports,/GUEST \? "" :/);
assert.match(css,/body\.noScores #page \.spt b/);
assert.match(css,/body\.noScores #page \.lml-t b/);
const arena = src.slice(src.indexOf('const sportArtColor'),src.indexOf('// ------------------------------------------------------------------ pinned channels'));
assert.match(arena,/sport-hero-marks/);
assert.match(arena,/loading="\$\{eager \? 'eager' : 'lazy'\}"/);
assert.doesNotMatch(arena,/startPreview\(/);
assert.match(arena,/!GUEST && !NATIVE && acct.playlist/);
assert.match(arena,/!sameGameFeed\(list\[0\]\)/);
assert.match(arena,/request !== gameRequest \|\| epoch !== pageEpoch/);
assert.match(sports,/liveGames\.slice\(0,5\)/);
assert.match(sports,/groupHtml\('More live games', liveGames\.slice\(5\)\)/);
// Both the native TV and shared renderer separate focus/preview from click/OK.
assert.match(sports,/if \(compact\) pick\(\+el.dataset.g\);\s*stopPreview\(\); quickGame\(game\);/);
assert.match(sports,/if \(compact\) el.onfocus = \(\) => \{ if \(valid\(\)\) pick\(\+el.dataset.g\); \};/);
const tv = fs.readFileSync(__dirname + '/../../app/src/main/java/com/ipvio/stream/SportHub.kt', 'utf8');
assert.match(tv,/CinemaSportsCompact\(g, g.key == feature.key,\s*railReqs.getValue\(g.key\), watchReq,\s*onSelect = \{ featuredKey = g.key \},\s*onActivate = \{\s*featuredKey = g.key\s*hub.press\(g\)/);
assert.match(tv,/if \(it.isFocused\) onSelect\(\) \}\s*\.clickable\(onClick = onActivate\)/);
assert.match(tv,/trackFocus\(railReq\)\.focusProperties \{ left = watchReq \}/);
assert.match(tv,/trackFocus\(watchReq\)\.focusProperties \{ if \(railReq != null\) right = railReq \}/);
assert.match(tv,/val railKeys = if \(liveAll.isEmpty\(\)\) emptyList\(\) else choices.map \{ it.key \}/);
assert.match(sports,/pg.scrollTop > 120/);
console.log('Cinema Home and Sports regression checks passed');

const providerCode=src.slice(src.indexOf('const HOME_PROVIDERS ='),src.indexOf('async function providerMetadata('));
const providerCtx={rowHtml:(title,inner)=>({title,inner}),esc:String};
vm.runInNewContext(providerCode+'\nthis.path=providerPath;this.rows=providerResultRows;this.tiles=providerTilesHtml;',providerCtx);
// Service pages: Netflix-style rows, the same as the TV (ServiceHubLogic.kt)
vm.runInNewContext('this.shelves=providerShelves;this.shelfPath=providerShelfPath;this.mix=providerInterleave;',providerCtx);
const shelves=providerCtx.shelves('Netflix','2026-12-24','2025-12-24');
assert.equal(JSON.stringify(shelves.slice(0,3).map(s=>s.key)),JSON.stringify(['trending','top_movies','top_tv']));
assert.equal(shelves[1].title,'Top 10 Movies on Netflix Today');
assert.ok(shelves.find(s=>s.key==='new').movie.includes('primary_release_date.lte=2026-12-24'));
assert.equal(providerCtx.shelfPath(8,'tv',shelves[0].tv).indexOf('discover/tv?watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate'),0);
assert.equal(providerCtx.shelfPath(8,'movie','sort_by=x;drop'),null);
assert.equal(providerCtx.shelfPath(999,'movie','sort_by=popularity.desc'),null);
assert.equal(providerCtx.mix([{id:1,kind:'movie'},{id:2,kind:'movie'}],[{id:1,kind:'tv'}]).map(m=>m.kind+m.id).join(','),'movie1,tv1,movie2');
assert.equal(providerCtx.path(8,'movie'),'discover/movie?watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate&include_adult=false&sort_by=popularity.desc&language=en-US&page=1');
assert.equal(providerCtx.path(999,'movie'),null);
assert.equal(providerCtx.path(8,'../../bad'),null);
assert.equal((providerCtx.tiles().inner.match(/data-provider="/g)||[]).length,9);
const rows=providerCtx.rows({results:[
 {id:42,title:'Fixture title',adult:false,poster_path:'/abc.jpg',release_date:'2026-01-01',vote_average:8.2},
 {id:42,title:'Duplicate'}, {id:9,title:'Adult',adult:true}, {id:'10',title:'Bad id'},
 {id:43,title:'Unsafe artwork',poster_path:'//other.test/image.jpg'},
 {id:44,title:'No valid rating',vote_average:99}
]},'movie');
assert.deepEqual(Array.from(rows,x=>x.id),[42,43,44]);
assert.equal(rows[0].poster,'https://image.tmdb.org/t/p/w342/abc.jpg');
assert.equal(rows[1].poster,'');
assert.equal(rows[2].rating,'');
assert.match(src,/clearProviderCatalog\(\); \/\/ Metadata credentials/);
assert.match(src,/Authorization:'Bearer '\+credential/);
assert.match(src,/redirect:'error'/);
assert.doesNotMatch(src,/store\.set\([^\n]*(?:providerCredential|provider-token)/);
console.log('Provider discovery schema, session isolation and catalog path regression checks passed');

// T-319: guard the actual native-TV rendering paths; not a substitute for emulator or device measurements.
const native = name => fs.readFileSync(__dirname + '/../../app/src/main/java/com/ipvio/stream/' + name, 'utf8');
const nativeHome = native('HomeScreen.kt');
const nativeParts = native('HomeParts.kt');
const nativeSearch = native('SearchScreen.kt');
const nativePremium = native('Premium.kt');
assert.match(nativeParts, /val prem = Premium\.on && clean && !plain && !Lite\.on/);
assert.match(nativePremium, /if \(Lite\.on\) 1\.05f else 1\.1f/);
assert.match(nativeHome, /val heroFadeMs = if \(Look\.motion == 0 \|\| Lite\.on\) 0/);
assert.match(nativeHome, /if \(heroFadeMs == 0\) key\(item\.id\) \{ heroArt\(item\) \}/);
assert.match(nativeHome, /if \(heroFadeMs == 0\) key\(item\.id\) \{ heroText\(item\) \}/);
assert.match(nativeHome, /val trailerKey = if \(General\.trailersOn\(ctx\)\)/);
assert.match(nativeHome, /val a = if \(Lite\.on \|\| Look\.motion == 0\) 0\.06f else \{\s*val t = rememberInfiniteTransition/);
assert.doesNotMatch(nativeSearch, /focusItem|LocalSearchFocus/);
assert.match(nativeSearch, /val report: \(Item\) -> Unit = \{\}/);
assert.match(nativeSearch, /onFocusChanged \{ inResults = it\.hasFocus \}/);
assert.match(nativeSearch, /onOpen\(item\)/);
console.log('TV Lite render and Search focus isolation checks passed');
