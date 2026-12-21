// Metadata only. Never use the service role or return upstream credentials or arbitrary responses.
const SERVICES = new Set([8,9,350,337,1899,15,531,386,43]);
const GENRES = {
  movie: new Set([28,35,18,53,10749,878,16,99,10751,27,80,12,14,9648]),
  tv: new Set([10759,35,18,80,9648,10765,16,99,10751,10764])
};
const CORS = {'Access-Control-Allow-Origin':'*','Access-Control-Allow-Headers':'authorization,apikey,content-type,x-client-info','Access-Control-Allow-Methods':'POST,OPTIONS','Cache-Control':'no-store'};
const json = (data,status=200) => Response.json(data,{status,headers:CORS});
const uuid = x => typeof x==='string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(x);
const text = (x,n) => typeof x==='string'? x.slice(0,n):'';
const dateOnly = x => /^\d{4}-\d{2}-\d{2}$/.test(x||'')?x:'';

// Interpret a finite set of request shapes and rebuild the path; never proxy arbitrary URLs.
export function canonicalPath(path, now=Date.now()) {
  if (typeof path!=='string'||path.length>500) return null;
  if (path==='status') return 'status';
  const ext=/^(movie|tv)\/([1-9]\d{0,9})\/external_ids$/.exec(path);
  if(ext && +ext[2]<=2147483647) return ext[1]+'/'+ext[2]+'/external_ids';
  const trend=/^trending\/(movie|tv)\/week(?:\?language=en-US)?$/.exec(path);
  if(trend) return 'trending/'+trend[1]+'/week?language=en-US';
  const match=/^discover\/(movie|tv)\?([^#]+)$/.exec(path);
  if(!match) return null;
  const kind=match[1], q=new URLSearchParams(match[2]), p=new Set(q.keys());
  if(p.size!==[...q.keys()].length) return null;
  const expected=new Set(['watch_region','with_watch_providers','with_watch_monetization_types','include_adult','sort_by','page','language']);
  const service=Number(q.get('with_watch_providers')),page=Number(q.get('page'));
  if(!SERVICES.has(service)||q.get('with_watch_providers')!==String(service)||!Number.isInteger(page)||page<1||page>20||q.get('page')!==String(page)||
    q.get('watch_region')!=='US'||q.get('with_watch_monetization_types')!=='flatrate'||q.get('include_adult')!=='false'||
    (q.has('language')&&q.get('language')!=='en-US'))return null;
  const date=kind==='tv'?'first_air_date':'primary_release_date', sort=q.get('sort_by');
  let filter='';
  if(sort==='popularity.desc'){
    if(q.has('with_genres')){
      expected.add('with_genres');
      const genre=Number(q.get('with_genres'));
      if(!GENRES[kind].has(genre)||q.get('with_genres')!==String(genre))return null;
      filter='&with_genres='+genre;
    }
  }else if(sort==='vote_average.desc'){
    expected.add('vote_count.gte');if(q.get('vote_count.gte')!=='100')return null;filter='&vote_count.gte=100';
  }else if(sort===date+'.desc'){
    expected.add('vote_count.gte');expected.add(date+'.lte');
    const requested=q.get(date+'.lte'), allowed=[-86400000,0,86400000].map(d=>new Date(now+d).toISOString().slice(0,10));
    if(q.get('vote_count.gte')!=='15'||!allowed.includes(requested))return null;
    filter='&'+date+'.lte='+new Date(now).toISOString().slice(0,10)+'&vote_count.gte=15';
  }else return null;
  if([...p].some(k=>!expected.has(k)))return null;
  return 'discover/'+kind+'?watch_region=US&with_watch_providers='+service+'&with_watch_monetization_types=flatrate&include_adult=false&sort_by='+sort+'&language=en-US&page='+page+filter;
}

function safeMetadata(path, data) {
  if(path.endsWith('/external_ids'))return {imdb_id:typeof data?.imdb_id==='string'&&/^tt[0-9]{1,15}$/.test(data.imdb_id)?data.imdb_id:null};
  const result=[],seen=new Set(), source=Array.isArray(data?.results)?data.results:[];
  for(const m of source.slice(0,40)){
    if(!m||m.adult===true||!Number.isSafeInteger(m.id)||m.id<=0||seen.has(m.id))continue;
    const title=text(m.title,180),name=text(m.name,180);
    if(!title&&!name)continue;
    seen.add(m.id);
    result.push({id:m.id,adult:false,title,name,poster_path:typeof m.poster_path==='string'&&/^\/[A-Za-z0-9_.-]+$/.test(m.poster_path)?m.poster_path:null,
      release_date:dateOnly(m.release_date),first_air_date:dateOnly(m.first_air_date),vote_average:Number.isFinite(m.vote_average)&&m.vote_average>=0&&m.vote_average<=10?m.vote_average:null});
    if(result.length===20)break;
  }
  return {results:result,total_pages:Number.isInteger(data?.total_pages)?Math.max(0,Math.min(20,data.total_pages)):1};
}

export function createBroker({projectUrl,anonKey,tmdbToken,fetcher=fetch,clock=Date.now}) {
  const cache=new Map(), quotas=new Map(), pending=new Map();
  const boundedSet=(map,k,v,max)=>{if(!map.has(k)&&map.size>=max)map.delete(map.keys().next().value);map.set(k,v);};
  const upstream=async(url,opts)=>fetcher(url,{...opts,redirect:'error',credentials:'omit',cache:'no-store',signal:AbortSignal.timeout(10000)});
  const rpc=async(name,body,auth)=>{
    const r=await upstream(projectUrl+'/rest/v1/rpc/'+name,{method:'POST',headers:{apikey:anonKey,Authorization:auth,'Content-Type':'application/json'},body:JSON.stringify(body)});
    if(!r.ok)throw new Error('authorization failed');
    return r.json();
  };
  async function subject(req, body) {
    if(typeof body.guestToken==='string'&&/^[a-f0-9]{64}$/.test(body.guestToken)&&!body.profileId){
      const g=await rpc('fof_guest_me',{p_token:body.guestToken},'Bearer '+anonKey);
      return uuid(g?.id)?'guest:'+g.id:null;
    }
    if(body.guestToken!=null||!uuid(body.profileId))return null;
    const auth=req.headers.get('Authorization')||'';
    if(!/^Bearer [A-Za-z0-9._-]{20,8192}$/.test(auth)||auth==='Bearer '+anonKey)return null;
    const [verified,pins]=await Promise.all([rpc('fof_verified_owner',{},auth),rpc('fof_pin_status',{},auth)]);
    if(verified!==true||!Array.isArray(pins)||!pins.some(p=>p?.profile_id===body.profileId&&(p.pin_set===false||p.unlocked===true)))return null;
    return 'profile:'+body.profileId;
  }
  return async req=>{
    if(req.method==='OPTIONS')return new Response(null,{status:204,headers:CORS});
    if(req.method!=='POST')return json({error:'method'},405);
    if(!projectUrl||!anonKey)return json({error:'unavailable'},503);
    let body,path,who;
    try{
      if(Number(req.headers.get('Content-Length')||0)>2048)return json({error:'invalid'},400);
      const raw=await req.text();if(raw.length>2048)return json({error:'invalid'},400);
      body=JSON.parse(raw);
      if(!body||typeof body!=='object'||Array.isArray(body)||Object.keys(body).some(k=>!['path','profileId','guestToken'].includes(k)))return json({error:'invalid'},400);
      path=canonicalPath(body.path,clock());if(!path)return json({error:'invalid'},400);
      who=await subject(req,body);
    }catch{return json({error:'denied'},403);}
    if(!who)return json({error:'denied'},403);
    // Bound burst per approved profile/guest per warm instance. No client-supplied identity is trusted.
    const now=clock(),q=quotas.get(who),bucket=q&&now-q.at<60000?q:{at:now,count:0};
    if(++bucket.count>240)return json({error:'rate_limited'},429);
    boundedSet(quotas,who,bucket,256);
    if(!tmdbToken||!/^[A-Za-z0-9._~+\/=-]{16,4096}$/.test(tmdbToken))return json({error:'catalog_not_configured'},503);
    if(path==='status')return json({connected:true});
    const old=cache.get(path);
    if(old&&now-old.at<20*60000)return json(old.data);
    try{
      let flight=pending.get(path);
      if(!flight){
        if(pending.size>=32)return json({error:'busy'},429);
        flight=(async()=>{
          const r=await upstream('https://api.themoviedb.org/3/'+path,{headers:{Authorization:'Bearer '+tmdbToken,Accept:'application/json'}});
          if(!r.ok)throw new Error('metadata unavailable');
          const data=safeMetadata(path,await r.json());
          boundedSet(cache,path,{at:clock(),data},256);
          return data;
        })();
        pending.set(path,flight);flight.finally(()=>pending.delete(path)).catch(()=>{});
      }
      return json(await flight);
    }catch{return json({error:'metadata_unavailable'},502);}
  };
}
