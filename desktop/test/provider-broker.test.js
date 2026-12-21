// Real broker code with fake upstream: no production credentials, accounts, or metadata.
const assert=require('node:assert/strict');
(async()=>{
  const {createBroker,canonicalPath}=await import('../../supabase/functions/fof-provider-metadata/broker.mjs');
  const profile='00000000-0000-4000-8000-000000000001',guestId='00000000-0000-4000-8000-000000000002';
  const guestToken='a'.repeat(64),owner='fixture-owner-access-token-123456',anon='fixture-public-anon-key',secret='fixture-private-tmdb-read-token';
  const base='discover/movie?watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate&include_adult=false&sort_by=popularity.desc&language=en-US&page=1';
  const now=Date.parse('2026-12-21T12:00:00Z');
  assert.equal(canonicalPath(base,now),base);
  assert.equal(canonicalPath(base.replace('&language=en-US',''),now),base);
  for(const path of [
    'https://evil.example/3/'+base,'../'+base,base+'&api_key=x',base+'&page=2',base+'&with_genres=10759',
    base.replace('with_watch_providers=8','with_watch_providers=999'),
    base.replace('watch_region=US','watch_region=GB'),base.replace('include_adult=false','include_adult=true'),
    base.replace('page=1','page=21'),base.replace('flatrate','rent'),'account','movie/0/external_ids','movie/1/external_ids?api_key=x'
  ])assert.equal(canonicalPath(path,now),null,path);
  assert.match(canonicalPath(base+'&with_genres=28',now),/with_genres=28$/);
  assert.equal(canonicalPath('trending/tv/week',now),'trending/tv/week?language=en-US');
  assert.equal(canonicalPath('tv/42/external_ids',now),'tv/42/external_ids');
  let unlocked=true,approved=true,verified=true,tmdbCalls=0;
  const calls=[];
  const fetcher=async (url,opts)=>{
    const u=new URL(url);calls.push({host:u.host,path:u.pathname,auth:opts.headers.Authorization});
    assert.equal(opts.redirect,'error');assert.equal(opts.credentials,'omit');assert.equal(opts.cache,'no-store');
    if(u.host==='fixture.supabase.co'){
      assert.notEqual(opts.headers.Authorization,'Bearer '+secret,'never send TMDB key to account APIs');
      if(u.pathname.endsWith('/fof_guest_me'))return Response.json(approved&&JSON.parse(opts.body).p_token===guestToken?{id:guestId,name:'Mock guest'}:null);
      if(u.pathname.endsWith('/fof_verified_owner'))return Response.json(verified&&opts.headers.Authorization==='Bearer '+owner);
      if(u.pathname.endsWith('/fof_pin_status'))return Response.json([{profile_id:profile,pin_set:true,unlocked}]);
      throw Error('unexpected account request');
    }
    assert.equal(u.host,'api.themoviedb.org');assert.equal(opts.headers.Authorization,'Bearer '+secret);
    tmdbCalls++;
    if(u.pathname.endsWith('/external_ids'))return Response.json({imdb_id:'tt123456',private:'never return'});
    return Response.json({results:[
      {id:42,title:'Allowed title',poster_path:'/ok.jpg',adult:false,release_date:'2026-01-01',vote_average:8.2,token:secret},
      {id:43,title:'Hidden adult',adult:true},{id:42,title:'Duplicate'},
      {id:44,title:'Unsafe poster',poster_path:'//evil.example/path',adult:false}
    ],total_pages:40,private:secret});
  };
  const broker=createBroker({projectUrl:'https://fixture.supabase.co',anonKey:anon,tmdbToken:secret,fetcher,clock:()=>now});
  const send=(body,auth=owner)=>broker(new Request('https://fixture.supabase.co/functions/v1/fof-provider-metadata',{method:'POST',headers:{Authorization:'Bearer '+auth,'Content-Type':'application/json'},body:JSON.stringify(body)}));
  assert.equal((await send({path:base},anon)).status,403);
  assert.equal((await send({path:base,profileId:profile},anon)).status,403);
  assert.equal((await send({path:base,profileId:profile,guestToken})).status,403);
  assert.equal((await send({path:base,profileId:guestId})).status,403);
  assert.equal((await send({path:base,profileId:profile,extra:'x'})).status,400);
  assert.equal(tmdbCalls,0,'deny before touching upstream metadata');
  assert.equal((await send({path:'status',profileId:profile})).status,200);
  assert.equal(tmdbCalls,0);
  const ok=await send({path:base,profileId:profile});
  assert.equal(ok.status,200);
  const result=await ok.json();
  assert.deepEqual(result.results.map(x=>x.id),[42,44]);assert.equal(result.results[1].poster_path,null);
  assert.equal(result.total_pages,20);assert.ok(!JSON.stringify(result).includes(secret));assert.ok(!JSON.stringify(result).includes('private'));
  assert.equal(tmdbCalls,1);
  const guest=await send({path:base,guestToken},anon);
  assert.equal(guest.status,200);assert.deepEqual(await guest.json(),result);
  assert.equal(tmdbCalls,1,'only metadata cache shared after independent authorization');
  approved=false;assert.equal((await send({path:base,guestToken},anon)).status,403,'removed guest cannot read warm cache');
  unlocked=false;assert.equal((await send({path:base,profileId:profile})).status,403,'locked or revoked profile cannot read warm cache');
  unlocked=true;verified=false;assert.equal((await send({path:base,profileId:profile})).status,403);
  verified=true;
  const ext=await send({path:'tv/42/external_ids',profileId:profile});
  assert.deepEqual(await ext.json(),{imdb_id:'tt123456'});
  const noKey=createBroker({projectUrl:'https://fixture.supabase.co',anonKey:anon,tmdbToken:'',fetcher,clock:()=>now});
  assert.equal((await noKey(new Request('https://fixture.supabase.co/functions/v1/fof-provider-metadata',{method:'POST',headers:{Authorization:'Bearer '+owner},body:JSON.stringify({path:'status',profileId:profile})}))).status,503);
  assert.ok(calls.every(c=>['fixture.supabase.co','api.themoviedb.org'].includes(c.host)));
  console.log('Shared metadata broker: allowed paths, per-request guest/owner/PIN validation, revoked cache denial, sanitized metadata, no credential exposure and unconfigured state passed');
})().catch(e=>{console.error(e);process.exitCode=1;});
