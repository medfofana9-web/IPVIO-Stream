// Browser-only provider preferences. Never store media URLs, credentials or titles in the health log.
const WebSources = (() => {
  // Fastest first: CineSrc started in about 3 s in testing, Vidora is slower to start (Dec 2026)
  const players = { CineSrc:'https://cinesrc.st', Vidora:'https://vidora.ac', VidLink:'https://vidlink.pro', VidFast:'https://vidfast.vc', Videasy:'https://player.videasy.ws' };
  // Connect to the players as soon as the app loads, so Play does not wait for that
  Object.values(players).slice(0,4).forEach(u => { const l = document.createElement('link'); l.rel = 'preconnect'; l.href = u; document.head.appendChild(l); });
  const key = () => 'webSources.v1.' + acct.profile?.id;
  // Every player starts on (after DragonStreams); Playback sources turns one off. Saved choices stay as they are.
  const prefs = () => Object.assign(Object.fromEntries(Object.keys(players).map(n => [n, true])), store.get(key(), {}));
  const enabled = () => Object.keys(players).filter(n => prefs()[n] === true);
  const stats = () => store.get(key()+'.health', {});
  const rating = n => {
    const h = stats()[n] || {};
    return ((h.ok || 0)+2)/((h.ok || 0)+(h.errors || 0)+4);
  };
  function record(name, ok, ms) {
    if (!(Object.hasOwn(players,name) || name==='DragonStreams')) return;
    const all = stats(), h = all[name] ||= {ok:0, errors:0};
    if (ok) { h.ok++; h.ms = Math.round(ms); } else h.errors++;
    store.set(key()+'.health', all);
  }
  function link(name, req, id) {
    if (!Object.hasOwn(players,name) || !/^\d{1,10}$/.test(String(id)) || !+id || !subtitleIdentity(req)) return null;
    const cine = name==='CineSrc', tv = req.type==='series';
    if (tv && ![req.season,req.episode].every(n => Number.isSafeInteger(+n) && +n>0)) return null;
    const url = new URL((cine||name==='Videasy'?'/embed':'')+'/'+(tv?'tv':'movie')+'/'+id,players[name]);
    if (tv && cine) { url.searchParams.set('s',req.season); url.searchParams.set('e',req.episode); }
    else if (tv) url.pathname += '/'+req.season+'/'+req.episode;
    // FOF TV already selected the saved position. A second prompt looks like a stalled stream.
    if (cine) {
      url.searchParams.set('prioritize','true');
      if (req.start>0) url.searchParams.set('continueprompt','false');
    }
    if (req.start>0 && name!=='Videasy') url.searchParams.set(cine?'t':'startAt',Math.floor(req.start/1000));
    return url.href;
  }
  const ids = new Map();
  function note(type,id,m) {
    const n = m?.moviedb_id || m?.tmdb_id || m?.tmdbId;
    if (/^[1-9]\d{0,9}$/.test(String(n))) ids.set(type+id,+n);
  }
  function panel(type,id) {
    const d = document.createElement('dialog');
    d.className='fofProviders';
    const options=prefs(), health=stats();
    d.innerHTML='<form method="dialog"><header><small>FOF TV  /  WEB</small><button aria-label="Close">×</button></header><h2>Playback sources</h2><p>'+(typeof GUEST !== 'undefined' && GUEST ? '' : 'DragonStreams goes first when connected. ')+'Enable only services you have permission to use. External players receive the title ID and may show ads.</p>'+
      [...(typeof GUEST !== 'undefined' && GUEST ? [] : ['DragonStreams']),...Object.keys(players)].map(n=>{
        const h=health[n], connected=acct.addons.some(isDragonAddon);
        return '<label><div><b>'+n+'</b><small>'+(h?h.ok+' starts · '+h.errors+' errors'+(h.ms?' · last start '+(h.ms/1000).toFixed(1)+'s':''):'No measurements yet')+'</small></div>'+
          (n==='DragonStreams'?(connected?'Connected':'Not connected'):'<input type="checkbox" name="'+n+'" '+(options[n]?'checked':'')+'>')+'</label>';
      }).join('')+'<p>External players manage their own captions. Direct playback uses English tracks, OpenSubtitles and any prepared caption files.</p><label>TMDB ID for this title<input name="tmdb" type="text" pattern="[1-9][0-9]{0,9}" inputmode="numeric" placeholder="Auto"></label><button class="save" value="save">Save settings</button></form>';
    document.body.append(d);
    const f=d.querySelector('form'), k=type+id;
    f.elements.tmdb.value=options[k] || ids.get(k) || '';
    d.onclose=()=>{
      if(d.returnValue==='save'){
        for(const n of Object.keys(players)) options[n]=f.elements[n].checked;
        options[k]=f.elements.tmdb.value;
        store.set(key(),options);
      }
      d.remove();
    };
    d.showModal();
  }
  async function choices(req) {
    const names=enabled(), k=req.type+req.id;
    if (!names.length || !subtitleIdentity(req)) return [];
    if (!prefs()[k] && !ids.has(k)) {
      const m=await Promise.race([metaOf(req.type,req.id),new Promise(r=>setTimeout(r,2500))]);
      note(req.type,req.id,m);
    }
    const id=prefs()[k] || ids.get(k);
    if (!id) { toast('No TMDB match. Enter the title ID in Playback sources.'); return []; }
    // Prefer a player that actually advanced this series. Give CineSrc a fresh
    // chance after the prompt fix, unless it recently failed on this device.
    const recent=store.get(key()+'.recent',{})[k];
    const preferred=recent?.ok ? recent.name : 'CineSrc';
    const priority=n=>n==='Videasy'?3:recent && !recent.ok && recent.name===n && Date.now()-recent.at<120000 ? 2 : n===preferred?0:1;
    const ms=n=>stats()[n]?.ms||99999;
    return names.sort((a,b)=>priority(a)-priority(b)||(Math.round(rating(b)*10)-Math.round(rating(a)*10))||(ms(a)-ms(b))).map(n=>({webPlayer:n,tmdb:id,addonName:n,file:'External player · provider captions',url:link(n,req,id)})).filter(s=>s.url);
  }
  let active;
  function stop() {
    if (!active) return;
    const a=active; active=null;
    clearInterval(a.timer); window.removeEventListener('message',a.handler); a.box.remove();
    if (a.duration) saveResume(true,a.position,a.duration);
  }
  function launch(item,src) {
    starting(false);
    // On the TV the player opens full screen in FOF TV itself, where the remote controls it
    if (window.FofTV && window.FofTV.play) { closePlayer(); window.FofTV.play(link(src.webPlayer,{...item.req,start:item.start},src.tmdb)); return; }
    const box=document.createElement('div');
    box.className='fofFrame';
    box.innerHTML='<header><button>‹ Back</button><b></b><button>Sources</button><button>Try next</button></header><iframe title="External video player" sandbox="allow-scripts allow-same-origin allow-presentation" allow="autoplay; fullscreen; picture-in-picture" referrerpolicy="no-referrer"></iframe>';
    const frame=box.querySelector('iframe'), name=src.webPlayer;
    box.querySelector('b').textContent=name+' · '+item.title;
    const [back,pick,next]=box.querySelectorAll('button');
    const a=active={box,position:(item.start||0)/1000,duration:0};
    back.onclick=closePlayer;
    // Sources opens over the playing title; it keeps playing until another source is picked
    pick.onclick=()=>sources({...item.req,start:Math.round(a.position*1000)});
    const refreshNext=()=>{ next.disabled=item.idx+1>=item.list.length; };
    refreshNext();
    const advance=()=>{
      if(active!==a)return;
      refreshNext();
      if(next.disabled){ if(typeof GUEST!=='undefined'&&GUEST){closePlayer();toast('This one is not available right now. Try another title.',3200);return;} pick.onclick();return;}
      const idx=item.idx+1;
      play({...item,idx,url:item.list[idx].url,start:Math.round(a.position*1000)});
    };
    next.onclick=advance;
    frameActions(box,back,pick,next,name,item.title+(item.req.type==='series'?' · S'+item.req.season+' E'+item.req.episode:''));
    const t=performance.now();
    let started=false, latest=t, paused=false, heard=false;
    const recentKey=key()+'.recent';
    const remember=ok=>{
      const k=item.req.type+item.req.id;
      const recent=store.get(recentKey,{});
      delete recent[k];
      recent[k]={name,ok,at:Date.now()};
      store.set(recentKey,Object.fromEntries(Object.entries(recent).slice(-80)));
    };
    const error=()=>{if(active===a){record(name,false);remember(false);advance();}};
    a.handler=e=>{
      if(active!==a || e.source!==frame.contentWindow || e.origin!==players[name])return;
      const msg=e.data, data=msg?.data || msg;
      const event=name==='CineSrc' ? String(msg?.type).replace(/^cinesrc:/,'') : msg?.type==='PLAYER_EVENT' && data?.event;
      if(!event || !data || (data.tmdbId!=null && +data.tmdbId!==+src.tmdb))return;
      if(item.req.type==='series' && ((data.season!=null && +data.season!==+item.req.season)||(data.episode!=null && +data.episode!==+item.req.episode)))return;
      if(['pause','ended'].includes(event))heard=true;
      if(event==='error')return error();
      if(event==='pause'||event==='ended'){paused=true;return;}
      if(event==='play'){paused=false;latest=performance.now();heard=started;}
      if(!['timeupdate','seeked'].includes(event))return;
      const p=data.currentTime,d=data.duration;
      if(!Number.isFinite(p)||!Number.isFinite(d)||p<0||p>d||d<=0||d>86400)return;
      // A newly loaded player can report zero while seeking. Do not replace
      // the resume point or credit an idle player with a successful start.
      if(!started && event!=='seeked' && (p===0 || (a.position>10 && p<a.position-10)))return;
      if(!started && event==='seeked' && p===0 && a.position>10)return;
      if(p!==a.position)latest=performance.now();
      if(p>0&&!started && event==='timeupdate' && p>a.position){
        started=true;heard=true;record(name,true,performance.now()-t);remember(true);
      }
      a.position=p;a.duration=d;saveResume(false,p,d);
    };
    window.addEventListener('message',a.handler);
    a.timer=setInterval(()=>{
      refreshNext();
      // Allow slower players to finish once they signal play. Avoid switching a paused video.
      if(name!=='Videasy' && !heard && !document.hidden && performance.now()-t>(next.disabled?25000:10000)){heard=true;error();return;}
      if(document.hidden||paused||!started){latest=performance.now();return;}
      if(performance.now()-latest>30000 && !next.disabled)error();
    },2000);
    frame.onerror=error;
    frame.src=link(name,{...item.req,start:item.start},src.tmdb);
    $('#player').append(box);
  }
  // Preprocessed caption assets live beside the browser build. No API keys in the client.
  async function captions(item,signal) {
    const key=subtitleIdentity(item.req);
    if (!key) return [];
    const load=async name=>{
      const path='captions/'+key.replaceAll(':','-')+'/'+name+'.vtt';
      const r=await fetch(path,{signal,credentials:'omit',redirect:'error'});
      if(!r.ok || Number(r.headers.get('content-length'))>2000000) return [];
      const text=await r.text();
      return text.length<=2000000 ? parseSubtitleCues(text) : [];
    };
    const jobs=[lookupEnglish(item,signal),...['subdl','subsource','translation'].map(load)];
    const safe=jobs.map(p=>p.catch(()=>[]));
    const rank=cues=>{
      if(!cues.length)return -1;
      const last=cues[cues.length-1].end;
      const length=V.duration*1000;
      if(Number.isFinite(length) && length>0 && last>length+90000)return -1;
      const gaps=cues.filter(c=>/\b(?:speaking|speaks|in) (?:spanish|french|italian|german|arabic)\b/i.test(c.text)).length;
      const coverage=Number.isFinite(length)&&length>0?Math.min(1,last/length):1;
      return coverage - Math.min(0.5,gaps*0.08);
    };
    // Keep the fingerprint match first unless it is absent, incomplete or has untranslated dialogue.
    const prepared=await Promise.all(safe.slice(1));
    const first=prepared.some(c=>c.length) ? await Promise.race([safe[0],new Promise(r=>setTimeout(()=>r([]),3000))]) : await safe[0];
    const tracks=[first,...prepared].filter(c=>rank(c)>=0);
    return tracks.sort((a,b)=>rank(b)-rank(a))[0] || [];
  }
  return {captions,note,panel,choices,link,launch,stop,record,enabled,get active(){return !!active;}};
})();
