import { classifyFault, FAULT_CLASSIFICATIONS } from "./formatter.js";
import { fetchMikroTikPppState, runMikroTikPing } from "./mikrotikClient.js";
import { runCloudProbe } from "./cloudProber.js";
import { dispatchMonitorAlert } from "./alerts.js";
import { broadcastMonitorEvent } from "./sseHub.js";

export const DEFAULT_MONITOR_SETTINGS = Object.freeze({
  timezone: "Asia/Kolkata",
  pollIntervalSeconds: 30,
  escalationTimeoutMinutes: 10,
  escalationTargetChatId: "",
  alertChatId: "",
  webhookUrl: "",
  discordWebhookUrl: "",
  slackWebhookUrl: "",
  tones: {
    urgent: "urgent_alarm",
    standard: "standard_chime",
    soft: "soft_ping",
    urgentMode: "sound",
    standardMode: "sound",
    softMode: "sound"
  },
  permissions: {
    acknowledgeRoles: ["owner", "admin", "operator"],
    maintenanceEditRoles: ["owner", "admin"]
  }
});

export function stateKeyFor(entityType, entityId) {
  return `${entityType}_${entityId}`;
}

// ---- Timezone-aware Maintenance Window Evaluation ----

function getLocalDowAndMinutes(epochMs, timezone = "Asia/Kolkata") {
  const d = new Date(epochMs);
  let tz = String(timezone || "Asia/Kolkata").trim() || "Asia/Kolkata";
  try {
    const parts = new Intl.DateTimeFormat("en-GB", {
      timeZone: tz,
      weekday: "short",
      hour: "2-digit",
      minute: "2-digit",
      hour12: false
    }).formatToParts(d);
    const map = Object.fromEntries(parts.map((p) => [p.type, p.value]));
    const dowMap = { Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6, Sun: 7 };
    const dow = dowMap[map.weekday] || 1;
    const hour = map.hour === "24" ? 0 : Number(map.hour);
    const minute = Number(map.minute);
    return { dow, minutesOfDay: hour * 60 + minute };
  } catch {
    const jsDay = d.getUTCDay();
    return { dow: jsDay === 0 ? 7 : jsDay, minutesOfDay: d.getUTCHours() * 60 + d.getUTCMinutes() };
  }
}

function parseHhMm(str) {
  const m = String(str || "").trim().match(/^(\d{1,2}):(\d{2})$/);
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h < 0 || h > 23 || min < 0 || min > 59) return null;
  return h * 60 + min;
}

/**
 * Checks whether a single maintenance window is active at `nowMs`.
 */
export function isWindowActiveAt(win, nowMs) {
  if (!win || win.enabled === false) return false;
  const recurrence = String(win.recurrence || "once").toLowerCase();

  if (recurrence === "once") {
    const startMs = Number(win.startAtMs || (win.startTime ? Date.parse(win.startTime) : 0));
    const endMs = Number(win.endAtMs || (win.endTime ? Date.parse(win.endTime) : 0));
    if (!Number.isFinite(startMs) || !Number.isFinite(endMs) || endMs <= startMs) return false;
    return nowMs >= startMs && nowMs <= endMs;
  }

  // Weekly recurrence in configured timezone
  const startMin = parseHhMm(win.startTime);
  const endMin = parseHhMm(win.endTime);
  if (startMin === null || endMin === null) return false;
  const days = Array.isArray(win.daysOfWeek) ? win.daysOfWeek.map(Number) : [];
  if (!days.length) return false;

  const { dow, minutesOfDay } = getLocalDowAndMinutes(nowMs, win.timezone || "Asia/Kolkata");
  if (startMin <= endMin) {
    return days.includes(dow) && minutesOfDay >= startMin && minutesOfDay <= endMin;
  }
  // Overnight window (e.g., 23:00 to 02:00)
  const prevDow = dow === 1 ? 7 : dow - 1;
  return (
    (days.includes(dow) && minutesOfDay >= startMin) ||
    (days.includes(prevDow) && minutesOfDay <= endMin)
  );
}

/**
 * Checks if any maintenance window applies to a given entity (scoped by zone or router).
 */
export function findActiveMaintenanceWindow(windows, { zoneId = "", routerId = "" }, nowMs) {
  for (const w of windows || []) {
    if (!isWindowActiveAt(w, nowMs)) continue;
    if (w.scopeType === "zone" && zoneId && w.scopeId === zoneId) return w;
    if (w.scopeType === "router" && routerId && w.scopeId === routerId) return w;
  }
  return null;
}

/**
 * Checks if an entity (or its zone) is currently snoozed at `nowMs`.
 */
export function findActiveSnooze(snoozes, { entityType, entityId, zoneId = "" }, nowMs) {
  for (const s of snoozes || []) {
    if (Number(s.untilMs || 0) <= nowMs) continue;
    if (s.entityType === entityType && s.entityId === entityId) return s;
    if (zoneId && s.entityType === "zone" && s.entityId === zoneId) return s;
  }
  return null;
}

// ---- Dual-Source Target Probe Evaluation ----

/**
 * Evaluates raw MikroTik and Cloud probe results into { outcome: "UP"|"FAIL"|"UNKNOWN", faultClassification, detail }.
 * Enforces the safety invariant: if a router is unreachable, NEVER mark downstream MikroTik targets DOWN.
 */
export function evaluateTargetSources(target, { mikrotikRes = null, cloudRes = null }) {
  const checkSource = String(target.checkSource || "cloud").toLowerCase();
  const combinedRule = String(target.combinedRule || "all_fail").toLowerCase();

  const routerUnreachable = Boolean(mikrotikRes?.routerUnreachable);
  const mikrotikOk = mikrotikRes ? (routerUnreachable ? null : Boolean(mikrotikRes.ok)) : null;
  const cloudOk = cloudRes ? Boolean(cloudRes.ok) : null;

  if (checkSource === "mikrotik") {
    if (routerUnreachable) {
      return {
        outcome: "UNKNOWN",
        routerUnreachable: true,
        mikrotikOk: null,
        cloudOk: null,
        latencyMs: null,
        faultClassification: FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE,
        detail: mikrotikRes?.detail || "ROUTER_UNREACHABLE"
      };
    }
    const ok = Boolean(mikrotikOk);
    return {
      outcome: ok ? "UP" : "FAIL",
      routerUnreachable: false,
      mikrotikOk: ok,
      cloudOk: null,
      latencyMs: mikrotikRes?.latencyMs ?? null,
      faultClassification: classifyFault({ checkSource, mikrotikOk: ok, routerUnreachable: false }),
      detail: mikrotikRes?.detail || (ok ? "MikroTik OK" : "MikroTik failed")
    };
  }

  if (checkSource === "cloud") {
    const ok = Boolean(cloudOk);
    return {
      outcome: ok ? "UP" : "FAIL",
      routerUnreachable: false,
      mikrotikOk: null,
      cloudOk: ok,
      latencyMs: cloudRes?.latencyMs ?? null,
      faultClassification: classifyFault({ checkSource, cloudOk: ok }),
      detail: cloudRes?.detail || (ok ? "Cloud OK" : "Cloud failed")
    };
  }

  // checkSource === "both"
  if (routerUnreachable) {
    // Under all_fail or any_fail, never falsely declare DOWN due to router unreachability
    if (combinedRule === "any_fail" && cloudOk === false) {
      return {
        outcome: "FAIL",
        routerUnreachable: true,
        mikrotikOk: null,
        cloudOk: false,
        latencyMs: null,
        faultClassification: FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE,
        detail: `Cloud failed; Router unreachable (${mikrotikRes?.detail || ""})`
      };
    }
    return {
      outcome: "UNKNOWN",
      routerUnreachable: true,
      mikrotikOk: null,
      cloudOk,
      latencyMs: cloudRes?.latencyMs ?? null,
      faultClassification: FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE,
      detail: `Router unreachable (${mikrotikRes?.detail || "timeout"}); Cloud: ${cloudOk ? "OK" : "FAIL"}`
    };
  }

  const isFail =
    combinedRule === "any_fail"
      ? mikrotikOk === false || cloudOk === false
      : mikrotikOk === false && cloudOk === false;

  return {
    outcome: isFail ? "FAIL" : "UP",
    routerUnreachable: false,
    mikrotikOk,
    cloudOk,
    latencyMs: cloudRes?.latencyMs ?? mikrotikRes?.latencyMs ?? null,
    faultClassification: classifyFault({ checkSource: "both", mikrotikOk, cloudOk, routerUnreachable: false }),
    detail: `MikroTik: ${mikrotikOk ? "OK" : "FAIL"} | Cloud: ${cloudOk ? "OK" : "FAIL"}`
  };
}

/**
 * Pure flap-threshold state transition helper.
 * Preserves downSinceMs and prevents false DOWN on router unreachable ("UNKNOWN").
 */
export function computeNextEntityState(prevState, evalResult, thresholds, nowMs) {
  const prev = prevState || {
    status: "UP",
    consecutiveFailures: 0,
    consecutiveSuccesses: 0,
    downSinceMs: null,
    activeIncidentId: null,
    mutedByZone: false,
    muteReason: null
  };

  const failThreshold = Math.max(1, Number(thresholds?.consecutiveFailuresToDown ?? 3));
  const upThreshold = Math.max(1, Number(thresholds?.consecutiveSuccessesToUp ?? 2));

  if (evalResult.outcome === "UNKNOWN") {
    // CRITICAL INVARIANT: Router unreachable MUST NOT mark entity DOWN or start downtime timers!
    return {
      next: {
        ...prev,
        status: prev.status === "DOWN" ? "DOWN" : "UNKNOWN",
        lastResult: evalResult,
        lastCheckedAtMs: nowMs
      },
      transition: "NONE"
    };
  }

  if (evalResult.outcome === "FAIL") {
    const nextFails = Number(prev.consecutiveFailures || 0) + 1;
    if (prev.status !== "DOWN" && nextFails >= failThreshold) {
      return {
        next: {
          ...prev,
          status: "DOWN",
          consecutiveFailures: nextFails,
          consecutiveSuccesses: 0,
          downSinceMs: prev.downSinceMs || nowMs,
          lastResult: evalResult,
          lastCheckedAtMs: nowMs
        },
        transition: "BECAME_DOWN"
      };
    }
    return {
      next: {
        ...prev,
        status: prev.status === "DOWN" ? "DOWN" : "UP",
        consecutiveFailures: nextFails,
        consecutiveSuccesses: 0,
        lastResult: evalResult,
        lastCheckedAtMs: nowMs
      },
      transition: "NONE"
    };
  }

  // evalResult.outcome === "UP"
  const nextSucc = Number(prev.consecutiveSuccesses || 0) + 1;
  if (prev.status === "DOWN" && nextSucc >= upThreshold) {
    return {
      next: {
        ...prev,
        status: "UP",
        consecutiveFailures: 0,
        consecutiveSuccesses: nextSucc,
        downSinceMs: null,
        lastResult: evalResult,
        lastCheckedAtMs: nowMs
      },
      transition: "BECAME_UP"
    };
  }

  return {
    next: {
      ...prev,
      status: prev.status === "DOWN" ? "DOWN" : "UP",
      consecutiveFailures: 0,
      consecutiveSuccesses: nextSucc,
      lastResult: evalResult,
      lastCheckedAtMs: nowMs
    },
    transition: "NONE"
  };
}

function formatMuteWindowLabel(seconds) {
  const s = Math.max(1, Number(seconds) || 300);
  if (s % 60 === 0) return `${s / 60}m`;
  return `${s}s`;
}

// ---- Core Evaluation Tick (Injectable Store + Probers for Unit Tests & Cloud Run) ----

export async function runMonitorTickForUser({
  uid,
  store,
  probers = null,
  alertSender = dispatchMonitorAlert,
  onEvent = (eventName, payload) => broadcastMonitorEvent(uid, eventName, payload),
  nowMs = Date.now()
}) {
  const [
    routers,
    zones,
    targets,
    pppSessions,
    maintenanceWindows,
    snoozes,
    statesMap,
    openIncidents,
    settings,
    botConfig
  ] = await Promise.all([
    store.listRouters(),
    store.listZones(),
    store.listTargets(),
    store.listPppSessions(),
    store.listMaintenanceWindows(),
    store.listSnoozes(),
    store.getStatesMap(),
    store.listOpenIncidents(),
    store.getSettings(),
    store.getBotConfig()
  ]);

  const mergedSettings = {
    ...DEFAULT_MONITOR_SETTINGS,
    ...(settings || {}),
    tones: { ...DEFAULT_MONITOR_SETTINGS.tones, ...(settings?.tones || {}) },
    permissions: { ...DEFAULT_MONITOR_SETTINGS.permissions, ...(settings?.permissions || {}) }
  };

  const routerById = new Map(routers.map((r) => [r.id, r]));
  const zoneById = new Map(zones.map((z) => [z.id, z]));
  const openIncidentById = new Map(openIncidents.map((inc) => [inc.id, inc]));

  const pingMikroTik = probers?.pingMikroTik || runMikroTikPing;
  const fetchPpp = probers?.fetchPpp || fetchMikroTikPppState;
  const probeCloud = probers?.probeCloud || runCloudProbe;

  const stats = {
    targetsChecked: 0,
    pppChecked: 0,
    routersChecked: 0,
    incidentsOpened: 0,
    incidentsResolved: 0,
    alertsSent: 0,
    escalationsSent: 0
  };

  // Helper to emit alert + save alert_event
  async function emitAlert(alertInput) {
    const record = await alertSender({
      event: alertInput,
      settings: mergedSettings,
      botConfig
    });
    const saved = await store.createAlertEvent(record);
    stats.alertsSent++;
    onEvent("alert", saved);
    return saved;
  }

  // Helper to open/update zone mute state & emit Zone DOWN when triggered
  async function handleZoneDownEvent({ zone, childEntityKey, childEntityName, childIncident, upstreamTriggered, faultClassification }) {
    const zKey = stateKeyFor("zone", zone.id);
    const zState = statesMap.get(zKey) || {
      entityType: "zone",
      entityId: zone.id,
      status: "UP",
      zoneWindowOpenedAtMs: null,
      zoneDownEntityIds: [],
      zoneMuted: false,
      zoneUpstreamDown: false,
      recoveryGraceStartedAtMs: null,
      downSinceMs: null,
      activeIncidentId: null
    };

    const windowMs = Math.max(10, Number(zone.muteWindowSeconds ?? 300)) * 1000;
    const threshold = Math.max(1, Number(zone.zoneMuteThreshold ?? 2));
    const maintWin = findActiveMaintenanceWindow(maintenanceWindows, { zoneId: zone.id }, nowMs);
    const snooze = findActiveSnooze(snoozes, { entityType: "zone", entityId: zone.id }, nowMs);

    // Any node dropping cancels a pending recovery grace timer immediately!
    zState.recoveryGraceStartedAtMs = null;

    if (upstreamTriggered) {
      const muteReason = "Upstream gateway unreachable";
      const wasMuted = Boolean(zState.zoneMuted);
      zState.zoneMuted = true;
      zState.zoneUpstreamDown = true;
      zState.status = "DOWN";
      zState.downSinceMs = zState.downSinceMs || nowMs;
      zState.zoneWindowOpenedAtMs = zState.zoneWindowOpenedAtMs || nowMs;
      const set = new Set(zState.zoneDownEntityIds || []);
      set.add(childEntityKey);
      zState.zoneDownEntityIds = Array.from(set);

      if (!wasMuted) {
        const zoneInc = await store.createIncident({
          entityType: "zone",
          entityId: zone.id,
          entityName: zone.name,
          zoneId: zone.id,
          routerId: null,
          downAtMs: nowMs,
          upAtMs: null,
          durationSeconds: null,
          muteReason,
          maintenanceActive: Boolean(maintWin),
          faultClassification: FAULT_CLASSIFICATIONS.ZONE_UPSTREAM,
          acknowledgedBy: null,
          acknowledgedAtMs: null,
          escalatedAtMs: null,
          affectedEntityCount: zState.zoneDownEntityIds.length,
          status: "OPEN"
        });
        zState.activeIncidentId = zoneInc.id;
        openIncidentById.set(zoneInc.id, zoneInc);
        stats.incidentsOpened++;

        if (!maintWin && !snooze) {
          await emitAlert({
            incidentId: zoneInc.id,
            entityType: "zone",
            entityId: zone.id,
            entityName: zone.name,
            zoneId: zone.id,
            zoneName: zone.name,
            type: "zone_down",
            sentAtMs: nowMs,
            faultClassification: FAULT_CLASSIFICATIONS.ZONE_UPSTREAM,
            muteReason,
            upstreamReason: true,
            affectedCount: zState.zoneDownEntityIds.length,
            critical: true
          });
        }
      }
      zState.lastCheckedAtMs = nowMs;
      statesMap.set(zKey, zState);
      await store.saveState(zKey, zState);
      return { suppressed: true, muteReason };
    }

    // Already muted (either via upstream or window threshold) -> suppress child alert
    if (zState.zoneMuted) {
      const set = new Set(zState.zoneDownEntityIds || []);
      set.add(childEntityKey);
      zState.zoneDownEntityIds = Array.from(set);
      const muteReason = zState.zoneUpstreamDown
        ? "Upstream gateway unreachable"
        : `${zState.zoneDownEntityIds.length} nodes down within ${formatMuteWindowLabel(zone.muteWindowSeconds)} window`;

      if (zState.activeIncidentId && openIncidentById.has(zState.activeIncidentId)) {
        const zInc = openIncidentById.get(zState.activeIncidentId);
        zInc.affectedEntityCount = zState.zoneDownEntityIds.length;
        zInc.muteReason = muteReason;
        await store.updateIncident(zInc.id, {
          affectedEntityCount: zInc.affectedEntityCount,
          muteReason
        });
      }
      zState.lastCheckedAtMs = nowMs;
      statesMap.set(zKey, zState);
      await store.saveState(zKey, zState);
      return { suppressed: true, muteReason };
    }

    // Sliding correlation window check
    if (!zState.zoneWindowOpenedAtMs || nowMs - zState.zoneWindowOpenedAtMs > windowMs) {
      zState.zoneWindowOpenedAtMs = nowMs;
      zState.zoneDownEntityIds = [childEntityKey];
    } else {
      const set = new Set(zState.zoneDownEntityIds || []);
      set.add(childEntityKey);
      zState.zoneDownEntityIds = Array.from(set);
    }

    if (zState.zoneDownEntityIds.length >= threshold) {
      const muteReason = `${zState.zoneDownEntityIds.length} nodes down within ${formatMuteWindowLabel(zone.muteWindowSeconds)} window`;
      zState.zoneMuted = true;
      zState.status = "DOWN";
      zState.downSinceMs = nowMs;

      const zoneInc = await store.createIncident({
        entityType: "zone",
        entityId: zone.id,
        entityName: zone.name,
        zoneId: zone.id,
        routerId: null,
        downAtMs: nowMs,
        upAtMs: null,
        durationSeconds: null,
        muteReason,
        maintenanceActive: Boolean(maintWin),
        faultClassification: faultClassification || FAULT_CLASSIFICATIONS.ZONE_MULTI_NODE,
        acknowledgedBy: null,
        acknowledgedAtMs: null,
        escalatedAtMs: null,
        affectedEntityCount: zState.zoneDownEntityIds.length,
        status: "OPEN"
      });
      zState.activeIncidentId = zoneInc.id;
      openIncidentById.set(zoneInc.id, zoneInc);
      stats.incidentsOpened++;

      if (!maintWin && !snooze) {
        await emitAlert({
          incidentId: zoneInc.id,
          entityType: "zone",
          entityId: zone.id,
          entityName: zone.name,
          zoneId: zone.id,
          zoneName: zone.name,
          type: "zone_down",
          sentAtMs: nowMs,
          faultClassification: faultClassification || FAULT_CLASSIFICATIONS.ZONE_MULTI_NODE,
          muteReason,
          upstreamReason: false,
          affectedCount: zState.zoneDownEntityIds.length,
          critical: true
        });
      }

      zState.lastCheckedAtMs = nowMs;
      statesMap.set(zKey, zState);
      await store.saveState(zKey, zState);
      return { suppressed: true, muteReason };
    }

    zState.lastCheckedAtMs = nowMs;
    statesMap.set(zKey, zState);
    await store.saveState(zKey, zState);
    return { suppressed: false, muteReason: null };
  }

  // ---- Step A: Fetch PPP snapshots once per enabled router ----
  const routerPppCache = new Map();
  const routerStatusUpdates = new Map();

  const routersWithPpp = new Set(
    pppSessions.filter((p) => p.enabled !== false && p.routerId).map((p) => p.routerId)
  );
  for (const rId of routersWithPpp) {
    const router = routerById.get(rId);
    if (!router || router.enabled === false) continue;
    stats.routersChecked++;
    const pppRes = await fetchPpp(router);
    routerPppCache.set(rId, pppRes);
    if (pppRes.routerUnreachable) {
      routerStatusUpdates.set(rId, {
        status: pppRes.errorCode === "AUTH_ERROR" ? "AUTH_ERROR" : "UNREACHABLE",
        lastError: pppRes.detail
      });
    } else {
      routerStatusUpdates.set(rId, {
        status: "ONLINE",
        lastSeenAtMs: nowMs,
        lastError: ""
      });
    }
  }

  // ---- Step B: Evaluate Targets (evaluate upstream targets first so upstream mute applies immediately in same tick!) ----
  const upstreamTargetIds = new Set(zones.map((z) => z.upstreamTargetId).filter(Boolean));
  const orderedTargets = [...targets]
    .filter((t) => t.enabled !== false)
    .sort((a, b) => Number(upstreamTargetIds.has(b.id)) - Number(upstreamTargetIds.has(a.id)));

  for (const target of orderedTargets) {
    stats.targetsChecked++;
    const checkSource = String(target.checkSource || "cloud").toLowerCase();
    let mikrotikRes = null;
    let cloudRes = null;

    if (checkSource === "mikrotik" || checkSource === "both") {
      const router = target.routerId ? routerById.get(target.routerId) : null;
      if (!router || router.enabled === false) {
        mikrotikRes = { ok: false, routerUnreachable: true, detail: "Assigned router missing or disabled" };
      } else {
        mikrotikRes = await pingMikroTik(router, target.address, { timeoutMs: target.timeoutMs || 5000 });
        if (mikrotikRes.routerUnreachable) {
          routerStatusUpdates.set(router.id, {
            status: mikrotikRes.errorCode === "AUTH_ERROR" ? "AUTH_ERROR" : "UNREACHABLE",
            lastError: mikrotikRes.detail
          });
        } else {
          routerStatusUpdates.set(router.id, {
            status: "ONLINE",
            lastSeenAtMs: nowMs,
            lastError: ""
          });
        }
      }
    }

    if (checkSource === "cloud" || checkSource === "both") {
      cloudRes = await probeCloud(target);
    }

    const evalRes = evaluateTargetSources(target, { mikrotikRes, cloudRes });
    const sKey = stateKeyFor("target", target.id);
    const prevState = statesMap.get(sKey);
    const { next, transition } = computeNextEntityState(prevState, evalRes, target, nowMs);

    next.entityType = "target";
    next.entityId = target.id;

    const maintWin = findActiveMaintenanceWindow(
      maintenanceWindows,
      { zoneId: target.zoneId, routerId: target.routerId },
      nowMs
    );
    const snooze = findActiveSnooze(
      snoozes,
      { entityType: "target", entityId: target.id, zoneId: target.zoneId },
      nowMs
    );

    if (transition === "BECAME_DOWN") {
      let suppressed = false;
      let muteReason = null;

      // Check if this target is an upstream gateway for any zone(s)
      const dependentZones = zones.filter((z) => z.upstreamTargetId === target.id);
      for (const dz of dependentZones) {
        const res = await handleZoneDownEvent({
          zone: dz,
          childEntityKey: sKey,
          childEntityName: target.name,
          upstreamTriggered: true,
          faultClassification: evalRes.faultClassification
        });
        if (res.suppressed) {
          suppressed = true;
          muteReason = res.muteReason;
        }
      }

      // Check if target belongs to a zone (and wasn't already handled as that zone's upstream)
      if (target.zoneId && zoneById.has(target.zoneId) && !dependentZones.some((z) => z.id === target.zoneId)) {
        const zone = zoneById.get(target.zoneId);
        const res = await handleZoneDownEvent({
          zone,
          childEntityKey: sKey,
          childEntityName: target.name,
          upstreamTriggered: false,
          faultClassification: evalRes.faultClassification
        });
        if (res.suppressed) {
          suppressed = true;
          muteReason = res.muteReason;
        }
      }

      const inc = await store.createIncident({
        entityType: "target",
        entityId: target.id,
        entityName: target.name,
        zoneId: target.zoneId || null,
        routerId: target.routerId || null,
        downAtMs: next.downSinceMs,
        upAtMs: null,
        durationSeconds: null,
        muteReason,
        maintenanceActive: Boolean(maintWin),
        faultClassification: evalRes.faultClassification,
        acknowledgedBy: null,
        acknowledgedAtMs: null,
        escalatedAtMs: null,
        status: "OPEN"
      });
      next.activeIncidentId = inc.id;
      next.mutedByZone = suppressed;
      next.muteReason = muteReason;
      openIncidentById.set(inc.id, inc);
      stats.incidentsOpened++;

      if (!suppressed && !maintWin && !snooze) {
        await emitAlert({
          incidentId: inc.id,
          entityType: "target",
          entityId: target.id,
          entityName: target.name,
          zoneId: target.zoneId || "",
          zoneName: target.zoneId ? zoneById.get(target.zoneId)?.name || "" : "",
          address: target.address,
          type: "down",
          sentAtMs: nowMs,
          faultClassification: evalRes.faultClassification,
          critical: Boolean(target.critical)
        });
      }
      onEvent("state_change", { entityType: "target", entityId: target.id, status: "DOWN", incidentId: inc.id });
    } else if (transition === "BECAME_UP") {
      const incId = prevState?.activeIncidentId;
      const openInc = incId ? openIncidentById.get(incId) : null;
      const downAtMs = openInc?.downAtMs || prevState?.downSinceMs || nowMs;
      const durationSeconds = Math.max(0, Math.floor((nowMs - downAtMs) / 1000));

      if (openInc) {
        await store.updateIncident(openInc.id, {
          upAtMs: nowMs,
          durationSeconds,
          status: "RESOLVED"
        });
        openIncidentById.delete(openInc.id);
        stats.incidentsResolved++;
      }

      const wasMutedByZone = Boolean(prevState?.mutedByZone);
      const wasMaintIncident = Boolean(openInc?.maintenanceActive);
      next.activeIncidentId = null;
      next.mutedByZone = false;
      next.muteReason = null;

      if (!wasMutedByZone && !wasMaintIncident && !maintWin && !snooze) {
        await emitAlert({
          incidentId: incId || `res_${target.id}_${nowMs}`,
          entityType: "target",
          entityId: target.id,
          entityName: target.name,
          zoneId: target.zoneId || "",
          zoneName: target.zoneId ? zoneById.get(target.zoneId)?.name || "" : "",
          address: target.address,
          type: "up",
          sentAtMs: nowMs,
          durationSeconds
        });
      }
      onEvent("state_change", { entityType: "target", entityId: target.id, status: "UP", durationSeconds });
    }

    statesMap.set(sKey, next);
    await store.saveState(sKey, next);
  }

  // ---- Step C: Evaluate PPP Sessions ----
  for (const session of pppSessions.filter((p) => p.enabled !== false)) {
    stats.pppChecked++;
    const pppRes = routerPppCache.get(session.routerId);
    const sKey = stateKeyFor("ppp", session.id);
    const prevState = statesMap.get(sKey);

    let evalRes;
    if (!pppRes || pppRes.routerUnreachable) {
      evalRes = {
        outcome: "UNKNOWN",
        routerUnreachable: true,
        faultClassification: FAULT_CLASSIFICATIONS.ROUTER_UNREACHABLE,
        detail: pppRes?.detail || "ROUTER_UNREACHABLE"
      };
    } else {
      const activeMatch = (pppRes.active || []).find((a) => a.name === session.username);
      evalRes = activeMatch
        ? {
            outcome: "UP",
            routerUnreachable: false,
            remoteAddress: activeMatch.address || "",
            uptime: activeMatch.uptime || "",
            faultClassification: FAULT_CLASSIFICATIONS.OK,
            detail: `PPP active (${activeMatch.address || "connected"})`
          }
        : {
            outcome: "FAIL",
            routerUnreachable: false,
            faultClassification: FAULT_CLASSIFICATIONS.PPP_OFFLINE,
            detail: `PPP session '${session.username}' offline`
          };
    }

    // PPP sessions default to 1-check or configurable threshold (default 2 failures to avoid brief reconnect blips, 1 success to recover)
    const { next, transition } = computeNextEntityState(
      prevState,
      evalRes,
      {
        consecutiveFailuresToDown: session.consecutiveFailuresToDown ?? 1,
        consecutiveSuccessesToUp: session.consecutiveSuccessesToUp ?? 1
      },
      nowMs
    );
    next.entityType = "ppp";
    next.entityId = session.id;

    const maintWin = findActiveMaintenanceWindow(
      maintenanceWindows,
      { zoneId: session.zoneId, routerId: session.routerId },
      nowMs
    );
    const snooze = findActiveSnooze(
      snoozes,
      { entityType: "ppp", entityId: session.id, zoneId: session.zoneId },
      nowMs
    );

    if (transition === "BECAME_DOWN") {
      let suppressed = false;
      let muteReason = null;
      if (session.zoneId && zoneById.has(session.zoneId)) {
        const res = await handleZoneDownEvent({
          zone: zoneById.get(session.zoneId),
          childEntityKey: sKey,
          childEntityName: session.username,
          upstreamTriggered: false,
          faultClassification: evalRes.faultClassification
        });
        suppressed = res.suppressed;
        muteReason = res.muteReason;
      }

      const inc = await store.createIncident({
        entityType: "ppp",
        entityId: session.id,
        entityName: `PPP: ${session.username}`,
        zoneId: session.zoneId || null,
        routerId: session.routerId || null,
        downAtMs: next.downSinceMs,
        upAtMs: null,
        durationSeconds: null,
        muteReason,
        maintenanceActive: Boolean(maintWin),
        faultClassification: evalRes.faultClassification,
        acknowledgedBy: null,
        acknowledgedAtMs: null,
        escalatedAtMs: null,
        status: "OPEN"
      });
      next.activeIncidentId = inc.id;
      next.mutedByZone = suppressed;
      next.muteReason = muteReason;
      openIncidentById.set(inc.id, inc);
      stats.incidentsOpened++;

      if (!suppressed && !maintWin && !snooze) {
        await emitAlert({
          incidentId: inc.id,
          entityType: "ppp",
          entityId: session.id,
          entityName: `PPP: ${session.username}`,
          zoneId: session.zoneId || "",
          zoneName: session.zoneId ? zoneById.get(session.zoneId)?.name || "" : "",
          type: "down",
          sentAtMs: nowMs,
          faultClassification: evalRes.faultClassification,
          critical: Boolean(session.critical)
        });
      }
      onEvent("state_change", { entityType: "ppp", entityId: session.id, status: "DOWN", incidentId: inc.id });
    } else if (transition === "BECAME_UP") {
      const incId = prevState?.activeIncidentId;
      const openInc = incId ? openIncidentById.get(incId) : null;
      const downAtMs = openInc?.downAtMs || prevState?.downSinceMs || nowMs;
      const durationSeconds = Math.max(0, Math.floor((nowMs - downAtMs) / 1000));

      if (openInc) {
        await store.updateIncident(openInc.id, {
          upAtMs: nowMs,
          durationSeconds,
          status: "RESOLVED"
        });
        openIncidentById.delete(openInc.id);
        stats.incidentsResolved++;
      }

      const wasMutedByZone = Boolean(prevState?.mutedByZone);
      const wasMaintIncident = Boolean(openInc?.maintenanceActive);
      next.activeIncidentId = null;
      next.mutedByZone = false;
      next.muteReason = null;

      if (!wasMutedByZone && !wasMaintIncident && !maintWin && !snooze) {
        await emitAlert({
          incidentId: incId || `res_ppp_${session.id}_${nowMs}`,
          entityType: "ppp",
          entityId: session.id,
          entityName: `PPP: ${session.username}`,
          zoneId: session.zoneId || "",
          zoneName: session.zoneId ? zoneById.get(session.zoneId)?.name || "" : "",
          type: "up",
          sentAtMs: nowMs,
          durationSeconds
        });
      }
      onEvent("state_change", { entityType: "ppp", entityId: session.id, status: "UP", durationSeconds });
    }

    await store.updatePppSessionStatus(session.id, {
      status: next.status,
      downSinceMs: next.downSinceMs,
      remoteAddress: evalRes.remoteAddress || session.remoteAddress || "",
      uptime: evalRes.uptime || session.uptime || "",
      lastCheckedAtMs: nowMs
    });

    statesMap.set(sKey, next);
    await store.saveState(sKey, next);
  }

  // ---- Step D: Persist Router Statuses ----
  for (const [rId, patch] of routerStatusUpdates.entries()) {
    await store.updateRouterStatus(rId, patch);
  }

  // ---- Step E: Evaluate Zone Recovery Grace Periods ----
  for (const zone of zones) {
    const zKey = stateKeyFor("zone", zone.id);
    const zState = statesMap.get(zKey);
    if (!zState || !zState.zoneMuted) continue;

    // Collect all member keys belonging to this zone + its upstream target
    const memberKeys = [];
    if (zone.upstreamTargetId) memberKeys.push(stateKeyFor("target", zone.upstreamTargetId));
    for (const t of targets) {
      if (t.enabled !== false && t.zoneId === zone.id) memberKeys.push(stateKeyFor("target", t.id));
    }
    for (const p of pppSessions) {
      if (p.enabled !== false && p.zoneId === zone.id) memberKeys.push(stateKeyFor("ppp", p.id));
    }

    const anyDown = memberKeys.some((k) => statesMap.get(k)?.status === "DOWN");
    const graceMs = Math.max(0, Number(zone.recoveryGraceSeconds ?? 45)) * 1000;

    if (anyDown) {
      // Cancel pending Zone UP if any node went DOWN during grace period
      if (zState.recoveryGraceStartedAtMs !== null) {
        zState.recoveryGraceStartedAtMs = null;
        zState.lastCheckedAtMs = nowMs;
        statesMap.set(zKey, zState);
        await store.saveState(zKey, zState);
      }
      continue;
    }

    // All nodes are UP! Start or evaluate recovery grace timer
    if (!zState.recoveryGraceStartedAtMs) {
      zState.recoveryGraceStartedAtMs = nowMs;
      zState.lastCheckedAtMs = nowMs;
      statesMap.set(zKey, zState);
      await store.saveState(zKey, zState);
      if (graceMs > 0) continue;
    }

    if (nowMs - zState.recoveryGraceStartedAtMs >= graceMs) {
      const zInc = zState.activeIncidentId ? openIncidentById.get(zState.activeIncidentId) : null;
      const downAtMs = zInc?.downAtMs || zState.downSinceMs || nowMs;
      const durationSeconds = Math.max(0, Math.floor((nowMs - downAtMs) / 1000));

      if (zInc) {
        await store.updateIncident(zInc.id, {
          upAtMs: nowMs,
          durationSeconds,
          status: "RESOLVED"
        });
        openIncidentById.delete(zInc.id);
        stats.incidentsResolved++;
      }

      const maintWin = findActiveMaintenanceWindow(maintenanceWindows, { zoneId: zone.id }, nowMs);
      const snooze = findActiveSnooze(snoozes, { entityType: "zone", entityId: zone.id }, nowMs);
      const wasMaint = Boolean(zInc?.maintenanceActive);

      zState.zoneMuted = false;
      zState.zoneUpstreamDown = false;
      zState.status = "UP";
      zState.downSinceMs = null;
      zState.zoneWindowOpenedAtMs = null;
      zState.zoneDownEntityIds = [];
      zState.recoveryGraceStartedAtMs = null;
      zState.activeIncidentId = null;
      zState.lastCheckedAtMs = nowMs;
      statesMap.set(zKey, zState);
      await store.saveState(zKey, zState);

      if (!wasMaint && !maintWin && !snooze) {
        await emitAlert({
          incidentId: zInc?.id || `zone_up_${zone.id}_${nowMs}`,
          entityType: "zone",
          entityId: zone.id,
          entityName: zone.name,
          zoneId: zone.id,
          zoneName: zone.name,
          type: "zone_up",
          sentAtMs: nowMs,
          durationSeconds
        });
      }
      onEvent("state_change", { entityType: "zone", entityId: zone.id, status: "UP", durationSeconds });
    }
  }

  // ---- Step F: Evaluate Unacknowledged Escalation Timers ----
  const escTimeoutMs = Math.max(1, Number(mergedSettings.escalationTimeoutMinutes ?? 10)) * 60_000;
  for (const inc of openIncidentById.values()) {
    if (inc.status !== "OPEN") continue;
    if (inc.acknowledgedAtMs || inc.escalatedAtMs) continue;
    if (inc.maintenanceActive) continue;
    // Skip suppressed child incidents (only escalate primary unmuted DOWN or Zone DOWN)
    if (inc.entityType !== "zone" && inc.muteReason) continue;

    const snooze = findActiveSnooze(
      snoozes,
      { entityType: inc.entityType, entityId: inc.entityId, zoneId: inc.zoneId || "" },
      nowMs
    );
    if (snooze) continue;

    if (nowMs - Number(inc.downAtMs || nowMs) >= escTimeoutMs) {
      const durationSeconds = Math.max(0, Math.floor((nowMs - Number(inc.downAtMs || nowMs)) / 1000));
      await store.updateIncident(inc.id, { escalatedAtMs: nowMs });
      inc.escalatedAtMs = nowMs;
      stats.escalationsSent++;
      await emitAlert({
        incidentId: inc.id,
        entityType: inc.entityType,
        entityId: inc.entityId,
        entityName: inc.entityName,
        zoneId: inc.zoneId || "",
        zoneName: inc.zoneId ? zoneById.get(inc.zoneId)?.name || "" : "",
        type: "escalation",
        sentAtMs: nowMs,
        durationSeconds,
        faultClassification: inc.faultClassification || "",
        critical: true
      });
    }
  }

  return stats;
}

// ---- Firestore Store Adapter for Production ----

export function createFirestoreMonitorStore(
  db,
  uid,
  FieldValue = { serverTimestamp: () => new Date() }
) {
  const userRef = db.collection("users").doc(uid);
  return {
    async listRouters() {
      const s = await userRef.collection("monitor_routers").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async listZones() {
      const s = await userRef.collection("monitor_zones").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async listTargets() {
      const s = await userRef.collection("monitor_targets").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async listPppSessions() {
      const s = await userRef.collection("monitor_ppp_sessions").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async listMaintenanceWindows() {
      const s = await userRef.collection("monitor_maintenance_windows").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async listSnoozes() {
      const s = await userRef.collection("monitor_snoozes").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async getStatesMap() {
      const s = await userRef.collection("monitor_state").get();
      const map = new Map();
      for (const d of s.docs) map.set(d.id, d.data());
      return map;
    },
    async saveState(stateKey, data) {
      await userRef.collection("monitor_state").doc(stateKey).set(
        { ...data, userId: uid, updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
    },
    async listOpenIncidents() {
      const s = await userRef.collection("monitor_incidents").where("status", "==", "OPEN").get();
      return s.docs.map((d) => ({ id: d.id, ...d.data() }));
    },
    async createIncident(data) {
      const ref = userRef.collection("monitor_incidents").doc(`inc_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`);
      const doc = { ...data, userId: uid, createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp() };
      await ref.set(doc);
      return { id: ref.id, ...data };
    },
    async updateIncident(id, patch) {
      await userRef.collection("monitor_incidents").doc(id).set(
        { ...patch, updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
    },
    async createAlertEvent(data) {
      const ref = userRef.collection("monitor_alert_events").doc(`evt_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`);
      await ref.set({ ...data, userId: uid, createdAt: FieldValue.serverTimestamp() });
      return { id: ref.id, ...data };
    },
    async updateRouterStatus(routerId, patch) {
      await userRef.collection("monitor_routers").doc(routerId).set(
        { ...patch, updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
    },
    async updatePppSessionStatus(sessionId, patch) {
      await userRef.collection("monitor_ppp_sessions").doc(sessionId).set(
        { ...patch, updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
    },
    async getSettings() {
      const snap = await userRef.collection("monitor_settings").doc("config").get();
      return snap.exists ? snap.data() : {};
    },
    async getBotConfig() {
      const snap = await userRef.collection("private_cloud_config").doc("telegram").get();
      const d = snap.exists ? snap.data() || {} : {};
      return {
        botToken: String(d.botToken || "").trim(),
        defaultChatId: String(d.defaultChatId || "").trim()
      };
    }
  };
}

/**
 * Runs a Monitor tick across all users who have at least one target or PPP session.
 * Designed for Cloud Scheduler (`/api/cron/run-monitor`) and optional in-process 30s interval.
 */
export async function runMonitorCronAcrossUsers(
  db,
  { nowMs = Date.now(), FieldValue = { serverTimestamp: () => new Date() } } = {}
) {
  const usersSnap = await db.collection("users").get();
  const summary = {
    usersChecked: 0,
    targetsChecked: 0,
    pppChecked: 0,
    incidentsOpened: 0,
    incidentsResolved: 0,
    alertsSent: 0,
    escalationsSent: 0
  };

  for (const userDoc of usersSnap.docs) {
    const uid = userDoc.id;
    const store = createFirestoreMonitorStore(db, uid, FieldValue);
    const [tSnap, pSnap] = await Promise.all([
      db.collection("users").doc(uid).collection("monitor_targets").limit(1).get(),
      db.collection("users").doc(uid).collection("monitor_ppp_sessions").limit(1).get()
    ]);
    if (tSnap.empty && pSnap.empty) continue;

    summary.usersChecked++;
    try {
      const s = await runMonitorTickForUser({ uid, store, nowMs });
      summary.targetsChecked += s.targetsChecked;
      summary.pppChecked += s.pppChecked;
      summary.incidentsOpened += s.incidentsOpened;
      summary.incidentsResolved += s.incidentsResolved;
      summary.alertsSent += s.alertsSent;
      summary.escalationsSent += s.escalationsSent;
    } catch (err) {
      console.error(`Monitor tick failed for ${uid}:`, err.message);
    }
  }
  return summary;
}
