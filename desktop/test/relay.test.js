'use strict';
// Web relay: playlist rewriting and the home-network block (no network, no ffmpeg needed)
const test = require('node:test');
const assert = require('node:assert');
const { _test } = require('../relay');

test('HLS playlist lines and URI attributes go through the relay', () => {
  _test.setKey('k1');
  const out = _test.rewritePlaylist('#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI="key.bin"\n#EXTINF:4,\nseg1.ts\nhttp://cdn.example/seg2.ts\n', 'http://p.example/live/a/b/1.m3u8');
  const lines = out.split('\n');
  assert.strictEqual(lines[1], '#EXT-X-KEY:METHOD=AES-128,URI="/s?k=k1&u=' + encodeURIComponent('http://p.example/live/a/b/key.bin') + '"');
  assert.strictEqual(lines[3], '/s?k=k1&u=' + encodeURIComponent('http://p.example/live/a/b/seg1.ts'));
  assert.strictEqual(lines[4], '/s?k=k1&u=' + encodeURIComponent('http://cdn.example/seg2.ts'));
});

test('home network and loopback addresses are private', () => {
  for (const ip of ['10.0.0.1', '127.0.0.1', '192.168.1.20', '172.16.4.4', '169.254.1.1', '100.64.0.1', '::1', 'fd00::1', 'fe80::1', '::ffff:192.168.0.1']) assert.ok(_test.privateIp(ip), ip);
  for (const ip of ['8.8.8.8', '104.16.0.1', '2606:4700::1']) assert.ok(!_test.privateIp(ip), ip);
});
