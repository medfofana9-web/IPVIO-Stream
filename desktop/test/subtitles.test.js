const fs=require('fs'),path=require('path'),vm=require('vm'),assert=require('assert');
const src=fs.readFileSync(path.join(__dirname,'../renderer/app.js'),'utf8');
const grab=name=>src.match(new RegExp('function '+name+'\\([^\\n]*\\) \\{[\\s\\S]*?\\n\\}'))[0];
const ctx={};vm.createContext(ctx);vm.runInContext(['subtitleIdentity','parseSubtitleCues','subtitleTextAt','openSubtitleHash','subtitleRank'].map(grab).join('\n'),ctx);
assert.equal(ctx.subtitleIdentity({id:'tt12345',type:'series',season:2,episode:3}),'series/tt12345:2:3');
assert.equal(ctx.subtitleIdentity({id:'bad',type:'movie'}),'');
const cues=ctx.parseSubtitleCues('1\r\n00:00:01,000 --> 00:00:03,000\r\n<i>Hello</i>\r\n\r\n2\r\n00:00:02.5 --> 00:00:04.0\r\nWorld');
assert.equal(cues.length,2);assert.equal(ctx.subtitleTextAt(cues,2600),'Hello\nWorld');assert.equal(ctx.subtitleTextAt(cues,4000),'');
console.log('subtitle cues: all checks passed');

const bytes=new Uint8Array(65536);
assert.equal(ctx.openSubtitleHash(131072,bytes,bytes),'0000000000020000');
bytes[0]=1; assert.equal(ctx.openSubtitleHash(131072,bytes,bytes),'0000000000020002');
assert.equal(ctx.openSubtitleHash(1,bytes,bytes),null);
assert.ok(ctx.subtitleRank({m:'h'},'')>ctx.subtitleRank({subtitleFileName:'test release'},'test release'));
assert.equal(ctx.parseSubtitleCues('WEBVTT\n\n00:01.000 --> 00:04.000\nHello')[0].start,1000);
