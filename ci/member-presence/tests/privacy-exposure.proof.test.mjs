// Isolated synthetic proof only. Never deploy this test or its data.
import { readFile } from "node:fs/promises";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { initializeTestEnvironment, assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { Timestamp, collection, doc, getDoc, getDocs, limit, query, setDoc, where } from "firebase/firestore";

const PROJECT_ID = "demo-bitacorner-presence-tests";
let env;

before(async () => {
  const fragment = await readFile(new URL("../firebase/member_presence.match.rules", import.meta.url), "utf8");
  const q = String.fromCharCode(39);
  const rules = `rules_version = ${q}2${q};
service cloud.firestore {
  match /databases/{database}/documents {
${fragment}
  }
}`;
  env = await initializeTestEnvironment({ projectId: PROJECT_ID, firestore: { rules } });
});

after(async () => {
  await env?.cleanup();
});

test("PROOF ONLY — visible directory query may expose extra private fields; not a safety pass", async () => {
  const privateEmail = "fictional-member@example.invalid";
  await env.withSecurityRulesDisabled(async (context) => {
    const fixedTime = Timestamp.fromMillis(1_700_000_000_000);
    await setDoc(doc(context.firestore(), "memberPresence", "fictional-target"), {
      displayName: "Fictional Member",
      joinedAt: fixedTime,
      visible: true,
      lastActiveAt: fixedTime,
      privateEmail,
    });
  });

  const reader = env.authenticatedContext("fictional-reader").firestore();
  await assertFails(getDoc(doc(reader, "memberPresence", "fictional-target")));

  const visibleQuery = query(
    collection(reader, "memberPresence"),
    where("visible", "==", true),
    limit(50),
  );
  const results = await assertSucceeds(getDocs(visibleQuery));
  assert.equal(results.size, 1);
  const returnedRecord = results.docs[0].data();
  assert.equal(returnedRecord.privateEmail, privateEmail);
  console.log("[PROOF OF POTENTIAL PRIVACY EXPOSURE — NOT A SAFETY PASS] direct get denied; visible==true limit(50) query returned privateEmail=fictional-member@example.invalid");
});