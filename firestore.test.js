const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_laz_123";
const BOB_UID = "bob_laz_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write messages or preferences", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("messages").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Hey LAZ",
      languageCode: "EN",
      sourceMode: "VOICE",
      createdAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").get()
  );
});

test("Authenticated owner can create, list, and delete valid conversation messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Hey LAZ, Chrome kholo",
      languageCode: "HINGLISH",
      sourceMode: "WAKE_WORD",
      actionSummary: "Opening Chrome",
      createdAt: created,
    })
  );

  // Also succeeds without optional actionSummary
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_2").set({
      userId: ALICE_UID,
      role: "ASSISTANT",
      content: "Chrome खोल रही हूँ!",
      languageCode: "HI",
      sourceMode: "WAKE_WORD",
      createdAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").orderBy("createdAt").get()
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").delete()
  );
});

test("Rejects message with extra id field, invalid role, future timestamp, or ghost field", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 1000);

  // @DocumentId id field must NOT be stored
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_bad_id").set({
      id: "msg_bad_id",
      userId: ALICE_UID,
      role: "USER",
      content: "Hello",
      languageCode: "EN",
      sourceMode: "TEXT",
      createdAt: created,
    })
  );

  // Future timestamp fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_future").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Hello",
      languageCode: "EN",
      sourceMode: "TEXT",
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // Ghost field fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_ghost").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Hello",
      languageCode: "EN",
      sourceMode: "TEXT",
      isAdmin: true,
      createdAt: created,
    })
  );
});

test("Cross-user isolation prevents Bob from reading or writing Alice's messages or preferences", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Private message",
      languageCode: "EN",
      sourceMode: "TEXT",
      createdAt: new Date(Date.now() - 1000),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("messages").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_2").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Spoofed",
      languageCode: "EN",
      sourceMode: "TEXT",
      createdAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").set({
      userId: ALICE_UID,
      languagePreference: "EN",
      ttsEnabled: true,
      speechRate: 1.0,
      wakeWordSensitivity: 0.65,
      handTrackingEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner can create and update preferences within valid bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").set({
      userId: ALICE_UID,
      languagePreference: "AUTO",
      ttsEnabled: true,
      speechRate: 1.0,
      wakeWordSensitivity: 0.65,
      handTrackingEnabled: false,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").update({
      languagePreference: "HI",
      speechRate: 1.15,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid prefId rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("other").set({
      userId: ALICE_UID,
      languagePreference: "AUTO",
      ttsEnabled: true,
      speechRate: 1.0,
      wakeWordSensitivity: 0.65,
      handTrackingEnabled: false,
      updatedAt: now,
    })
  );
});
