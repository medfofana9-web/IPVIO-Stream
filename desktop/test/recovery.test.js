// Pure recovery-position regression checks (no network).
const fs = require('fs'), path = require('path'), vm = require('vm'), assert = require('assert');
const src = fs.readFileSync(path.join(__dirname, '../renderer/app.js'), 'utf8');
const code = src.match(/function recoveryPosition\(item, video\) \{[\s\S]*?\n\}/);
assert.ok(code);
const ctx = {}; vm.createContext(ctx); vm.runInContext(code[0], ctx);
assert.strictEqual(ctx.recoveryPosition({ start: 120000 }, { currentTime: 0 }), 120000);
assert.strictEqual(ctx.recoveryPosition({ start: 120000 }, { currentTime: 155.5 }), 155500);
assert.strictEqual(ctx.recoveryPosition({}, { currentTime: NaN }), 0);
assert.strictEqual(ctx.recoveryPosition({ start: -1 }, { currentTime: 0 }), 0);
console.log('recovery position: all checks passed');
