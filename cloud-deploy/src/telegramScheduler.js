import { FieldValue } from "firebase-admin/firestore";

const TELEGRAM_API_ORIGIN = "https://api.telegram.org";
const BOT_TOKEN_PATTERN = /^[0-9]{6,15}:[A-Za-z0-9_-]{20,64}$/;
const CHAT_ID_PATTERN = /^(@[A-Za-z0-9_]{4,64}|-?[0-9]{5,20})$/;

export function isValidBotToken(token) {
  return typeof token === "string" && BOT_TOKEN_PATTERN.test(token.trim());
}

export function isValidChatId(chatId) {
  return typeof chatId === "string" && CHAT_ID_PATTERN.test(chatId.trim());
}

export async function sendTelegramMessage({
  botToken,
  chatId,
  text,
  parseMode = "NONE",
  silentNotification = false
}) {
  if (!isValidBotToken(botToken)) {
    throw new Error("Invalid Telegram bot token format.");
  }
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
  if (parseMode === "HTML" || parseMode === "Markdown" || parseMode === "MarkdownV2") {
    payload.parse_mode = parseMode;
  }

  const url = `${TELEGRAM_API_ORIGIN}/bot${encodeURIComponent(botToken.trim())}/sendMessage`;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 12_000);
  try {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
      signal: controller.signal
    });
    const body = await res.json().catch(() => ({}));
    if (!res.ok || body.ok !== true) {
      throw new Error(body.description || `Telegram API error (${res.status})`);
    }
    return { messageId: body.result?.message_id ?? null };
  } finally {
    clearTimeout(timeout);
  }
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
  const minuteKey = `${map.year}-${map.month}-${map.day}T${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
  return { nowMs: now.getTime(), hour, minute, isoDay, minuteKey };
}

function isScheduleDueNow(schedule, zonedNow) {
  if (!schedule.enabled) return false;
  if (schedule.lastCloudRunMinuteKey === zonedNow.minuteKey) return false;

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

  // DAYS / WEEKS / ONCE -> match exact startHour:startMinute
  return zonedNow.hour === startHour && zonedNow.minute === startMinute;
}

export function isSubscriptionActive(sub, nowMs) {
  const status = String(sub.subscriptionStatus || "TRIAL").toUpperCase();
  if (status === "SUSPENDED" || status === "EXPIRED") return false;
  const expiresAt = Number(sub.expiresAtEpochMs || 0);
  if (expiresAt > 0 && expiresAt < nowMs) return false;
  return status === "ACTIVE" || status === "TRIAL";
}

export async function runDueCloudSchedules(db, timezone = "Asia/Kolkata") {
  const zonedNow = getZonedNowParts(timezone);
  const usersSnap = await db.collection("users").get();

  let checkedUsers = 0;
  let checkedSchedules = 0;
  let sentCount = 0;
  let errorCount = 0;

  for (const userDoc of usersSnap.docs) {
    const sub = userDoc.data();
    if (!isSubscriptionActive(sub, zonedNow.nowMs)) continue;
    if (sub.cloudSyncEnabled === false) continue;

    const cfgDoc = await db
      .collection("users")
      .doc(userDoc.id)
      .collection("private_cloud_config")
      .doc("telegram")
      .get();

    if (!cfgDoc.exists) continue;
    const cfg = cfgDoc.data() || {};
    if (!isValidBotToken(cfg.botToken)) continue;
    checkedUsers++;

    const schedSnap = await db
      .collection("users")
      .doc(userDoc.id)
      .collection("cloud_schedules")
      .where("enabled", "==", true)
      .get();

    for (const schedDoc of schedSnap.docs) {
      checkedSchedules++;
      const sched = schedDoc.data();
      if (!isScheduleDueNow(sched, zonedNow)) continue;

      const targetChatId = String(sched.chatIdOverride || cfg.defaultChatId || "").trim();
      if (!isValidChatId(targetChatId)) continue;

      const textBody = sched.title ? `${sched.title}\n\n${sched.message}` : sched.message;
      try {
        await sendTelegramMessage({
          botToken: cfg.botToken,
          chatId: targetChatId,
          text: textBody,
          parseMode: sched.parseMode || "NONE",
          silentNotification: Boolean(sched.silentNotification)
        });
        await schedDoc.ref.update({
          lastCloudRunMinuteKey: zonedNow.minuteKey,
          lastCloudRunStatus: "SENT",
          lastCloudRunAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
        sentCount++;
      } catch (err) {
        errorCount++;
        await schedDoc.ref.update({
          lastCloudRunMinuteKey: zonedNow.minuteKey,
          lastCloudRunStatus: `ERROR: ${String(err.message || "Delivery failed").slice(0, 120)}`,
          lastCloudRunAt: FieldValue.serverTimestamp()
        });
      }
    }
  }

  return {
    minuteKey: zonedNow.minuteKey,
    timezone,
    checkedUsers,
    checkedSchedules,
    sentCount,
    errorCount
  };
}
