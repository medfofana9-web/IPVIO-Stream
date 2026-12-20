// Regression: direct playback moves existing controls rather than replacing playback handlers.
const assert=require('node:assert/strict'),vm=require('node:vm');
const src=require('node:fs').readFileSync(__dirname+'/../renderer/app.js','utf8');
const grab=name=>src.match(new RegExp('function '+name+'\\([^\\n]*\\) \\{[\\s\\S]*?\\n\\}'))[0];
class Node {
  constructor(id){this.id=id;this.children=[];this.attrs={};this.textContent='';this.innerHTML='';this.classes=new Set();this.classList={contains:k=>this.classes.has(k),toggle:(k,v)=>v?this.classes.add(k):this.classes.delete(k)};}
  detach(){if(this.parent)this.parent.children.splice(this.parent.children.indexOf(this),1);}
  append(...els){for(const e of els){e.detach();e.parent=this;this.children.push(e);}}
  prepend(...els){this.insertBefore(els[0],this.children[0]);}
  insertBefore(e,ref){e.detach();e.parent=this;const i=this.children.indexOf(ref);this.children.splice(i<0?this.children.length:i,0,e);}
  after(...els){let prev=this;for(const e of els){const parent=prev.parent;parent.insertBefore(e,parent.children[parent.children.indexOf(prev)+1]);prev=e;}}
  before(e){this.parent.insertBefore(e,this);}
  replaceChildren(){for(const child of this.children)child.parent=null;this.children=[];}
  setAttribute(k,v){this.attrs[k]=v;}
}
const ids=['player','pl-play','pl-next','pl-src','pl-time','pl-vol','pl-seek','pl-rw','pl-ff','pl-full','top','row','grow','heading','meta','times','end','remaining','more','summary','panel','captions','ccLook','eps','select','volume'];
const n=Object.fromEntries(ids.map(k=>[k,new Node(k)]));
n.top.append(n.heading,n['pl-src']);
n.row.append(n['pl-play'],n['pl-rw'],n['pl-ff'],n['pl-vol'],n['pl-time'],n.grow,n['pl-next'],n.captions,n.more,n['pl-full']);
n.panel.append(n.ccLook);n.times.append(n.remaining);n.meta.append(n.end);
const ctx={V:{paused:true,playbackRate:1},$:(k)=>k==='.pl-top'?n.top:k==='.ccLook'?n.ccLook:n[k.slice(1)],
  cnHeading:n.heading,cnMeta:n.meta,cnTimes:n.times,cinemaEnd:n.end,cinemaRemaining:n.remaining,
  cnSeek:n['pl-seek'],cnEpisode:n.eps,cnSelect:n.select,cnGrow:n.grow,ccButton:n.captions,videoOptions:n.more,
  cnExtras:[n['pl-rw'],n['pl-ff'],n['pl-full']],optionPanel:n.panel,cnVolume:n.volume,
  cnMoreSummary:n.summary,cnDefaultSummary:'original',fmt:s=>String(s),Date};
vm.runInNewContext(['cinemaDirectLayout','cinemaPlayLabel','cinemaTimes'].map(grab).join('\n'),ctx);
ctx.cinemaDirectLayout(false);
assert(n.player.classes.has('cinemaDirect'));
assert.equal(n.heading.parent,n.meta);
assert.equal(n['pl-time'].parent,n.times);
assert.deepEqual(n.row.children.map(e=>e.id),['pl-play','pl-next','grow','captions','pl-src','more']);
assert.equal(n['pl-ff'].parent,n.panel);
assert.equal(n['pl-vol'].parent,n.volume);
assert.match(n['pl-play'].innerHTML,/Play/);
ctx.V.paused=false;ctx.cinemaPlayLabel();assert.match(n['pl-play'].innerHTML,/Pause/);
ctx.cinemaTimes(25,100,false);assert.equal(n['pl-time'].textContent,'25');assert.equal(n.remaining.textContent,'−75');assert.equal(n['pl-seek'].attrs['aria-valuenow'],'25');
ctx.cinemaDirectLayout(true);
assert(!n.player.classes.has('cinemaDirect'));assert.equal(n.heading.parent,n.top);assert.equal(n['pl-src'].parent,n.top);
assert.equal(n['pl-ff'].parent,n.row);assert.equal(n['pl-time'].parent,n.row);
ctx.cinemaTimes(0,Infinity,true);assert.match(n['pl-time'].innerHTML,/Live/);
ctx.cinemaDirectLayout(false);assert.equal(n['pl-src'].parent,n.row);assert.equal(n.row.children.filter(e=>e===n['pl-src']).length,1);
console.log('Cinema player: VOD layout, live restoration, playback labels, timeline and repeated transitions passed');
