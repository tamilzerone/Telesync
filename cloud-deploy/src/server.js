import crypto from "node:crypto";
import path from "node:path";
import { fileURLToPath } from "node:url";
import express from "express";
import admin from "firebase-admin";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import QRCode from "qrcode";
import {
  detectTelegramChats,
  executeScheduleDelivery,
  expandTemplatePlaceholders,
  invalidateSchedulerCache,
  isSubscriptionActive,
  isValidBotToken,
  isValidChatId,
  isValidIsoDate,
  logCloudDelivery,
  runDueCloudSchedules,
  sendTelegramMessage,
  sendTelegramPoll,
  syncTelegramUpdates,
  verifyTelegramBot
} from "./telegramScheduler.js";
import {
  activateSubscriptionForOrder,
  buildPayuForwardHash,
  buildUpiDeepLink,
  timingSafeStringEqual,
  verifyPayuReverseHash,
  verifyRazorpayWebhookSignature
} from "./paymentHelpers.js";
import { createMonitorRouter } from "./monitor/routes.js";
import { runMonitorCronAcrossUsers } from "./monitor/engine.js";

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

const RASTER_DATA_URL_REGEX = /^data:image\/(png|jpeg|jpg|webp);base64,[A-Za-z0-9+/=]+$/;
const MAX_QR_DATA_URL_LENGTH = 450_000;

const firebaseApp = admin.apps.length
  ? admin.app()
  : admin.initializeApp({ projectId: PROJECT_ID });
const auth = admin.auth(firebaseApp);
const db = getFirestore(firebaseApp, DATABASE_ID);

const app = express();
app.set("trust proxy", 1);

// Security headers (COOP same-origin-allow-popups is required for Firebase Google Sign-In popups)
app.use((req, res, next) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
  res.setHeader("Cross-Origin-Opener-Policy", "same-origin-allow-popups");
  if (ALLOWED_ORIGIN && req.headers.origin === ALLOWED_ORIGIN) {
    res.setHeader("Access-Control-Allow-Origin", ALLOWED_ORIGIN);
    res.setHeader("Vary", "Origin");
    res.setHeader("Access-Control-Allow-Headers", "Authorization, Content-Type");
    res.setHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
  }
  if (req.method === "OPTIONS") return res.status(204).end();
  next();
});

// Capture raw body for Razorpay HMAC webhook verification; 1mb allows compressed raster QR image uploads
app.use(
  express.json({
    limit: "1mb",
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

function isValidRasterQrDataUrl(val) {
  if (!val) return true;
  return (
    typeof val === "string" &&
    val.length <= MAX_QR_DATA_URL_LENGTH &&
    RASTER_DATA_URL_REGEX.test(val)
  );
}

async function generateUpiQrPngDataUrl(upiUri) {
  if (!upiUri) return "";
  try {
    return await QRCode.toDataURL(upiUri, {
      width: 280,
      margin: 2,
      errorCorrectionLevel: "M",
      color: { dark: "#0f172a", light: "#ffffff" }
    });
  } catch {
    return "";
  }
}

function buildStaticMerchantUpiUri(upiVpa, merchantName) {
  const pa = String(upiVpa || "").trim();
  if (!pa) return "";
  const pn = encodeURIComponent(String(merchantName || "ZERONE Tech").trim().slice(0, 60));
  return `upi://pay?pa=${encodeURIComponent(pa)}&pn=${pn}&cu=INR`;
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

async function getUserBotConfig(uid) {
  const snap = await db
    .collection("users")
    .doc(uid)
    .collection("private_cloud_config")
    .doc("telegram")
    .get();
  const data = snap.exists ? snap.data() || {} : {};
  return {
    botToken: String(data.botToken || "").trim(),
    defaultChatId: String(data.defaultChatId || "").trim()
  };
}

function getBaseUrl(req) {
  const configured = (process.env.PUBLIC_BASE_URL || "").trim().replace(/\/$/, "");
  if (configured) return configured;
  return `${req.protocol}://${req.get("host")}`;
}

function csvEscape(v) {
  const s = String(v ?? "").replace(/"/g, '""');
  return `"${s}"`;
}

// Health check
app.get("/health", (_req, res) => {
  res.setHeader("Cache-Control", "no-store, max-age=0");
  res.json({
    ok: true,
    service: "teleschedule-cloud",
    version: "3.0-monitor-module",
    timezone: SCHEDULE_TIMEZONE
  });
});

// ================= MONITOR MODULE API (MikroTik + Cloud Dual-Source) =================
app.use("/api/monitor", createMonitorRouter({ db, requireAuth }));

// Public Firebase Web App config (public client identifiers only — never private keys)
app.get("/config.js", (_req, res) => {
  const publicConfig = {
    apiKey: (process.env.FIREBASE_WEB_API_KEY || "").trim(),
    authDomain: (process.env.FIREBASE_WEB_AUTH_DOMAIN || `${PROJECT_ID}.firebaseapp.com`).trim(),
    projectId: PROJECT_ID.trim(),
    appId: (process.env.FIREBASE_WEB_APP_ID || "").trim()
  };
  res.setHeader("Cache-Control", "no-store, max-age=0");
  res.type("application/javascript").send(
    `window.TELESCHEDULE_FIREBASE_CONFIG = ${JSON.stringify(publicConfig)};`
  );
});

// ================= CLIENT API (FULL APP PARITY + REALTIME SYNC) =================

app.get("/api/me", requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const subscription = await ensureUserDoc(req.user);
    const userRef = db.collection("users").doc(uid);

    const [
      plansSnap,
      billingSnap,
      ordersSnap,
      schedSnap,
      tgCfgSnap,
      groupsSnap,
      templatesSnap,
      holidaysSnap,
      teamSnap,
      logsSnap,
      reportsSnap,
      pollsSnap,
      acksSnap
    ] = await Promise.all([
      db.collection("subscription_plans").orderBy("sortOrder").get(),
      db.collection("app_config").doc("billing").get(),
      db.collection("payment_orders").where("userId", "==", uid).limit(25).get(),
      userRef.collection("cloud_schedules").orderBy("updatedAt", "desc").get(),
      userRef.collection("private_cloud_config").doc("telegram").get(),
      userRef.collection("cloud_groups").get(),
      userRef.collection("cloud_templates").get(),
      userRef.collection("cloud_holidays").get(),
      userRef.collection("cloud_team_members").get(),
      userRef.collection("cloud_logs").orderBy("timestampMs", "desc").limit(120).get(),
      userRef.collection("cloud_reports").orderBy("receivedAt", "desc").limit(120).get(),
      userRef.collection("cloud_polls").orderBy("updatedAt", "desc").limit(50).get(),
      userRef.collection("cloud_acks").orderBy("timestampMs", "desc").limit(120).get()
    ]);

    const tgData = tgCfgSnap.exists ? tgCfgSnap.data() || {} : {};
    const billing = billingSnap.exists
      ? billingSnap.data()
      : { merchantName: "ZERONE Tech", upiVpa: "", upiQrImageDataUrl: "", upiEnabled: true, payuEnabled: true, razorpayEnabled: false };

    const merchantUpiUri = buildStaticMerchantUpiUri(billing.upiVpa, billing.merchantName);
    const merchantUpiQrDataUrl = merchantUpiUri ? await generateUpiQrPngDataUrl(merchantUpiUri) : "";

    res.json({
      uid,
      email: req.user.email || "",
      isAdmin: req.isAdmin,
      timezone: SCHEDULE_TIMEZONE,
      subscription,
      plans: plansSnap.docs.map((d) => ({ id: d.id, ...d.data() })).filter((p) => p.active !== false),
      billing: {
        ...billing,
        merchantUpiUri,
        merchantUpiQrDataUrl
      },
      orders: ordersSnap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => (b.createdAt?._seconds || 0) - (a.createdAt?._seconds || 0)),
      schedules: schedSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      groups: groupsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      templates: templatesSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      holidays: holidaysSnap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => String(a.dateIso || "").localeCompare(String(b.dateIso || ""))),
      teamMembers: teamSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      logs: logsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      collectedReports: reportsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      pollRecords: pollsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      ackRecords: acksSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      telegramConfigured: Boolean(tgData?.botToken),
      defaultChatId: tgData?.defaultChatId || "",
      botUsername: tgData?.botUsername || "",
      botDisplayName: tgData?.botDisplayName || "",
      isSchedulerPaused: Boolean(tgData?.isSchedulerPaused)
    });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to load account." });
  }
});

// ---- Cloud Telegram Bot Setup ----

app.post("/api/me/telegram-config", requireAuth, async (req, res) => {
  try {
    const incomingToken = String(req.body?.botToken || "").trim();
    const defaultChatId = String(req.body?.defaultChatId || "").trim();
    const existing = await getUserBotConfig(req.user.uid);
    const botToken = incomingToken || existing.botToken;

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
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, message: "Cloud Telegram Bot settings saved & synced with Android app." });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save Telegram settings." });
  }
});

app.post("/api/bot/test", requireAuth, async (req, res) => {
  try {
    const cfg = await getUserBotConfig(req.user.uid);
    const botToken = String(req.body?.botToken || "").trim() || cfg.botToken;
    const chatId = String(req.body?.chatId || "").trim() || cfg.defaultChatId;
    if (!isValidBotToken(botToken)) {
      return res.status(400).json({ error: "Save or enter a valid Telegram Bot Token first." });
    }
    const bot = await verifyTelegramBot(botToken);
    let sentTest = false;
    if (chatId && isValidChatId(chatId)) {
      await sendTelegramMessage({
        botToken,
        chatId,
        text: `✅ TeleSchedule Cloud connected!\nBot: @${bot.username || bot.firstName}\nAccount: ${req.user.email || req.user.uid}`
      });
      await logCloudDelivery(db, req.user.uid, {
        scheduleTitle: "Bot Connection Test",
        chatId,
        messagePreview: `Verified @${bot.username || bot.firstName}`,
        status: "SENT",
        detail: "Test message sent from Web Panel"
      });
      sentTest = true;
    }
    res.json({ ok: true, bot, sentTest });
  } catch (err) {
    res.status(400).json({ error: err.message || "Bot verification failed." });
  }
});

app.post("/api/bot/verify", requireAuth, async (req, res) => {
  try {
    const cfg = await getUserBotConfig(req.user.uid);
    const botToken = String(req.body?.botToken || "").trim() || cfg.botToken;
    if (!isValidBotToken(botToken)) {
      return res.status(400).json({ error: "Save or enter a valid Telegram Bot Token first." });
    }
    const bot = await verifyTelegramBot(botToken);
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("private_cloud_config")
      .doc("telegram")
      .set(
        {
          botToken,
          botUsername: bot.username || "",
          botDisplayName: bot.firstName || "Telegram Bot",
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, bot });
  } catch (err) {
    res.status(400).json({ error: err.message || "Bot verification failed." });
  }
});

app.delete("/api/bot/config", requireAuth, async (req, res) => {
  try {
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("private_cloud_config")
      .doc("telegram")
      .set(
        {
          botToken: "",
          defaultChatId: "",
          botUsername: "",
          botDisplayName: "",
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, message: "Stored cloud bot credentials cleared." });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to clear credentials." });
  }
});

app.post("/api/scheduler/pause", requireAuth, async (req, res) => {
  try {
    const paused = Boolean(req.body?.paused);
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("private_cloud_config")
      .doc("telegram")
      .set(
        {
          isSchedulerPaused: paused,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, isSchedulerPaused: paused });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to update scheduler pause state." });
  }
});

app.post("/api/bot/detect-chats", requireAuth, async (req, res) => {
  try {
    const cfg = await getUserBotConfig(req.user.uid);
    const botToken = String(req.body?.botToken || "").trim() || cfg.botToken;
    if (!isValidBotToken(botToken)) {
      return res.status(400).json({ error: "Save or enter a valid Telegram Bot Token first." });
    }
    const chats = await detectTelegramChats(botToken);
    res.json({ ok: true, chats });
  } catch (err) {
    res.status(400).json({ error: err.message || "Failed to detect recent Telegram chats." });
  }
});

// ---- JSON Backup & Restore (Never includes Bot Token) ----

app.get("/api/backup/export", requireAuth, async (req, res) => {
  try {
    const userRef = db.collection("users").doc(req.user.uid);
    const [schedSnap, grpSnap, tplSnap, holSnap, teamSnap] = await Promise.all([
      userRef.collection("cloud_schedules").get(),
      userRef.collection("cloud_groups").get(),
      userRef.collection("cloud_templates").get(),
      userRef.collection("cloud_holidays").get(),
      userRef.collection("cloud_team_members").get()
    ]);
    const payload = {
      app: "TeleSchedule Cloud",
      schemaVersion: 2,
      exportedAtIso: new Date().toISOString(),
      note: "Bot token is intentionally excluded for security.",
      schedules: schedSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      groups: grpSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      templates: tplSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      holidays: holSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      teamMembers: teamSnap.docs.map((d) => ({ id: d.id, ...d.data() }))
    };
    res.setHeader("Content-Type", "application/json; charset=utf-8");
    res.setHeader("Content-Disposition", 'attachment; filename="teleschedule_backup.json"');
    res.send(JSON.stringify(payload, null, 2));
  } catch (err) {
    res.status(500).json({ error: err.message || "Backup export failed." });
  }
});

app.post("/api/backup/import", requireAuth, async (req, res) => {
  try {
    const data = req.body || {};
    const uid = req.user.uid;
    const userRef = db.collection("users").doc(uid);
    let counts = { schedules: 0, groups: 0, templates: 0, holidays: 0, teamMembers: 0 };

    if (Array.isArray(data.groups)) {
      for (const g of data.groups.slice(0, 100)) {
        const name = String(g?.name || "").trim().slice(0, 100);
        const chatId = String(g?.chatId || "").trim();
        if (!name || !isValidChatId(chatId)) continue;
        const id = isSafeDocId(g?.id) ? g.id : `grp_${Date.now()}_${counts.groups}`;
        await userRef.collection("cloud_groups").doc(id).set({
          userId: uid,
          name,
          chatId,
          targetType: String(g?.targetType || "GROUP").toUpperCase() === "INDIVIDUAL" ? "INDIVIDUAL" : "GROUP",
          topicId: Math.max(0, Number(g?.topicId || 0)),
          topicName: String(g?.topicName || "").slice(0, 80),
          updatedAt: FieldValue.serverTimestamp()
        }, { merge: true });
        counts.groups++;
      }
    }
    if (Array.isArray(data.templates)) {
      for (const t of data.templates.slice(0, 100)) {
        const name = String(t?.name || "").trim().slice(0, 100);
        const body = String(t?.body || "").trim().slice(0, 4096);
        if (!name || !body) continue;
        const id = isSafeDocId(t?.id) ? t.id : `tpl_${Date.now()}_${counts.templates}`;
        await userRef.collection("cloud_templates").doc(id).set({
          userId: uid,
          name,
          category: String(t?.category || "General").slice(0, 48),
          body,
          parseMode: String(t?.parseMode || "NONE"),
          updatedAt: FieldValue.serverTimestamp()
        }, { merge: true });
        counts.templates++;
      }
    }
    if (Array.isArray(data.holidays)) {
      for (const h of data.holidays.slice(0, 100)) {
        const dateIso = String(h?.dateIso || "").trim();
        const label = String(h?.label || "").trim().slice(0, 100);
        if (!isValidIsoDate(dateIso) || !label) continue;
        await userRef.collection("cloud_holidays").doc(`hol_${dateIso.replace(/-/g, "_")}`).set({
          userId: uid,
          dateIso,
          label,
          updatedAt: FieldValue.serverTimestamp()
        }, { merge: true });
        counts.holidays++;
      }
    }
    if (Array.isArray(data.teamMembers)) {
      for (const m of data.teamMembers.slice(0, 100)) {
        const name = String(m?.name || "").trim().slice(0, 100);
        const telegramUserId = String(m?.telegramUserId || "").trim().slice(0, 64);
        if (!name || !telegramUserId) continue;
        const id = isSafeDocId(m?.id) ? m.id : `mem_${Date.now()}_${counts.teamMembers}`;
        await userRef.collection("cloud_team_members").doc(id).set({
          userId: uid,
          name,
          telegramUserId,
          username: String(m?.username || "").replace(/^@/, "").slice(0, 64),
          department: String(m?.department || "").slice(0, 64),
          isActive: m?.isActive !== false,
          updatedAt: FieldValue.serverTimestamp()
        }, { merge: true });
        counts.teamMembers++;
      }
    }
    if (Array.isArray(data.schedules)) {
      for (const s of data.schedules.slice(0, 100)) {
        const title = String(s?.title || "").trim().slice(0, 140);
        const message = String(s?.message || "").trim().slice(0, 3800);
        if (!title || !message) continue;
        const localId = Number(s?.localId || Math.floor(Date.now() / 1000) + counts.schedules);
        const id = isSafeDocId(s?.id) ? s.id : `sch_${localId}`;
        await userRef.collection("cloud_schedules").doc(id).set({
          userId: uid,
          localId,
          title,
          message,
          scheduleType: String(s?.scheduleType || "REMINDER").toUpperCase(),
          label: String(s?.label || "").slice(0, 48),
          scheduleDateIso: isValidIsoDate(s?.scheduleDateIso) ? s.scheduleDateIso : "",
          chatIdOverride: isValidChatId(s?.chatIdOverride) ? s.chatIdOverride : "",
          messageThreadId: Number(s?.messageThreadId || 0) || null,
          intervalValue: Math.max(1, Number(s?.intervalValue || 1)),
          intervalUnit: String(s?.intervalUnit || "DAYS").toUpperCase(),
          startHour: Math.min(23, Math.max(0, Number(s?.startHour ?? 9))),
          startMinute: Math.min(59, Math.max(0, Number(s?.startMinute ?? 0))),
          activeDaysCsv: String(s?.activeDaysCsv || "1,2,3,4,5"),
          parseMode: String(s?.parseMode || "NONE"),
          silentNotification: Boolean(s?.silentNotification),
          autoPin: Boolean(s?.autoPin),
          deletePreviousMessage: Boolean(s?.deletePreviousMessage),
          actionButtonsSerialized: String(s?.actionButtonsSerialized || "").slice(0, 500),
          pollOptionsSerialized: String(s?.pollOptionsSerialized || "").slice(0, 1000),
          pollIsAnonymous: s?.pollIsAnonymous !== false,
          pollAllowsMultipleAnswers: Boolean(s?.pollAllowsMultipleAnswers),
          autoNudgeEnabled: Boolean(s?.autoNudgeEnabled),
          nudgeDelayMinutes: Math.max(15, Number(s?.nudgeDelayMinutes || 60)),
          nudgeMessage: String(s?.nudgeMessage || "").slice(0, 500),
          managerSummaryChatId: String(s?.managerSummaryChatId || "").slice(0, 64),
          enabled: s?.enabled !== false,
          updatedAt: FieldValue.serverTimestamp()
        }, { merge: true });
        counts.schedules++;
      }
    }
    invalidateSchedulerCache(uid);
    res.json({ ok: true, imported: counts });
  } catch (err) {
    res.status(500).json({ error: err.message || "Backup import failed." });
  }
});

// ---- Cloud Schedules (Unified doc ID `sch_<localId>` for exact Android Sync) ----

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
    const scheduleType = String(req.body?.scheduleType || "REMINDER").toUpperCase();
    const label = String(req.body?.label || "").trim().slice(0, 48);
    const scheduleDateIso = String(req.body?.scheduleDateIso || "").trim();
    const chatIdOverride = String(req.body?.chatIdOverride || "").trim();
    const startHour = Number(req.body?.startHour ?? 9);
    const startMinute = Number(req.body?.startMinute ?? 0);
    const intervalValue = Math.max(1, Number(req.body?.intervalValue ?? 1));
    const intervalUnit = String(req.body?.intervalUnit || "DAYS").toUpperCase();
    const activeDaysCsv = String(req.body?.activeDaysCsv || "1,2,3,4,5").trim();
    const parseModeRaw = String(req.body?.parseMode || "NONE").trim();
    const parseMode = ["NONE", "HTML", "MARKDOWN_V2", "Markdown", "MarkdownV2"].includes(parseModeRaw)
      ? parseModeRaw
      : "NONE";
    const pollOptionsSerialized = String(req.body?.pollOptionsSerialized || "").trim().slice(0, 1000);
    const enabled = req.body?.enabled !== false;

    if (!title || title.length > 140) return res.status(400).json({ error: "Title is required (max 140 chars)." });
    if (!message || message.length > 3800) return res.status(400).json({ error: "Message is required (max 3800 chars)." });
    if (chatIdOverride && !isValidChatId(chatIdOverride)) return res.status(400).json({ error: "Invalid Chat ID." });
    if (scheduleDateIso && !isValidIsoDate(scheduleDateIso)) return res.status(400).json({ error: "Invalid Calendar Date (use YYYY-MM-DD)." });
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

    const messageThreadIdRaw = Number(req.body?.messageThreadId || 0);
    const messageThreadId = Number.isInteger(messageThreadIdRaw) && messageThreadIdRaw > 0 ? messageThreadIdRaw : null;
    const managerSummaryChatId = String(req.body?.managerSummaryChatId || "").trim();
    if (managerSummaryChatId && !isValidChatId(managerSummaryChatId)) {
      return res.status(400).json({ error: "Invalid Manager Summary Chat ID." });
    }
    const extraChatTargets = Array.isArray(req.body?.extraChatTargets)
      ? req.body.extraChatTargets
          .map((t) => ({
            chatId: String(t?.chatId || "").trim(),
            topicId: Math.max(0, Number(t?.topicId || 0)) || null,
            name: String(t?.name || "").slice(0, 80)
          }))
          .filter((t) => isValidChatId(t.chatId))
          .slice(0, 25)
      : [];

    const localId = Number(req.body?.localId || Math.floor(Date.now() / 1000));
    // Unified `sch_<localId>` ID format matches Android app's SubscriptionRepository.upsertCloudSchedule
    const docId = existingId || `sch_${localId}`;
    const docRef = col.doc(docId);
    const prev = await docRef.get();

    await docRef.set(
      {
        userId: req.user.uid,
        localId,
        title,
        message,
        scheduleType,
        label,
        scheduleDateIso,
        chatIdOverride,
        messageThreadId,
        extraChatTargets,
        intervalValue,
        intervalUnit,
        startHour,
        startMinute,
        activeDaysCsv,
        parseMode,
        silentNotification: Boolean(req.body?.silentNotification),
        autoPin: Boolean(req.body?.autoPin),
        deletePreviousMessage: Boolean(req.body?.deletePreviousMessage),
        skipNextRun: Boolean(req.body?.skipNextRun),
        autoNudgeEnabled: Boolean(req.body?.autoNudgeEnabled),
        nudgeDelayMinutes: Math.max(15, Number(req.body?.nudgeDelayMinutes || 60)),
        nudgeMessage: String(req.body?.nudgeMessage || "").slice(0, 500),
        managerSummaryChatId,
        actionButtonsSerialized: String(req.body?.actionButtonsSerialized || "").slice(0, 500),
        pollOptionsSerialized,
        pollIsAnonymous: req.body?.pollIsAnonymous !== false,
        pollAllowsMultipleAnswers: Boolean(req.body?.pollAllowsMultipleAnswers),
        enabled,
        createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, id: docId });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save schedule." });
  }
});

app.post("/api/schedules/:id/skip-next", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid schedule ID." });
    const ref = db.collection("users").doc(req.user.uid).collection("cloud_schedules").doc(id);
    const snap = await ref.get();
    if (!snap.exists) return res.status(404).json({ error: "Schedule not found." });
    const nextSkip = !Boolean(snap.data().skipNextRun);
    await ref.update({ skipNextRun: nextSkip, updatedAt: FieldValue.serverTimestamp() });
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, skipNextRun: nextSkip });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to toggle skip next run." });
  }
});

app.post("/api/schedules/:id/toggle", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid schedule ID." });
    const ref = db.collection("users").doc(req.user.uid).collection("cloud_schedules").doc(id);
    const snap = await ref.get();
    if (!snap.exists) return res.status(404).json({ error: "Schedule not found." });
    const nextEnabled =
      typeof req.body?.enabled === "boolean" ? req.body.enabled : !Boolean(snap.data().enabled);
    await ref.update({
      enabled: nextEnabled,
      updatedAt: FieldValue.serverTimestamp()
    });
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, enabled: nextEnabled });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to toggle schedule." });
  }
});

app.post("/api/schedules/:id/send-now", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid schedule ID." });
    const ref = db.collection("users").doc(req.user.uid).collection("cloud_schedules").doc(id);
    const snap = await ref.get();
    if (!snap.exists) return res.status(404).json({ error: "Schedule not found." });
    const sched = snap.data();
    const cfg = await getUserBotConfig(req.user.uid);
    if (!isValidBotToken(cfg.botToken)) {
      return res.status(400).json({ error: "Save your Cloud Telegram Bot Token first." });
    }
    const targetChatId = String(sched.chatIdOverride || cfg.defaultChatId || "").trim();
    if (!isValidChatId(targetChatId)) {
      return res.status(400).json({ error: "No valid target Chat ID set on this schedule or default config." });
    }
    await executeScheduleDelivery({
      botToken: cfg.botToken,
      schedule: sched,
      targetChatId,
      timezone: SCHEDULE_TIMEZONE
    });
    await ref.update({
      lastCloudRunStatus: "SENT (Manual)",
      lastCloudRunAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp()
    });
    await logCloudDelivery(db, req.user.uid, {
      scheduleTitle: sched.title || "Schedule",
      chatId: targetChatId,
      messagePreview: sched.message || "",
      status: "SENT",
      detail: "Sent immediately from Web Panel"
    });
    res.json({ ok: true, message: `Delivered "${sched.title}" to ${targetChatId}.` });
  } catch (err) {
    res.status(400).json({ error: err.message || "Failed to send schedule." });
  }
});

app.delete("/api/schedules/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid schedule ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_schedules").doc(id).delete();
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete schedule." });
  }
});

// ---- Broadcast (Multi-Group / Multi-User with Templates, Action Buttons, Parse Mode) ----

app.post("/api/broadcast", requireAuth, async (req, res) => {
  try {
    const sub = await ensureUserDoc(req.user);
    if (!req.isAdmin) {
      if (!isSubscriptionActive(sub, Date.now()) || !sub.webAccessEnabled || sub.broadcastEnabled === false) {
        return res.status(403).json({ error: "Broadcast feature is disabled for your plan or User Group." });
      }
    }
    const richTargets = Array.isArray(req.body?.targets)
      ? req.body.targets
          .map((t) => ({
            name: String(t?.name || t?.chatId || "").slice(0, 80),
            chatId: String(t?.chatId || "").trim(),
            topicId: Math.max(0, Number(t?.topicId || 0)) || null
          }))
          .filter((t) => isValidChatId(t.chatId))
      : [];
    const fallbackTargets = (Array.isArray(req.body?.chatIds) ? req.body.chatIds : [])
      .map((c) => String(c).trim())
      .filter(isValidChatId)
      .map((chatId) => ({ name: chatId, chatId, topicId: null }));

    const targetMap = new Map();
    for (const t of [...richTargets, ...fallbackTargets]) {
      const key = `${t.chatId}#${t.topicId || 0}`;
      if (!targetMap.has(key)) targetMap.set(key, t);
    }
    const targets = Array.from(targetMap.values());
    const label = String(req.body?.label || "").trim().slice(0, 48);
    const title = String(req.body?.title || "").trim().slice(0, 120);
    const rawMessage = String(req.body?.message || "").trim();
    const parseMode = String(req.body?.parseMode || "NONE");
    const actionButtonsSerialized = String(req.body?.actionButtonsSerialized || "");
    const silentNotification = Boolean(req.body?.silentNotification);
    const autoPin = Boolean(req.body?.autoPin);

    if (targets.length === 0) return res.status(400).json({ error: "Select or enter at least one valid Telegram Chat ID." });
    if (!rawMessage) return res.status(400).json({ error: "Broadcast message cannot be empty." });
    if (!req.isAdmin && targets.length > Number(sub.maxBroadcastTargets || 5)) {
      return res.status(403).json({ error: `Max broadcast targets (${sub.maxBroadcastTargets}) exceeded.` });
    }
    const cfg = await getUserBotConfig(req.user.uid);
    if (!isValidBotToken(cfg.botToken)) {
      return res.status(400).json({ error: "Save your Cloud Telegram Bot Token first." });
    }

    const expanded = expandTemplatePlaceholders(rawMessage, {
      scheduleTitle: title || label || "Broadcast",
      timezone: SCHEDULE_TIMEZONE
    });
    const prefix = [label ? `[${label}]` : "", title].filter(Boolean).join(" ");
    const finalMessage = prefix ? `${prefix}\n\n${expanded}` : expanded;

    let sent = 0;
    const errors = [];
    const results = [];
    for (const target of targets) {
      try {
        await sendTelegramMessage({
          botToken: cfg.botToken,
          chatId: target.chatId,
          text: finalMessage,
          parseMode,
          silentNotification,
          actionButtonsSerialized,
          autoPin,
          messageThreadId: target.topicId,
          scheduleKey: "broadcast"
        });
        await logCloudDelivery(db, req.user.uid, {
          scheduleTitle: title || (label ? `Broadcast (${label})` : "Multi-Group Broadcast"),
          chatId: target.chatId,
          messagePreview: finalMessage,
          status: "SENT",
          detail: target.topicId ? `Sent to topic #${target.topicId} via Broadcast` : "Sent via Cloud Broadcast"
        });
        results.push({ name: target.name, chatId: target.chatId, topicId: target.topicId, ok: true });
        sent++;
      } catch (e) {
        errors.push(`${target.name}: ${e.message}`);
        results.push({ name: target.name, chatId: target.chatId, topicId: target.topicId, ok: false, error: e.message });
        await logCloudDelivery(db, req.user.uid, {
          scheduleTitle: title || (label ? `Broadcast (${label})` : "Multi-Group Broadcast"),
          chatId: target.chatId,
          messagePreview: finalMessage,
          status: "FAILED",
          detail: e.message || "Broadcast error"
        });
      }
    }
    res.json({ ok: true, sent, total: targets.length, errors, results });
  } catch (err) {
    res.status(500).json({ error: err.message || "Broadcast failed." });
  }
});

// ---- Saved Recipients / Groups Directory ----

app.post("/api/groups", requireAuth, async (req, res) => {
  try {
    const name = String(req.body?.name || "").trim().slice(0, 100);
    const chatId = String(req.body?.chatId || "").trim();
    const targetType = String(req.body?.targetType || "GROUP").toUpperCase() === "INDIVIDUAL" ? "INDIVIDUAL" : "GROUP";
    const topicId = Math.max(0, Number(req.body?.topicId || 0));
    const topicName = String(req.body?.topicName || "").trim().slice(0, 80);

    if (!name) return res.status(400).json({ error: "Recipient name is required." });
    if (!isValidChatId(chatId)) return res.status(400).json({ error: "Enter a valid Telegram Chat ID." });

    const id = isSafeDocId(req.body?.id) ? req.body.id : `grp_${Date.now()}`;
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_groups")
      .doc(id)
      .set(
        {
          userId: req.user.uid,
          name,
          chatId,
          targetType,
          topicId: Number.isInteger(topicId) ? topicId : 0,
          topicName,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    res.json({ ok: true, id });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save recipient." });
  }
});

app.delete("/api/groups/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid recipient ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_groups").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete recipient." });
  }
});

// ---- Advanced Message Templates ----

app.post("/api/templates", requireAuth, async (req, res) => {
  try {
    const name = String(req.body?.name || "").trim().slice(0, 100);
    const category = String(req.body?.category || "General").trim().slice(0, 48);
    const body = String(req.body?.body || "").trim().slice(0, 4096);
    const parseModeRaw = String(req.body?.parseMode || "NONE");
    const parseMode = ["NONE", "HTML", "MARKDOWN_V2", "Markdown", "MarkdownV2"].includes(parseModeRaw)
      ? parseModeRaw
      : "NONE";
    if (!name || !body) return res.status(400).json({ error: "Template name and message body are required." });

    const id = isSafeDocId(req.body?.id) ? req.body.id : `tpl_${Date.now()}`;
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_templates")
      .doc(id)
      .set(
        {
          userId: req.user.uid,
          name,
          category,
          body,
          parseMode,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    res.json({ ok: true, id });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save template." });
  }
});

app.delete("/api/templates/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid template ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_templates").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete template." });
  }
});

// ---- Company Holiday Calendar ----

app.post("/api/holidays", requireAuth, async (req, res) => {
  try {
    const dateIso = String(req.body?.dateIso || "").trim();
    const label = String(req.body?.label || "").trim().slice(0, 100);
    if (!isValidIsoDate(dateIso)) return res.status(400).json({ error: "Select a valid date (YYYY-MM-DD)." });
    if (!label) return res.status(400).json({ error: "Holiday name is required." });

    const id = `hol_${dateIso.replace(/-/g, "_")}`;
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_holidays")
      .doc(id)
      .set(
        {
          userId: req.user.uid,
          dateIso,
          label,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true, id });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save holiday." });
  }
});

app.delete("/api/holidays/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid holiday ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_holidays").doc(id).delete();
    invalidateSchedulerCache(req.user.uid);
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete holiday." });
  }
});

// ---- Team Roster, Quick Polls, Nudges & Manager Summary ----

app.post("/api/team-members", requireAuth, async (req, res) => {
  try {
    const name = String(req.body?.name || "").trim().slice(0, 100);
    const telegramUserId = String(req.body?.telegramUserId || "").trim().slice(0, 64);
    const username = String(req.body?.username || "").replace(/^@/, "").trim().slice(0, 64);
    const department = String(req.body?.department || "").trim().slice(0, 64);
    const isActive = req.body?.isActive !== false;
    if (!name || !telegramUserId) {
      return res.status(400).json({ error: "Member name and Telegram User ID are required." });
    }
    const id = isSafeDocId(req.body?.id) ? req.body.id : `mem_${Date.now()}`;
    await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_team_members")
      .doc(id)
      .set(
        {
          userId: req.user.uid,
          name,
          telegramUserId,
          username,
          department,
          isActive,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
    res.json({ ok: true, id });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to save team member." });
  }
});

app.delete("/api/team-members/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid member ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_team_members").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete team member." });
  }
});

app.post("/api/team-members/import-individuals", requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const userRef = db.collection("users").doc(uid);
    const [grpSnap, teamSnap] = await Promise.all([
      userRef.collection("cloud_groups").get(),
      userRef.collection("cloud_team_members").get()
    ]);
    const existingIds = new Set(teamSnap.docs.map((d) => String(d.data()?.telegramUserId || "").trim()));
    let added = 0;
    for (const doc of grpSnap.docs) {
      const g = doc.data();
      const cid = String(g.chatId || "").trim();
      const isIndiv = g.targetType === "INDIVIDUAL" || /^[0-9]{5,20}$/.test(cid);
      if (!isIndiv || existingIds.has(cid)) continue;
      await userRef.collection("cloud_team_members").doc(`mem_${cid}`).set({
        userId: uid,
        name: String(g.name || `User ${cid}`).slice(0, 100),
        telegramUserId: cid,
        username: "",
        department: "Imported",
        isActive: true,
        updatedAt: FieldValue.serverTimestamp()
      }, { merge: true });
      existingIds.add(cid);
      added++;
    }
    res.json({ ok: true, added });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to import individuals." });
  }
});

app.post("/api/polls/send", requireAuth, async (req, res) => {
  try {
    const sub = await ensureUserDoc(req.user);
    if (!req.isAdmin && (!isSubscriptionActive(sub, Date.now()) || sub.reportsPollsEnabled === false)) {
      return res.status(403).json({ error: "Polls & Reports feature is disabled for your User Group." });
    }
    const cfg = await getUserBotConfig(req.user.uid);
    if (!isValidBotToken(cfg.botToken)) return res.status(400).json({ error: "Save your Bot Token first." });
    const chatId = String(req.body?.chatId || cfg.defaultChatId || "").trim();
    const question = String(req.body?.question || "").trim();
    const options = Array.isArray(req.body?.options) ? req.body.options : [];
    const pollRes = await sendTelegramPoll({
      botToken: cfg.botToken,
      chatId,
      question,
      options,
      isAnonymous: req.body?.isAnonymous !== false,
      allowsMultipleAnswers: Boolean(req.body?.allowsMultipleAnswers),
      silentNotification: Boolean(req.body?.silentNotification),
      autoPin: Boolean(req.body?.autoPin)
    });
    if (pollRes.pollId) {
      await db.collection("users").doc(req.user.uid).collection("cloud_polls").doc(`poll_${pollRes.pollId}`).set({
        userId: req.user.uid,
        pollId: pollRes.pollId,
        chatId,
        question: question.slice(0, 300),
        totalVoterCount: 0,
        isClosed: false,
        options: (pollRes.options || []).map((t) => ({ text: t, voterCount: 0 })),
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      }, { merge: true });
    }
    await logCloudDelivery(db, req.user.uid, {
      scheduleTitle: "Quick Poll",
      chatId,
      messagePreview: question,
      status: "SENT",
      detail: `Poll sent (${options.length} options)`
    });
    res.json({ ok: true, pollId: pollRes.pollId, message: "Poll sent to Telegram!" });
  } catch (err) {
    res.status(400).json({ error: err.message || "Failed to send poll." });
  }
});

app.post("/api/ops/sync-updates", requireAuth, async (req, res) => {
  try {
    const cfg = await getUserBotConfig(req.user.uid);
    if (!isValidBotToken(cfg.botToken)) {
      return res.status(400).json({ error: "Save your Cloud Telegram Bot Token first." });
    }
    const result = await syncTelegramUpdates(db, req.user.uid, cfg.botToken);
    res.json({ ok: true, ...result });
  } catch (err) {
    res.status(400).json({ error: err.message || "Failed to sync Telegram replies & votes." });
  }
});

app.get("/api/reports/csv", requireAuth, async (req, res) => {
  try {
    const snap = await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_reports")
      .orderBy("receivedAt", "desc")
      .limit(500)
      .get();
    const header = "Timestamp,SenderName,Username,UserId,ChatTitle,ChatId,ReplyText";
    const rows = snap.docs.map((d) => {
      const r = d.data();
      const iso = r.receivedAt ? new Date(Number(r.receivedAt)).toISOString() : "";
      return [iso, r.senderName, r.senderUsername, r.senderUserId, r.chatTitle, r.chatId, r.text]
        .map(csvEscape)
        .join(",");
    });
    res.setHeader("Content-Type", "text/csv; charset=utf-8");
    res.setHeader("Content-Disposition", 'attachment; filename="teleschedule-team-reports.csv"');
    res.send([header, ...rows].join("\n"));
  } catch (err) {
    res.status(500).json({ error: err.message || "Reports CSV export failed." });
  }
});

app.delete("/api/reports", requireAuth, async (req, res) => {
  try {
    const snap = await db.collection("users").doc(req.user.uid).collection("cloud_reports").limit(300).get();
    const batch = db.batch();
    for (const d of snap.docs) batch.delete(d.ref);
    await batch.commit();
    res.json({ ok: true, deleted: snap.size });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to clear reports." });
  }
});

app.delete("/api/polls/:id", requireAuth, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid poll ID." });
    await db.collection("users").doc(req.user.uid).collection("cloud_polls").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete poll." });
  }
});

app.delete("/api/acks", requireAuth, async (req, res) => {
  try {
    const snap = await db.collection("users").doc(req.user.uid).collection("cloud_acks").limit(300).get();
    const batch = db.batch();
    for (const d of snap.docs) batch.delete(d.ref);
    await batch.commit();
    res.json({ ok: true, deleted: snap.size });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to clear acknowledgements." });
  }
});

app.post("/api/ops/nudge", requireAuth, async (req, res) => {
  try {
    const sub = await ensureUserDoc(req.user);
    if (!req.isAdmin && (!isSubscriptionActive(sub, Date.now()) || sub.reportsPollsEnabled === false)) {
      return res.status(403).json({ error: "Polls & Reports feature is disabled for your User Group." });
    }
    const cfg = await getUserBotConfig(req.user.uid);
    if (!isValidBotToken(cfg.botToken)) return res.status(400).json({ error: "Save your Bot Token first." });
    const memberIds = Array.isArray(req.body?.memberChatIds) ? req.body.memberChatIds : [];
    const note = String(req.body?.message || "Hi! Gentle reminder to submit your daily status update.").trim();
    const validTargets = memberIds.map((c) => String(c).trim()).filter(isValidChatId);
    if (!validTargets.length) return res.status(400).json({ error: "Select at least one team member to nudge." });

    let sent = 0;
    const errors = [];
    for (const target of validTargets) {
      try {
        await sendTelegramMessage({ botToken: cfg.botToken, chatId: target, text: note });
        await logCloudDelivery(db, req.user.uid, {
          scheduleTitle: "Private Nudge",
          chatId: target,
          messagePreview: note,
          status: "SENT",
          detail: "Private reminder sent"
        });
        sent++;
      } catch (e) {
        errors.push(`${target}: ${e.message}`);
      }
    }
    res.json({ ok: true, sent, total: validTargets.length, errors });
  } catch (err) {
    res.status(500).json({ error: err.message || "Nudge failed." });
  }
});

app.post("/api/ops/summary", requireAuth, async (req, res) => {
  try {
    const cfg = await getUserBotConfig(req.user.uid);
    if (!isValidBotToken(cfg.botToken)) return res.status(400).json({ error: "Save your Bot Token first." });
    const managerChatId = String(req.body?.chatId || cfg.defaultChatId || "").trim();
    const summaryText = String(req.body?.summaryText || "").trim();
    if (!isValidChatId(managerChatId)) return res.status(400).json({ error: "Enter a valid Manager/Group Chat ID." });
    if (!summaryText) return res.status(400).json({ error: "Summary text cannot be empty." });

    await sendTelegramMessage({ botToken: cfg.botToken, chatId: managerChatId, text: summaryText });
    await logCloudDelivery(db, req.user.uid, {
      scheduleTitle: "Manager Summary",
      chatId: managerChatId,
      messagePreview: summaryText,
      status: "SENT",
      detail: "Summary report sent"
    });
    res.json({ ok: true, message: "Manager summary sent!" });
  } catch (err) {
    res.status(400).json({ error: err.message || "Failed to send summary." });
  }
});

// ---- Delivery Reports & Logs ----

app.get("/api/logs/csv", requireAuth, async (req, res) => {
  try {
    const snap = await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_logs")
      .orderBy("timestampMs", "desc")
      .limit(500)
      .get();
    const header = "Timestamp,Schedule,ChatId,Status,Detail,MessagePreview";
    const rows = snap.docs.map((d) => {
      const l = d.data();
      const iso = l.timestampMs ? new Date(Number(l.timestampMs)).toISOString() : "";
      return [iso, l.scheduleTitle, l.chatId, l.status, l.detail, l.messagePreview]
        .map(csvEscape)
        .join(",");
    });
    res.setHeader("Content-Type", "text/csv; charset=utf-8");
    res.setHeader("Content-Disposition", "attachment; filename=\"teleschedule-delivery-report.csv\"");
    res.send([header, ...rows].join("\n"));
  } catch (err) {
    res.status(500).json({ error: err.message || "CSV export failed." });
  }
});

app.delete("/api/logs", requireAuth, async (req, res) => {
  try {
    const snap = await db
      .collection("users")
      .doc(req.user.uid)
      .collection("cloud_logs")
      .limit(300)
      .get();
    const batch = db.batch();
    for (const d of snap.docs) batch.delete(d.ref);
    await batch.commit();
    res.json({ ok: true, deleted: snap.size });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to clear logs." });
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
    if (!billing.upiEnabled || (!billing.upiVpa && !billing.upiQrImageDataUrl)) {
      return res.status(400).json({ error: "Merchant UPI ID / QR is not configured yet by Admin." });
    }

    const orderRef = db.collection("payment_orders").doc();
    const gatewayOrderId = `UPI_${Date.now()}_${orderRef.id.slice(0, 6).toUpperCase()}`;
    const upiLink = billing.upiVpa
      ? buildUpiDeepLink({
          upiVpa: billing.upiVpa,
          merchantName: billing.merchantName,
          amountInr: plan.priceInr,
          orderRef: gatewayOrderId,
          planName: plan.name
        })
      : "";
    const upiQrDataUrl = upiLink ? await generateUpiQrPngDataUrl(upiLink) : "";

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

    res.json({
      ok: true,
      orderId: orderRef.id,
      gatewayOrderId,
      upiVpa: billing.upiVpa || "",
      upiLink,
      upiQrDataUrl,
      uploadedQrImageDataUrl: billing.upiQrImageDataUrl || "",
      amountInr: plan.priceInr,
      planName: plan.name
    });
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
      const result = await activateSubscriptionForOrder(db, orderId, {
        gatewayRef: mihpayid,
        reviewedByEmail: "payu-webhook",
        adminRemark: `Auto-activated via PayU (${mihpayid})`
      });
      invalidateSchedulerCache(result.userId);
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

// Razorpay Webhook (HMAC-SHA256 verified with raw request body)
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
      const result = await activateSubscriptionForOrder(db, orderId, {
        gatewayRef: String(entity.id || ""),
        reviewedByEmail: "razorpay-webhook",
        adminRemark: `Auto-activated via Razorpay (${entity.id || ""})`
      });
      invalidateSchedulerCache(result.userId);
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
    const billing = billingSnap.exists ? billingSnap.data() : {};
    const merchantUpiUri = buildStaticMerchantUpiUri(billing.upiVpa, billing.merchantName);
    const merchantUpiQrDataUrl = merchantUpiUri ? await generateUpiQrPngDataUrl(merchantUpiUri) : "";
    res.json({
      subscribers: usersSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      userGroups: groupsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      orders: ordersSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      plans: plansSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      billing: {
        ...billing,
        merchantUpiUri,
        merchantUpiQrDataUrl
      }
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
    invalidateSchedulerCache(uid);
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to update subscriber." });
  }
});

// Assign a specific INR Plan directly to any user from the Admin Portal
app.post("/api/admin/subscribers/:uid/assign-plan", requireAuth, requireAdmin, async (req, res) => {
  try {
    const uid = String(req.params.uid || "").trim();
    const planId = String(req.body?.planId || "").trim();
    if (!isSafeDocId(uid) || !isSafeDocId(planId)) {
      return res.status(400).json({ error: "Invalid user ID or plan ID." });
    }
    const [userSnap, planSnap] = await Promise.all([
      db.collection("users").doc(uid).get(),
      db.collection("subscription_plans").doc(planId).get()
    ]);
    if (!userSnap.exists) return res.status(404).json({ error: "Subscriber not found." });
    if (!planSnap.exists) return res.status(404).json({ error: "INR Plan not found." });

    const plan = planSnap.data();
    const customDays = Number(req.body?.durationDays || plan.durationDays || 30);
    const durationDays = Math.max(1, Math.min(3650, Number.isFinite(customDays) ? customDays : 30));
    const currentExpiry = Number(userSnap.data()?.expiresAtEpochMs || 0);
    const baseMs = req.body?.stackValidity ? Math.max(Date.now(), currentExpiry) : Date.now();
    const expiresAtEpochMs = baseMs + durationDays * 86_400_000;
    const note = String(req.body?.adminNote || `Assigned ₹${plan.priceInr} ${plan.name} by ${req.user.email || "Admin"}`).slice(0, 300);

    await db.collection("users").doc(uid).update({
      planId,
      planName: String(plan.name || planId),
      subscriptionStatus: "ACTIVE",
      webAccessEnabled: Boolean(plan.webAccessEnabled),
      mobileAccessEnabled: plan.mobileAccessEnabled !== false,
      maxSchedules: Math.max(1, Number(plan.maxSchedules || 25)),
      maxBroadcastTargets: Math.max(1, Number(plan.maxBroadcastTargets || 50)),
      expiresAtEpochMs,
      lastPaymentGateway: "ADMIN_GRANT",
      lastPaymentRef: `ADMIN_${planId}_${Date.now()}`,
      adminNote: note,
      updatedAt: FieldValue.serverTimestamp()
    });
    invalidateSchedulerCache(uid);
    res.json({
      ok: true,
      planName: plan.name,
      priceInr: plan.priceInr,
      durationDays,
      expiresAtEpochMs
    });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to assign INR plan." });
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
    invalidateSchedulerCache(userId);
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
    invalidateSchedulerCache();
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
    invalidateSchedulerCache(result.userId);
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

app.delete("/api/admin/plans/:id", requireAuth, requireAdmin, async (req, res) => {
  try {
    const id = String(req.params.id || "").trim();
    if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid plan ID." });
    await db.collection("subscription_plans").doc(id).delete();
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ error: err.message || "Failed to delete plan." });
  }
});

app.post("/api/admin/billing-config", requireAuth, requireAdmin, async (req, res) => {
  try {
    const b = req.body || {};
    const ref = db.collection("app_config").doc("billing");
    const prev = await ref.get();
    const prevData = prev.exists ? prev.data() : {};

    let upiQrImageDataUrl = prevData.upiQrImageDataUrl || "";
    if (Object.prototype.hasOwnProperty.call(b, "upiQrImageDataUrl")) {
      const candidate = String(b.upiQrImageDataUrl || "").trim();
      if (!isValidRasterQrDataUrl(candidate)) {
        return res.status(400).json({
          error: "Invalid QR image format. Upload a PNG, JPG, or WebP picture under 320 KB."
        });
      }
      upiQrImageDataUrl = candidate;
    }

    const merchantName = String(b.merchantName || "ZERONE Tech").slice(0, 80);
    const upiVpa = String(b.upiVpa || "").trim().slice(0, 100);

    await ref.set(
      {
        merchantName,
        upiVpa,
        upiQrImageDataUrl,
        upiEnabled: Boolean(b.upiEnabled),
        payuEnabled: Boolean(b.payuEnabled),
        payuTestMode: Boolean(b.payuTestMode),
        razorpayEnabled: Boolean(b.razorpayEnabled),
        supportEmail: String(b.supportEmail || BOOTSTRAPPED_ADMIN_EMAIL).trim().slice(0, 100),
        trialDays: Math.max(1, Number(b.trialDays || 7)),
        createdAt: prev.exists ? prevData.createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );

    const merchantUpiUri = buildStaticMerchantUpiUri(upiVpa, merchantName);
    const merchantUpiQrDataUrl = merchantUpiUri ? await generateUpiQrPngDataUrl(merchantUpiUri) : "";
    res.json({ ok: true, merchantUpiQrDataUrl, upiQrImageDataUrl });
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

// Monitor cron runner: Cloud Scheduler calls every 1 min; supports optional 2-pass 30s cadence (`?passes=2`)
let isMonitorTickRunning = false;
app.post("/api/cron/run-monitor", async (req, res) => {
  const expectedSecret = (process.env.CRON_SECRET || "").trim();
  const providedSecret = String(req.headers["x-cron-secret"] || "");
  if (!expectedSecret || !timingSafeStringEqual(expectedSecret, providedSecret)) {
    return res.status(401).json({ error: "Unauthorized monitor cron trigger." });
  }
  if (isMonitorTickRunning) {
    return res.status(200).json({ ok: true, skipped: true, reason: "Previous monitor tick still running." });
  }
  isMonitorTickRunning = true;
  try {
    const pollSec = Math.max(10, Math.min(60, Number(process.env.MONITOR_POLL_INTERVAL_SECONDS || 30)));
    const passes = Math.min(2, Math.max(1, Number(req.query?.passes || (pollSec <= 30 ? 2 : 1))));
    const passResults = [];
    for (let i = 0; i < passes; i++) {
      const started = Date.now();
      const s = await runMonitorCronAcrossUsers(db, { nowMs: started, FieldValue });
      passResults.push({ pass: i + 1, ...s });
      if (i + 1 < passes) {
        const elapsed = Date.now() - started;
        const waitMs = Math.max(0, pollSec * 1000 - elapsed);
        if (waitMs > 0) await new Promise((r) => setTimeout(r, waitMs));
      }
    }
    res.json({ ok: true, passes: passResults.length, results: passResults });
  } catch (err) {
    res.status(500).json({ error: err.message || "Monitor cron execution failed." });
  } finally {
    isMonitorTickRunning = false;
  }
});

// ================= STATIC PUBLIC PORTALS =================

function setNoCacheHtml(res) {
  res.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, proxy-revalidate");
  res.setHeader("Pragma", "no-cache");
  res.setHeader("Expires", "0");
}

app.get("/admin", (_req, res) => {
  setNoCacheHtml(res);
  res.sendFile(path.join(PUBLIC_DIR, "admin.html"));
});

app.use(
  express.static(PUBLIC_DIR, {
    etag: false,
    setHeaders: (res) => setNoCacheHtml(res)
  })
);

app.get("*", (_req, res) => {
  setNoCacheHtml(res);
  res.sendFile(path.join(PUBLIC_DIR, "index.html"));
});

app.listen(PORT, () => {
  console.log(`TeleSchedule Cloud running on port ${PORT} (DB: ${DATABASE_ID})`);
  // Optional in-process fixed-interval worker (enable on always-on Cloud Run with --min-instances=1 --no-cpu-throttling)
  if (String(process.env.MONITOR_ENABLE_BG_WORKER || "").toLowerCase() === "true") {
    const intervalSec = Math.max(10, Number(process.env.MONITOR_POLL_INTERVAL_SECONDS || 30));
    console.log(`Monitor background worker enabled (interval: ${intervalSec}s)`);
    setInterval(async () => {
      if (isMonitorTickRunning) return;
      isMonitorTickRunning = true;
      try {
        await runMonitorCronAcrossUsers(db, { nowMs: Date.now(), FieldValue });
      } catch (err) {
        console.error("Monitor background tick error:", err.message);
      } finally {
        isMonitorTickRunning = false;
      }
    }, intervalSec * 1000).unref();
  }
});
