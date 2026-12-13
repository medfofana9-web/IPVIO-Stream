const assert=require('node:assert/strict'),vm=require('node:vm');
const src=require('node:fs').readFileSync(__dirname+'/../renderer/app.js','utf8');
const list=[{url:'a',name:'One'},{url:'b',name:'Two'}];
const player={classList:{contains:()=>false}}, opener={}, rows={}, filter={value:'',focus(){}};
let key,opened,removed=0,played=[],game;
const doc={body:{appendChild(el){opened=el;}},createElement(){return {
  classList:{add(){}},isConnected:true,remove(){this.isConnected=false;removed++;}
}},addEventListener(_,fn){key=fn;},removeEventListener(_,fn){if(key===fn)key=null;}};
const ctx={document:doc,cur:{url:'a',live:true,zap:list},TVMODE:false,matchMedia:()=>({matches:false}),
  $:s=>({'#player':player,'#pl-src':opener,'.chlist':rows,'.channelFilter':filter})[s],
  esc:String,poke(){},watchGame:(g,p)=>game=p,play:item=>played.push(item.url),
  closePlayer(){throw Error('Unexpected stop');}};
vm.runInNewContext(src.slice(src.indexOf('function channelDrawer('),src.indexOf('async function watchGame('))+
  src.slice(src.indexOf("$('#pl-src').onclick ="),src.indexOf("$('#player').addEventListener('mousemove'")),ctx);
opener.onclick();
assert.match(rows.innerHTML,/Playing/);
filter.value='Two';filter.oninput();assert.ok(!rows.innerHTML.includes('One'));
key({key:'Escape',preventDefault(){},stopImmediatePropagation(){}});
assert.equal(removed,1);assert.equal(key,null);
filter.value='';opener.onclick();opened.onclick({target:opened});
assert.equal(removed,2);
const choose=i=>rows.onclick({target:{closest:s=>s==='[data-i]'?{dataset:{i}}:null}});
opener.onclick();choose(0);assert.equal(removed,3);
assert.deepEqual(played,[]);
opener.onclick();choose(1);assert.deepEqual(played,['b']);
ctx.cur.game={id:'soccer'};opener.onclick();
assert.equal(game.url,'a');assert.equal(game.list,list);
assert.deepEqual(played,['b']);
const sports=src.slice(src.indexOf('async function watchGame('),src.indexOf('// Follow a team (its games'));
assert.match(sports,/if\(same\)return/);
assert.doesNotMatch(sports,/closePlayer\(/);
assert.match(src,/pick.onclick = \(\) => watchGame\(g,\{list,url:list\[i\].url\}\)/);
console.log('Channel menu tests passed for open, filter, Escape, backdrop, same channel, switch and game context');
