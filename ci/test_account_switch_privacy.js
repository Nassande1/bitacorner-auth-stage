const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const html = fs.readFileSync(
  path.join(__dirname, '../app/build/generated/browserAuthAssets/bitacorner-prototype.html'),
  'utf8'
);
const profileEndAnchor = html.indexOf('root.bitacornerOriginalRenderAccount = previousRender;');
assert.ok(profileEndAnchor >= 0, 'profile adapter close hook is present');
const profileStart = html.lastIndexOf('(() => {', profileEndAnchor);
const profileEnd = html.indexOf('})();', profileEndAnchor);
assert.ok(profileStart >= 0 && profileEnd > profileStart, 'profile adapter is present');
const profileAdapter = html.slice(profileStart, profileEnd + '})();'.length);

const overlayAnchor = html.indexOf("const app = document.querySelector('.app');");
assert.ok(overlayAnchor >= 0, 'fail-closed app overlay anchor is present');
const overlayStart = html.lastIndexOf('(() => {', overlayAnchor);
const overlayEnd = html.indexOf('})();', overlayAnchor);
assert.ok(overlayStart >= 0 && overlayEnd > overlayStart, 'fail-closed app overlay is present');
const overlayAdapter = html.slice(overlayStart, overlayEnd + '})();'.length);

const values = new Map([
  ['bc_name', 'Account One'],
  ['bc_username', 'one'],
  ['bc_bio', 'private account one bio'],
  ['bc_posts', 'account one posts'],
  ['bc_followed', '["one-follow"]'],
  ['bc_available', 'false'],
  ['theme', 'dark']
]);
const localStorage = {
  removeItem(key) { values.delete(key); },
  setItem(key, value) { values.set(key, String(value)); },
  getItem(key) { return values.has(key) ? values.get(key) : null; }
};
const activeAccountTab = {
  dataset: { tab: 'Account' },
  classList: { toggle() {} },
  setAttribute() {}
};
const content = { innerHTML: '', setAttribute() {} };
const hidden = new Set();
const login = {
  classList: {
    toggle(name, on) { if (on) hidden.add(name); else hidden.delete(name); },
    contains(name) { return hidden.has(name); }
  }
};
const app = { inert: false, setAttribute(name, value) { this[name] = value; } };
const searchInput = { value: '', placeholder: '', setAttribute() {} };
const searchWrap = { style: {} };
const document = {
  querySelector(sel) {
    if (sel === '.tab.active') return activeAccountTab;
    if (sel === '.app') return app;
    if (sel === '.searchwrap') return searchWrap;
    return null;
  },
  querySelectorAll(sel) { return sel === '.tab' ? [activeAccountTab] : []; },
  getElementById(id) {
    if (id === 'content') return content;
    if (id === 'login-screen') return login;
    if (id === 'search') return searchInput;
    return null;
  },
  addEventListener() {},
  createElement() { return { textContent: '' }; },
  head: { appendChild() {} }
};
let requestIds = [];
const window = {
  localStorage,
  BitacornerProfile: {
    readProfile(id) { requestIds.push(id); },
    saveProfile() {}
  },
  toast() {},
  avatar() { return '<span></span>'; },
  closeModal() {},
  scrollTo() {}
};
window.window = window;
const followed = ['startup-old-account-follow'];
const context = { window, document, followed, console, setTimeout, clearTimeout };
vm.runInNewContext(profileAdapter, context, { timeout: 1000 });
vm.runInNewContext(overlayAdapter, context, { timeout: 1000 });

const accountKeys = ['bc_name', 'bc_username', 'bc_bio', 'bc_posts', 'bc_followed', 'bc_available'];
const assertAccountKeysCleared = label => {
  for (const key of accountKeys) assert.equal(values.has(key), false, `${label}: ${key} is purged`);
  assert.equal(values.get('theme'), 'dark', `${label}: unrelated theme preference is preserved`);
};
assertAccountKeysCleared('startup');
assert.deepEqual(Array.from(context.followed), [], 'startup clears shell-loaded in-memory follow state');
window.bitacornerNativeAuthState('signed_in');
assert.equal(window.bcSafeOverlayState.authenticated, true, 'explicit Firebase success alone unlocks the app');
assert.equal(app.inert, false, 'app is interactive after verified sign-in');
assert.equal(requestIds.length, 1, 'first account profile read begins');
const firstRequest = requestIds[0];
window.bitacornerNativeProfileState({ requestId: firstRequest, status: 'loaded', displayName: 'Account One', bio: 'private bio' });
assert.match(content.innerHTML, /Profile service not enabled/, 'profile release gate remains closed');
assert.doesNotMatch(content.innerHTML, /Account One|private bio/, 'profile payload is not rendered while gate is closed');

followed.push('account-one-follow');
localStorage.setItem('bc_bio', 'private account one bio');
localStorage.setItem('bc_followed', '["account-one-follow"]');
window.bitacornerNativeAuthState('switching_account', 'Choose a Google account to continue.');
assert.equal(window.bcSafeOverlayState.authenticated, false, 'switch start immediately locks authenticated state');
assert.equal(app.inert, true, 'old app surface becomes inert during account chooser');
assert.equal(app['aria-hidden'], 'true', 'old app surface is hidden from accessibility tree');
assert.equal(login.classList.contains('hidden'), false, 'signed-out cover is displayed before chooser');
assert.doesNotMatch(content.innerHTML, /Account One|private bio/, 'old account content is replaced by signed-out state');
assert.match(content.innerHTML, /Sign in to view your profile/, 'profile returns to sign-in state at switch start');
assert.deepEqual(Array.from(context.followed), [], 'switch start clears in-memory followed list');
assertAccountKeysCleared('switch start');

// Credential Manager cancellation/failure must not restore the old session or data.
window.bitacornerNativeAuthState('error', 'Google sign-in was canceled or could not complete.');
assert.equal(window.bcSafeOverlayState.authenticated, false, 'picker cancellation leaves app locked');
assert.equal(app.inert, true, 'picker cancellation keeps prior account surface inert');
assert.equal(login.classList.contains('hidden'), false, 'picker cancellation keeps sign-in cover visible');
assert.match(content.innerHTML, /Sign in to view your profile/, 'cancellation does not reveal old private profile');
assert.deepEqual(Array.from(context.followed), [], 'cancellation cannot restore old follow list');
assertAccountKeysCleared('picker cancellation');
assert.equal(requestIds.length, 1, 'canceled switch does not start another account profile read');

// A later sign-in is a fresh session; late callbacks from account one remain stale.
window.bitacornerNativeAuthState('signed_in');
assert.equal(window.bcSafeOverlayState.authenticated, true, 'fresh explicit sign-in unlocks app');
assert.equal(app.inert, false, 'freshly authenticated app becomes interactive');
assert.equal(requestIds.length, 2, 'new account starts a new profile request');
assert.notEqual(requestIds[1], firstRequest, 'new account receives a distinct request correlation ID');
window.bitacornerNativeProfileState({ requestId: firstRequest, status: 'loaded', displayName: 'Late Account One', bio: 'leaked?' });
assert.match(content.innerHTML, /Loading private profile/, 'late old-account response cannot settle new account request');
assert.doesNotMatch(content.innerHTML, /Late Account One|leaked\?/, 'late old-account data is not rendered');
window.bitacornerNativeAuthState('signed_out');
assert.equal(window.bcSafeOverlayState.authenticated, false, 'sign-out locks app');
assert.deepEqual(Array.from(context.followed), [], 'sign-out clears in-memory follow state');
assertAccountKeysCleared('sign-out');
window.bitacornerNativeProfileState({ requestId: requestIds[1], status: 'loaded', displayName: 'Late Account Two', bio: 'late' });
assert.match(content.innerHTML, /Sign in to view your profile/, 'late response after sign-out is ignored');
console.log('PASS: startup, switch start, picker cancellation, fresh account, stale callbacks, sign-out and unrelated preference preservation');
