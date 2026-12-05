import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} from '@firebase/rules-unit-testing';
import {
  Timestamp,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  limit,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
} from 'firebase/firestore';

const PROJECT_ID = 'demo-bitacorner-presence-tests';
let env;

before(async () => {
  const fragment = await readFile(
    new URL('../firebase/member_presence.match.rules', import.meta.url), 'utf8',
  );
  const rules = `rules_version = '2';\nservice cloud.firestore {\n  match /databases/{database}/documents {\n${fragment}\n  }\n}`;
  env = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules },
  });
});

after(async () => {
  await env?.cleanup();
});

beforeEach(async () => {
  await env.clearFirestore();
});

function dbAs(uid) {
  return env.authenticatedContext(uid).firestore();
}

function profileData({ visible = false, displayName = 'Alice' } = {}) {
  return {
    displayName,
    joinedAt: serverTimestamp(),
    visible,
    lastActiveAt: serverTimestamp(),
  };
}

async function seedProfile(uid, { visible = true, displayName = uid } = {}) {
  await env.withSecurityRulesDisabled(async (context) => {
    const fixedTime = Timestamp.fromMillis(1_700_000_000_000);
    await setDoc(doc(context.firestore(), 'memberPresence', uid), {
      displayName,
      joinedAt: fixedTime,
      visible,
      lastActiveAt: fixedTime,
    });
  });
}

function publicDirectory(db, pageLimit = 50) {
  return query(
    collection(db, 'memberPresence'),
    where('visible', '==', true),
    orderBy('joinedAt', 'desc'),
    limit(pageLimit),
  );
}

test('creation requires authentication, matching UID, exact minimal fields, and server timestamps', async () => {
  const unauth = env.unauthenticatedContext().firestore();
  await assertFails(setDoc(doc(unauth, 'memberPresence', 'alice'), profileData()));

  const alice = dbAs('alice');
  await assertSucceeds(setDoc(doc(alice, 'memberPresence', 'alice'), profileData()));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'mallory'), profileData()));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice'), profileData())); // Cannot overwrite/create twice.
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-client-time'), {
    displayName: 'Alice', joinedAt: Timestamp.fromMillis(1_700_000_000_000),
    visible: false, lastActiveAt: Timestamp.fromMillis(1_700_000_000_000),
  }));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-email'), {
    ...profileData(), email: 'alice@example.invalid',
  }));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-phone'), {
    ...profileData(), phoneNumber: '+10000000000',
  }));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-token'), {
    ...profileData(), idToken: 'secret',
  }));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-long-name'), profileData({ displayName: 'x'.repeat(41) })));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-empty-name'), profileData({ displayName: '' })));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-email-label'), profileData({ displayName: 'alice@example.invalid' })));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'alice-visible-at-create'), profileData({ visible: true })));
});

test('hidden-by-default profiles are unreadable; opted-in profiles are readable to authenticated members', async () => {
  const alice = dbAs('alice');
  const bob = dbAs('bob');
  const unauth = env.unauthenticatedContext().firestore();

  await assertSucceeds(setDoc(doc(alice, 'memberPresence', 'alice'), profileData()));
  const ownerHiddenDoc = await assertSucceeds(getDoc(doc(alice, 'memberPresence', 'alice')));
  assert.equal(ownerHiddenDoc.data().visible, false);
  await assertFails(getDoc(doc(bob, 'memberPresence', 'alice')));
  await assertFails(getDoc(doc(unauth, 'memberPresence', 'alice')));

  await assertSucceeds(updateDoc(doc(alice, 'memberPresence', 'alice'), {
    visible: true,
    lastActiveAt: serverTimestamp(),
  }));
  const visibleDoc = await assertSucceeds(getDoc(doc(bob, 'memberPresence', 'alice')));
  assert.equal(visibleDoc.data().visible, true);
  assert.equal(visibleDoc.data().displayName, 'Alice');
  assert.equal('email' in visibleDoc.data(), false);
  assert.equal('phoneNumber' in visibleDoc.data(), false);
  assert.equal('idToken' in visibleDoc.data(), false);

  await assertSucceeds(updateDoc(doc(alice, 'memberPresence', 'alice'), {
    visible: false,
    lastActiveAt: serverTimestamp(),
  }));
  await assertFails(getDoc(doc(bob, 'memberPresence', 'alice')));
});

test('only own profile may change; joinedAt stays immutable and status changes need server time', async () => {
  await seedProfile('alice');
  const alice = dbAs('alice');
  const bob = dbAs('bob');
  const aliceRef = doc(alice, 'memberPresence', 'alice');

  await assertSucceeds(updateDoc(aliceRef, { displayName: 'A. User' })); // Non-presence setting preserves timestamp.
  await assertFails(updateDoc(aliceRef, { joinedAt: serverTimestamp() }));
  await assertFails(updateDoc(aliceRef, { joinedAt: Timestamp.fromMillis(1_700_000_000_001) }));
  await assertFails(updateDoc(aliceRef, { lastActiveAt: Timestamp.fromMillis(1_700_000_000_001) }));
  await assertSucceeds(updateDoc(aliceRef, { lastActiveAt: serverTimestamp() }));
  await assertFails(updateDoc(aliceRef, { visible: false })); // Visibility transitions also require server time.
  await assertSucceeds(updateDoc(aliceRef, { visible: false, lastActiveAt: serverTimestamp() }));
  await assertFails(updateDoc(aliceRef, { email: 'private@example.invalid' }));
  await assertFails(updateDoc(aliceRef, { displayName: 'Alice', private: { phone: 'x' } }));
  await assertFails(updateDoc(doc(bob, 'memberPresence', 'alice'), {
    displayName: 'Mallory', lastActiveAt: serverTimestamp(),
  }));
  await assertFails(deleteDoc(aliceRef));
  await assertFails(setDoc(doc(alice, 'memberPresence', 'bob'), profileData()));
});

test('directory queries must be visible-only and bounded to at most 50 records', async () => {
  await seedProfile('alice', { visible: true });
  await seedProfile('bob', { visible: true });
  await seedProfile('hidden', { visible: false });
  const reader = dbAs('reader');

  const result = await assertSucceeds(getDocs(publicDirectory(reader, 2)));
  assert.equal(result.size, 2);
  assert.equal(result.docs.every((entry) => entry.data().visible === true), true);
  const publicFields = ['displayName', 'joinedAt', 'lastActiveAt', 'visible'].sort();
  for (const entry of result.docs) {
    assert.deepEqual(Object.keys(entry.data()).sort(), publicFields);
  }
  await assertFails(getDocs(query(collection(reader, 'memberPresence'), limit(50)))); // Missing visible filter.
  await assertFails(getDocs(query(
    collection(reader, 'memberPresence'), where('visible', '==', false), limit(50),
  )));
  await assertFails(getDocs(query(
    collection(reader, 'memberPresence'), where('visible', '==', true),
  ))); // No bound.
  await assertFails(getDocs(publicDirectory(reader, 51)));
  await assertFails(getDocs(collection(reader, 'memberPresence')));
});

test('direct reads reject malformed records seeded outside client rules', async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'memberPresence', 'legacy'), {
      displayName: 'Legacy',
      joinedAt: Timestamp.fromMillis(1_700_000_000_000),
      visible: true,
      lastActiveAt: Timestamp.fromMillis(1_700_000_000_000),
      email: 'legacy@example.invalid',
    });
  });
  const reader = dbAs('reader');
  await assertFails(getDoc(doc(reader, 'memberPresence', 'legacy')));
});

test('a signed-out context cannot list even an otherwise valid visible directory', async () => {
  await seedProfile('alice', { visible: true });
  const unauth = env.unauthenticatedContext().firestore();
  await assertFails(getDocs(publicDirectory(unauth)));
});
