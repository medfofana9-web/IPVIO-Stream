// Run after build-watch.py. All network requests are intercepted.
const {chromium}=require('playwright');
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROME_PATH || undefined,args:['--no-sandbox']});
 try {
 const p=await browser.newPage();
 p.setDefaultTimeout(4000);
 const errors=[];
 p.on('pageerror',e=>errors.push(e.message));
 await p.route('**/*',r=>{
   const u=new URL(r.request().url());
   if(u.hostname==='test.local'){
     if(u.pathname.endsWith('/translation.vtt'))return r.fulfill({body:'WEBVTT\n\n00:01.000 --> 00:04.000\nHello, friend.'});
     const file=path.join(__dirname,'watch',u.pathname);
     return fs.existsSync(file)&&fs.statSync(file).isFile()?r.fulfill({path:file}):r.fulfill({status:404});
   }
   if(r.request().resourceType()==='document')return r.fulfill({contentType:'text/html',body:'<body>Test player</body>'});
   return r.fulfill({status:404,headers:{'access-control-allow-origin':'*'}});
 });
 await p.goto('https://test.local/index.html');
 await p.evaluate(()=>{
   acct.profile={id:'test'};acct.mylist=[];
   window.req={id:'tt3281796',type:'series',season:5,episode:7,name:'Power'};
   WebSources.note('series',req.id,{moviedb_id:54650});
   WebSources.panel('series',req.id);
 });
 if(process.env.SCREEN)await p.locator('dialog').screenshot({path:process.env.SCREEN});
 for(const n of ['Vidora','CineSrc','VidLink','VidFast'])await p.check('input[name="'+n+'"]');
 await p.click('.save');
 await p.waitForFunction(()=>WebSources.enabled().length===4);
 const links=await p.evaluate(async()=>{
   const result=(await playbackChoices(req)).map(s=>s.url);
   acct.profile.id='other';
   if(WebSources.enabled().length)throw Error('profile isolation');
   acct.profile.id='test';
   if(WebSources.link('Vidora',{...req,episode:0},54650))throw Error('bad episode');
   if(!WebSources.link('VidLink',{type:'movie',id:'tt12345'},777).endsWith('/movie/777'))throw Error('movie');
   window.saves=[];saveResume=(force,pos)=>{if(pos)saves.push(pos)};
   await watch(req);
   return result;
 });
 assert.equal(links.length,4);assert.equal(links[0],'https://vidora.ac/tv/54650/5/7');
 const frame=await p.waitForSelector('.fofFrame iframe');
 const child=await frame.contentFrame();
 await child.waitForSelector('body');
 await child.evaluate(()=>parent.postMessage({type:'PLAYER_EVENT',data:{event:'timeupdate',currentTime:66,duration:2000,tmdbId:54650,season:5,episode:6}},'*'));
 await child.evaluate(()=>parent.postMessage({type:'PLAYER_EVENT',data:{event:'timeupdate',currentTime:84,duration:2000,tmdbId:54650,season:5,episode:7}},'*'));
 await p.waitForFunction(()=>saves.includes(84));
 assert.deepEqual(await p.evaluate(()=>saves),[84]);
 await p.click('.fofFrame button:last-child');
 assert.match(await p.getAttribute('.fofFrame iframe','src'),/cinesrc.st\/embed\/tv\/54650\?s=5&e=7&t=84/);
 await p.click('.fofFrame button:first-child');
 assert.equal(await p.locator('.fofFrame').count(),0);
 assert.equal(await p.evaluate(async()=>{lookupEnglish=async()=>[{text:'[speaking Spanish]',end:4000}];return (await WebSources.captions({req},new AbortController().signal))[0].text}),'Hello, friend.');
 assert.deepEqual(errors,[]);
 console.log('Web provider selection, episode identity, isolation, playback, resume, cleanup and caption fallback passed');
 } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
