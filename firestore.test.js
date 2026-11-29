const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

function validProfilePayload(uid, ts) {
  return {
    userId: uid,
    displayName: "Radja User",
    email: "radja@example.com",
    preferredLanguage: "fr",
    darkThemeEnabled: true,
    memoryEnabled: true,
    voiceAutoSpeak: false,
    voiceName: "",
    webSearchDefault: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validConversationPayload(uid, ts) {
  return {
    userId: uid,
    title: "Nouvelle discussion",
    lastMessagePreview: "Bonjour Radja AI",
    messageCount: 2,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validMessagePayload(uid, ts, role = "user") {
  return {
    userId: uid,
    role,
    text: "Explique la relativite restreinte.",
    attachmentNames: [],
    hasImageAttachment: false,
    hasGeneratedImage: false,
    usedWebSearch: false,
    sourceTitles: [],
    sourceUrls: [],
    createdAt: ts,
    updatedAt: ts,
  };
}

function validMemoryPayload(uid, ts) {
  return {
    userId: uid,
    content: "Je travaille sur une application Android en Kotlin.",
    category: "project",
    active: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user: denied read and write on all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, ts))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("memories").get()
  );
});

test("UserProfile: owner create, partial profile update, partial settings update, and negative guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Create valid profile (omits null photoUrl)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created))
  );

  // Read own profile succeeds, list users fails, Bob reading Alice fails
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("users").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());

  // Update displayName & photoUrl
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Radja Pro",
      photoUrl: "https://example.com/avatar.png",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Update settings
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "ln",
      darkThemeEnabled: false,
      memoryEnabled: true,
      voiceAutoSpeak: true,
      voiceName: "fr-fr-x-vlf-local",
      webSearchDefault: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field, invalid language, tampered createdAt, future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "klingon",
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc("alice_future").set(
      validProfilePayload("alice_future", new Date(Date.now() + 60000))
    )
  );
});

test("Conversations & Messages: owner CRUD, queries, cross-user denial, and schema guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_1");

  await assertSucceeds(convRef.set(validConversationPayload(ALICE_UID, ts)));

  // Mirror Kotlin list query on subcollection (including empty collection check)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .orderBy("updatedAt", "desc")
      .get()
  );

  // Rename conversation
  await assertSucceeds(
    convRef.update({
      title: "Physique Quantique",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Create user & assistant messages with sources
  const msg1Ref = convRef.collection("messages").doc("msg_1");
  const msg2Ref = convRef.collection("messages").doc("msg_2");

  await assertSucceeds(msg1Ref.set(validMessagePayload(ALICE_UID, ts, "user")));
  await assertSucceeds(
    msg2Ref.set({
      userId: ALICE_UID,
      role: "assistant",
      text: "Voici une explication claire...",
      attachmentNames: [],
      hasImageAttachment: false,
      hasGeneratedImage: false,
      usedWebSearch: true,
      sourceTitles: ["Wikipedia"],
      sourceUrls: ["https://fr.wikipedia.org"],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Mirror Kotlin messages query
  await assertSucceeds(
    convRef.collection("messages").orderBy("createdAt", "asc").get()
  );

  // Reject @DocumentId `id` key inside payload
  await assertFails(
    convRef.collection("messages").doc("msg_bad").set({
      id: "msg_bad",
      ...validMessagePayload(ALICE_UID, ts, "user"),
    })
  );

  // Reject cross-user access by Bob
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .delete()
  );
});

test("Smart Memory: owner CRUD, category validation, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  const memRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("memories")
    .doc("mem_1");

  await assertSucceeds(memRef.set(validMemoryPayload(ALICE_UID, ts)));

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("memories")
      .orderBy("updatedAt", "desc")
      .get()
  );

  await assertSucceeds(
    memRef.update({
      content: "Je developpe Radja AI en Jetpack Compose.",
      category: "project",
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid category rejected
  await assertFails(
    memRef.update({
      content: "Test",
      category: "invalid_cat",
      active: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot read or write Alice's memories
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("memories").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").delete()
  );
});
