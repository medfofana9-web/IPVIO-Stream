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
assert.match(sports,/if \(compact\) \{ pick\(\+el.dataset.g\); if \(!HOVER\)/);
assert.match(sports,/pg.scrollTop > 120/);
console.log('Cinema Home and Sports regression checks passed');

const providerCode=src.slice(src.indexOf('const HOME_PROVIDERS ='),src.indexOf('async function sharedProviderRequest('));
const providerCtx={rowHtml:(title,inner)=>({title,inner}),esc:String};
vm.runInNewContext(providerCode+'\nthis.path=providerPath;this.rows=providerResultRows;this.tiles=providerTilesHtml;',providerCtx);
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

vm.runInNewContext('this.collections=providerCollections;',providerCtx);
assert.equal(providerCtx.collections('movie').length,18);
assert.equal(providerCtx.collections('tv').length,14);
assert.equal(providerCtx.path(8,'movie','genre-10759'),null);
assert.equal(providerCtx.path(8,'tv','genre-10759',2),'discover/tv?watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate&include_adult=false&sort_by=popularity.desc&language=en-US&page=2&with_genres=10759');
assert.match(providerCtx.path(8,'movie','new',1,'2026-12-21'),/sort_by=primary_release_date.desc.*primary_release_date.lte=2026-12-21/);
assert.match(providerCtx.path(8,'tv','rated'),/sort_by=vote_average.desc.*vote_count.gte=100/);
assert.equal(providerCtx.path(8,'tv','genre-35&include_adult=true'),null);
assert.equal(providerCtx.path(8,'tv','popular',21),null);
assert.equal(providerCtx.path(8,'tv','new',1,'invalid'),null);
console.log('Expanded provider collection paths and allowed filters passed');
const resultCode=src.slice(src.indexOf('async function providerResults('),src.indexOf('function providerCard('));
const requests=[];
const resultCtx={...providerCtx,providerCredential:'fixture',providerMetadata:async path=>{
  requests.push(path);
  const movie=id=>({id,title:'Film '+id});
  if(path.startsWith('trending/'))return {results:[movie(3),movie(99),movie(1),{...movie(2),adult:true}]};
  return {results:path.includes('page=2')?[movie(3)]:[movie(1),movie(2)],total_pages:2};
}};
// The real helpers and the real bounded cache live in this one VM.
vm.runInNewContext(providerCode+'\n'+resultCode+'\nproviderCredential="fixture";this.load=providerResults;',resultCtx);
(async()=>{
  assert.deepEqual(Array.from(await resultCtx.load(8,'movie','fixture','trending'),m=>m.id),[3,1]);
  assert.ok(requests.includes('trending/movie/week?language=en-US'));
  assert.ok(requests.filter(p=>p.startsWith('discover/')).every(p=>p.includes('with_watch_providers=8')));
  const count=requests.length;
  assert.deepEqual(Array.from(await resultCtx.load(8,'movie','fixture','trending'),m=>m.id),[3,1]);
  assert.equal(requests.length,count,'repeat calls use session cache');
  assert.equal((await resultCtx.load(8,'movie','obsolete','trending')).length,0,'stale credential cannot read cache');
  assert.equal((await resultCtx.load(8,'movie','fixture','popular',0)).length,0);
  console.log('Provider trend intersection, cache and stale-session checks passed');
})().catch(e=>{console.error(e);process.exitCode=1;});
// The existing CI test entrypoint also runs the broker's real request/authorization regression.
require('./provider-broker.test.js');
