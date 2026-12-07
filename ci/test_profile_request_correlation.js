const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const html = fs.readFileSync(path.join(__dirname, '../app/build/generated/browserAuthAssets/bitacorner-prototype.html'), 'utf8');
const start = html.indexOf("(() => {\n  'use strict';\n  const root = window;\n  // Keep closed until backend rules and end-to-end privacy/access checks pass.");
const endMarker = '  root.bitacornerOriginalRenderAccount = previousRender;\n})();';
const end = html.indexOf(endMarker, start);
assert.ok(start >= 0 && end > start, 'profile UI adapter is present');
const adapter = html.slice(start, end + endMarker.length);
let activeRequestId = null;
const target = { innerHTML: '' };
const tab = { dataset: { tab: 'Account' }, classList: { toggle() {} } };
const window = {
  BitacornerProfile: { readProfile(id) { activeRequestId = id; }, saveProfile() {} },
  toast() {},
  avatar() { return '<span></span>'; }
};
const document = {
  getElementById(id) { return id === 'content' ? target : null; },
  querySelector(selector) { return selector === '.tab.active' ? tab : null; },
  querySelectorAll() { return [tab]; }
};
window.window = window;
const context = { window, document };
vm.runInNewContext(adapter, context, { timeout: 1000 });
window.bitacornerNativeAuthState('signed_in');
assert.ok(activeRequestId, 'sign-in begins profile read with a request ID');
window.bitacornerNativeProfileState({ requestId: 'stale_request', status: 'loaded', displayName: 'Wrong account', bio: '' });
assert.match(target.innerHTML, /Loading private profile/, 'stale response does not settle current request');
window.bitacornerNativeProfileState({ requestId: activeRequestId, status: 'loaded', displayName: 'Correctly correlated', bio: '' });
assert.match(target.innerHTML, /Profile service not enabled/, 'matching success remains blocked by release gate');
assert.doesNotMatch(target.innerHTML, /Correctly correlated|Wrong account/, 'profile data is not rendered while gate is closed');
window.bitacornerNativeAuthState('signed_out');
window.bitacornerNativeProfileState({ requestId: activeRequestId, status: 'loaded', displayName: 'Late result', bio: '' });
assert.match(target.innerHTML, /Sign in to view your profile/, 'late response after sign-out is ignored');
console.log('PASS: stale/out-of-order request IDs ignored; release gate and sign-out remain fail-closed');