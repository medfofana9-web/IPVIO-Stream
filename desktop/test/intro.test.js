const fs=require('fs'),path=require('path'),vm=require('vm'),assert=require('assert');
const src=fs.readFileSync(path.join(__dirname,'../renderer/app.js'),'utf8');
const grab=name=>src.match(new RegExp('function '+name+'\\([^\\n]*\\) \\{[\\s\\S]*?\\n\\}'))[0];
const ctx={};vm.createContext(ctx);
vm.runInContext(['cleanSkipWindow','episodeSkipIdentity'].map(grab).join('\n')+'\nfunction activeSkipWindow(windows,pos) { return windows.find(w=>pos>=w.start&&pos<w.end-1000)||null; }',ctx);
const w=ctx.cleanSkipWindow({start_ms:45000,end_ms:100000,confidence:.9},1800000,'intro');
assert.equal(w.end,100000);assert.equal(ctx.activeSkipWindow([w],45000),w);assert.equal(ctx.activeSkipWindow([w],100000),null);
for(const raw of [{start_ms:null,end_ms:90000},{start_ms:-1,end_ms:60000},{start_ms:0,end_ms:60000,confidence:.2},{start_ms:900000,end_ms:950000},{start_ms:0,end_ms:900000}])assert.equal(ctx.cleanSkipWindow(raw,1000000,'intro'),null);
assert.equal(ctx.episodeSkipIdentity({type:'movie',id:'tt12345'}),null);assert.equal(ctx.episodeSkipIdentity({type:'series',id:'tt12345',season:2,episode:4}).episode,4);
console.log('intro markers: passed');

// No guessed jump or focusable action while markers are missing or still loading.
const cur={req:{type:'series',id:'tt12345',season:2,episode:4}};
const pill={classList:{toggle:(name,value)=>pill.hidden=value,add:()=>pill.hidden=true},setAttribute(){}};
Object.assign(ctx,{cur,introItem:cur,introPill:pill,introWindows:[],introUndo:null,
  V:{duration:1353,currentTime:152,seeking:false},$:()=>({classList:{contains:()=>false}}),setTimeout(){}});
vm.runInContext(grab('updateIntro')+'\n'+src.match(/introPill\.onclick=\(\)=>\{[\s\S]*?\n\};/)[0],ctx);
ctx.updateIntro();
assert.strictEqual(pill.hidden,true);
assert.equal(pill.textContent,'');
pill.onclick();
assert.equal(ctx.V.currentTime,152);
ctx.introWindows=[w];ctx.V.currentTime=50;ctx.updateIntro();
assert.equal(pill.textContent,'Skip Intro');pill.onclick();
assert.equal(ctx.V.currentTime,100);assert.equal(pill.textContent,'Undo skip');
pill.onclick();assert.equal(ctx.V.currentTime,50);
console.log('Unmarked episodes have no jump button. Timed intro and undo still work.');
