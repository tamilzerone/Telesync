const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_1";
const BOB_UID = "bob_user_2";
const ADMIN_UID = "admin_maran_1";
const ADMIN_EMAIL = "tamilmaran@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTrialUser(uid, email, name) {
  const now = Date.now();
  return {
    userId: uid,
    email,
    displayName: name,
    planId: "free_trial",
    planName: "Starter Trial",
    subscriptionStatus: "TRIAL",
    webAccessEnabled: false,
    mobileAccessEnabled: true,
    maxSchedules: 3,
    maxBroadcastTargets: 5,
    expiresAtEpochMs: now + 7 * 86400 * 1000,
    createdAt: new Date(now - 2000),
    updatedAt: new Date(now - 2000),
  };
}

function validPlan(name, priceInr, active = true) {
  const ts = new Date(Date.now() - 2000);
  return {
    name,
    tagline: "Full mobile and web automation",
    priceInr,
    durationDays: 30,
    webAccessEnabled: true,
    mobileAccessEnabled: true,
    maxSchedules: 25,
    maxBroadcastTargets: 50,
    featuresCsv: "Mobile App|PC Web Panel|25 Schedules",
    active,
    sortOrder: 1,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validPaymentOrder(uid, email, status = "PENDING") {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    userEmail: email,
    userName: "Alice",
    planId: "pro_monthly",
    planName: "Pro Office",
    durationDays: 30,
    amountInr: 299,
    gateway: "UPI_DIRECT",
    status,
    gatewayOrderId: "TP_ORD_1001",
    paymentUrl: "upi://pay?pa=zeronetech@upi&am=299&cu=INR",
    createdAt: ts,
    updatedAt: ts,
  };
}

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

test("Unauthenticated users are denied all reads and writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("subscription_plans").where("active", "==", true).get());
  await assertFails(unauthDb.collection("payment_orders").where("userId", "==", ALICE_UID).get());
  await assertFails(unauthDb.collection("app_config").doc("billing").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validTrialUser(ALICE_UID, "a@test.com", "Alice"))
  );
});

test("Subscriber self-registration enforces trial bounds and blocks privilege escalation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();

  // Valid trial self-registration succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validTrialUser(ALICE_UID, "alice@example.com", "Alice"))
  );

  // Regular user can update only displayName/email/updatedAt
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice K",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Regular user CANNOT self-activate paid subscription or enable web access
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      subscriptionStatus: "ACTIVE",
      webAccessEnabled: true,
      maxSchedules: 500,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Regular user CANNOT create a profile directly as ACTIVE
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      ...validTrialUser(BOB_UID, "bob@example.com", "Bob"),
      subscriptionStatus: "ACTIVE",
      webAccessEnabled: true,
    })
  );

  // Regular user CANNOT read another user's profile or list all users (PII isolation)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("users").get());
});

test("Email spoofing attack with unverified admin email is rejected", async () => {
  const spoofedDb = testEnv.authenticatedContext("attacker_uid", {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();

  await assertFails(spoofedDb.collection("users").get());
  await assertFails(
    spoofedDb.collection("subscription_plans").doc("pro_monthly").set(validPlan("Pro Office", 299))
  );
});

test("Bootstrapped Admin can manage plans, billing config, users, and approve payments", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();

  // Admin creates plans (one active, one hidden) and billing config
  await assertSucceeds(
    adminDb.collection("subscription_plans").doc("pro_monthly").set(validPlan("Pro Office", 299, true))
  );
  await assertSucceeds(
    adminDb.collection("subscription_plans").doc("hidden_vip").set(validPlan("VIP", 999, false))
  );
  await assertSucceeds(
    adminDb.collection("app_config").doc("billing").set({
      merchantName: "ZERONE Tech",
      upiVpa: "zeronetech@upi",
      upiEnabled: true,
      razorpayEnabled: true,
      payuEnabled: true,
      payuTestMode: true,
      supportEmail: "support@zeronetech.in",
      trialDays: 7,
      createdAt: new Date(Date.now() - 2000),
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Regular user can list ONLY active plans via filtered query; unfiltered list fails
  await assertSucceeds(
    aliceDb.collection("subscription_plans").where("active", "==", true).get()
  );
  await assertFails(aliceDb.collection("subscription_plans").get());
  // Regular user can read public billing config, cannot write it
  await assertSucceeds(aliceDb.collection("app_config").doc("billing").get());
  await assertFails(
    aliceDb.collection("app_config").doc("billing").update({
      upiVpa: "hacker@upi",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice creates trial profile and submits a UPI payment order
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validTrialUser(ALICE_UID, "alice@example.com", "Alice"))
  );
  await assertSucceeds(
    aliceDb.collection("payment_orders").doc("ord_1001").set(validPaymentOrder(ALICE_UID, "alice@example.com", "PENDING"))
  );

  // Alice cannot create an already-APPROVED order
  await assertFails(
    aliceDb.collection("payment_orders").doc("ord_hack").set(validPaymentOrder(ALICE_UID, "alice@example.com", "APPROVED"))
  );

  // Alice submits UTR reference (PENDING -> SUBMITTED)
  await assertSucceeds(
    aliceDb.collection("payment_orders").doc("ord_1001").update({
      status: "SUBMITTED",
      gatewayRef: "432198765432",
      payerUpiOrNote: "alice@okicici",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice can query her own orders, cannot list all orders
  await assertSucceeds(
    aliceDb.collection("payment_orders").where("userId", "==", ALICE_UID).get()
  );
  await assertFails(aliceDb.collection("payment_orders").get());

  // Admin lists all users and all orders, approves payment, and activates Alice's Pro subscription
  await assertSucceeds(adminDb.collection("users").get());
  await assertSucceeds(adminDb.collection("payment_orders").get());
  await assertSucceeds(
    adminDb.collection("payment_orders").doc("ord_1001").update({
      status: "APPROVED",
      reviewedByEmail: ADMIN_EMAIL,
      adminRemark: "Verified UPI UTR",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("users").doc(ALICE_UID).update({
      planId: "pro_monthly",
      planName: "Pro Office",
      subscriptionStatus: "ACTIVE",
      webAccessEnabled: true,
      mobileAccessEnabled: true,
      maxSchedules: 25,
      maxBroadcastTargets: 50,
      expiresAtEpochMs: Date.now() + 30 * 86400 * 1000,
      lastPaymentGateway: "UPI_DIRECT",
      lastPaymentRef: "432198765432",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal state lock: Alice cannot tamper with APPROVED order
  await assertFails(
    aliceDb.collection("payment_orders").doc("ord_1001").update({
      status: "SUBMITTED",
      gatewayRef: "tampered",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Shadow update ghost fields and tampered future timestamps are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();

  // Ghost field `id` or `isAdmin` rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validTrialUser(ALICE_UID, "alice@example.com", "Alice"),
      id: ALICE_UID,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validTrialUser(ALICE_UID, "alice@example.com", "Alice"),
      isAdmin: true,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validTrialUser(ALICE_UID, "alice@example.com", "Alice"),
      createdAt: new Date(Date.now() + 60000),
    })
  );
});

test("User Groups are Admin-managed and Cloud Schedules are strictly owner-isolated", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();

  const ts = new Date(Date.now() - 2000);
  const groupDoc = {
    name: "Pro Clients",
    description: "Web + Mobile + Broadcasts + Reports",
    webPanelEnabled: true,
    mobileAppEnabled: true,
    broadcastEnabled: true,
    reportsPollsEnabled: true,
    cloudSyncEnabled: true,
    maxSchedules: 25,
    maxBroadcastTargets: 50,
    sortOrder: 2,
    createdAt: ts,
    updatedAt: ts,
  };

  // Admin creates User Group; regular user can read but cannot write
  await assertSucceeds(adminDb.collection("user_groups").doc("pro_clients").set(groupDoc));
  await assertSucceeds(aliceDb.collection("user_groups").get());
  await assertFails(aliceDb.collection("user_groups").doc("hacked").set(groupDoc));

  // Alice syncs a cloud schedule under her own namespace
  const cloudSch = {
    userId: ALICE_UID,
    localId: 1,
    title: "Daily Standup",
    message: "Good morning team!",
    scheduleType: "REMINDER",
    chatIdOverride: "-1001234567890",
    intervalValue: 1,
    intervalUnit: "DAYS",
    startHour: 9,
    startMinute: 0,
    activeDaysCsv: "1,2,3,4,5",
    parseMode: "NONE",
    silentNotification: false,
    autoPin: false,
    deletePreviousMessage: false,
    actionButtonsSerialized: "Mark Done||Acknowledged",
    enabled: true,
    createdAt: ts,
    updatedAt: ts,
  };
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_schedules").doc("sch_1").set(cloudSch)
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_schedules").get()
  );

  // Bob CANNOT read or write Alice's cloud schedules
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("cloud_schedules").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("cloud_schedules").doc("sch_2").set({
      ...cloudSch,
      userId: ALICE_UID,
    })
  );
});

test("BillingConfig validates raster UPI QR image data URL and rejects SVG/script payloads", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const ts = new Date(Date.now() - 2000);
  const baseBilling = {
    merchantName: "ZERONE Tech",
    upiVpa: "zeronetech@upi",
    upiEnabled: true,
    razorpayEnabled: false,
    payuEnabled: true,
    payuTestMode: true,
    supportEmail: "support@zeronetech.in",
    trialDays: 7,
    createdAt: ts,
    updatedAt: ts,
  };

  await assertSucceeds(
    adminDb.collection("app_config").doc("billing").set({
      ...baseBilling,
      upiQrImageDataUrl: "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=",
    })
  );

  // SVG data URLs must be rejected to prevent XSS
  await assertFails(
    adminDb.collection("app_config").doc("billing").set({
      ...baseBilling,
      upiQrImageDataUrl: "data:image/svg+xml;base64,PHN2Zy8+",
    })
  );
});

test("Private Telegram config and synced workspace subcollections are strictly owner-isolated", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const ts = new Date(Date.now() - 2000);

  // Owner can save and read private Telegram bot config
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("private_cloud_config").doc("telegram").set({
      botToken: "123456789:ABCDEF1234567890abcdef1234567890",
      defaultChatId: "-1001234567890",
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("private_cloud_config").doc("telegram").get()
  );

  // Neither another user nor Admin can read Alice's private Telegram Bot Token from client rules
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("private_cloud_config").doc("telegram").get()
  );
  await assertFails(
    adminDb.collection("users").doc(ALICE_UID).collection("private_cloud_config").doc("telegram").get()
  );

  // Extended CloudSchedule with Calendar Date, Label, Poll options, and WEEKS interval
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_schedules").doc("sch_99").set({
      userId: ALICE_UID,
      localId: 99,
      title: "Monthly Review Poll",
      message: "Select preferred slot",
      scheduleType: "POLL",
      label: "Management",
      scheduleDateIso: "2026-12-20",
      chatIdOverride: "-1001234567890",
      intervalValue: 1,
      intervalUnit: "WEEKS",
      startHour: 10,
      startMinute: 30,
      activeDaysCsv: "1,3,5",
      parseMode: "MarkdownV2",
      silentNotification: false,
      autoPin: true,
      deletePreviousMessage: false,
      actionButtonsSerialized: "",
      pollOptionsSerialized: "10 AM|2 PM|4 PM",
      pollIsAnonymous: true,
      pollAllowsMultipleAnswers: false,
      enabled: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Synced workspace collections: groups, templates, holidays, team members, logs
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_groups").doc("grp_1").set({
      userId: ALICE_UID,
      name: "Sales Group",
      chatId: "-100999888777",
      targetType: "GROUP",
      topicId: 0,
      topicName: "",
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_templates").doc("tpl_1").set({
      userId: ALICE_UID,
      name: "Morning Standup",
      category: "Operations",
      body: "Good morning team! Date: {{date}}",
      parseMode: "HTML",
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_holidays").doc("hol_2026_12_25").set({
      userId: ALICE_UID,
      dateIso: "2026-12-25",
      label: "Christmas",
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_team_members").doc("mem_1").set({
      userId: ALICE_UID,
      name: "Ravi Kumar",
      username: "ravikumar",
      telegramUserId: "99887766",
      department: "Sales",
      isActive: true,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("cloud_logs").doc("log_1").set({
      userId: ALICE_UID,
      scheduleTitle: "Daily Standup",
      chatId: "-1001234567890",
      messagePreview: "Good morning team!",
      status: "SENT",
      detail: "Delivered via Cloud",
      timestampMs: Date.now(),
      createdAt: ts,
    })
  );

  // Bob is denied access to all of Alice's workspace subcollections
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("cloud_groups").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("cloud_templates").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("cloud_holidays").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("cloud_team_members").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("cloud_logs").get());
});


