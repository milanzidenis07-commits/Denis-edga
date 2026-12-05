const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_denis";
const ADMIN_EMAIL = "milanzidenis07@gmail.com";
const ALICE_UID = "alice_member";
const BOB_UID = "bob_unpaid";
const GROUP_KEY = "LUDT-VIP500-TEST-KEY";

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

function adminContext() {
  return testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  });
}

function spoofedAdminContext() {
  return testEnv.authenticatedContext("spoof_uid", {
    email: ADMIN_EMAIL,
    email_verified: false,
  });
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("topics").where("visibility", "==", "active").get());
  await assertFails(unauthDb.collection("memberships").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("payment_requests").where("userId", "==", ALICE_UID).get());
});

test("Spoofed admin with email_verified=false is rejected", async () => {
  const spoofDb = spoofedAdminContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(
    spoofDb.collection("app_settings").doc("group_access").set({
      groupKey: GROUP_KEY,
      feeTzs: 500,
      airtelLipaNumber: "327714396",
      tigoLipaNumber: "179212374",
      merchantName: "DENIS MILANZI",
      updatedAt: now,
    })
  );
  await assertFails(
    spoofDb.collection("memberships").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      controlNumber: "99500112233",
      status: "active",
      amountTzs: 500,
      paymentChannel: "airtel_lipa",
      lastReference: "AIRTEL123",
      groupKey: GROUP_KEY,
      joinCode: "LUDT-9988",
      verifiedBy: "admin",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("User initializes unpaid membership, regenerates control number, submits payment, cannot self-issue join code", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const now = new Date(Date.now() - 2000);

  // Self-activation or self-issuing joinCode must fail
  await assertFails(
    aliceDb.collection("memberships").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      controlNumber: "99500112233",
      status: "code_ready",
      amountTzs: 500,
      paymentChannel: "airtel_lipa",
      lastReference: "FAKE123",
      groupKey: GROUP_KEY,
      joinCode: "LUDT-FAKE",
      verifiedBy: "self",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid unpaid initialization succeeds
  await assertSucceeds(
    aliceDb.collection("memberships").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      controlNumber: "99500112233",
      status: "unpaid",
      amountTzs: 0,
      paymentChannel: "",
      lastReference: "",
      groupKey: "",
      joinCode: "",
      verifiedBy: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Regenerating control number while unpaid succeeds
  await assertSucceeds(
    aliceDb.collection("memberships").doc(ALICE_UID).update({
      controlNumber: "99500998877",
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Submit 500 TZS Airtel Lipa Namba 327714396 payment request
  await assertSucceeds(
    aliceDb.collection("payment_requests").doc("req_1").set({
      userId: ALICE_UID,
      userName: "Alice",
      userEmail: "alice@example.com",
      phoneNumber: "0784112233",
      channel: "airtel_lipa",
      lipaOrControlTarget: "327714396",
      merchantName: "DENIS MILANZI",
      transactionRef: "PP2612041234",
      amountTzs: 500,
      status: "pending",
      reviewerNote: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Update membership to pending (cannot touch groupKey or joinCode)
  await assertSucceeds(
    aliceDb.collection("memberships").doc(ALICE_UID).update({
      displayName: "Alice",
      status: "pending",
      amountTzs: 500,
      paymentChannel: "airtel_lipa",
      lastReference: "PP2612041234",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Tampering joinCode during pending must fail
  await assertFails(
    aliceDb.collection("memberships").doc(ALICE_UID).update({
      joinCode: "LUDT-HACK",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user PII read on payment_requests must fail
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }).firestore();
  await assertFails(bobDb.collection("payment_requests").doc("req_1").get());
  await assertFails(bobDb.collection("memberships").doc(ALICE_UID).get());
});

test("Admin verifies payment and issues Join Code; user redeems Join Code and unlocks discussions", async () => {
  const adminDb = adminContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    adminDb.collection("app_settings").doc("group_access").set({
      groupKey: GROUP_KEY,
      feeTzs: 500,
      airtelLipaNumber: "327714396",
      tigoLipaNumber: "179212374",
      merchantName: "DENIS MILANZI",
      updatedAt: now,
    })
  );

  await assertSucceeds(
    adminDb.collection("topics").doc("topic_biashara").set({
      title: "Biashara Ndogondogo",
      description: "Jadili fursa za biashara na mtaji mdogo.",
      category: "Biashara",
      creatorId: ADMIN_UID,
      creatorName: "DENIS MILANZI",
      visibility: "active",
      messageCount: 0,
      lastMessagePreview: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("memberships").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      controlNumber: "99500112233",
      status: "unpaid",
      amountTzs: 0,
      paymentChannel: "",
      lastReference: "",
      groupKey: "",
      joinCode: "",
      verifiedBy: "",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("payment_requests").doc("req_alice").set({
      userId: ALICE_UID,
      userName: "Alice",
      userEmail: "alice@example.com",
      phoneNumber: "0655112233",
      channel: "control_number",
      lipaOrControlTarget: "99500112233",
      merchantName: "DENIS MILANZI",
      transactionRef: "CN998877",
      amountTzs: 500,
      status: "pending",
      reviewerNote: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Admin verifies request & issues joinCode (status = code_ready)
  const later = new Date(Date.now() - 1500);
  await assertSucceeds(
    adminDb.collection("payment_requests").doc("req_alice").update({
      status: "verified",
      reviewerNote: "Join Code: LUDT-500-A1B2",
      updatedAt: later,
    })
  );
  await assertSucceeds(
    adminDb.collection("memberships").doc(ALICE_UID).update({
      status: "code_ready",
      amountTzs: 500,
      groupKey: GROUP_KEY,
      joinCode: "LUDT-500-A1B2",
      verifiedBy: "admin",
      updatedAt: later,
    })
  );

  // While status is code_ready (before redeeming), posting message is still blocked
  await assertFails(
    aliceDb.collection("topics").doc("topic_biashara").collection("messages").doc("msg_early").set({
      topicId: "topic_biashara",
      senderId: ALICE_UID,
      senderName: "Alice",
      text: "Not redeemed yet",
      replyToSender: "",
      replyToSnippet: "",
      groupKey: GROUP_KEY,
      likeCount: 0,
      createdAt: later,
      updatedAt: later,
    })
  );

  // Alice redeems joinCode -> status = active
  const redeemTime = new Date(Date.now() - 1000);
  await assertSucceeds(
    aliceDb.collection("memberships").doc(ALICE_UID).update({
      status: "active",
      updatedAt: redeemTime,
    })
  );

  // Active Alice can now post & query messages
  await assertSucceeds(
    aliceDb.collection("topics").doc("topic_biashara").collection("messages").doc("msg_1").set({
      topicId: "topic_biashara",
      senderId: ALICE_UID,
      senderName: "Alice",
      text: "Habari wenzangu! Nimetumia Join Code yangu.",
      replyToSender: "",
      replyToSnippet: "",
      groupKey: GROUP_KEY,
      likeCount: 0,
      createdAt: redeemTime,
      updatedAt: redeemTime,
    })
  );
  await assertSucceeds(
    aliceDb.collection("topics").doc("topic_biashara").collection("messages")
      .where("groupKey", "==", GROUP_KEY)
      .get()
  );

  // Unpaid Bob is blocked
  await assertFails(
    bobDb.collection("topics").doc("topic_biashara").collection("messages").get()
  );

  // Active Alice can upload a photo/video blob + chunk and post a media message without text
  await assertSucceeds(
    aliceDb.collection("media_blobs").doc("med_123456").set({
      uploaderId: ALICE_UID,
      topicId: "topic_biashara",
      groupKey: GROUP_KEY,
      mediaType: "image",
      mimeType: "image/jpeg",
      chunkCount: 1,
      byteSize: 1024,
      createdAt: redeemTime,
    })
  );
  await assertSucceeds(
    aliceDb.collection("media_blobs").doc("med_123456").collection("chunks").doc("chunk_0").set({
      index: 0,
      uploaderId: ALICE_UID,
      groupKey: GROUP_KEY,
      dataBase64: "AQIDBA==",
      createdAt: redeemTime,
    })
  );
  await assertSucceeds(
    aliceDb.collection("topics").doc("topic_biashara").collection("messages").doc("msg_media").set({
      topicId: "topic_biashara",
      senderId: ALICE_UID,
      senderName: "Alice",
      text: "",
      replyToSender: "",
      replyToSnippet: "",
      groupKey: GROUP_KEY,
      likeCount: 0,
      mediaType: "image",
      mediaId: "med_123456",
      mediaMimeType: "image/jpeg",
      mediaThumbnailBase64: "AQID",
      mediaDurationMs: 0,
      mediaChunkCount: 1,
      createdAt: redeemTime,
      updatedAt: redeemTime,
    })
  );

  // Unpaid Bob cannot read Alice's media blob or chunks
  await assertFails(bobDb.collection("media_blobs").doc("med_123456").get());
  await assertFails(bobDb.collection("media_blobs").doc("med_123456").collection("chunks").get());
});
