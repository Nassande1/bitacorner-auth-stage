const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const generatedHtml = path.join(__dirname, '../app/build/generated/browserAuthAssets/bitacorner-prototype.html');
const html = fs.readFileSync(fs.existsSync(generatedHtml) ? generatedHtml : path.join(__dirname, '../app/src/main/assets/bitacorner-prototype.html'), 'utf8');
const adapterStart = html.indexOf('/* Isolated Timeline adapter for the exact staged Bitacorner page.');
const scriptStart = html.lastIndexOf('<script>', adapterStart);
const scriptEnd = html.indexOf('</script>', adapterStart);
assert.ok(adapterStart >= 0 && scriptStart >= 0 && scriptEnd > adapterStart, 'Timeline adapter is embedded after the prototype');
const adapter = html.slice(scriptStart, scriptEnd + '</script>'.length).replace(/^<script>\s*/, '').replace(/<\/script>$/, '');
const fixtureNames = ['@ravi121q', '@nalita3507', '@ulcedesgracia17', '@meekrose', '@22eek', '@leticialisa'];

function host() {
  let active = 'Timeline';
  const content = { innerHTML: '' };
  const input = { value: '' };
  const tab = { classList: { contains(name) { return name === 'active' && active === 'Timeline'; } } };
  const document = {
    getElementById(id) { return id === 'content' ? content : id === 'post-input' ? input : null; },
    querySelector(sel) { return sel === '.tab[data-tab="Timeline"]' || sel === '.tab.active' ? tab : null; }
  };
  const window = { document, toast() {}, renderTimeline() { content.innerHTML = 'FIXTURE_RENDER'; }, publishPost() {} };
  window.window = window;
  return { window, document, content, input, setActive(value) { active = value; } };
}

// The page's built-in adapter replaces the original fixture renderer before user navigation.
const locked = host();
const moduleBox = { exports: {} };
vm.runInNewContext(adapter, { window: locked.window, document: locked.document, module: moduleBox, console, Date, Number, Array, String }, { timeout: 1000 });
assert.equal(moduleBox.exports.RELEASE_ENABLED, false, 'page release gate remains closed');
locked.window.bitacornerNativeAuthState('signed_in');
locked.window.renderTimeline();
assert.match(locked.content.innerHTML, /Timeline is unavailable/);
assert.doesNotMatch(locked.content.innerHTML, /FIXTURE_RENDER|@ravi121q/);
assert.ok(fixtureNames.every(name => html.includes(name)), 'the original HTML contains known fixture identities, which the adapter must suppress');
assert.ok(!locked.content.innerHTML.includes('bc_posts'), 'local legacy posts are not read into rendered feed');

// Exercise the isolated adapter with its test-only release option to prove callback correlation.
const activeHost = host();
const calls = [];
activeHost.window.BitacornerPosts = {
  loadTimeline(requestId) { calls.push({ action: 'load', requestId }); },
  createPost(requestId, body) { calls.push({ action: 'create', requestId, body }); }
};
const api = moduleBox.exports;
const port = api.createTimelinePort(activeHost.window, { releaseEnabled: true });
port.install();
port.onAuthState('signed_in');
port.renderTimeline();
assert.equal(calls.length, 1);
const firstId = calls[0].requestId;
assert.match(firstId, /^tl_[A-Za-z0-9_-]{1,60}$/);
port.onNativeState({ requestId: 'tl_0_999', status: 'loaded', posts: [{ body: 'stale', createdAtMillis: 1 }] });
assert.equal(port.getState().pending.requestId, firstId, 'mismatched old callback cannot complete active request');
assert.equal(port.getState().posts.length, 0);

port.onAuthState('switching_account');
assert.equal(port.getState().authenticated, false, 'account transition immediately clears auth state');
assert.equal(port.getState().posts.length, 0, 'account transition clears posts');
port.onAuthState('signed_in');
port.renderTimeline();
assert.equal(calls.length, 2);
const secondId = calls[1].requestId;
assert.notEqual(secondId, firstId, 'new account/session receives a distinct request correlation ID');
port.onNativeState({ requestId: firstId, status: 'loaded', posts: [{ body: 'old account data', createdAtMillis: 2 }] });
assert.equal(port.getState().pending.requestId, secondId);
assert.equal(port.getState().posts.length, 0, 'old-account callback cannot settle fresh-session request');
port.onNativeState({ requestId: secondId, status: 'loaded', posts: [{ body: 'current account post', createdAtMillis: 3 }] });
assert.equal(port.getState().posts[0].body, 'current account post');

// Navigation away invalidates the old request; returning starts a new correlated load.
port.renderTimeline();
const thirdId = calls.at(-1).requestId;
port.onTabChange('Search');
port.onTabChange('Timeline');
const fourthId = calls.at(-1).requestId;
assert.notEqual(fourthId, thirdId);
port.onNativeState({ requestId: thirdId, status: 'loaded', posts: [{ body: 'late while away', createdAtMillis: 4 }] });
assert.equal(port.getState().pending.requestId, fourthId);
assert.equal(port.getState().posts[0].body, 'current account post');
port.onNativeState({ requestId: fourthId, status: 'loaded', posts: [{ body: 'current account post', createdAtMillis: 5 }] });

activeHost.input.value = 'hello timeline';
port.publishPost({ preventDefault() {} });
const createCall = calls.at(-1);
assert.equal(createCall.action, 'create');
assert.equal(createCall.body, 'hello timeline');
assert.match(createCall.requestId, /^tl_[A-Za-z0-9_-]{1,60}$/);

// Native facade accepts only fixed, scoped actions and forwards correlation IDs.
const facadeMarker = '/* Narrow profile-only native message facade;';
const facadePos = html.indexOf(facadeMarker);
const facadeOpen = html.lastIndexOf('<script>', facadePos);
const facadeClose = html.indexOf('</script>', facadePos);
assert.ok(facadePos >= 0 && facadeClose > facadePos);
const sent = [];
const facadeWindow = { BitacornerNative: { postMessage(raw) { sent.push(JSON.parse(raw)); } } };
vm.runInNewContext(html.slice(facadeOpen, facadeClose + 9).replace(/^<script>\s*/, '').replace(/<\/script>$/, ''), { window: facadeWindow }, { timeout: 1000 });
facadeWindow.BitacornerPosts.loadTimeline('tl_4_1');
facadeWindow.BitacornerPosts.createPost('tl_4_2', 'hello');
assert.deepEqual(sent, [
  { action: 'posts.load', requestId: 'tl_4_1' },
  { action: 'posts.create', requestId: 'tl_4_2', body: 'hello' }
]);
console.log('PASS: fixture override, disabled gate, auth/account switch, request correlation, navigation staleness and fixed native Timeline facade');
