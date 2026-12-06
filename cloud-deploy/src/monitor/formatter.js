/**
 * Timezone formatting, downtime formatting, fault classification,
 * alert text templates, and FCM/APNs push payload builders.
 */

export const FAULT_CLASSIFICATIONS = Object.freeze({
  EXTERNAL_WAN_ISP: "External/WAN/ISP path issue",
  INTERNAL_LAN_TUNNEL: "Internal/LAN/tunnel issue",
  LOCAL_LINK: "Local/LAN/router/link issue",
  ROUTER_UNREACHABLE: "Monitor cannot reach router (result unknown)",
  CLOUD_ONLY_DOWN: "Cloud probe unreachable",
  MIKROTIK_ONLY_DOWN: "MikroTik probe unreachable",
  PPP_OFFLINE: "PPPoE session disconnected on router",
  ZONE_UPSTREAM: "Upstream gateway unreachable",
  ZONE_MULTI_NODE: "Multiple nodes down in zone",
  OK: "Healthy"
});

/**
 * Formats a UTC epoch millisecond timestamp into "YYYY-MM-DD HH:MM:SS"
 * in the configured IANA timezone (default: Asia/Kolkata).
 */
export function formatDateTimeInTz(epochMs, timezone = "Asia/Kolkata") {
  const ms = Number(epochMs);
  if (!Number.isFinite(ms) || ms <= 0) return "—";
  const d = new Date(ms);
  let tz = String(timezone || "Asia/Kolkata").trim() || "Asia/Kolkata";
  try {
    const parts = new Intl.DateTimeFormat("en-GB", {
      timeZone: tz,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      hour12: false
    }).formatToParts(d);
    const map = Object.fromEntries(parts.map((p) => [p.type, p.value]));
    const hour = map.hour === "24" ? "00" : map.hour;
    return `${map.year}-${map.month}-${map.day} ${hour}:${map.minute}:${map.second}`;
  } catch {
    const iso = d.toISOString();
    return `${iso.slice(0, 10)} ${iso.slice(11, 19)}`;
  }
}

/**
 * Formats total downtime seconds as "Xd Xh Xm Xs" (always includes all 4 units
 * for exact consistency in alerts and reports, e.g., "0d 0h 4m 12s" or "1d 2h 15m 8s").
 */
export function formatDowntimeDuration(totalSeconds) {
  const clamped = Math.max(0, Math.floor(Number(totalSeconds) || 0));
  const days = Math.floor(clamped / 86400);
  const hours = Math.floor((clamped % 86400) / 3600);
  const minutes = Math.floor((clamped % 3600) / 60);
  const seconds = clamped % 60;
  return `${days}d ${hours}h ${minutes}m ${seconds}s`;
}

/**
 * Classifies fault based on MikroTik & Cloud probe outcomes.
 *
 * Matrix required by specification:
 * - Router unreachable -> "Monitor cannot reach router (result unknown)"
 * - Cloud fails, MikroTik succeeds -> "External/WAN/ISP path issue"
 * - MikroTik fails, Cloud succeeds -> "Internal/LAN/tunnel issue"
 * - Both fail -> "Local/LAN/router/link issue"
 */
export function classifyFault({
  checkSource = "cloud",
  mikrotikOk = null,
  cloudOk = null,
  routerUnreachable = false
}) {
  const src = String(checkSource || "cloud").toLowerCase();

  if (routerUnreachable && (src === "mikrotik" || (src === "both" && cloudOk !== false))) {
    return FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE;
  }

  if (src === "both") {
    if (routerUnreachable) return FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE;
    if (cloudOk === false && mikrotikOk === true) {
      return FAULT_CLASSIFICATIONS.EXTERNAL_WAN_ISP;
    }
    if (mikrotikOk === false && cloudOk === true) {
      return FAULT_CLASSIFICATIONS.INTERNAL_LAN_TUNNEL;
    }
    if (mikrotikOk === false && cloudOk === false) {
      return FAULT_CLASSIFICATIONS.LOCAL_LINK;
    }
    return FAULT_CLASSIFICATIONS.OK;
  }

  if (src === "mikrotik") {
    if (routerUnreachable) return FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE;
    return mikrotikOk === false ? FAULT_CLASSIFICATIONS.MIKROTIK_ONLY_DOWN : FAULT_CLASSIFICATIONS.OK;
  }

  return cloudOk === false ? FAULT_CLASSIFICATIONS.CLOUD_ONLY_DOWN : FAULT_CLASSIFICATIONS.OK;
}

/**
 * Determines tone category ("urgent" | "standard" | "soft") for an alert event.
 */
export function resolveToneCategory({ eventType, critical = false }) {
  const t = String(eventType || "").toLowerCase();
  if (t === "zone_down" || t === "escalation") return "urgent";
  if (t === "down" && critical) return "urgent";
  if (t === "down") return "standard";
  return "soft"; // up / zone_up / restored
}

/**
 * Builds human-readable alert text with exact YYYY-MM-DD HH:MM:SS timestamps and Xd Xh Xm Xs duration.
 */
export function buildAlertMessage({
  type,
  entityName,
  entityType,
  zoneName = "",
  address = "",
  timestampMs,
  durationSeconds = 0,
  faultClassification = "",
  muteReason = "",
  upstreamReason = false,
  affectedCount = 0,
  timezone = "Asia/Kolkata"
}) {
  const timeStr = formatDateTimeInTz(timestampMs, timezone);
  const zoneLine = zoneName ? `\nZone: ${zoneName}` : "";
  const addrLine = address ? `\nAddress: ${address}` : "";

  if (type === "zone_down") {
    const headline = upstreamReason
      ? `🔴 Zone DOWN: upstream gateway unreachable`
      : `🔴 Zone DOWN: ${zoneName || entityName}`;
    return (
      `${headline}\n` +
      `Zone: ${zoneName || entityName}\n` +
      (affectedCount > 0 ? `Affected nodes/sessions: ${affectedCount}\n` : "") +
      (muteReason ? `Reason: ${muteReason}\n` : "") +
      (faultClassification ? `Fault: ${faultClassification}\n` : "") +
      `Time: ${timeStr} (${timezone})`
    );
  }

  if (type === "zone_up") {
    return (
      `🟢 Zone UP: ${zoneName || entityName}\n` +
      `All muted nodes/sessions recovered after grace period.\n` +
      `Time: ${timeStr} (${timezone})\n` +
      `Total Downtime: ${formatDowntimeDuration(durationSeconds)}`
    );
  }

  if (type === "escalation") {
    return (
      `🚨 ESCALATION (Unacknowledged): ${entityName}\n` +
      `Type: ${String(entityType || "target").toUpperCase()}` +
      zoneLine +
      addrLine +
      (faultClassification ? `\nFault: ${faultClassification}` : "") +
      `\nDown Duration: ${formatDowntimeDuration(durationSeconds)}\n` +
      `Escalated At: ${timeStr} (${timezone})`
    );
  }

  if (type === "up") {
    return (
      `🟢 UP / Restored: ${entityName}\n` +
      `Type: ${String(entityType || "target").toUpperCase()}` +
      zoneLine +
      addrLine +
      `\nRecovered At: ${timeStr} (${timezone})\n` +
      `Total Downtime: ${formatDowntimeDuration(durationSeconds)}`
    );
  }

  // Default: individual DOWN
  return (
    `🔴 DOWN: ${entityName}\n` +
    `Type: ${String(entityType || "target").toUpperCase()}` +
    zoneLine +
    addrLine +
    (faultClassification ? `\nFault: ${faultClassification}` : "") +
    `\nDown At: ${timeStr} (${timezone})`
  );
}

/**
 * Builds mobile push payloads for FCM (Android) and APNs (iOS)
 * with consistent fields and event type used for tone/channel selection.
 */
export function buildPushPayloads({
  incidentId,
  eventType,
  entityType,
  entityId,
  entityName,
  zoneId = "",
  zoneName = "",
  faultClassification = "",
  timestampMs,
  durationSeconds = 0,
  title,
  body,
  toneCategory,
  toneSettings = {}
}) {
  const category = toneCategory || resolveToneCategory({ eventType });
  const channelMap = {
    urgent: "monitor_urgent",
    standard: "monitor_standard",
    soft: "monitor_soft"
  };
  const modeKey = `${category}Mode`;
  const deliveryMode = String(toneSettings[modeKey] || "sound"); // sound | vibrate | mute
  const soundName =
    deliveryMode === "sound"
      ? String(toneSettings[category] || (category === "urgent" ? "urgent_alarm" : category === "standard" ? "standard_chime" : "soft_ping"))
      : "";

  const sharedData = {
    module: "monitor",
    incidentId: String(incidentId || ""),
    eventType: String(eventType || "down"),
    entityType: String(entityType || "target"),
    entityId: String(entityId || ""),
    entityName: String(entityName || ""),
    zoneId: String(zoneId || ""),
    zoneName: String(zoneName || ""),
    faultClassification: String(faultClassification || ""),
    toneCategory: category,
    deliveryMode,
    timestampUtcMs: String(Number(timestampMs) || Date.now()),
    durationSeconds: String(Math.max(0, Math.floor(Number(durationSeconds) || 0))),
    actions: "ACKNOWLEDGE,SNOOZE_15M,SNOOZE_30M,SNOOZE_1H"
  };

  const baseChannel = channelMap[category] || "monitor_standard";
  const resolvedChannelId = deliveryMode === "sound" ? baseChannel : `${baseChannel}_${deliveryMode}`;

  const fcm = {
    notification: {
      title,
      body
    },
    android: {
      priority: category === "urgent" ? "HIGH" : "NORMAL",
      notification: {
        channel_id: resolvedChannelId,
        sound: deliveryMode === "sound" ? soundName : undefined,
        default_vibrate_timings: deliveryMode === "vibrate",
        notification_priority: category === "urgent" ? "PRIORITY_MAX" : category === "standard" ? "PRIORITY_HIGH" : "PRIORITY_DEFAULT",
        click_action: "MONITOR_INCIDENT_ACTION"
      }
    },
    data: sharedData
  };

  const apns = {
    aps: {
      alert: {
        title,
        body
      },
      sound:
        deliveryMode !== "sound"
          ? undefined
          : category === "urgent"
            ? { critical: 1, name: `${soundName || "default"}.caf`, volume: 1.0 }
            : `${soundName || "default"}.caf`,
      "interruption-level": category === "urgent" ? "critical" : category === "standard" ? "time-sensitive" : "active",
      category: "MONITOR_ALERT_ACTIONS"
    },
    ...sharedData
  };

  return { fcm, apns, toneCategory: category, deliveryMode, soundName };
}
