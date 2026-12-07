const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const html = fs.readFileSync(path.join(__dirname, '../app/build/generated/browserAuthAssets/bitacorner-prototype.html'), 'utf8');
const match = html.match(/<script>\s*(\/\* Narrow profile-only native message facade;[\s\S]*?)<\/script>/);
assert.ok(match, 'profile-only facade exists');
const messages = [];
const context = { window: { BitacornerNative: { postMessage: value => messages.push(JSON.parse(value)) } } };
vm.runInNewContext(match[1], context, { timeout: 1000 });
assert.equal(context.window.BitacornerProfile.readProfile('session_1'), true);
assert.equal(context.window.BitacornerProfile.saveProfile('session_2', 'Name', 'Bio'), true);
assert.deepEqual(messages, [
  { action: 'profile.read', requestId: 'session_1' },
  { action: 'profile.save', requestId: 'session_2', displayName: 'Name', bio: 'Bio' }
]);
for (const method of ['readProfile', 'saveProfile']) {
  assert.equal(context.window.BitacornerProfile[method](), false);
  assert.equal(context.window.BitacornerProfile[method](''), false);
}
const noChannel = { window: {} };
vm.runInNewContext(match[1], noChannel, { timeout: 1000 });
assert.equal(noChannel.window.BitacornerProfile.readProfile('session_1'), false);
assert.equal(noChannel.window.BitacornerProfile.saveProfile('session_2', 'Name', 'Bio'), false);
console.log('PASS: fixed profile messages only; missing native channel fails closed');
