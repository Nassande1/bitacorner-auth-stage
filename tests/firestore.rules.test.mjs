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
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
} from 'firebase/firestore';

const PROJECT_ID = 'demo-bitacorner-chat-tests';
const REQUEST_ID = 'request-1';
let env;

before(async () => {
  const rules = await readFile(new URL('../firebase/firestore.rules', import.meta.url), 'utf8');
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

function requestData(fromUid = 'alice', toUid = 'bob') {
  return { fromUid, toUid, status: 'pending', createdAt: serverTimestamp() };
}

function chatData(participants = ['alice', 'bob']) {
  return { participants, createdBy: 'alice', createdAt: serverTimestamp() };
}

function messageData(senderId = 'alice', body = 'Hello') {
  return { senderId, body, sentAt: serverTimestamp() };
}

async function seedRequest(status = 'accepted') {
  await env.withSecurityRulesDisabled(async (context) => {
    const data = {
      fromUid: 'alice',
      toUid: 'bob',
      status,
      createdAt: Timestamp.fromMillis(1_700_000_000_000),
    };
    if (status === 'accepted') data.acceptedAt = Timestamp.fromMillis(1_700_000_001_000);
    await setDoc(doc(context.firestore(), 'chatRequests', REQUEST_ID), data);
  });
}

async function seedChat() {
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'chats', 'thread-1'), {
      participants: ['alice', 'bob'],
      createdBy: 'alice',
      createdAt: Timestamp.fromMillis(1_700_000_000_000),
    });
  });
}

test('request creation requires auth, self identity, distinct recipient and server time', async () => {
  const unauthenticated = env.unauthenticatedContext().firestore();
  await assertFails(setDoc(doc(unauthenticated, 'chatRequests', 'unauth'), requestData()));

  const alice = dbAs('alice');
  await assertSucceeds(setDoc(doc(alice, 'chatRequests', 'valid'), requestData()));
  await assertFails(setDoc(doc(alice, 'chatRequests', 'spoofed'), requestData('mallory', 'bob')));
  await assertFails(setDoc(doc(alice, 'chatRequests', 'self'), requestData('alice', 'alice')));
  await assertFails(setDoc(doc(alice, 'chatRequests', 'extra'), {
    ...requestData(), unexpected: true,
  }));
  await assertFails(setDoc(doc(alice, 'chatRequests', 'client-time'), {
    fromUid: 'alice', toUid: 'bob', status: 'pending',
    createdAt: Timestamp.fromMillis(1_700_000_000_000),
  }));
});

test('only the addressed recipient can accept, and request identity cannot be retargeted', async () => {
  const alice = dbAs('alice');
  const bob = dbAs('bob');
  const mallory = dbAs('mallory');
  const requestRef = doc(alice, 'chatRequests', REQUEST_ID);
  await assertSucceeds(setDoc(requestRef, requestData()));

  const validAcceptance = { status: 'accepted', acceptedAt: serverTimestamp() };
  await assertFails(updateDoc(requestRef, validAcceptance));
  await assertFails(updateDoc(doc(mallory, 'chatRequests', REQUEST_ID), validAcceptance));
  await assertFails(updateDoc(doc(bob, 'chatRequests', REQUEST_ID), {
    ...validAcceptance, fromUid: 'mallory',
  }));
  await assertSucceeds(updateDoc(doc(bob, 'chatRequests', REQUEST_ID), validAcceptance));
  await assertFails(deleteDoc(doc(bob, 'chatRequests', REQUEST_ID)));
  await assertFails(getDoc(doc(mallory, 'chatRequests', REQUEST_ID)));
  await assertSucceeds(getDoc(doc(alice, 'chatRequests', REQUEST_ID)));
  await assertSucceeds(getDoc(doc(bob, 'chatRequests', REQUEST_ID)));
});

test('chat creation is consent-gated, pair-bound, requester-only, and cannot overwrite an existing chat', async () => {
  const alice = dbAs('alice');
  const bob = dbAs('bob');
  const mallory = dbAs('mallory');
  const requestRef = doc(alice, 'chatRequests', REQUEST_ID);
  const chatRef = doc(alice, 'chats', REQUEST_ID);

  await assertSucceeds(setDoc(requestRef, requestData()));
  await assertFails(setDoc(chatRef, chatData())); // Pending request: consent is missing.
  await assertFails(setDoc(doc(mallory, 'chats', REQUEST_ID), chatData()));

  await assertSucceeds(updateDoc(doc(bob, 'chatRequests', REQUEST_ID), {
    status: 'accepted', acceptedAt: serverTimestamp(),
  }));
  await assertFails(setDoc(doc(mallory, 'chats', REQUEST_ID), chatData()));
  await assertFails(setDoc(chatRef, chatData(['alice', 'mallory'])));
  await assertSucceeds(setDoc(chatRef, chatData()));
  await assertFails(setDoc(chatRef, chatData())); // Existing chat is an update, not a second create.
  await assertFails(updateDoc(chatRef, { participants: ['alice', 'mallory'] }));
  await assertFails(deleteDoc(chatRef));
});

test('queries return only caller-scoped requests, chats, and messages', async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    const adminDb = context.firestore();
    const fixedTime = Timestamp.fromMillis(1_700_000_000_000);
    await setDoc(doc(adminDb, 'chatRequests', 'alice-bob'), {
      fromUid: 'alice', toUid: 'bob', status: 'pending', createdAt: fixedTime,
    });
    await setDoc(doc(adminDb, 'chatRequests', 'carol-dave'), {
      fromUid: 'carol', toUid: 'dave', status: 'pending', createdAt: fixedTime,
    });
    await setDoc(doc(adminDb, 'chatRequests', 'alice-carol-accepted'), {
      fromUid: 'alice', toUid: 'carol', status: 'accepted', createdAt: fixedTime,
      acceptedAt: Timestamp.fromMillis(1_700_000_001_000),
    });
    await setDoc(doc(adminDb, 'chats', 'alice-bob'), {
      participants: ['alice', 'bob'], createdBy: 'alice', createdAt: fixedTime,
    });
    await setDoc(doc(adminDb, 'chats', 'carol-dave'), {
      participants: ['carol', 'dave'], createdBy: 'carol', createdAt: fixedTime,
    });
    await setDoc(doc(adminDb, 'chats', 'alice-bob', 'messages', 'hello'), {
      senderId: 'alice', body: 'private text', sentAt: fixedTime,
    });
  });

  const alice = dbAs('alice');
  const bob = dbAs('bob');
  const mallory = dbAs('mallory');
  const ownRequests = await assertSucceeds(getDocs(query(
    collection(alice, 'chatRequests'), where('fromUid', '==', 'alice'),
    where('status', '==', 'accepted'), orderBy('createdAt', 'desc'),
  )));
  assert.equal(ownRequests.size, 1);
  const addressedRequests = await assertSucceeds(getDocs(query(
    collection(bob, 'chatRequests'), where('toUid', '==', 'bob'), where('status', '==', 'pending'),
    orderBy('createdAt', 'desc'),
  )));
  assert.equal(addressedRequests.size, 1);
  await assertFails(getDocs(collection(mallory, 'chatRequests')));
  await assertFails(getDocs(query(
    collection(bob, 'chatRequests'), where('fromUid', '==', 'alice'),
  )));

  const ownChats = await assertSucceeds(getDocs(query(
    collection(alice, 'chats'), where('participants', 'array-contains', 'alice'),
    orderBy('createdAt', 'desc'),
  )));
  assert.equal(ownChats.size, 1);
  await assertFails(getDocs(collection(alice, 'chats')));
  const memberMessages = await assertSucceeds(getDocs(query(
    collection(doc(bob, 'chats', 'alice-bob'), 'messages'), orderBy('sentAt'),
  )));
  assert.equal(memberMessages.size, 1);
  await assertFails(getDocs(query(
    collection(doc(mallory, 'chats', 'alice-bob'), 'messages'), orderBy('sentAt'),
  )));
});

test('chat and messages are member-only; valid text is allowed, malformed or edited messages are denied', async () => {
  await seedChat();
  const alice = dbAs('alice');
  const bob = dbAs('bob');
  const mallory = dbAs('mallory');
  const chatRef = doc(alice, 'chats', 'thread-1');
  const aliceMessages = collection(chatRef, 'messages');
  const bobMessages = collection(doc(bob, 'chats', 'thread-1'), 'messages');
  const outsiderMessages = collection(doc(mallory, 'chats', 'thread-1'), 'messages');

  await assertSucceeds(getDoc(chatRef));
  await assertSucceeds(getDoc(doc(bob, 'chats', 'thread-1')));
  await assertFails(getDoc(doc(mallory, 'chats', 'thread-1')));

  const aliceMessage = doc(aliceMessages, 'alice-message');
  await assertSucceeds(setDoc(aliceMessage, messageData()));
  await assertSucceeds(setDoc(doc(bobMessages, 'bob-message'), messageData('bob', 'Hi back')));
  await assertFails(getDoc(doc(outsiderMessages, 'alice-message')));
  await assertFails(setDoc(doc(outsiderMessages, 'intrusion'), messageData('mallory')));
  await assertFails(setDoc(doc(aliceMessages, 'spoofed'), messageData('mallory')));
  await assertFails(setDoc(doc(aliceMessages, 'empty'), messageData('alice', '')));
  await assertFails(setDoc(doc(aliceMessages, 'too-long'), messageData('alice', 'x'.repeat(2001))));
  await assertFails(setDoc(doc(aliceMessages, 'extra'), { ...messageData(), admin: true }));
  await assertFails(setDoc(doc(aliceMessages, 'client-time'), {
    senderId: 'alice', body: 'Hello', sentAt: Timestamp.fromMillis(1_700_000_000_000),
  }));
  await assertFails(updateDoc(aliceMessage, { body: 'Edited' }));
  await assertFails(deleteDoc(aliceMessage));
});
