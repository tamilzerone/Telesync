import { FieldValue } from "firebase-admin/firestore";

const TELEGRAM_API_ORIGIN = "https://api.telegram.org";
const BOT_TOKEN_PATTERN = /^[0-9]{6,15}:[A-Za-z0-9_-]{20,64}$/;
const CHAT_ID_PATTERN = /^(@[A-Za-z0-9_]{4,64}|-?[0-9]{5,20})$/;
const ISO_DATE_PATTERN = /^[0-9]{4}-[0-9]{2}-[0-9]{2}$/;

const DEFAULT_CACHE_TTL_SECONDS = 600; // 10 minutes -> cuts idle cron Firestore reads by ~90%

function getCacheTtlMs() {
  const raw = Number(process.env.CRON_CACHE_TTL_SECONDS || DEFAULT_CACHE_TTL_SECONDS);
  const clampedSeconds = Number.isFinite(raw)
    ? Math.min(3600, Math.max(60, Math.floor(raw)))
    : DEFAULT_CACHE_TTL_SECONDS;
  return clampedSeconds * 1000;
}

const cacheState = {
  loadedAtMs: 0,
  fullRefreshNeeded: true,
  dirtyUserIds: new Set(),
  users: new Map()
};

/**
 * Call whenever schedules, holidays, bot config, or subscription entitlements change via Web/Admin/Webhook
 * so the next 1-minute cron tick refreshes only the affected user (or all users if uid is null).
 */
export function invalidateSchedulerCache(uid = null) {
  if (typeof uid === "string" && uid.trim()) {
    cacheState.dirtyUserIds.add(uid.trim());
  } else {
    cacheState.fullRefreshNeeded = true;
    cacheState.dirtyUserIds.clear();
  }
}

export function isValidBotToken(token) {
  return typeof token === "string" && BOT_TOKEN_PATTERN.test(token.trim());
}

export function isValidChatId(chatId) {
  return typeof chatId === "string" && CHAT_ID_PATTERN.test(chatId.trim());
}

export function isValidIsoDate(dateStr) {
  return typeof dateStr === "string" && ISO_DATE_PATTERN.test(dateStr.trim());
}

export function parseActionButtons(serialized = "", scheduleKey = "web") {
  const raw = String(serialized || "").trim();
  if (!raw) return [];
  const rows = [];
  for (const token of raw.split("|")) {
    const clean = token.trim();
    if (!clean) continue;
    const parts = clean.split("||");
    const label = (parts[0] || "").trim().slice(0, 48);
    const payload = (parts[1] || "").trim().slice(0, 64);
    if (!label) continue;
    if (/^https?:\/\//i.test(payload)) {
      rows.push([{ text: label, url: payload }]);
    } else {
      const cb = (payload || `ack:${scheduleKey}:${label}`).slice(0, 64);
      rows.push([{ text: label, callback_data: cb }]);
    }
  }
  return rows.slice(0, 6);
}

export function expandTemplatePlaceholders(text, { scheduleTitle = "", timezone = "Asia/Kolkata" } = {}) {
  const now = new Date();
  const dateStr = new Intl.DateTimeFormat("en-IN", {
    timeZone: timezone,
    day: "2-digit",
    month: "short",
    year: "numeric"
  }).format(now);
  const timeStr = new Intl.DateTimeFormat("en-IN", {
    timeZone: timezone,
    hour: "2-digit",
    minute: "2-digit",
    hour12: true
  }).format(now);
  const dayStr = new Intl.DateTimeFormat("en-US", {
    timeZone: timezone,
    weekday: "long"
  }).format(now);

  return String(text ?? "")
    .replace(/\{\{\s*date\s*\}\}/gi, dateStr)
    .replace(/\{\{\s*time\s*\}\}/gi, timeStr)
    .replace(/\{\{\s*day\s*\}\}/gi, dayStr)
    .replace(/\{\{\s*schedule\s*\}\}/gi, scheduleTitle || "TeleSchedule");
}

async function callTelegramApi(botToken, method, payload = null) {
  if (!isValidBotToken(botToken)) {
    throw new Error("Invalid Telegram bot token format.");
  }
  const url = `${TELEGRAM_API_ORIGIN}/bot${encodeURIComponent(botToken.trim())}/${method}`;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 12_000);
  try {
    const opts = {
      method: payload ? "POST" : "GET",
      signal: controller.signal
    };
    if (payload) {
      opts.headers = { "Content-Type": "application/json" };
      opts.body = JSON.stringify(payload);
    }
    const res = await fetch(url, opts);
    const body = await res.json().catch(() => ({}));
    if (!res.ok || body.ok !== true) {
      throw new Error(body.description || `Telegram API error (${res.status})`);
    }
    return body.result;
  } finally {
    clearTimeout(timeout);
  }
}

export async function verifyTelegramBot(botToken) {
  const me = await callTelegramApi(botToken, "getMe", null);
  return {
    id: me.id,
    username: me.username || "",
    firstName: me.first_name || "Telegram Bot"
  };
}

export async function detectTelegramChats(botToken) {
  const updates = await callTelegramApi(botToken, "getUpdates", { limit: 40 });
  const map = new Map();
  for (const u of Array.isArray(updates) ? updates : []) {
    const msg = u.message || u.channel_post || u.my_chat_member || u.callback_query?.message;
    const chat = msg?.chat;
    if (!chat || chat.id === undefined) continue;
    const chatId = String(chat.id);
    if (map.has(chatId)) continue;
    const name =
      chat.title ||
      [chat.first_name, chat.last_name].filter(Boolean).join(" ") ||
      (chat.username ? `@${chat.username}` : chatId);
    map.set(chatId, {
      chatId,
      name,
      targetType: chat.type === "private" ? "INDIVIDUAL" : "GROUP",
      username: chat.username || ""
    });
  }
  return Array.from(map.values());
}

export async function pinTelegramMessage({ botToken, chatId, messageId, silent = true }) {
  if (!messageId) return;
  try {
    await callTelegramApi(botToken, "pinChatMessage", {
      chat_id: chatId.trim(),
      message_id: Number(messageId),
      disable_notification: Boolean(silent)
    });
  } catch {
    // Non-fatal: bot may lack pin privileges in some chats
  }
}

export async function deleteTelegramMessage({ botToken, chatId, messageId }) {
  if (!messageId || !isValidChatId(chatId)) return;
  try {
    await callTelegramApi(botToken, "deleteMessage", {
      chat_id: chatId.trim(),
      message_id: Number(messageId)
    });
  } catch {
    // Non-fatal: message may already be deleted or older than 48h
  }
}

export async function sendTelegramMessage({
  botToken,
  chatId,
  text,
  parseMode = "NONE",
  silentNotification = false,
  actionButtonsSerialized = "",
  autoPin = false,
  messageThreadId = null,
  scheduleKey = "web"
}) {
  if (!isValidChatId(chatId)) {
    throw new Error("Invalid Telegram chat ID format.");
  }
  const cleanText = String(text ?? "").trim();
  if (!cleanText || cleanText.length > 4096) {
    throw new Error("Message text must be between 1 and 4096 characters.");
  }

  const payload = {
    chat_id: chatId.trim(),
    text: cleanText,
    disable_notification: Boolean(silentNotification)
  };
  const threadId = Number(messageThreadId || 0);
  if (Number.isInteger(threadId) && threadId > 0 && !/^[0-9]+$/.test(chatId.trim())) {
    payload.message_thread_id = threadId;
  }
  if (parseMode === "HTML") {
    payload.parse_mode = "HTML";
  } else if (parseMode === "MARKDOWN_V2" || parseMode === "MarkdownV2") {
    payload.parse_mode = "MarkdownV2";
  } else if (parseMode === "Markdown") {
    payload.parse_mode = "Markdown";
  }

  const keyboard = parseActionButtons(actionButtonsSerialized, scheduleKey);
  if (keyboard.length > 0) {
    payload.reply_markup = { inline_keyboard: keyboard };
  }

  const result = await callTelegramApi(botToken, "sendMessage", payload);
  const messageId = result?.message_id ?? null;
  if (autoPin && messageId) {
    await pinTelegramMessage({ botToken, chatId, messageId, silent: silentNotification });
  }
  return { messageId };
}

export async function sendTelegramPoll({
  botToken,
  chatId,
  question,
  options,
  isAnonymous = true,
  allowsMultipleAnswers = false,
  silentNotification = false,
  autoPin = false,
  messageThreadId = null
}) {
  if (!isValidChatId(chatId)) {
    throw new Error("Invalid Telegram chat ID format.");
  }
  const cleanQuestion = String(question ?? "").trim().slice(0, 300);
  const cleanOptions = (Array.isArray(options) ? options : [])
    .map((o) => String(o ?? "").trim().slice(0, 100))
    .filter(Boolean)
    .slice(0, 10);
  if (!cleanQuestion) throw new Error("Poll question is required.");
  if (cleanOptions.length < 2) throw new Error("Provide at least 2 poll options.");

  const payload = {
    chat_id: chatId.trim(),
    question: cleanQuestion,
    options: cleanOptions,
    is_anonymous: Boolean(isAnonymous),
    allows_multiple_answers: Boolean(allowsMultipleAnswers),
    disable_notification: Boolean(silentNotification)
  };
  const threadId = Number(messageThreadId || 0);
  if (Number.isInteger(threadId) && threadId > 0 && !/^[0-9]+$/.test(chatId.trim())) {
    payload.message_thread_id = threadId;
  }

  const result = await callTelegramApi(botToken, "sendPoll", payload);
  const messageId = result?.message_id ?? null;
  const pollId = result?.poll?.id ? String(result.poll.id) : null;
  if (autoPin && messageId) {
    await pinTelegramMessage({ botToken, chatId, messageId, silent: silentNotification });
  }
  return { messageId, pollId, options: cleanOptions };
}

export async function syncTelegramUpdates(db, uid, botToken) {
  const cfgRef = db.collection("users").doc(uid).collection("private_cloud_config").doc("telegram");
  const cfgSnap = await cfgRef.get();
  const lastUpdateId = Number(cfgSnap.data()?.lastUpdateId || 0);

  const updates = await callTelegramApi(botToken, "getUpdates", {
    offset: lastUpdateId > 0 ? lastUpdateId + 1 : 0,
    limit: 50,
    allowed_updates: ["message", "callback_query", "poll"]
  });

  let maxUpdateId = lastUpdateId;
  let reportsAdded = 0;
  let acksAdded = 0;
  let pollsUpdated = 0;

  for (const u of Array.isArray(updates) ? updates : []) {
    if (Number(u.update_id) > maxUpdateId) maxUpdateId = Number(u.update_id);

    // 1. Incoming Team Replies -> cloud_reports
    if (u.message && typeof u.message.text === "string" && u.message.text.trim()) {
      const m = u.message;
      const from = m.from || {};
      if (!from.is_bot) {
        const senderName = [from.first_name, from.last_name].filter(Boolean).join(" ") || from.username || "Member";
        await db.collection("users").doc(uid).collection("cloud_reports").doc(`rep_${u.update_id}`).set({
          userId: uid,
          updateId: Number(u.update_id),
          chatId: String(m.chat?.id ?? ""),
          chatTitle: String(m.chat?.title || senderName).slice(0, 120),
          senderUserId: String(from.id ?? ""),
          senderName: String(senderName).slice(0, 100),
          senderUsername: String(from.username || "").slice(0, 64),
          text: String(m.text).trim().slice(0, 1500),
          receivedAt: (Number(m.date || 0) * 1000) || Date.now(),
          createdAt: FieldValue.serverTimestamp()
        }, { merge: true });
        reportsAdded++;
      }
    }

    // 2. Interactive Acknowledge / Done Button Clicks -> cloud_acks
    if (u.callback_query) {
      const cq = u.callback_query;
      const from = cq.from || {};
      const senderName = [from.first_name, from.last_name].filter(Boolean).join(" ") || from.username || "Member";
      const rawData = String(cq.data || "Acknowledged");
      const parts = rawData.split(":");
      const actionLabel = parts.length >= 3 ? parts.slice(2).join(":") : rawData;

      await db.collection("users").doc(uid).collection("cloud_acks").doc(`ack_${u.update_id}`).set({
        userId: uid,
        updateId: Number(u.update_id),
        chatId: String(cq.message?.chat?.id ?? ""),
        senderUserId: String(from.id ?? ""),
        senderName: String(senderName).slice(0, 100),
        senderUsername: String(from.username || "").slice(0, 64),
        actionLabel: String(actionLabel).slice(0, 80),
        messageSnippet: String(cq.message?.text || "").slice(0, 140),
        timestampMs: Date.now(),
        createdAt: FieldValue.serverTimestamp()
      }, { merge: true });

      try {
        await callTelegramApi(botToken, "answerCallbackQuery", {
          callback_query_id: cq.id,
          text: `Recorded: ${actionLabel}`
        });
      } catch {
        // Non-fatal
      }
      acksAdded++;
    }

    // 3. Live Poll Tallies -> cloud_polls
    if (u.poll && u.poll.id) {
      const p = u.poll;
      const opts = (Array.isArray(p.options) ? p.options : []).map((o) => ({
        text: String(o.text || ""),
        voterCount: Number(o.voter_count || 0)
      }));
      await db.collection("users").doc(uid).collection("cloud_polls").doc(`poll_${p.id}`).set({
        userId: uid,
        pollId: String(p.id),
        question: String(p.question || "").slice(0, 300),
        totalVoterCount: Number(p.total_voter_count || 0),
        isClosed: Boolean(p.is_closed),
        options: opts,
        updatedAt: FieldValue.serverTimestamp()
      }, { merge: true });
      pollsUpdated++;
    }
  }

  if (maxUpdateId > lastUpdateId) {
    await cfgRef.set({ lastUpdateId: maxUpdateId, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
  }

  return {
    updatesChecked: Array.isArray(updates) ? updates.length : 0,
    reportsAdded,
    acksAdded,
    pollsUpdated
  };
}

export async function logCloudDelivery(
  db,
  uid,
  { scheduleTitle, chatId, messagePreview, status = "SENT", detail = "" }
) {
  try {
    const col = db.collection("users").doc(uid).collection("cloud_logs");
    await col.add({
      userId: uid,
      scheduleTitle: String(scheduleTitle || "TeleSchedule").slice(0, 160),
      chatId: String(chatId || "").slice(0, 64),
      messagePreview: String(messagePreview || "").slice(0, 280),
      status: ["SENT", "FAILED", "SKIPPED"].includes(status) ? status : "SENT",
      detail: String(detail || "").slice(0, 280),
      timestampMs: Date.now(),
      createdAt: FieldValue.serverTimestamp()
    });
  } catch {
    // Non-fatal logging error
  }
}

export async function executeScheduleDelivery({
  botToken,
  schedule,
  targetChatId,
  timezone = "Asia/Kolkata",
  scheduleKey = "sch"
}) {
  const title = String(schedule.title || "").trim();
  const labelPrefix = schedule.label ? `[${String(schedule.label).trim()}] ` : "";
  const rawBody = expandTemplatePlaceholders(schedule.message || "", {
    scheduleTitle: title,
    timezone
  });

  // Delete previous reminder message on primary target if enabled
  if (schedule.deletePreviousMessage && schedule.lastMessageId) {
    await deleteTelegramMessage({
      botToken,
      chatId: targetChatId,
      messageId: schedule.lastMessageId
    });
  }

  const primaryThreadId = Number(schedule.messageThreadId || 0) || null;
  const targets = [{ chatId: targetChatId, topicId: primaryThreadId }];

  // Append extra multi-target fan-out chats if configured
  if (Array.isArray(schedule.extraChatTargets)) {
    const seen = new Set([`${targetChatId}#${primaryThreadId || 0}`]);
    for (const t of schedule.extraChatTargets) {
      const cid = String(t?.chatId || "").trim();
      const tid = Number(t?.topicId || 0) || null;
      const key = `${cid}#${tid || 0}`;
      if (isValidChatId(cid) && !seen.has(key)) {
        seen.add(key);
        targets.push({ chatId: cid, topicId: tid });
      }
    }
  }

  let primaryResult = { messageId: null, pollId: null, options: [] };
  const deliveries = [];

  for (let i = 0; i < targets.length; i++) {
    const target = targets[i];
    try {
      let res;
      if (String(schedule.scheduleType || "").toUpperCase() === "POLL") {
        const opts = String(schedule.pollOptionsSerialized || "")
          .split("|")
          .map((s) => s.trim())
          .filter(Boolean);
        if (opts.length >= 2) {
          const question = expandTemplatePlaceholders(
            `${labelPrefix}${rawBody || title}`,
            { scheduleTitle: title, timezone }
          );
          res = await sendTelegramPoll({
            botToken,
            chatId: target.chatId,
            question,
            options: opts,
            isAnonymous: schedule.pollIsAnonymous !== false,
            allowsMultipleAnswers: Boolean(schedule.pollAllowsMultipleAnswers),
            silentNotification: Boolean(schedule.silentNotification),
            autoPin: Boolean(schedule.autoPin),
            messageThreadId: target.topicId
          });
        }
      }
      if (!res) {
        const textBody = title ? `${labelPrefix}${title}\n\n${rawBody}` : `${labelPrefix}${rawBody}`;
        res = await sendTelegramMessage({
          botToken,
          chatId: target.chatId,
          text: textBody,
          parseMode: schedule.parseMode || "NONE",
          silentNotification: Boolean(schedule.silentNotification),
          actionButtonsSerialized: schedule.actionButtonsSerialized || "",
          autoPin: Boolean(schedule.autoPin),
          messageThreadId: target.topicId,
          scheduleKey
        });
      }
      if (i === 0) primaryResult = res;
      deliveries.push({ chatId: target.chatId, ok: true, messageId: res.messageId });
    } catch (err) {
      deliveries.push({ chatId: target.chatId, ok: false, error: err.message });
      if (i === 0) throw err;
    }
  }

  return { ...primaryResult, deliveries };
}

function getZonedNowParts(timezone) {
  const now = new Date();
  const fmt = new Intl.DateTimeFormat("en-GB", {
    timeZone: timezone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    weekday: "short",
    hour12: false
  });
  const map = {};
  for (const part of fmt.formatToParts(now)) {
    map[part.type] = part.value;
  }
  const weekdayMap = { Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6, Sun: 7 };
  const hour = Number(map.hour) % 24;
  const minute = Number(map.minute);
  const isoDay = weekdayMap[map.weekday] ?? 1;
  const dateIso = `${map.year}-${map.month}-${map.day}`;
  const minuteKey = `${dateIso}T${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
  return { nowMs: now.getTime(), hour, minute, isoDay, dateIso, minuteKey };
}

function isScheduleDueNow(schedule, zonedNow) {
  if (!schedule.enabled) return false;
  if (schedule.lastCloudRunMinuteKey === zonedNow.minuteKey) return false;

  const scheduleDateIso = String(schedule.scheduleDateIso || "").trim();
  if (isValidIsoDate(scheduleDateIso)) {
    if (scheduleDateIso !== zonedNow.dateIso) return false;
    const startHour = Number(schedule.startHour ?? 9);
    const startMinute = Number(schedule.startMinute ?? 0);
    return zonedNow.hour === startHour && zonedNow.minute === startMinute;
  }

  const activeDays = String(schedule.activeDaysCsv || "1,2,3,4,5,6,7")
    .split(",")
    .map((s) => Number(s.trim()))
    .filter((n) => Number.isInteger(n) && n >= 1 && n <= 7);

  if (activeDays.length > 0 && !activeDays.includes(zonedNow.isoDay)) {
    return false;
  }

  const startHour = Number(schedule.startHour ?? 9);
  const startMinute = Number(schedule.startMinute ?? 0);
  const intervalValue = Math.max(1, Number(schedule.intervalValue ?? 1));
  const unit = String(schedule.intervalUnit || "DAYS").toUpperCase();

  const currentTotalMin = zonedNow.hour * 60 + zonedNow.minute;
  const startTotalMin = startHour * 60 + startMinute;

  if (unit === "MINUTES") {
    if (currentTotalMin < startTotalMin) return false;
    return (currentTotalMin - startTotalMin) % intervalValue === 0;
  }

  if (unit === "HOURS") {
    if (currentTotalMin < startTotalMin) return false;
    return (currentTotalMin - startTotalMin) % (intervalValue * 60) === 0;
  }

  return zonedNow.hour === startHour && zonedNow.minute === startMinute;
}

export function isSubscriptionActive(sub, nowMs) {
  const status = String(sub.subscriptionStatus || "TRIAL").toUpperCase();
  if (status === "SUSPENDED" || status === "EXPIRED") return false;
  const expiresAt = Number(sub.expiresAtEpochMs || 0);
  if (expiresAt > 0 && expiresAt < nowMs) return false;
  return status === "ACTIVE" || status === "TRIAL";
}

async function fetchUserBotAndSchedules(db, uid, sub) {
  let reads = 0;
  const cfgDoc = await db
    .collection("users")
    .doc(uid)
    .collection("private_cloud_config")
    .doc("telegram")
    .get();
  reads += 1;

  if (!cfgDoc.exists) {
    return {
      entry: { sub, botToken: null, defaultChatId: "", isSchedulerPaused: false, schedules: [], holidayDates: new Set() },
      reads
    };
  }
  const cfg = cfgDoc.data() || {};
  if (!isValidBotToken(cfg.botToken)) {
    return {
      entry: { sub, botToken: null, defaultChatId: "", isSchedulerPaused: Boolean(cfg.isSchedulerPaused), schedules: [], holidayDates: new Set() },
      reads
    };
  }

  const [schedSnap, holSnap] = await Promise.all([
    db
      .collection("users")
      .doc(uid)
      .collection("cloud_schedules")
      .where("enabled", "==", true)
      .get(),
    db.collection("users").doc(uid).collection("cloud_holidays").get()
  ]);
  reads += Math.max(1, schedSnap.size) + Math.max(1, holSnap.size);

  const holidayDates = new Set(
    holSnap.docs
      .map((d) => String(d.data()?.dateIso || "").trim())
      .filter(isValidIsoDate)
  );

  return {
    entry: {
      sub,
      botToken: cfg.botToken.trim(),
      defaultChatId: String(cfg.defaultChatId || "").trim(),
      isSchedulerPaused: Boolean(cfg.isSchedulerPaused),
      schedules: schedSnap.docs.map((d) => ({ id: d.id, data: d.data() })),
      holidayDates
    },
    reads
  };
}

async function refreshFullCache(db, nowMs) {
  let reads = 0;
  const usersSnap = await db
    .collection("users")
    .where("subscriptionStatus", "in", ["ACTIVE", "TRIAL"])
    .get();
  reads += Math.max(1, usersSnap.size);

  const nextUsers = new Map();
  for (const userDoc of usersSnap.docs) {
    const sub = userDoc.data();
    if (!isSubscriptionActive(sub, nowMs) || sub.cloudSyncEnabled === false) {
      continue;
    }
    const { entry, reads: userReads } = await fetchUserBotAndSchedules(db, userDoc.id, sub);
    reads += userReads;
    nextUsers.set(userDoc.id, entry);
  }

  cacheState.users = nextUsers;
  cacheState.loadedAtMs = nowMs;
  cacheState.fullRefreshNeeded = false;
  cacheState.dirtyUserIds.clear();
  return reads;
}

async function refreshDirtyUsers(db, nowMs) {
  let reads = 0;
  const uids = Array.from(cacheState.dirtyUserIds);
  cacheState.dirtyUserIds.clear();

  for (const uid of uids) {
    const userDoc = await db.collection("users").doc(uid).get();
    reads += 1;
    if (!userDoc.exists) {
      cacheState.users.delete(uid);
      continue;
    }
    const sub = userDoc.data();
    if (!isSubscriptionActive(sub, nowMs) || sub.cloudSyncEnabled === false) {
      cacheState.users.delete(uid);
      continue;
    }
    const { entry, reads: userReads } = await fetchUserBotAndSchedules(db, uid, sub);
    reads += userReads;
    cacheState.users.set(uid, entry);
  }
  return reads;
}

export async function runDueCloudSchedules(db, timezone = "Asia/Kolkata") {
  const zonedNow = getZonedNowParts(timezone);
  const cacheTtlMs = getCacheTtlMs();

  let firestoreReadsThisRun = 0;
  let cacheStatus = "hit";

  if (
    cacheState.fullRefreshNeeded ||
    zonedNow.nowMs - cacheState.loadedAtMs >= cacheTtlMs
  ) {
    firestoreReadsThisRun += await refreshFullCache(db, zonedNow.nowMs);
    cacheStatus = "full_refresh";
  } else if (cacheState.dirtyUserIds.size > 0) {
    firestoreReadsThisRun += await refreshDirtyUsers(db, zonedNow.nowMs);
    cacheStatus = "partial_refresh";
  }

  let checkedUsers = 0;
  let checkedSchedules = 0;
  let sentCount = 0;
  let skippedHolidayCount = 0;
  let errorCount = 0;

  for (const [uid, entry] of cacheState.users.entries()) {
    if (!isSubscriptionActive(entry.sub, zonedNow.nowMs)) continue;
    if (entry.sub.cloudSyncEnabled === false) continue;
    if (!entry.botToken || entry.isSchedulerPaused) continue;

    checkedUsers++;
    const isHolidayToday = entry.holidayDates && entry.holidayDates.has(zonedNow.dateIso);

    for (const schedItem of entry.schedules) {
      checkedSchedules++;
      if (!isScheduleDueNow(schedItem.data, zonedNow)) continue;

      const schedRef = db
        .collection("users")
        .doc(uid)
        .collection("cloud_schedules")
        .doc(schedItem.id);
      const liveSnap = await schedRef.get();
      firestoreReadsThisRun += 1;

      if (!liveSnap.exists) {
        schedItem.data.enabled = false;
        continue;
      }
      const liveSched = liveSnap.data();
      schedItem.data = liveSched;
      if (!isScheduleDueNow(liveSched, zonedNow)) continue;

      const targetChatId = String(liveSched.chatIdOverride || entry.defaultChatId || "").trim();
      if (!isValidChatId(targetChatId)) continue;

      // Skip once if user clicked "Skip Next Run"
      if (liveSched.skipNextRun) {
        skippedHolidayCount++;
        schedItem.data.lastCloudRunMinuteKey = zonedNow.minuteKey;
        schedItem.data.skipNextRun = false;
        await schedRef.update({
          skipNextRun: false,
          lastCloudRunMinuteKey: zonedNow.minuteKey,
          lastCloudRunStatus: "SKIPPED: Skipped once by user",
          lastCloudRunAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
        await logCloudDelivery(db, uid, {
          scheduleTitle: liveSched.title || "Schedule",
          chatId: targetChatId,
          messagePreview: liveSched.message || "",
          status: "SKIPPED",
          detail: "Skipped once (Skip Next Run)"
        });
        continue;
      }

      // Skip recurring schedules on company holidays
      if (isHolidayToday && !isValidIsoDate(liveSched.scheduleDateIso)) {
        skippedHolidayCount++;
        schedItem.data.lastCloudRunMinuteKey = zonedNow.minuteKey;
        await schedRef.update({
          lastCloudRunMinuteKey: zonedNow.minuteKey,
          lastCloudRunStatus: `SKIPPED: Company Holiday (${zonedNow.dateIso})`,
          lastCloudRunAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
        await logCloudDelivery(db, uid, {
          scheduleTitle: liveSched.title || "Schedule",
          chatId: targetChatId,
          messagePreview: liveSched.message || "",
          status: "SKIPPED",
          detail: `Skipped on company holiday (${zonedNow.dateIso})`
        });
        continue;
      }

      try {
        const res = await executeScheduleDelivery({
          botToken: entry.botToken,
          schedule: liveSched,
          targetChatId,
          timezone,
          scheduleKey: schedItem.id
        });
        schedItem.data.lastCloudRunMinuteKey = zonedNow.minuteKey;
        schedItem.data.lastMessageId = res.messageId || null;
        await schedRef.update({
          lastCloudRunMinuteKey: zonedNow.minuteKey,
          lastCloudRunStatus: "SENT",
          lastMessageId: res.messageId || null,
          lastCloudRunAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
        if (res.pollId) {
          await db.collection("users").doc(uid).collection("cloud_polls").doc(`poll_${res.pollId}`).set({
            userId: uid,
            pollId: res.pollId,
            chatId: targetChatId,
            question: String(liveSched.message || liveSched.title || "").slice(0, 300),
            totalVoterCount: 0,
            isClosed: false,
            options: (res.options || []).map((t) => ({ text: t, voterCount: 0 })),
            createdAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp()
          }, { merge: true });
        }
        await logCloudDelivery(db, uid, {
          scheduleTitle: liveSched.title || "Schedule",
          chatId: targetChatId,
          messagePreview: liveSched.message || "",
          status: "SENT",
          detail: res.deliveries.length > 1
            ? `Delivered to ${res.deliveries.filter((d) => d.ok).length}/${res.deliveries.length} targets via 24/7 Cloud Runner`
            : "Delivered via 24/7 Cloud Runner"
        });
        sentCount++;
      } catch (err) {
        errorCount++;
        const errMsg = String(err.message || "Delivery failed").slice(0, 140);
        schedItem.data.lastCloudRunMinuteKey = zonedNow.minuteKey;
        await schedRef.update({
          lastCloudRunMinuteKey: zonedNow.minuteKey,
          lastCloudRunStatus: `ERROR: ${errMsg}`,
          lastCloudRunAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
        await logCloudDelivery(db, uid, {
          scheduleTitle: liveSched.title || "Schedule",
          chatId: targetChatId,
          messagePreview: liveSched.message || "",
          status: "FAILED",
          detail: errMsg
        });
      }
    }
  }

  return {
    minuteKey: zonedNow.minuteKey,
    timezone,
    cacheStatus,
    cacheTtlSeconds: Math.round(cacheTtlMs / 1000),
    cachedUsers: cacheState.users.size,
    firestoreReadsThisRun,
    checkedUsers,
    checkedSchedules,
    sentCount,
    skippedHolidayCount,
    errorCount
  };
}
