// Offline, browser-rendered regression of the actual shared Cinema renderer.
// No account credentials, provider URLs, production service requests or media playback.
const { chromium, webkit } = require('playwright');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const root = path.resolve(__dirname, '../renderer');
const shots = path.resolve(process.env.FOF_BROWSER_SHOTS || 'cinema-browser-shots');
fs.mkdirSync(shots, { recursive: true });
const raw = fs.readFileSync(path.join(root, 'app.js'), 'utf8');
const bootstrap = '\nstart();\n';
assert.equal(raw.split(bootstrap).length, 2, 'fixture must replace exactly one production bootstrap');
const app = raw.replace(bootstrap, '\n// real account bootstrap intentionally disabled in test\n') + `
window.cinemaFixture = {
  show(guest) {
    Object.assign(acct, {profile:{name:'Fixture',id:'fixture',slot:0}, mylist:[], watch:guest?[]:[{id:'stremio:tt9100000',title:'Fixture Series 1 S1 E1',s:1,e:1,pos:120000,dur:1200000}], addons:[], playlist:'', searches:[]});
    GUEST = guest ? {token:'offline-only'} : null;
    document.body.classList.toggle('guest', guest);
    renderShell('home');
  },
  enableShared() {
    if(!GUEST) session={access:'fixture-owner-access',refresh:'fixture-refresh',exp:Date.now()+3600000};
  },
  go,
  search:runSearch
};`;

const artwork = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="360" height="540"><rect width="360" height="540" fill="#303b53"/></svg>');
const movies = Array.from({length: 42}, (_, i) => ({
  id: 'tt' + (9000000+i), type:'movie', name: 'Fixture Film ' + (i+1),
  description: 'Fictional content for the offline interface and navigation test.',
  year: '2026', genres:['Drama'], imdbRating:'8.3', poster:artwork, background:artwork,
}));
const shows = Array.from({length: 42}, (_, i) => ({
  ...movies[i], id:'tt'+(9100000+i), type:'series', name:'Fixture Series '+(i+1),
  videos:[{id:'tt'+(9100000+i)+':1:1',season:1,episode:1,name:'First episode',overview:'A fixture episode'},
    {id:'tt'+(9100000+i)+':2:1',season:2,episode:1,name:'Second season',overview:'A fixture episode'}],
}));
const all = [...movies, ...shows];

const cases = [
  {name:'mac-desktop',engine:'chromium',width:1440,height:900},
  {name:'web-safari-sized',engine:'webkit',width:1280,height:800},
  {name:'iphone-owner',engine:'webkit',width:393,height:852,touch:true},
  {name:'ipad-owner',engine:'webkit',width:820,height:1180,touch:true},
  {name:'iphone-guest',engine:'webkit',width:393,height:852,touch:true,guest:true},
  {name:'mobile-web',engine:'chromium',width:393,height:852,touch:true},
];
async function routeFixture(route, sharedEnabled) {
  let url = new URL(route.request().url()), isShared=false;
  if(url.pathname==='/functions/v1/fof-provider-metadata'){
    assert.equal(url.hostname,'msooylkizqvdrgxrdjww.supabase.co');
    if(!sharedEnabled)return route.fulfill({status:503,json:{error:'catalog_not_configured'}});
    const body=route.request().postDataJSON(), auth=route.request().headers().authorization;
    if(body.guestToken)assert.equal(body.guestToken,'offline-only');
    else {assert.equal(body.profileId,'fixture');assert.equal(auth,'Bearer fixture-owner-access');}
    assert(!JSON.stringify(body).includes('fixture-only-token-1234'));
    if(body.path==='status')return route.fulfill({json:{connected:true}});
    isShared=true;
    url=new URL('https://api.themoviedb.org/3/'+body.path);
  }
  if (url.hostname === 'fof.test') {
    const file = url.pathname === '/' ? 'index.html' : url.pathname.slice(1);
    const local = path.resolve(root, file);
    assert(local.startsWith(root + path.sep), 'path must stay within renderer');
    if (file === 'app.js') return route.fulfill({contentType:'application/javascript',body:app});
    if (!fs.existsSync(local)) return route.fulfill({status:404,body:''});
    return route.fulfill({path:local});
  }
  if (url.hostname === 'api.themoviedb.org') {
    if(!isShared)assert.equal(route.request().headers().authorization,'Bearer fixture-only-token-1234');
    if (url.pathname === '/3/discover/movie' || url.pathname === '/3/discover/tv') {
      assert.equal(url.searchParams.get('with_watch_providers'),'8');
      assert.equal(url.searchParams.get('with_watch_monetization_types'),'flatrate');
      assert.equal(url.searchParams.get('include_adult'),'false');
      assert.equal(url.searchParams.get('watch_region'),'US');
      const sort=url.searchParams.get('sort_by'), genre=url.searchParams.get('with_genres');
      if(sort==='vote_average.desc') assert.equal(url.searchParams.get('vote_count.gte'),'100');
      if(sort.endsWith('_date.desc')) assert.equal(url.searchParams.get('vote_count.gte'),'15');
      if(genre) assert(/^\d+$/.test(genre));
      const series=url.pathname.endsWith('/tv');
      const page=Number(url.searchParams.get('page'));
      const results=Array.from({length:page===1?20:3},(_,i)=>({id:42+(page-1)*20+i,adult:false,title:'Provider Film '+(i+1),name:'Provider Series '+(i+1),poster_path:'/fixture.jpg',release_date:'2026-01-01',first_air_date:'2026-01-01',vote_average:8.1}));
      results.push({id:900,adult:true,title:'Hidden Adult',name:'Hidden Adult'});
      return route.fulfill({json:{results,total_pages:2}});
    }
    if (/^\/3\/trending\/(movie|tv)\/week$/.test(url.pathname)) return route.fulfill({json:{results:[
      {id:44,title:'Weekly Film',name:'Weekly Series'}, {id:42,title:'Provider Film 1',name:'Provider Series 1'},
      {id:999,title:'Not on service',name:'Not on service'}, {id:900,adult:true,title:'Hidden Adult',name:'Hidden Adult'}
    ]}});
    if (url.pathname === '/3/movie/42/external_ids') return route.fulfill({json:{imdb_id:movies[0].id}});
    if (url.pathname === '/3/tv/42/external_ids') return route.fulfill({json:{imdb_id:shows[0].id}});
    return route.fulfill({status:404,json:{}});
  }
  if (url.pathname.includes('/catalog/')) {
    const list = url.pathname.includes('/series/') ? shows : movies;
    const match = decodeURIComponent(url.pathname).match(/search=([^/]+)\.json$/);
    if (match && match[1] === 'old query') {
      await new Promise(resolve => setTimeout(resolve, 600));
      return route.fulfill({json:{metas:[]}});
    }
    return route.fulfill({json:{metas:match ? list.filter(m => m.name.toLowerCase().includes(match[1].toLowerCase())) : list}});
  }
  if (url.pathname.includes('/meta/')) {
    const id=url.pathname.match(/(tt\d+)\.json$/)?.[1];
    return route.fulfill({json:{meta:all.find(m=>m.id===id)||movies[0]}});
  }
  if (route.request().resourceType()==='image') return route.fulfill({contentType:'image/svg+xml',body:decodeURIComponent(artwork.split(',')[1])});
  if (url.pathname.endsWith('/basketball/nba/scoreboard')) {
    const events = ['in','in','pre'].map((state,i)=>({id:'fixture-game-'+i,name:'Fixture game '+i,date:new Date(Date.now()+3600000).toISOString(),status:{type:{state,shortDetail:state==='in'?'Q2':'Scheduled'}},competitions:[{competitors:['away','home'].map((homeAway,j)=>({homeAway,score:String(71+j),team:{displayName:'Fixture Team '+i+j,shortDisplayName:'Team '+i+j,abbreviation:'T'+i+j,logo:artwork,color:j?'29456c':'7d3737'}})),broadcasts:[{names:['Fixture Network']}]}]}));
    return route.fulfill({json:{events}});
  }
  if (url.pathname.includes('/rpc/')) return route.fulfill({json:[]});
  // No live internet; sports and account requests receive deterministic empty responses.
  return route.fulfill({json:{events:[],metas:[]}});
}
async function run(browser, spec) {
  const context=await browser.newContext({viewport:{width:spec.width,height:spec.height},deviceScaleFactor:1,
    ...(spec.touch ? {isMobile:true,hasTouch:true} : {}),reducedMotion:'reduce',serviceWorkers:'block'});
  const page=await context.newPage();
  const errors=[];
  page.on('pageerror', e=>errors.push(e.message));
  let sharedEnabled=false;
  await page.route('**/*',route=>routeFixture(route,sharedEnabled));
  try {
    await page.goto('https://fof.test/');
    await page.waitForFunction(()=>!!window.cinemaFixture);
    await page.evaluate(guest=>window.cinemaFixture.show(guest),!!spec.guest);
    await page.waitForSelector('#page .card[data-id]');
    const visible = await page.locator('.rail .tabs a:visible').evaluateAll(a=>a.map(x=>x.dataset.k));
    assert(visible.includes('home') && visible.includes('sports') && visible.includes('search'), 'core navigation visible');
    const nav=await page.locator('.rail').boundingBox();
    assert(nav && nav.x>=-1 && nav.x+nav.width<=spec.width+1, 'navigation stays in viewport');
    if (!spec.guest) {
      const resume=page.locator('.cw-shelf .cinema-resume').first();
      await resume.waitFor();
      assert((await resume.textContent()).includes('18 min left'),'resume shows accurate time remaining');
      assert(await resume.locator('.cw-art').boundingBox(),'artwork occupies a fixed box');
    }
    const mainAction=page.locator('#page[data-tab=home] .lmh-b .sk.pri');
    assert(await mainAction.isVisible(),'primary Home control is visible');
    const mainActionStyle=await mainAction.evaluate(el=>({background:getComputedStyle(el).backgroundColor,ink:getComputedStyle(el).color}));
    assert.equal(mainActionStyle.background,'rgb(255, 255, 255)','primary Home control has a solid white background, not a hidden pseudo-element');
    assert.equal(mainActionStyle.ink,'rgb(8, 8, 9)','primary Home control has contrasting dark ink');
    await page.screenshot({path:path.join(shots,spec.name+'-home.png')});
    const providers=page.locator('.fof-provider-tile');
    assert.equal(await providers.count(),9,'all nine services are reachable');
    await providers.first().click();
    await page.waitForSelector('#provider-token');
    await page.locator('#provider-token').fill('fixture-only-token-1234');
    await page.locator('#provider-connect button').click();
    await page.waitForSelector('.provider-poster');
    const top=page.locator('[data-shelf=popular] .provider-poster');
    assert.equal(await top.count(),10,'ten ranked titles');
    assert.equal(await page.locator('[data-shelf=popular] .provider-rank').count(),10);
    assert.match(await top.first().innerText(),/Provider Film/);
    assert.equal(await page.getByText('Hidden Adult',{exact:true}).count(),0,'adult titles are excluded');
    await page.locator('[data-shelf=trending]').scrollIntoViewIfNeeded();
    await page.locator('[data-shelf=trending] .provider-poster').first().waitFor();
    assert.equal(await page.locator('[data-shelf=trending] .provider-poster').count(),2,'weekly trending restricted to the selected service');
    assert.match(await page.locator('[data-shelf=trending] .provider-poster').first().innerText(),/Weekly Film/);
    assert.equal(await page.getByText('Not on service',{exact:true}).count(),0);
    await page.locator('[data-shelf=rated]').scrollIntoViewIfNeeded();
    await page.locator('[data-shelf=rated] .provider-poster').first().waitFor();
    await page.locator('[data-shelf=new] .provider-poster').first().waitFor();
    assert.equal(await page.locator('[data-collection=genre-28]').count(),1);
    await page.locator('[data-collection=genre-28]').click();
    await page.locator('.provider-grid .provider-poster').first().waitFor();
    assert.equal(await page.locator('.provider-grid .provider-poster').count(),20);
    await page.locator('#provider-more').click();
    await page.locator('.provider-grid .provider-poster').nth(22).waitFor();
    assert.equal(await page.locator('.provider-grid .provider-poster').count(),23);
    assert.equal(await page.getByText('Hidden Adult',{exact:true}).count(),0);
    assert.equal(await page.locator('#provider-more').isVisible(),false);
    await page.locator('#provider-back').click();
    await top.first().waitFor();
    assert.equal(await page.evaluate(()=>JSON.stringify(localStorage).includes('fixture-only-token-1234')),false,'metadata token is not persisted');
    await page.locator('[data-kind=tv]').click();
    await page.waitForSelector('.provider-poster');
    assert.match(await top.first().innerText(),/Provider Series/);
    assert.equal(await page.locator('[data-collection=genre-10759]').count(),1);
    await page.screenshot({path:path.join(shots,spec.name+'-provider.png')});
    await top.first().click();
    await page.waitForSelector('#dplay');
    assert.equal(await page.locator('#page').getAttribute('data-tab'),'detail','provider opens exact title detail, not playback');
    await page.locator('#back').click();
    await page.waitForSelector('.provider-poster');
    await page.locator('#provider-disconnect').click();
    await page.waitForSelector('#provider-token');
    await page.locator('#provider-back').click();
    await page.waitForSelector('.fof-provider-tile');
    // Same approved profile can browse through the household metadata service without receiving a TMDB key.
    sharedEnabled=true;
    await page.evaluate(()=>window.cinemaFixture.enableShared());
    await providers.first().click();
    await top.first().waitFor();
    assert.equal(await page.locator('#provider-token').count(),0);
    assert.equal(await page.getByText('Connected to household catalog.',{exact:true}).count(),1);
    assert.equal(await page.evaluate(()=>JSON.stringify(localStorage).includes('fixture-only-token-1234')),false);
    await page.screenshot({path:path.join(shots,spec.name+'-provider-shared.png')});
    await top.first().click();
    await page.waitForSelector('#dplay');
    assert.equal(await page.locator('#page').getAttribute('data-tab'),'detail');
    await page.locator('#back').click();
    await top.first().waitFor();
    await page.locator('#provider-back').click();
    await page.waitForSelector('.fof-provider-tile');
    if(spec.guest){
      assert(!visible.includes('live')&&!visible.includes('library')&&!visible.includes('mylist'), 'guest access blocked');
      assert(visible.includes('movies')&&visible.includes('shows'), 'guest allowed catalog is reachable');
      assert(await page.locator('#me').isVisible(),'guest profile access visible');
      await page.evaluate(()=>window.cinemaFixture.go('live'));
      assert.equal(await page.locator('#page').getAttribute('data-tab'),'home','guest direct route rejected');
    } else if (spec.touch) {
      await page.locator('.rail [data-k=library]').click();
      await page.waitForSelector('#page .lrow[data-k=movies]');
      await page.locator('#page .lrow[data-k=movies]').click();
      await page.waitForSelector('#page .card[data-id]');
    }
    await page.evaluate(()=>window.cinemaFixture.go('movies'));
    await page.waitForSelector('#page .card[data-id]');
    const card=page.locator('#page .card[data-id]').first();
    const id=await card.getAttribute('data-id');
    await card.scrollIntoViewIfNeeded(); await card.click();
    await page.waitForSelector('#dplay');
    assert.equal(await page.locator('#page').getAttribute('data-tab'),'detail');
    await page.screenshot({path:path.join(shots,spec.name+'-detail.png')});
    await page.locator('#back').click();
    await page.waitForSelector('#page .card[data-id]');
    assert.equal(await page.locator('#page').getAttribute('data-tab'),'movies');
    await page.waitForFunction(id=>[...document.querySelectorAll('#page [data-id]')].some(x=>x.dataset.id===id),id);
    if(!spec.touch) await page.waitForFunction(id=>document.activeElement?.dataset.id===id,id);
    await page.evaluate(()=>window.cinemaFixture.go('shows'));
    await page.waitForSelector('#page .card[data-id]');
    await page.locator('#page .card[data-id]').first().click();
    await page.waitForSelector('#d-eps');
    assert(await page.locator('#seasons').isVisible(),'episode seasons visible');
    await page.screenshot({path:path.join(shots,spec.name+'-series.png')});
    await page.evaluate(()=>window.cinemaFixture.go('sports'));
    await page.waitForSelector('.cinema-sports-top #spwatch');
    assert.equal(await page.locator('#spwatch').innerText(),'Watch live');
    assert.equal(await page.locator('.cinema-live .spc').count(),2);
    assert.equal(await page.locator('.cinema-sports-bottom .spc').count(),1);
    assert(await page.locator('.score-toggle').getAttribute('aria-pressed')==='true');
    assert.equal(await page.locator('.cinema-live .spt b:visible').count(),0,'live result scores hidden');
    assert.equal(await page.locator('.sppanel .spr b:visible').count(),0,'spotlight scores hidden');
    assert.equal(await page.locator('.sport-hero .sport-hero-marks .sport-mark').count(),2,'real team mark slots');
    assert.equal(await page.locator('.sport-hero video').count(),0,'no speculative sports decoder');
    assert(await page.locator('.sport-hero').isVisible(),'featured game visible');
    await page.locator('.cinema-live .sport-compact').nth(1).click();
    assert((await page.locator('.sport-hero h2').innerText()).includes('Fixture Team 10'),'rail selection updates spotlight');
    assert.equal(await page.locator('.cinema-live .sport-compact').nth(1).getAttribute('aria-pressed'),'true');
    assert.equal(await page.locator('.sport-hero video').count(),0,'selection never starts a stream');
    assert.equal(await page.locator('.cinema-sports-bottom .sport-match-card .sport-mark').count(),2);
    const sportBounds = await page.locator('.sport-hero').evaluate(el=>({width:el.clientWidth,scroll:el.scrollWidth}));
    assert(sportBounds.scroll <= sportBounds.width + 2,'sport spotlight fits its viewport');

    if(spec.guest) assert.equal(await page.locator('.pinadd').count(),0,'guest pinned IPTV access excluded');
    await page.screenshot({path:path.join(shots,spec.name+'-sports.png')});
    await page.locator('.score-toggle').click();
    await page.waitForSelector('.cinema-sports-top #spwatch');
    assert.equal(await page.locator('.cinema-live .spt b:visible').count(),4,'scores can be revealed');
    await page.locator('.rail [data-k=search]').click();
    await page.waitForSelector('#sq');
    // Force a slow older request, then a newer query. The old result must never replace the new one.
    await page.locator('#sq').fill('old query');
    await page.waitForTimeout(350);
    await page.locator('#sq').fill('Fixture Film 2');
    await page.waitForFunction(()=>document.querySelector('#sr')?.textContent.includes('Fixture Film 2'));
    await page.waitForTimeout(700);
    assert((await page.locator('#sr').textContent()).includes('Fixture Film 2'),'stale search response did not replace new search');
    await page.screenshot({path:path.join(shots,spec.name+'-search.png')});
    assert.equal(errors.length,0,errors.join('\n'));
    console.log(spec.name + ': navigation, details, seasons, search, focus and permission fixture passed');
  } catch(e) {
    await page.screenshot({path:path.join(shots,spec.name+'-failed.png')}).catch(()=>{});
    throw e;
  } finally { await context.close(); }
}
(async()=>{
  for (const engine of ['chromium','webkit']) {
    const browser=await (engine==='chromium'?chromium:webkit).launch({headless:true});
    try { for(const spec of cases.filter(x=>x.engine===engine)) await run(browser,spec); }
    finally { await browser.close(); }
  }
})().catch(e=>{console.error(e);process.exitCode=1;});
