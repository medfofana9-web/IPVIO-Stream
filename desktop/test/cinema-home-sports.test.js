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
assert.ok(home.indexOf('${continueRow()}') < home.indexOf("rowHtml('Trending Today'"));
assert.ok(home.indexOf("rowHtml('Trending Today'") < home.indexOf('id="livenow"'));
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
