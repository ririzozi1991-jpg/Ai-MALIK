const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const ADMIN_UID = "owner_admin_999";
const ADMIN_EMAIL = "ririzozi1991@gmail.com";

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

test("Unauthenticated user: cannot read or write anything", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      credits: 25,
      plan: "FREE",
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated user: can create, read, and update own profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const created = new Date(Date.now() - 10000);

  // Create
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice",
      credits: 25,
      plan: "FREE",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Read own profile
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Update credits and displayName
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      credits: 50,
      displayName: "Alice Pro",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cannot modify immutable createdAt or userId
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user isolation: Bob cannot read or write Alice data", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      credits: 25,
      plan: "FREE",
      createdAt: new Date(Date.now() - 10000),
      updatedAt: new Date(Date.now() - 10000),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com" }).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ credits: 0 }));
});

test("Conversations and messages: owner can manage, others cannot", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const now = new Date(Date.now() - 2000);

  // Create conversation
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").set({
      userId: ALICE_UID,
      title: "First Conversation",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Create message
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").doc("msg_1").set({
        userId: ALICE_UID,
        role: "user",
        content: "Hello MALIK AI",
        timestamp: now,
      })
  );

  // List messages
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").get()
  );
});

test("Credit transactions: append-only, cannot be modified or deleted", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("transactions").doc("tx_1").set({
      userId: ALICE_UID,
      amount: -5,
      operation: "image_studio",
      status: "SUCCESS",
      timestamp: now,
    })
  );

  // Update must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("transactions").doc("tx_1").update({
      amount: 100,
    })
  );

  // Delete must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("transactions").doc("tx_1").delete()
  );
});

test("Platform config: read by authenticated users, write by admin only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL }).firestore();
  const now = new Date(Date.now() - 2000);

  // Admin writes config
  await assertSucceeds(
    adminDb.collection("config").doc("platform").set({
      imageCost: 5,
      videoCost: 15,
      musicCost: 10,
      gameCost: 20,
      robloxCost: 20,
      chatCost: 1,
      imageStudioEnabled: true,
      videoStudioEnabled: true,
      musicStudioEnabled: true,
      gameStudioEnabled: true,
      robloxStudioEnabled: true,
      designStudioEnabled: true,
      latestVersion: "1.0.0",
      updateNotes: "Launch MALIK AI",
      updatedAt: now,
    })
  );

  // Normal user reads config
  await assertSucceeds(aliceDb.collection("config").doc("platform").get());

  // Normal user cannot update config
  await assertFails(
    aliceDb.collection("config").doc("platform").update({
      imageCost: 0,
    })
  );
});

test("MALIK AUTO SYSTEM logs and health reports: owner isolation and audit immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com" }).firestore();
  const now = new Date(Date.now() - 2000);

  // Alice can create an auto_log entry
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("auto_logs").doc("log_1").set({
      userId: ALICE_UID,
      logType: "ERROR_DETECTED",
      subsystem: "AI_PRIMARY",
      severity: "HIGH",
      status: "OPEN",
      title: "AI Primary Timeout",
      summary: "Primary request exceeded 25s; failover initiated",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice can update approval/repair status on her log without modifying createdAt
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("auto_logs").doc("log_1").update({
      status: "FIXED_VERIFIED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Audit logs cannot be deleted
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("auto_logs").doc("log_1").delete()
  );

  // Bob cannot read Alice auto_logs
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("auto_logs").doc("log_1").get()
  );

  // Alice can create an immutable health report
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("health_reports").doc("rep_1").set({
      userId: ALICE_UID,
      overallStatus: "HEALTHY",
      healthScore: 98,
      detectedCount: 1,
      fixedCount: 1,
      needsOwnerCount: 0,
      avgLatencyMs: 320,
      memoryUsagePercent: 42,
      summary: "All subsystems healthy",
      createdAt: now,
    })
  );

  // Health report cannot be modified or deleted
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("health_reports").doc("rep_1").update({
      healthScore: 10,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("health_reports").doc("rep_1").delete()
  );
});

test("Platform config auto-system fields: admin can configure autoRepairEnabled", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    adminDb.collection("config").doc("platform").set({
      imageCost: 5,
      videoCost: 15,
      musicCost: 8,
      gameCost: 12,
      robloxCost: 12,
      chatCost: 1,
      latestVersion: "1.1.0",
      autoSystemEnabled: true,
      autoRepairEnabled: true,
      autoUpdateEnabled: true,
      minSupportedVersion: "1.0.0",
      updateSignatureHash: "sig_malik_v1_1_0",
      updatedAt: now,
    })
  );

  await assertFails(
    aliceDb.collection("config").doc("platform").update({
      autoRepairEnabled: false,
    })
  );
});

test("Security: normal user cannot self-escalate to owner role", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const now = new Date(Date.now() - 2000);

  // Cannot create profile with role: owner
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      credits: 25,
      plan: "FREE",
      role: "owner",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid user profile creation works
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      credits: 25,
      plan: "FREE",
      role: "user",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cannot update role to owner
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "owner",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Public site content and support tickets: public read/admin write and ticket workflow", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com" }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL }).firestore();
  const now = new Date(Date.now() - 2000);

  // Admin publishes site_meta
  await assertSucceeds(
    adminDb.collection("public_content").doc("site_meta").set({
      heroTitleAr: "MALIK AI",
      latestVersion: "1.0.0",
      apkAvailable: false,
      updatedAt: now,
    })
  );

  // Unauthenticated visitor can read site_meta
  await assertSucceeds(unauthDb.collection("public_content").doc("site_meta").get());

  // Normal user cannot write site_meta
  await assertFails(
    aliceDb.collection("public_content").doc("site_meta").update({
      apkAvailable: true,
    })
  );

  // Alice creates support ticket
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("support_tickets").doc("tick_1").set({
      userId: ALICE_UID,
      email: "alice@example.com",
      subject: "مشكلة تحميل التطبيق",
      category: "download",
      message: "متى يتوفر ملف APK؟",
      status: "OPEN",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read Alice ticket
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("support_tickets").doc("tick_1").get()
  );

  // Alice cannot mark her own ticket RESOLVED directly; admin can
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("support_tickets").doc("tick_1").update({
      status: "RESOLVED",
    })
  );
  await assertSucceeds(
    adminDb.collection("users").doc(ALICE_UID).collection("support_tickets").doc("tick_1").update({
      status: "RESOLVED",
      ownerReply: "سيتم نشر النسخة قريباً عبر الصفحة الرسمية.",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Admin can query support_tickets via collectionGroup; Bob cannot
  await assertSucceeds(adminDb.collectionGroup("support_tickets").get());
  await assertFails(bobDb.collectionGroup("support_tickets").get());
});
