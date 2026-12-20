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
    if (ok) { h.ok++; h.ms = Math.round(ms); h.streak=0; h.until=0; }
    else { if(typeof navigator!=='undefined'&&globalThis.navigator?.onLine===false)return;h.errors++;h.streak=(h.streak||0)+1;if(h.streak>=2)h.until=Date.now()+600000; }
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
      url.searchParams.set('color','#f51c38');
      if(req.fofCinema){
        // This provider ties subtitles to the controls layer. Let its controls
        // idle naturally while FOF handles pointer events, preserving the cues.
        url.searchParams.set('controls','true');
        url.searchParams.set('autonext','false');
      }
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
    const rates=stats(),cooling=n=>Number(rates[n]?.until>Date.now());
    return names.sort((a,b)=>cooling(a)-cooling(b)||priority(a)-priority(b)||(Math.round(rating(b)*10)-Math.round(rating(a)*10))||(ms(a)-ms(b))).map(n=>({webPlayer:n,tmdb:id,addonName:n,file:'External player · provider captions',url:link(n,req,id)})).filter(s=>s.url);
  }
  // Use CineSrc's documented message interface. Keep the original controls
  // available for track selection, casting and browsers without player events.
  function cinema(a, frame, item, restore) {
    const box=a.box, head=box.querySelector('header'), menu=head.querySelector('details');
    const origin=players.CineSrc;
    const send=(command,...args)=>{
      if(active===a) frame.contentWindow?.postMessage({type:'cinesrc:command',command,args},origin);
    };
    const icon=(path)=>'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="'+path+'"/></svg>';
    const btn=(key,label,content)=>'<button type="button" data-action="'+key+'" aria-label="'+label+'" title="'+label+'">'+content+'</button>';
    const title=document.createElement('div');
    title.className='cinemaTitle';
    title.innerHTML='<strong></strong><span></span>';
    title.querySelector('strong').textContent=item.title;
    head.insertBefore(title,menu);
    const overlay=document.createElement('div');
    overlay.className='cinemaUI';
    overlay.innerHTML='<div class="cinemaSurface"></div><div class="cinemaFoot">'+
      '<div class="cinemaMeta"></div><input class="cinemaSeek" type="range" min="0" max="1" step="0.1" value="0" aria-label="Seek" disabled>'+
      '<div class="cinemaTimes"><time>0:00</time><span class="cinemaRemaining">−0:00</span></div><div class="cinemaRow">'+
      btn('toggle','Play',icon('M6 4 20 12 6 20Z')+'<span class="cinema-label">Play</span>')+
      btn('next','Next episode',icon('M5 4 17 12 5 20Z M20 4V20')+'<span class="cinema-label">Next episode</span>')+
      '<div class="grow"></div>'+
      btn('tracks','Subtitles and original player controls','<span class="cinemaCC">CC</span><span class="cinema-label">Subtitles</span>')+
      '<span class="cinemaSourceAnchor"></span>'+
      btn('settings','More playback options','<span class="cn-dots">···</span><span class="cinema-label">More</span>')+
      '</div></div><div class="cinemaSettings" hidden><label>Speed <select aria-label="Playback speed">'+
      [0.75,1,1.25,1.5,2].map(v=>'<option value="'+v+'" '+(v===1?'selected':'')+'>'+v+'×</option>').join('')+
      '</select></label>'+
      btn('rewind','Back 10 seconds','<i class="ic-back10"></i><span>Back 10 seconds</span>')+
      btn('forward','Forward 10 seconds','<i class="ic-fwd10"></i><span>Forward 10 seconds</span>')+
      btn('sound','Mute',icon('M3 9H7L12 5V19L7 15H3Z M16 8Q20 12 16 16 M19 5Q26 12 19 19')+'<span>Mute / unmute</span>')+
      '<label>Volume <input class="cinemaVolume" aria-label="Volume" type="range" min="0" max="1" step=".05" value="1"></label>'+
      btn('full','Fullscreen',icon('M9 3H3V9M15 3H21V9M21 15V21H15M9 21H3V15')+'<span>Full screen</span>')+
      btn('original','Original player controls','Original player controls')+'</div>';
    overlay.querySelector('.cinemaMeta').append(title);
    overlay.querySelector('.cinemaRow').insertBefore(menu,overlay.querySelector('.cinemaSourceAnchor'));
    box.classList.add('cinema');
    box.append(overlay);
    const q=s=>overlay.querySelector(s), control=k=>q('[data-action="'+k+'"]');
    const slider=q('.cinemaSeek'), surface=q('.cinemaSurface'), settings=q('.cinemaSettings'), volume=q('.cinemaVolume');
    const toggle=control('toggle'), sound=control('sound'), next=control('next');
    next.hidden=true;
    let paused=true, muted=false, duration=0, dragging=false, timer, prev=-1;
    const announce=(b,label)=>{b.title=label;b.setAttribute('aria-label',label);};
    function show(){
      clearTimeout(timer);
      box.classList.remove('quiet');
      timer=setTimeout(()=>{
        const tv=document.body?.classList?.contains('tv');
        if(!paused && !menu.open && settings.hidden && !dragging && (tv || !box.querySelector('button:focus-visible,summary:focus-visible,input:focus-visible'))){
          if(tv&&box.contains(document.activeElement))document.activeElement?.blur();
          box.classList.add('quiet');
        }
      },3000);
    }
    function state(value){
      paused=value;
      box.classList.toggle('cinemaPaused',value);
      announce(toggle,paused?'Play':'Pause');
      toggle.innerHTML=(paused?icon('M6 4 20 12 6 20Z'):icon('M8 5V19 M16 5V19'))+'<span class="cinema-label">'+(paused?'Play':'Pause')+'</span>';
      show();
    }
    function draw(position){
      if(!duration)return;
      slider.disabled=false;
      slider.max=duration;
      slider.value=position;
      slider.style.setProperty('--played',Math.min(100,position/duration*100)+'%');
      q('time').textContent=fmt(position);
      q('.cinemaRemaining').textContent='−'+fmt(Math.max(0,duration-position));
      slider.setAttribute('aria-valuetext',fmt(position)+' of '+fmt(duration));
    }
    const seek=pos=>{
      if(!duration)return;
      const to=Math.max(0,Math.min(duration,pos));
      send('seek',to);draw(to);show();
    };
    const closeMenus=()=>{settings.hidden=true;menu.open=false;show();};
    toggle.onclick=()=>{send(paused?'play':'pause');show();};
    control('rewind').onclick=()=>seek(a.position-10);
    control('forward').onclick=()=>seek(a.position+10);
    sound.onclick=()=>send('setMuted',!muted);
    volume.oninput=()=>{send('setMuted',false);send('setVolume',+volume.value);};
    slider.oninput=()=>{dragging=true;draw(+slider.value);};
    slider.onchange=()=>{dragging=false;seek(+slider.value);};
    slider.onpointercancel=()=>{dragging=false;show();};
    slider.onblur=()=>{dragging=false;show();};
    control('full').onclick=async()=>{
      try{
        if(document.fullscreenElement)await document.exitFullscreen();
        else await $('#player').requestFullscreen();
      }catch{toast('Fullscreen is available in the original player controls.');}
    };
    control('settings').onclick=()=>{menu.open=false;settings.hidden=!settings.hidden;show();};
    control('tracks').onclick=control('original').onclick=restore;
    q('select').onchange=e=>{send('setPlaybackRate',+e.target.value);closeMenus();};
    surface.onclick=()=>{
      if(box.classList.contains('quiet')||menu.open||!settings.hidden)return closeMenus();
      toggle.click();
    };
    surface.ondblclick=()=>control('full').click();
    box.addEventListener('pointermove',e=>{if(e.pointerType==='mouse')show();});
    box.addEventListener('focusin',show);
    box.addEventListener('focusout',show);
    menu.addEventListener('toggle',()=>{settings.hidden=true;show();});
    const keys=e=>{
      if(active!==a || box.classList.contains('providerMode') || document.querySelector('.sheet-bg') || e.target.matches('input,select'))return;
      if(e.key==='Escape'&&(menu.open||!settings.hidden||document.fullscreenElement)){
        closeMenus();e.stopImmediatePropagation();return;
      }
      if(e.key===' '&&e.target.closest('button,summary'))return;
      const k=({' ':'toggle',ArrowLeft:'rewind',ArrowRight:'forward',m:'sound',f:'full',c:'tracks'})[e.key];
      if(typeof k==='string'){e.preventDefault();e.stopImmediatePropagation();control(k).click();show();}
    };
    // On a TV, OK and Left/Right control playback until a row is selected.
    // Back dismisses that row before leaving the player.
    a.remote=key=>{
      const focused=document.activeElement;
      const original=box.classList.contains('providerMode');
      if(original){
        if(key!=='Back')return false;
        box.querySelector('.backToFof').click();
        box.querySelector('.screenBack').blur();
        return true;
      }
      const clear=()=>{if(box.contains(focused))focused.blur();closeMenus();};
      const row=menu.open?Array.from(menu.querySelectorAll('button:not(:disabled)')):
        !settings.hidden?Array.from(settings.querySelectorAll('select,input,button:not([hidden])')):
        Array.from(overlay.querySelectorAll('.cinemaRow button:not([hidden]),.cinemaRow summary')).filter(el=>!el.closest('.screenPanel'));
      const i=row.indexOf(focused);
      if(key==='Back'){
        if(i<0&&!menu.open&&settings.hidden)return false;
        clear();return true;
      }
      if(!['ArrowUp','ArrowDown','ArrowLeft','ArrowRight','Enter','MediaPlayPause'].includes(key))return false;
      show();
      if(key==='MediaPlayPause'){toggle.click();return true;}
      if(key==='Enter'){
        if(i<0)toggle.click();
        else if(focused.tagName==='SELECT'){
          focused.selectedIndex=(focused.selectedIndex+1)%focused.options.length;
          focused.onchange({target:focused});focused.blur();
        }else if(focused.tagName==='INPUT'){focused.focus();}
        else{focused.click();if(menu.open)menu.querySelector('button:not(:disabled)')?.focus();else if(!settings.hidden)q('select').focus();}
        return true;
      }
      if(!settings.hidden&&focused===volume&&(key==='ArrowLeft'||key==='ArrowRight')){
        volume.value=String(Math.max(0,Math.min(1,+volume.value+(key==='ArrowLeft'?-.05:.05))));volume.oninput();return true;
      }
      if(menu.open||!settings.hidden||((key==='ArrowLeft'||key==='ArrowRight')&&i>=0)){
        const step=key==='ArrowLeft'||key==='ArrowUp'?-1:1;
        row[(i+step+row.length)%row.length]?.focus();return true;
      }
      if(key==='ArrowUp'){clear();menu.open=true;menu.querySelector('button:not(:disabled)')?.focus();}
      else if(key==='ArrowDown'){if(i>=0)clear();else toggle.focus();}
      else control(key==='ArrowLeft'?'rewind':'forward').click();
      return true;
    };
    document.addEventListener('keydown',keys,true);
    a.dispose=()=>{clearTimeout(timer);document.removeEventListener('keydown',keys,true);};
    if(item.req.type==='series'){
      const req=item.req, ep=title.querySelector('span');
      ep.textContent='S'+req.season+' E'+req.episode;
      if (!item.standalone) metaOf('series',req.id).then(m=>{
        if(active!==a||!m?.videos)return;
        const current=m.videos.find(v=>+v.season===+req.season&&+v.episode===+req.episode);
        if(current?.name||current?.title)ep.textContent+=' · '+(current.name||current.title);
        const nx=nextEpisode(m.videos,req.season,req.episode);
        if(!nx||Date.parse(nx.released)>Date.now())return;
        next.hidden=false;
        next.onclick=()=>watch({type:'series',id:req.id,name:req.name,season:nx.season,episode:nx.episode});
      }).catch(()=>{});
    }
    show();
    return (event,data)=>{
      if(event==='ready'){send('getPaused');send('getDuration');send('getVolume');send('getMuted');}
      if(event==='play')state(false);
      if(event==='pause'||event==='ended')state(true);
      if(event==='response'&&data.command==='getPaused'&&typeof data.result==='boolean')state(data.result);
      const d=event==='response'&&data.command==='getDuration'?data.result:data.duration;
      if(Number.isFinite(d)&&d>0&&d<=86400){duration=d;if(!dragging)draw(a.position);}
      if(event==='volumechange'||event==='response'){
        const v=event==='volumechange'?data.volume:data.command==='getVolume'?data.result:null;
        const m=event==='volumechange'?data.muted:data.command==='getMuted'?data.result:null;
        if(Number.isFinite(v))volume.value=v;
        if(typeof m==='boolean'){muted=m;announce(sound,m?'Unmute':'Mute');sound.classList.toggle('silent',m);}
      }
      if(event==='timeupdate'||event==='seeked'){
        const p=data.currentTime;
        if(!Number.isFinite(p)||p<0||p>duration)return;
        if(!dragging)draw(p);
        if(paused&&prev>=0&&p>prev&&event==='timeupdate')state(false);
        prev=p;
      }
    };
  }
  let active;
  function stop() {
    if (!active) return;
    const a=active; active=null;
    a.dispose?.();clearInterval(a.timer); window.removeEventListener('message',a.handler); a.box.remove();
    if (a.duration) saveResume(true,a.position,a.duration);
  }
  function launch(item,src) {
    starting(false);
    // On the TV the player opens full screen in FOF TV itself, where the remote controls it
    if (src.webPlayer!=='CineSrc' && window.FofTV && window.FofTV.play) { closePlayer(); window.FofTV.play(link(src.webPlayer,{...item.req,start:item.start},src.tmdb)); return; }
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
    const cine=name==='CineSrc';
    const modern=cine && !item.originalControls && typeof window.postMessage==='function';
    // Hand the same frame back to the viewer for subtitle selection. Never
    // navigate, restart the stream or lose its current time during this handoff.
    const changeMode=originalControls=>{
      if(active!==a)return;
      box.classList.toggle('providerMode',originalControls);
      box.classList.remove('quiet','resting');
      box.querySelector('details').open=false;
      box.querySelector('.cinemaSettings').hidden=true;
      frame.tabIndex=originalControls?0:-1;
      if(originalControls)frame.focus();else box.querySelector('.screenBack').focus();
    };
    const update=modern ? cinema(a,frame,item,()=>changeMode(true)) : null;
    if(modern){
      frame.tabIndex=-1;
      const backToFof=document.createElement('button');
      backToFof.className='backToFof';
      backToFof.textContent='‹  FOF TV controls';
      backToFof.onclick=()=>changeMode(false);
      box.append(backToFof);
    }
    if(cine && item.originalControls){
      const restore=document.createElement('button');
      restore.textContent='Use FOF TV controls';
      restore.onclick=()=>play({...item,originalControls:false,start:Math.round(a.position*1000)});
      box.querySelector('.screenPanel').prepend(restore);
    }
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
      update?.(event,data);
      if(modern && event==='ended' && item.req.type==='series' && acct.onboard?.next!==false){
        const go=box.querySelector('[data-action="next"]');
        if(go&&!go.hidden){setTimeout(()=>{if(active===a && paused && a.duration>0 && a.position>=a.duration-3)go.click();},8000);}
      }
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
      if(globalThis.navigator?.onLine!==false && name!=='Videasy' && !heard && !document.hidden && performance.now()-t>(next.disabled?25000:8000)){heard=true;error();return;}
      if(document.hidden||paused||!started||globalThis.navigator?.onLine===false){latest=performance.now();return;}
      if(performance.now()-latest>16000 && !next.disabled)error();
    },2000);
    frame.onerror=error;
    frame.src=link(name,{...item.req,start:item.start,fofCinema:modern},src.tmdb);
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
  // Android owner mode has its own catalogue. Share the actual controls and
  // message protocol without exposing native functions to the provider frame.
  function mountTv(url,title,season,episode) {
    const u=new URL(url);
    if(u.origin!==players.CineSrc || !/^\/embed\/(movie|tv)\/\d+$/.test(u.pathname))return;
    const box=document.createElement('div');
    box.className='fofFrame';
    box.innerHTML='<header><button></button><button></button><button></button></header><iframe title="Video" sandbox="allow-scripts allow-same-origin allow-presentation" allow="autoplay; fullscreen; picture-in-picture" referrerpolicy="no-referrer"></iframe><button class="backToFof">‹ FOF TV controls</button>';
    const [back,pick,next,restore]=box.querySelectorAll('button'),frame=box.querySelector('iframe');
    frameActions(box,back,pick,next,'CineSrc',title);
    back.onclick=()=>location.assign('/close');
    pick.onclick=()=>location.assign('/sources');
    next.onclick=()=>location.assign('/next');
    const a=active={box,position:0};
    const mode=on=>{
      box.classList.toggle('providerMode',on);
      box.classList.remove('quiet');
      box.querySelector('.cinemaSettings').hidden=true;
      frame.tabIndex=on?0:-1;
      if(on)frame.focus();else frame.blur();
    };
    restore.onclick=()=>mode(false);
    const req={type:u.pathname.startsWith('/embed/tv/')?'series':'movie',season,episode};
    const update=cinema(a,frame,{title,req,standalone:true},()=>mode(true));
    mode(false);
    a.handler=e=>{
      if(e.source!==frame.contentWindow||e.origin!==players.CineSrc||!e.data)return;
      const data=e.data.data||e.data, event=String(e.data.type).replace(/^cinesrc:/,'');
      if((event==='timeupdate'||event==='seeked')&&Number.isFinite(data.currentTime)&&data.currentTime>=0)a.position=data.currentTime;
      update(event,data);
    };
    window.addEventListener('message',a.handler);
    u.searchParams.set('controls','true');
    u.searchParams.set('color','#f51c38');
    u.searchParams.set('prioritize','true');
    frame.src=u.href;
    document.getElementById('player').append(box);
  }
  return {mountTv,remote:key=>active?.remote?.(key),captions,note,panel,choices,link,launch,stop,record,enabled,health:stats,snapshot:()=>active&&({position:active.position,duration:active.duration}),get active(){return !!active;}};
})();

function frameActions(box, back, pick, next, provider, label) {
  const head=box.querySelector('header');
  head.className='screenBar';
  head.replaceChildren();
  const menu=document.createElement('details');
  menu.className='screenMenu';
  menu.innerHTML='<summary aria-label="Sources"><svg aria-hidden="true" viewBox="0 0 24 24"><path d="m2 7 10-5 10 5-10 5zM2 12l10 5 10-5M2 17l10 5 10-5"/></svg><span>Sources</span><i></i></summary><div class="screenPanel"><small>NOW PLAYING</small><strong></strong><span class="screenProvider"></span></div>';
  const panel=menu.querySelector('.screenPanel');
  panel.querySelector('strong').textContent=label;
  panel.querySelector('.screenProvider').textContent=provider;
  pick.textContent='All sources';
  next.textContent=box.classList.contains('sbFrame')?'Next server':'Try next source';
  panel.append(next,pick);
  back.className='screenBack';
  back.setAttribute('aria-label','Back');
  back.title='Back';
  back.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 5-7 7 7 7"/></svg>';
  const wake=document.createElement('button');
  wake.className='screenWake';
  wake.setAttribute('aria-label','Show player controls');
  wake.innerHTML='<span></span>';
  head.append(back,menu);
  box.append(wake);
  let timer;
  function show(){
    box.classList.remove('resting');
    clearTimeout(timer);
    timer=setTimeout(()=>{
      if(!box.isConnected || menu.open || head.querySelector(':focus-visible'))return;
      if(head.contains(document.activeElement))document.activeElement.blur();
      box.classList.add('resting');
    },3000);
  }
  wake.onpointerenter=e=>{if(e.pointerType==='mouse')show();};
  wake.onfocus=()=>{if(wake.matches(':focus-visible')){show();back.focus();}};
  wake.onclick=()=>{show();menu.querySelector('summary').focus();};
  head.onpointermove=head.onpointerleave=head.onfocusout=head.onfocusin=show;
  menu.ontoggle=show;
  panel.addEventListener('click',()=>{menu.open=false;},true);
  head.onkeydown=e=>{if(e.key==='Escape'&&menu.open){e.stopPropagation();menu.open=false;menu.querySelector('summary').focus();}};
  box.querySelector('iframe').addEventListener('focus',()=>{menu.open=false;show();});
  show();
}
