import crypto from "node:crypto";
import path from "node:path";
import { fileURLToPath } from "node:url";
import express from "express";
import admin from "firebase-admin";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import {
  isSubscriptionActive,
  isValidBotToken,
  isValidChatId,
  runDueCloudSchedules,
  sendTelegramMessage
} from "./telegramScheduler.js";
import {
  activateSubscriptionForOrder,
  buildPayuForwardHash,
  buildUpiDeepLink,
  timingSafeStringEqual,
  verifyPayuReverseHash,
  verifyRazorpayWebhookSignature
} from "./paymentHelpers.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_DIR = path.resolve(__dirname, "../public");

const PORT = Number(process.env.PORT || 8080);
const PROJECT_ID = process.env.FIREBASE_PROJECT_ID || "gen-lang-client-0184340009";
const DATABASE_ID =
  process.env.FIRESTORE_DATABASE_ID ||
  "ai-studio-android-telesche-94487271-5568-45e2-9407-4e06872b6f4d";
const BOOTSTRAPPED_ADMIN_EMAIL = (
  process.env.BOOTSTRAPPED_ADMIN_EMAIL || "tamilmaran@gmail.com"
).toLowerCase();
const SCHEDULE_TIMEZONE = process.env.SCHEDULE_TIMEZONE || "Asia/Kolkata";
const ALLOWED_ORIGIN = (process.env.ALLOWED_ORIGIN || "").trim();

const firebaseApp = admin.apps.length
  ? admin.app()
  : admin.initializeApp({ projectId: PROJECT_ID });
const auth = admin.auth(firebaseApp);
const db = getFirestore(firebaseApp, DATABASE_ID);

const app = express();
app.set("trust proxy", 1);

// Security headers
app.use((req, res, next) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
  if (ALLOWED_ORIGIN && req.headers.origin === ALLOWED_ORIGIN) {
    res.setHeader("Access-Control-Allow-Origin", ALLOWED_ORIGIN);
    res.setHeader("Vary", "Origin");
    res.setHeader("Access-Control-Allow-Headers", "Authorization, Content-Type");
    res.setHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
  }
  if (req.method === "OPTIONS") return res.status(204).end();
  next();
});

// Capture raw body for Razorpay HMAC webhook verification
app.use(
  express.json({
    limit: "512kb",
    verify: (req, _res, buf) => {
      req.rawBody = buf;
    }
  })
);
app.use(express.urlencoded({ extended: false, limit: "256kb" }));

async function isAdminUser(decoded) {
  if (
    decoded.email &&
    decoded.email_verified === true &&
    decoded.email.toLowerCase() === BOOTSTRAPPED_ADMIN_EMAIL
  ) {
    return true;
  }
  const snap = await db.collection("admins").doc(decoded.uid).get();
  return snap.exists;
}

async function requireAuth(req, res, next) {
  const header = req.headers.authorization || "";
  if (!header.startsWith("Bearer ")) {
    return res.status(401).json({ error: "Sign in with Google to continue." });
  }
  const idToken = header.slice(7).trim();
  if (!idToken) return res.status(401).json({ error: "Missing bearer token." });
  try {
    const decoded = await auth.verifyIdToken(idToken);
    req.user = decoded;
    req.isAdmin = await isAdminUser(decoded);
    next();
  } catch {
    return res.status(401).json({ error: "Invalid or expired sign-in session." });
  }
}

function requireAdmin(req, res, next) {
  if (!req.isAdmin) {
    return res.status(403).json({ error: "Admin access required." });
  }
  next();
}

function isSafeDocId(val) {
  return typeof val === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(val);
}

async function ensureUserDoc(decoded) {
  const ref = db.collection("users").doc(decoded.uid);
  const snap = await ref.get();
  if (snap.exists) return { id: snap.id, ...snap.data() };

  const billingSnap = await db.collection("app_config").doc("billing").get();
  const trialDays = Number(billingSnap.data()?.trialDays || 7);
  const starterGroupSnap = await db.collection("user_groups").doc("starter_clients").get();
  const g = starterGroupSnap.exists ? starterGroupSnap.data() : {};
  const expiresAtEpochMs = Date.now() + trialDays * 86_400_000;

  const newSub = {
    userId: decoded.uid,
    email: decoded.email || "",
    displayName: decoded.name || decoded.email?.split("@")[0] || "Client",
    planId: "free_trial",
    planName: "Starter Trial",
    subscriptionStatus: "TRIAL",
    webAccessEnabled: Boolean(g.webPanelEnabled ?? false),
    mobileAccessEnabled: Boolean(g.mobileAppEnabled ?? true),
    maxSchedules: Number(g.maxSchedules ?? 3),
    maxBroadcastTargets: Number(g.maxBroadcastTargets ?? 5),
    expiresAtEpochMs,
    lastPaymentGateway: "",
    lastPaymentRef: "",
    adminNote: "",
    userGroupId: "starter_clients",
    userGroupName: String(g.name || "Starter Clients"),
    broadcastEnabled: Boolean(g.broadcastEnabled ?? true),
    reportsPollsEnabled: Boolean(g.reportsPollsEnabled ?? true),
    cloudSyncEnabled: Boolean(g.cloudSyncEnabled ?? true),
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp()
  };
  await ref.set(newSub);
  return { id: decoded.uid, ...newSub };
}

function getBaseUrl(req) {
  const configured = (process.env.PUBLIC_BASE_URL || "").trim().replace(/\/$/, "");
  if (configured) return configured;
  return `${req.protocol}://${req.get("host")}`;
}

// Health check
app.get("/health", (_req, res) => {
  res.json({ ok: true, service: "teleschedule-cloud", timezone: SCHEDULE_TIMEZONE });
});

// Public Firebase Web App config (public client identifiers only — never private keys)
app.get("/config.js", (_req, res) => {
  const publicConfig = {
    apiKey: process.env.FIREBASE_WEB_API_KEY || "",
    authDomain: process.env.FIREBASE_WEB_AUTH_DOMAIN || `${PROJECT_ID}.firebaseapp.com`,
    projectId: PROJECT_ID,
    appId: process.env.FIREBASE_WEB_APP_ID || ""
  };
  res.type("application/javascript").send(
    `window.TELESCHEDULE_FIREBASE_CONFIG = ${JSON.stringify(publicConfig)};`
  );
});

// ================= CLIENT API =================

app.get("/api/me", requireAuth, async (req, res) => {
  try {
    const subscription = await ensureUserDoc(req.user);
    const [plansSnap, billingSnap, ordersSnap, schedSnap, tgCfgSnap] = await Promise.all([
      db.collection("subscription_plans").orderBy("sortOrder").get(),
      db.collection("app_config").doc("billing").get(),
      db
        .collection("payment_orders")
        .where("userId", "==", req.user.uid)
        .limit(20)
        .get(),
      db
        .collection("users")
        .doc(req.user.uid)
        .collection("cloud_schedules")
        .orderBy("updatedAt", "desc")
        .get(),
      db
        .collection("users")
        .doc(req.user.uid)
        .collection("private_cloud_config")
        .doc("telegram")
        .get()
    ]);

    const tgData = tgCfgSnap.exists ? tgCfgSnap.data() : {};
    res.json({
      isAdmin: req.isAdmin,
      subscription,
      plans: plansSnap.docs.map((d) => ({ id: d.id, ...d.data() })).filter((p) => p.active !== false),
      billing: billingSnap.exists ? billingSnap.data() : { merchantName: "ZERONE Tech", upiEnabled: true, payuEnabled: true, razorpayEnabled: false },
      orders: ordersSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      schedules: schedSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      telegramConfigured: Boolean(tgData?.botToken),
      defaultChatId: tgData?.defaultChatId || ""
    });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to load account." });
  }
});

app.post("/api/me/telegram-config", requireAuth, async (req, res) => {
  try {
    const botToken = String(req.body?.botToken || "").trim();
    const defaultChatId = String(req.body?.defaultChatId || "").trim();
    if (!isValidBotToken(botToken)) {
      return res.status(400).json({ error: "Enter a valid Telegram Bot Token from @BotFather." });
    }
    if (defaultChatId && !isValidChatId(defaultChatId)) {
      return res.status(400).json({ error: "Enter a valid default Telegram Chat ID (e.g. -100... or @channel)." });
    }
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("private_cloud_config")
      .doc("telegram")
      .set(
        {
          botToken,
          defaultChatId,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    res.json({ ok: true, message: "Cloud Telegram Bot settings saved securely." });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save Telegram settings." });
  }
});

app.post("/api/schedules", requireAuth, async (req, res) => {
  try {
    const sub = await ensureUserDoc(req.user);
    if (!req.isAdmin) {
      if (!isSubscriptionActive(sub, Date.now())) {
        return res.status(403).json({ error: "Subscription expired or suspended." });
      }
      if (!sub.webAccessEnabled) {
        return res.status(403).json({ error: "Web Panel access is disabled for your plan/User Group." });
      }
      if (sub.cloudSyncEnabled === false) {
        return res.status(403).json({ error: "Cloud TeleSchedule is disabled for your User Group." });
      }
    }

    const title = String(req.body?.title || "").trim();
    const message = String(req.body?.message || "").trim();
    const chatIdOverride = String(req.body?.chatIdOverride || "").trim();
    const startHour = Number(req.body?.startHour ?? 9);
    const startMinute = Number(req.body?.startMinute ?? 0);
    const intervalValue = Math.max(1, Number(req.body?.intervalValue ?? 1));
    const intervalUnit = String(req.body?.intervalUnit || "DAYS").toUpperCase();
    const activeDaysCsv = String(req.body?.activeDaysCsv || "1,2,3,4,5").trim();
    const enabled = req.body?.enabled !== false;

    if (!title || title.length > 140) return res.status(400).json({ error: "Title is required (max 140 chars)." });
    if (!message || message.length > 3800) return res.status(400).json({ error: "Message is required (max 3800 chars)." });
    if (chatIdOverride && !isValidChatId(chatIdOverride)) return res.status(400).json({ error: "Invalid Chat ID." });
    if (!Number.isInteger(startHour) || startHour < 0 || startHour > 23) return res.status(400).json({ error: "Hour must be 0–23." });
    if (!Number.isInteger(startMinute) || startMinute < 0 || startMinute > 59) return res.status(400).json({ error: "Minute must be 0–59." });
    if (!["MINUTES", "HOURS", "DAYS", "WEEKS"].includes(intervalUnit)) return res.status(400).json({ error: "Invalid interval unit." });

    const col = db.collection("users").doc(req.user.uid).collection("cloud_schedules");
    const existingId = String(req.body?.id || "").trim();
    if (existingId && !isSafeDocId(existingId)) {
      return res.status(400).json({ error: "Invalid schedule ID." });
    }
    if (!existingId && !req.isAdmin) {
      const countSnap = await col.count().get();
      if (countSnap.data().count >= Number(sub.maxSchedules || 3)) {
        return res.status(403).json({ error: `Schedule limit (${sub.maxSchedules}) reached for your plan/User Group.` });
      }
    }

    const localId = Number(req.body?.localId || Date.now());
    const docId = existingId || `sched_${localId}`;
    const docRef = col.doc(docId);
    const prev = await docRef.get();

    await docRef.set(
      {
        userId: req.user.uid,
        localId,
        title,
        message,
        scheduleType: String(req.body?.scheduleType || "REMINDER"),
        chatIdOverride,
        intervalValue,
        intervalUnit,
        startHour,
        startMinute,
        activeDaysCsv,
        parseMode: String(req.body?.parseMode || "NONE"),
        silentNotification: Boolean(req.body?.silentNotification),
        autoPin: Boolean(req.body?.autoPin),
        deletePreviousMessage: Boolean(req.body?.deletePreviousMessage),
        actionButtonsSerialized: String(req.body?.actionButtonsSerialized || ""),
        enabled,
        createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );
    res.json({ ok: true, id: docId });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save schedule." });
  }
});

app.delete("/api/schedules/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid schedule ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_schedules").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete schedule." });
  }
});

app.post("/api/broadcast", requireAuth, async (req, res) => {
  try {
    const sub = await ensureUserDoc(req.user);
    if (!req.isAdmin) {
      if (!isSubscriptionActive(sub, Date.now()) || !sub.webAccessEnabled || sub.broadcastEnabled === false) {
        return res.status(403).json({ error: "Broadcast feature is disabled for your plan or User Group." });
      }
    }
    const targetsRaw = Array.isArray(req.body?.chatIds) ? req.body.chatIds : [];
    const chatIds = targetsRaw.map((c) => String(c).trim()).filter(isValidChatId);
    const message = String(req.body?.message || "").trim();
    if (chatIds.length === 0) return res.status(400).json({ error: "Provide at least one valid Telegram Chat ID." });
    if (!req.isAdmin && chatIds.length > Number(sub.maxBroadcastTargets || 5)) {
      return res.status(403).json({ error: `Max broadcast targets (${sub.maxBroadcastTargets}) exceeded.` });
    }
    const cfgSnap = await db
      .collection("users")
      .doc(req.user.uid)
      .collection("private_cloud_config")
      .doc("telegram")
      .get();
    const botToken = cfgSnap.data()?.botToken;
    if (!isValidBotToken(botToken)) {
      return res.status(400).json({ error: "Save your Cloud Telegram Bot Token first." });
    }

    let sent = 0;
    const errors = [];
    for (const chatId of chatIds) {
      try {
        await sendTelegramMessage({ botToken, chatId, text: message });
        sent++;
      } catch (e) {
        errors.push(`${chatId}: ${e.message}`);
      }
    }
    res.json({ ok: true, sent, total: chatIds.length, errors });
  } catch (err) {
    res.status(500).json({ error: err.message || "Broadcast failed." });
  }
});

// ================= PAYMENT CHECKOUT & WEBHOOKS =================

app.post("/api/payments/upi/init", requireAuth, async (req, res) => {
  try {
    const planId = String(req.body?.planId || "").trim();
    if (!isSafeDocId(planId)) return res.status(400).json({ error: "Invalid plan ID." });
    const [planSnap, billingSnap] = await Promise.all([
      db.collection("subscription_plans").doc(planId).get(),
      db.collection("app_config").doc("billing").get()
    ]);
    if (!planSnap.exists) return res.status(404).json({ error: "Plan not found." });
    const plan = planSnap.data();
    const billing = billingSnap.data() || {};
    if (!billing.upiEnabled || !billing.upiVpa) {
      return res.status(400).json({ error: "Merchant UPI ID is not configured yet by Admin." });
    }

    const orderRef = db.collection("payment_orders").doc();
    const gatewayOrderId = `UPI_${Date.now()}_${orderRef.id.slice(0, 6).toUpperCase()}`;
    const upiLink = buildUpiDeepLink({
      upiVpa: billing.upiVpa,
      merchantName: billing.merchantName,
      amountInr: plan.priceInr,
      orderRef: gatewayOrderId,
      planName: plan.name
    });

    await orderRef.set({
      userId: req.user.uid,
      userEmail: req.user.email || "",
      userName: req.user.name || req.user.email || "Client",
      planId,
      planName: plan.name,
      durationDays: Number(plan.durationDays || 30),
      amountInr: Number(plan.priceInr || 0),
      gateway: "UPI_DIRECT",
      status: "PENDING",
      gatewayOrderId,
      gatewayRef: "",
      paymentUrl: upiLink,
      payerUpiOrNote: "",
      reviewedByEmail: "",
      adminRemark: "",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp()
    });

    res.json({ ok: true, orderId: orderRef.id, gatewayOrderId, upiVpa: billing.upiVpa, upiLink, amountInr: plan.priceInr });
  } catch (err) {
    res.status(500).json({ error: err.message || "Could not create UPI order." });
  }
});

app.post("/api/payments/upi/submit", requireAuth, async (req, res) => {
  try {
    const orderId = String(req.body?.orderId || "").trim();
    const utr = String(req.body?.utr || "").trim();
    const note = String(req.body?.note || "").trim().slice(0, 120);
    if (!isSafeDocId(orderId) || utr.length < 6 || utr.length > 40) {
      return res.status(400).json({ error: "Enter a valid 12-digit UPI UTR / reference number." });
    }
    const ref = db.collection("payment_orders").doc(orderId);
    const snap = await ref.get();
    if (!snap.exists || snap.data().userId !== req.user.uid) {
      return res.status(404).json({ error: "Payment order not found." });
    }
    if (snap.data().status === "APPROVED") {
      return res.status(400).json({ error: "Order is already approved." });
    }
    await ref.update({
      gatewayRef: utr,
      payerUpiOrNote: note,
      status: "SUBMITTED",
      updatedAt: FieldValue.serverTimestamp()
    });
    res.json({ ok: true, message: "UTR submitted! Admin will verify and activate your subscription." });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to submit UTR." });
  }
});

app.post("/api/payments/payu/init", requireAuth, async (req, res) => {
  try {
    const key = (process.env.PAYU_MERCHANT_KEY || "").trim();
    const salt = (process.env.PAYU_MERCHANT_SALT || "").trim();
    if (!key || !salt) {
      return res.status(503).json({ error: "PayU merchant credentials are not configured on the cloud server yet." });
    }
    const planId = String(req.body?.planId || "").trim();
    if (!isSafeDocId(planId)) return res.status(400).json({ error: "Invalid plan ID." });
    const [planSnap, billingSnap] = await Promise.all([
      db.collection("subscription_plans").doc(planId).get(),
      db.collection("app_config").doc("billing").get()
    ]);
    if (!planSnap.exists) return res.status(404).json({ error: "Plan not found." });
    const plan = planSnap.data();
    const billing = billingSnap.data() || {};
    if (billing.payuEnabled === false) {
      return res.status(400).json({ error: "PayU India is currently disabled by Admin." });
    }

    const orderRef = db.collection("payment_orders").doc();
    const txnid = `TS${Date.now()}${crypto.randomBytes(3).toString("hex").toUpperCase()}`;
    const amount = Number(plan.priceInr || 0).toFixed(2);
    const productinfo = String(plan.name || "TeleSchedule Plan").replace(/[^A-Za-z0-9 _-]/g, "").slice(0, 60);
    const firstname = String(req.user.name || "Client").replace(/[^A-Za-z0-9 ]/g, "").slice(0, 40) || "Client";
    const email = req.user.email || "";
    const udf1 = orderRef.id;
    const udf2 = req.user.uid;
    const baseUrl = getBaseUrl(req);
    const webhookUrl = `${baseUrl}/api/webhooks/payu`;
    const actionUrl =
      billing.payuTestMode === false
        ? "https://secure.payu.in/_payment"
        : "https://test.payu.in/_payment";

    const hash = buildPayuForwardHash({
      key,
      txnid,
      amount,
      productinfo,
      firstname,
      email,
      udf1,
      udf2,
      salt
    });

    await orderRef.set({
      userId: req.user.uid,
      userEmail: email,
      userName: firstname,
      planId,
      planName: plan.name,
      durationDays: Number(plan.durationDays || 30),
      amountInr: Number(plan.priceInr || 0),
      gateway: "PAYU",
      status: "PENDING",
      gatewayOrderId: txnid,
      gatewayRef: "",
      paymentUrl: actionUrl,
      payerUpiOrNote: "",
      reviewedByEmail: "",
      adminRemark: "",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp()
    });

    res.json({
      ok: true,
      orderId: orderRef.id,
      actionUrl,
      fields: {
        key,
        txnid,
        amount,
        productinfo,
        firstname,
        email,
        phone: "9999999999",
        surl: webhookUrl,
        furl: webhookUrl,
        udf1,
        udf2,
        hash
      }
    });
  } catch (err) {
    res.status(500).json({ error: err.message || "Could not initialize PayU checkout." });
  }
});

// PayU India Callback / Webhook (Server-verified SHA-512 reverse hash)
app.post("/api/webhooks/payu", async (req, res) => {
  try {
    const salt = (process.env.PAYU_MERCHANT_SALT || "").trim();
    const payload = req.body || {};
    if (!verifyPayuReverseHash(payload, salt)) {
      return res.status(400).send("Invalid PayU payment signature.");
    }
    const orderId = String(payload.udf1 || "").trim();
    const status = String(payload.status || "").toLowerCase();
    const mihpayid = String(payload.mihpayid || payload.txnid || "");

    if (isSafeDocId(orderId) && status === "success") {
      await activateSubscriptionForOrder(db, orderId, {
        gatewayRef: mihpayid,
        reviewedByEmail: "payu-webhook",
        adminRemark: `Auto-activated via PayU (${mihpayid})`
      });
      return res.redirect("/?payment=success");
    }
    if (isSafeDocId(orderId)) {
      await db.collection("payment_orders").doc(orderId).update({
        status: "REJECTED",
        gatewayRef: mihpayid,
        adminRemark: `PayU payment status: ${status}`,
        updatedAt: FieldValue.serverTimestamp()
      });
    }
    return res.redirect("/?payment=failed");
  } catch {
    return res.status(500).send("PayU webhook processing error.");
  }
});

// Future-ready Razorpay Webhook (HMAC-SHA256 verified with raw request body)
app.post("/api/webhooks/razorpay", async (req, res) => {
  const secret = (process.env.RAZORPAY_WEBHOOK_SECRET || "").trim();
  if (!secret) {
    return res.status(503).json({ error: "Razorpay webhook is disabled until configured." });
  }
  const sig = req.headers["x-razorpay-signature"];
  if (!verifyRazorpayWebhookSignature(req.rawBody, sig, secret)) {
    return res.status(400).json({ error: "Invalid Razorpay webhook signature." });
  }
  try {
    const event = req.body?.event;
    const entity = req.body?.payload?.payment?.entity || {};
    const orderId = String(entity?.notes?.orderId || "").trim();
    if ((event === "payment.captured" || event === "payment_link.paid") && isSafeDocId(orderId)) {
      await activateSubscriptionForOrder(db, orderId, {
        gatewayRef: String(entity.id || ""),
        reviewedByEmail: "razorpay-webhook",
        adminRemark: `Auto-activated via Razorpay (${entity.id || ""})`
      });
    }
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Razorpay webhook error." });
  }
});

// ================= SEPARATE ADMIN PORTAL API (/admin) =================

app.get("/api/admin/dashboard", requireAuth, requireAdmin, async (_req, res) => {
  try {
    const [usersSnap, groupsSnap, ordersSnap, plansSnap, billingSnap] = await Promise.all([
      db.collection("users").get(),
      db.collection("user_groups").orderBy("sortOrder").get(),
      db.collection("payment_orders").orderBy("createdAt", "desc").limit(100).get(),
      db.collection("subscription_plans").orderBy("sortOrder").get(),
      db.collection("app_config").doc("billing").get()
    ]);
    res.json({
      subscribers: usersSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      userGroups: groupsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      orders: ordersSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      plans: plansSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      billing: billingSnap.exists ? billingSnap.data() : {}
    });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to load admin dashboard." });
  }
});

app.post("/api/admin/subscribers/:uid", requireAuth, requireAdmin, async (req, res) => {
  try {
    const uid = String(req.params.uid || "").trim();
    if (!isSafeDocId(uid)) return res.status(400).json({ error: "Invalid user ID." });
    const b = req.body || {};
    const status = String(b.subscriptionStatus || "ACTIVE").toUpperCase();
    if (!["TRIAL", "ACTIVE", "EXPIRED", "SUSPENDED"].includes(status)) {
      return res.status(400).json({ error: "Invalid subscription status." });
    }
    const update = {
      subscriptionStatus: status,
      webAccessEnabled: Boolean(b.webAccessEnabled),
      mobileAccessEnabled: Boolean(b.mobileAccessEnabled),
      broadcastEnabled: Boolean(b.broadcastEnabled),
      reportsPollsEnabled: Boolean(b.reportsPollsEnabled),
      cloudSyncEnabled: Boolean(b.cloudSyncEnabled),
      maxSchedules: Math.max(1, Number(b.maxSchedules || 10)),
      maxBroadcastTargets: Math.max(1, Number(b.maxBroadcastTargets || 10)),
      adminNote: String(b.adminNote || "").slice(0, 300),
      updatedAt: FieldValue.serverTimestamp()
    };
    if (b.extendDays && Number(b.extendDays) > 0) {
      const snap = await db.collection("users").doc(uid).get();
      const base = Math.max(Date.now(), Number(snap.data()?.expiresAtEpochMs || 0));
      update.expiresAtEpochMs = base + Number(b.extendDays) * 86_400_000;
    }
    await db.collection("users").doc(uid).update(update);
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to update subscriber." });
  }
});

app.post("/api/admin/user-groups", requireAuth, requireAdmin, async (req, res) => {
  try {
    const b = req.body || {};
    const name = String(b.name || "").trim();
    if (!name || name.length > 80) return res.status(400).json({ error: "Group name is required." });
    const id =
      String(b.id || "")
        .trim()
        .toLowerCase()
        .replace(/[^a-z0-9_]+/g, "_") ||
      name.toLowerCase().replace(/[^a-z0-9]+/g, "_");
    const ref = db.collection("user_groups").doc(id);
    const existing = await ref.get();
    await ref.set(
      {
        name,
        description: String(b.description || "").trim().slice(0, 240),
        webPanelEnabled: Boolean(b.webPanelEnabled),
        mobileAppEnabled: b.mobileAppEnabled !== false,
        broadcastEnabled: b.broadcastEnabled !== false,
        reportsPollsEnabled: b.reportsPollsEnabled !== false,
        cloudSyncEnabled: b.cloudSyncEnabled !== false,
        maxSchedules: Math.max(1, Number(b.maxSchedules || 10)),
        maxBroadcastTargets: Math.max(1, Number(b.maxBroadcastTargets || 10)),
        sortOrder: Number(b.sortOrder || 10),
        createdAt: existing.exists ? existing.data().createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );
    res.json({ ok: true, id });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save user group." });
  }
});

app.delete("/api/admin/user-groups/:id", requireAuth, requireAdmin, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid group ID." });
    await db.collection("user_groups").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete user group." });
  }
});

app.post("/api/admin/user-groups/assign", requireAuth, requireAdmin, async (req, res) => {
  try {
    const userId = String(req.body?.userId || "").trim();
    const groupId = String(req.body?.groupId || "").trim();
    if (!isSafeDocId(userId) || !isSafeDocId(groupId)) {
      return res.status(400).json({ error: "Invalid user or group ID." });
    }
    const gSnap = await db.collection("user_groups").doc(groupId).get();
    if (!gSnap.exists) return res.status(404).json({ error: "User Group not found." });
    const g = gSnap.data();
    await db.collection("users").doc(userId).update({
      userGroupId: groupId,
      userGroupName: g.name,
      webAccessEnabled: Boolean(g.webPanelEnabled),
      mobileAccessEnabled: Boolean(g.mobileAppEnabled),
      broadcastEnabled: Boolean(g.broadcastEnabled),
      reportsPollsEnabled: Boolean(g.reportsPollsEnabled),
      cloudSyncEnabled: Boolean(g.cloudSyncEnabled),
      maxSchedules: Number(g.maxSchedules),
      maxBroadcastTargets: Number(g.maxBroadcastTargets),
      updatedAt: FieldValue.serverTimestamp()
    });
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to assign User Group." });
  }
});

app.post("/api/admin/user-groups/apply", requireAuth, requireAdmin, async (req, res) => {
  try {
    const groupId = String(req.body?.groupId || "").trim();
    if (!isSafeDocId(groupId)) return res.status(400).json({ error: "Invalid group ID." });
    const gSnap = await db.collection("user_groups").doc(groupId).get();
    if (!gSnap.exists) return res.status(404).json({ error: "User Group not found." });
    const g = gSnap.data();
    const members = await db.collection("users").where("userGroupId", "==", groupId).get();
    const batch = db.batch();
    for (const m of members.docs) {
      batch.update(m.ref, {
        userGroupName: g.name,
        webAccessEnabled: Boolean(g.webPanelEnabled),
        mobileAccessEnabled: Boolean(g.mobileAppEnabled),
        broadcastEnabled: Boolean(g.broadcastEnabled),
        reportsPollsEnabled: Boolean(g.reportsPollsEnabled),
        cloudSyncEnabled: Boolean(g.cloudSyncEnabled),
        maxSchedules: Number(g.maxSchedules),
        maxBroadcastTargets: Number(g.maxBroadcastTargets),
        updatedAt: FieldValue.serverTimestamp()
      });
    }
    await batch.commit();
    res.json({ ok: true, updatedCount: members.size });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to apply group options." });
  }
});

app.post("/api/admin/payments/:orderId/approve", requireAuth, requireAdmin, async (req, res) => {
  try {
    const orderId = String(req.params.orderId || "").trim();
    if (!isSafeDocId(orderId)) return res.status(400).json({ error: "Invalid order ID." });
    const remark = String(req.body?.remark || "Verified by Admin").slice(0, 200);
    const result = await activateSubscriptionForOrder(db, orderId, {
      reviewedByEmail: req.user.email || "admin",
      adminRemark: remark
    });
    res.json({ ok: true, ...result });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to approve payment." });
  }
});

app.post("/api/admin/payments/:orderId/reject", requireAuth, requireAdmin, async (req, res) => {
  try {
    const orderId = String(req.params.orderId || "").trim();
    if (!isSafeDocId(orderId)) return res.status(400).json({ error: "Invalid order ID." });
    const remark = String(req.body?.remark || "Rejected by Admin").slice(0, 200);
    await db.collection("payment_orders").doc(orderId).update({
      status: "REJECTED",
      reviewedByEmail: req.user.email || "admin",
      adminRemark: remark,
      updatedAt: FieldValue.serverTimestamp()
    });
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to reject payment." });
  }
});

app.post("/api/admin/plans", requireAuth, requireAdmin, async (req, res) => {
  try {
    const b = req.body || {};
    const name = String(b.name || "").trim();
    if (!name) return res.status(400).json({ error: "Plan name is required." });
    const id = String(b.id || name.toLowerCase().replace(/[^a-z0-9]+/g, "_"))
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9_-]+/g, "_");
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid plan ID." });
    const ref = db.collection("subscription_plans").doc(id);
    const prev = await ref.get();
    await ref.set(
      {
        name,
        tagline: String(b.tagline || "").slice(0, 160),
        priceInr: Math.max(0, Number(b.priceInr || 0)),
        durationDays: Math.max(1, Number(b.durationDays || 30)),
        webAccessEnabled: Boolean(b.webAccessEnabled),
        mobileAccessEnabled: b.mobileAccessEnabled !== false,
        maxSchedules: Math.max(1, Number(b.maxSchedules || 25)),
        maxBroadcastTargets: Math.max(1, Number(b.maxBroadcastTargets || 50)),
        featuresCsv: String(b.featuresCsv || "").slice(0, 500),
        active: b.active !== false,
        sortOrder: Number(b.sortOrder || 10),
        createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );
    res.json({ ok: true, id });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save plan." });
  }
});

app.post("/api/admin/billing-config", requireAuth, requireAdmin, async (req, res) => {
  try {
    const b = req.body || {};
    const ref = db.collection("app_config").doc("billing");
    const prev = await ref.get();
    await ref.set(
      {
        merchantName: String(b.merchantName || "ZERONE Tech").slice(0, 80),
        upiVpa: String(b.upiVpa || "").trim().slice(0, 100),
        upiEnabled: Boolean(b.upiEnabled),
        payuEnabled: Boolean(b.payuEnabled),
        payuTestMode: Boolean(b.payuTestMode),
        razorpayEnabled: Boolean(b.razorpayEnabled),
        supportEmail: String(b.supportEmail || BOOTSTRAPPED_ADMIN_EMAIL).trim().slice(0, 100),
        trialDays: Math.max(1, Number(b.trialDays || 7)),
        createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save billing settings." });
  }
});

// ================= 24/7 CLOUD SCHEDULER CRON ENDPOINT =================

app.post("/api/cron/run-schedules", async (req, res) => {
  const expectedSecret = (process.env.CRON_SECRET || "").trim();
  const providedSecret = String(req.headers["x-cron-secret"] || "");
  if (!expectedSecret || !timingSafeStringEqual(expectedSecret, providedSecret)) {
    return res.status(401).json({ error: "Unauthorized cron trigger." });
  }
  try {
    const stats = await runDueCloudSchedules(db, SCHEDULE_TIMEZONE);
    res.json({ ok: true, ...stats });
  } catch (err) {
    res.status(500).json({ error: err.message || "Cron execution failed." });
  }
});

// ================= STATIC PUBLIC PORTALS =================

app.get("/admin", (_req, res) => {
  res.sendFile(path.join(PUBLIC_DIR, "admin.html"));
});

app.use(express.static(PUBLIC_DIR));

app.get("*", (_req, res) => {
  res.sendFile(path.join(PUBLIC_DIR, "index.html"));
});

app.listen(PORT, () => {
  console.log(`TeleSchedule Cloud running on port ${PORT} (DB: ${DATABASE_ID})`);
});
