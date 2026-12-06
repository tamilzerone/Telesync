import { isSafeWebhookUrl } from "./crypto.js";
import { buildAlertMessage, buildPushPayloads, resolveToneCategory } from "./formatter.js";

/**
 * Modular alert channel adapters:
 *  - Telegram (reuses existing TeleSchedule Telegram Bot API integration)
 *  - Generic JSON Webhook (HTTPS only, SSRF-protected)
 *  - Discord Webhook (HTTPS only, SSRF-protected)
 *  - Slack Incoming Webhook (HTTPS only, SSRF-protected)
 *  - Push Payload Preparation (FCM Android + APNs iOS stored on every alert_event)
 */

async function postJsonWebhook(url, body, timeoutMs = 5000) {
  if (!isSafeWebhookUrl(url)) {
    throw new Error("Blocked unsafe or non-HTTPS webhook URL.");
  }
  const res = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(timeoutMs)
  });
  if (!res.ok) {
    throw new Error(`Webhook HTTP ${res.status}`);
  }
  return true;
}

export const channelAdapters = {
  async telegram({ botToken, chatId, text, toneCategory, deliveryMode, incidentId }) {
    if (!botToken || !chatId) return { ok: false, skipped: true, reason: "Telegram not configured" };
    const silent = deliveryMode === "mute";
    const actionButtons =
      toneCategory === "soft"
        ? ""
        : `Acknowledge||mon_ack_${incidentId}|Snooze 30m||mon_snz_${incidentId}`;
    const { sendTelegramMessage } = await import("../telegramScheduler.js");
    await sendTelegramMessage({
      botToken,
      chatId,
      text,
      parseMode: "NONE",
      silentNotification: silent,
      actionButtonsSerialized: actionButtons,
      scheduleKey: "monitor"
    });
    return { ok: true };
  },

  async webhook({ url, payload }) {
    if (!url) return { ok: false, skipped: true };
    await postJsonWebhook(url, payload);
    return { ok: true };
  },

  async discord({ url, title, text, toneCategory }) {
    if (!url) return { ok: false, skipped: true };
    const color =
      toneCategory === "urgent" ? 0xef4444 : toneCategory === "standard" ? 0xf59e0b : 0x10b981;
    await postJsonWebhook(url, {
      username: "TeleSchedule Monitor",
      embeds: [
        {
          title,
          description: text,
          color,
          timestamp: new Date().toISOString()
        }
      ]
    });
    return { ok: true };
  },

  async slack({ url, text }) {
    if (!url) return { ok: false, skipped: true };
    await postJsonWebhook(url, { text });
    return { ok: true };
  }
};

/**
 * Dispatches a monitor alert across configured channels and returns the full
 * alert_event record (including FCM & APNs payloads) to persist in Firestore.
 */
export async function dispatchMonitorAlert({
  event,
  settings = {},
  botConfig = {},
  adapters = channelAdapters
}) {
  const timezone = settings.timezone || "Asia/Kolkata";
  const toneCategory = resolveToneCategory({
    eventType: event.type,
    critical: Boolean(event.critical)
  });
  const toneSettings = settings.tones || {};
  const deliveryMode = String(toneSettings[`${toneCategory}Mode`] || "sound");

  const text = buildAlertMessage({
    type: event.type,
    entityName: event.entityName,
    entityType: event.entityType,
    zoneName: event.zoneName,
    address: event.address,
    timestampMs: event.sentAtMs,
    durationSeconds: event.durationSeconds || 0,
    faultClassification: event.faultClassification || "",
    muteReason: event.muteReason || "",
    upstreamReason: Boolean(event.upstreamReason),
    affectedCount: event.affectedCount || 0,
    timezone
  });

  const titleMap = {
    zone_down: event.upstreamReason
      ? "Zone DOWN: upstream gateway unreachable"
      : `Zone DOWN: ${event.zoneName || event.entityName}`,
    zone_up: `Zone UP: ${event.zoneName || event.entityName}`,
    escalation: `ESCALATION: ${event.entityName}`,
    down: `DOWN: ${event.entityName}`,
    up: `UP: ${event.entityName}`
  };
  const title = titleMap[event.type] || `Monitor Alert: ${event.entityName}`;

  const pushPayloads = buildPushPayloads({
    incidentId: event.incidentId,
    eventType: event.type,
    entityType: event.entityType,
    entityId: event.entityId,
    entityName: event.entityName,
    zoneId: event.zoneId || "",
    zoneName: event.zoneName || "",
    faultClassification: event.faultClassification || "",
    timestampMs: event.sentAtMs,
    durationSeconds: event.durationSeconds || 0,
    title,
    body: text,
    toneCategory,
    toneSettings
  });

  const channelsSent = [];
  const channelErrors = {};

  // 1. Telegram
  const targetChatId =
    event.type === "escalation"
      ? String(settings.escalationTargetChatId || settings.alertChatId || botConfig.defaultChatId || "").trim()
      : String(settings.alertChatId || botConfig.defaultChatId || "").trim();

  if (botConfig.botToken && targetChatId) {
    try {
      const r = await adapters.telegram({
        botToken: botConfig.botToken,
        chatId: targetChatId,
        text,
        toneCategory,
        deliveryMode,
        incidentId: event.incidentId
      });
      if (r?.ok) channelsSent.push("telegram");
    } catch (e) {
      channelErrors.telegram = e.message;
    }
  }

  // 2. Generic Webhook
  if (settings.webhookUrl) {
    try {
      const r = await adapters.webhook({
        url: settings.webhookUrl,
        payload: {
          source: "teleschedule-monitor",
          type: event.type,
          incidentId: event.incidentId,
          entityType: event.entityType,
          entityId: event.entityId,
          entityName: event.entityName,
          zoneId: event.zoneId || null,
          zoneName: event.zoneName || null,
          faultClassification: event.faultClassification || "",
          muteReason: event.muteReason || null,
          sentAtMs: event.sentAtMs,
          durationSeconds: event.durationSeconds || 0,
          toneCategory,
          message: text,
          push: pushPayloads
        }
      });
      if (r?.ok) channelsSent.push("webhook");
    } catch (e) {
      channelErrors.webhook = e.message;
    }
  }

  // 3. Discord
  if (settings.discordWebhookUrl) {
    try {
      const r = await adapters.discord({
        url: settings.discordWebhookUrl,
        title,
        text,
        toneCategory
      });
      if (r?.ok) channelsSent.push("discord");
    } catch (e) {
      channelErrors.discord = e.message;
    }
  }

  // 4. Slack
  if (settings.slackWebhookUrl) {
    try {
      const r = await adapters.slack({
        url: settings.slackWebhookUrl,
        text
      });
      if (r?.ok) channelsSent.push("slack");
    } catch (e) {
      channelErrors.slack = e.message;
    }
  }

  // Always record push payload readiness for mobile FCM/APNs
  channelsSent.push("push_payload");

  return {
    incidentId: event.incidentId,
    entityType: event.entityType,
    entityId: event.entityId,
    type: event.type,
    sentAtMs: event.sentAtMs,
    channels: channelsSent,
    toneCategory,
    deliveryMode,
    payload: {
      title,
      text,
      channelErrors,
      fcm: pushPayloads.fcm,
      apns: pushPayloads.apns
    }
  };
}
