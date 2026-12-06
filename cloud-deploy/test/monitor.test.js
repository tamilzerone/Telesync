import test from "node:test";
import assert from "node:assert/strict";

import {
  decryptSecret,
  encryptSecret,
  isSafeWebhookUrl,
  isValidHostOrIp,
  isValidTargetAddress,
  sanitizeRouterForClient
} from "../src/monitor/crypto.js";
import {
  buildAlertMessage,
  buildPushPayloads,
  classifyFault,
  FAULT_CLASSIFICATIONS,
  formatDateTimeInTz,
  formatDowntimeDuration,
  resolveToneCategory
} from "../src/monitor/formatter.js";
import {
  evaluateTargetSources,
  isWindowActiveAt,
  runMonitorTickForUser,
  stateKeyFor
} from "../src/monitor/engine.js";
import {
  buildMobileReportSummary,
  buildMonitorReport,
  renderMonitorReportPdf
} from "../src/monitor/reports.js";
import { dispatchMonitorAlert } from "../src/monitor/alerts.js";

/**
 * In-memory Monitor store implementing the exact interface of createFirestoreMonitorStore,
 * plus JSON snapshot export/restore to simulate process restarts.
 */
function createMemoryStore(seed = {}) {
  const data = {
    routers: structuredClone(seed.routers || []),
    zones: structuredClone(seed.zones || []),
    targets: structuredClone(seed.targets || []),
    pppSessions: structuredClone(seed.pppSessions || []),
    maintenanceWindows: structuredClone(seed.maintenanceWindows || []),
    snoozes: structuredClone(seed.snoozes || []),
    states: structuredClone(seed.states || {}),
    incidents: structuredClone(seed.incidents || []),
    alertEvents: structuredClone(seed.alertEvents || []),
    settings: structuredClone(seed.settings || { timezone: "Asia/Kolkata", escalationTimeoutMinutes: 10 }),
    botConfig: structuredClone(seed.botConfig || { botToken: "", defaultChatId: "" })
  };
  let seq = 1;

  return {
    data,
    snapshotJson() {
      return JSON.stringify(data);
    },
    async listRouters() { return data.routers; },
    async listZones() { return data.zones; },
    async listTargets() { return data.targets; },
    async listPppSessions() { return data.pppSessions; },
    async listMaintenanceWindows() { return data.maintenanceWindows; },
    async listSnoozes() { return data.snoozes; },
    async getStatesMap() {
      const m = new Map();
      for (const [k, v] of Object.entries(data.states)) m.set(k, structuredClone(v));
      return m;
    },
    async saveState(k, v) { data.states[k] = structuredClone(v); },
    async listOpenIncidents() { return data.incidents.filter((i) => i.status === "OPEN"); },
    async createIncident(inc) {
      const item = { id: `inc_${seq++}`, ...structuredClone(inc) };
      data.incidents.push(item);
      return item;
    },
    async updateIncident(id, patch) {
      const item = data.incidents.find((i) => i.id === id);
      if (item) Object.assign(item, structuredClone(patch));
    },
    async createAlertEvent(evt) {
      const item = { id: `evt_${seq++}`, ...structuredClone(evt) };
      data.alertEvents.push(item);
      return item;
    },
    async updateRouterStatus(id, patch) {
      const r = data.routers.find((x) => x.id === id);
      if (r) Object.assign(r, patch);
    },
    async updatePppSessionStatus(id, patch) {
      const p = data.pppSessions.find((x) => x.id === id);
      if (p) Object.assign(p, patch);
    },
    async getSettings() { return data.settings; },
    async getBotConfig() { return data.botConfig; }
  };
}

const noopAdapters = {
  async telegram() { return { ok: true }; },
  async webhook() { return { ok: true }; },
  async discord() { return { ok: true }; },
  async slack() { return { ok: true }; }
};

const testAlertSender = (args) => dispatchMonitorAlert({ ...args, adapters: noopAdapters });

// =========================================================================
// 1. Formatting (Timezone YYYY-MM-DD HH:MM:SS & Downtime Xd Xh Xm Xs)
// =========================================================================

test("formatDowntimeDuration formats exact Xd Xh Xm Xs strings", () => {
  assert.equal(formatDowntimeDuration(0), "0d 0h 0m 0s");
  assert.equal(formatDowntimeDuration(45), "0d 0h 0m 45s");
  assert.equal(formatDowntimeDuration(252), "0d 0h 4m 12s");
  assert.equal(formatDowntimeDuration(2 * 86400 + 3 * 3600 + 15 * 60 + 9), "2d 3h 15m 9s");
  assert.equal(formatDowntimeDuration(-10), "0d 0h 0m 0s");
});

test("formatDateTimeInTz converts UTC epoch accurately to configured timezone", () => {
  const utcMs = Date.UTC(2026, 5, 15, 10, 30, 5);
  assert.equal(formatDateTimeInTz(utcMs, "UTC"), "2026-06-15 10:30:05");
  assert.equal(formatDateTimeInTz(utcMs, "Asia/Kolkata"), "2026-06-15 16:00:05");
});

test("buildAlertMessage includes YYYY-MM-DD HH:MM:SS and total downtime on UP", () => {
  const ts = Date.UTC(2026, 5, 15, 10, 30, 5);
  const downMsg = buildAlertMessage({
    type: "down",
    entityName: "OLT-North",
    timestampMs: ts,
    faultClassification: FAULT_CLASSIFICATIONS.EXTERNAL_WAN_ISP,
    timezone: "Asia/Kolkata"
  });
  assert.match(downMsg, /2026-06-15 16:00:05/);
  assert.match(downMsg, /External\/WAN\/ISP path issue/);

  const upMsg = buildAlertMessage({
    type: "up",
    entityName: "OLT-North",
    timestampMs: ts,
    durationSeconds: 3661,
    timezone: "Asia/Kolkata"
  });
  assert.match(upMsg, /2026-06-15 16:00:05/);
  assert.match(upMsg, /0d 1h 1m 1s/);
});

// =========================================================================
// 2. Fault Classification & Dual-Source Evaluation
// =========================================================================

test("classifyFault covers all 4 required fault classifications", () => {
  assert.equal(
    classifyFault({ checkSource: "both", cloudOk: false, mikrotikOk: true, routerUnreachable: false }),
    "External/WAN/ISP path issue"
  );
  assert.equal(
    classifyFault({ checkSource: "both", cloudOk: true, mikrotikOk: false, routerUnreachable: false }),
    "Internal/LAN/tunnel issue"
  );
  assert.equal(
    classifyFault({ checkSource: "both", cloudOk: false, mikrotikOk: false, routerUnreachable: false }),
    "Local/LAN/router/link issue"
  );
  assert.equal(
    classifyFault({ checkSource: "both", cloudOk: true, mikrotikOk: false, routerUnreachable: true }),
    "Monitor cannot reach router (result unknown)"
  );
});

test("evaluateTargetSources respects all_fail vs any_fail and routerUnreachable", () => {
  const bothAll = { checkSource: "both", combinedRule: "all_fail" };
  const r1 = evaluateTargetSources(bothAll, {
    cloudRes: { ok: false, detail: "timeout" },
    mikrotikRes: { ok: true, routerUnreachable: false, detail: "ping ok" }
  });
  assert.equal(r1.outcome, "UP");
  assert.equal(r1.faultClassification, "External/WAN/ISP path issue");

  const bothAny = { checkSource: "both", combinedRule: "any_fail" };
  const r2 = evaluateTargetSources(bothAny, {
    cloudRes: { ok: false, detail: "timeout" },
    mikrotikRes: { ok: true, routerUnreachable: false, detail: "ping ok" }
  });
  assert.equal(r2.outcome, "FAIL");
  assert.equal(r2.faultClassification, "External/WAN/ISP path issue");

  const mikOnly = { checkSource: "mikrotik", combinedRule: "all_fail" };
  const r3 = evaluateTargetSources(mikOnly, {
    mikrotikRes: { ok: false, routerUnreachable: true, detail: "ECONNREFUSED" }
  });
  assert.equal(r3.outcome, "UNKNOWN");
  assert.equal(r3.faultClassification, "Monitor cannot reach router (result unknown)");
});

// =========================================================================
// 3. Flap Sequence & Router Timeout Safety
// =========================================================================

test("flapping sequence (up, down, up, down, up) never triggers DOWN; 3 failures triggers DOWN; 2 successes recovers", async () => {
  const store = createMemoryStore({
    targets: [
      {
        id: "t1",
        name: "Core Switch",
        address: "8.8.8.8",
        checkSource: "cloud",
        protocol: "icmp",
        consecutiveFailuresToDown: 3,
        consecutiveSuccessesToUp: 2
      }
    ]
  });

  const sequence = [true, false, true, false, true];
  let t = 1_700_000_000_000;
  for (const ok of sequence) {
    t += 30_000;
    await runMonitorTickForUser({
      uid: "u1",
      store,
      nowMs: t,
      probers: { probeCloud: async () => ({ ok, detail: ok ? "ok" : "timeout" }) },
      alertSender: testAlertSender
    });
    assert.equal(store.data.states[stateKeyFor("target", "t1")].status, "UP");
    assert.equal(store.data.incidents.length, 0);
  }

  for (let i = 0; i < 2; i++) {
    t += 30_000;
    await runMonitorTickForUser({
      uid: "u1",
      store,
      nowMs: t,
      probers: { probeCloud: async () => ({ ok: false, detail: "timeout" }) },
      alertSender: testAlertSender
    });
    assert.equal(store.data.states[stateKeyFor("target", "t1")].status, "UP");
  }

  t += 30_000;
  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: t,
    probers: { probeCloud: async () => ({ ok: false, detail: "timeout" }) },
    alertSender: testAlertSender
  });
  assert.equal(store.data.states[stateKeyFor("target", "t1")].status, "DOWN");
  assert.equal(store.data.incidents.length, 1);
  assert.equal(store.data.alertEvents.length, 1);
  assert.equal(store.data.alertEvents[0].type, "down");

  // 1 success -> stays DOWN (threshold is 2)
  t += 30_000;
  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: t,
    probers: { probeCloud: async () => ({ ok: true, detail: "ok" }) },
    alertSender: testAlertSender
  });
  assert.equal(store.data.states[stateKeyFor("target", "t1")].status, "DOWN");

  // 2nd consecutive success -> becomes UP + resolves incident + sends UP alert
  t += 30_000;
  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: t,
    probers: { probeCloud: async () => ({ ok: true, detail: "ok" }) },
    alertSender: testAlertSender
  });
  assert.equal(store.data.states[stateKeyFor("target", "t1")].status, "UP");
  assert.equal(store.data.incidents[0].status, "RESOLVED");
  assert.equal(store.data.incidents[0].durationSeconds, 60);
  assert.equal(store.data.alertEvents.length, 2);
  assert.equal(store.data.alertEvents[1].type, "up");
});

test("router unreachable marks target and PPP session UNKNOWN without false DOWN or downtime timer", async () => {
  const store = createMemoryStore({
    routers: [{ id: "r1", name: "CCR-1", host: "198.51.100.1", apiMode: "rest_https", apiPort: 443, username: "mon", enabled: true }],
    targets: [{ id: "t1", name: "LAN OLT", address: "10.0.0.2", checkSource: "mikrotik", routerId: "r1", consecutiveFailuresToDown: 1 }],
    pppSessions: [{ id: "p1", routerId: "r1", username: "cust-01", enabled: true }]
  });

  for (let i = 0; i < 4; i++) {
    await runMonitorTickForUser({
      uid: "u1",
      store,
      nowMs: 1_700_000_000_000 + i * 30_000,
      probers: {
        pingMikroTik: async () => ({ ok: false, routerUnreachable: true, detail: "ETIMEDOUT" }),
        fetchPpp: async () => ({ ok: false, routerUnreachable: true, active: [], secrets: [], detail: "ETIMEDOUT" })
      },
      alertSender: testAlertSender
    });
  }

  const tState = store.data.states[stateKeyFor("target", "t1")];
  const pState = store.data.states[stateKeyFor("ppp", "p1")];
  assert.equal(tState.status, "UNKNOWN");
  assert.equal(tState.downSinceMs, null);
  assert.equal(pState.status, "UNKNOWN");
  assert.equal(pState.downSinceMs, null);
  assert.equal(store.data.incidents.length, 0);
  assert.equal(store.data.alertEvents.length, 0);
  assert.equal(store.data.routers[0].status, "UNREACHABLE");
});

// =========================================================================
// 4. Zone Window Correlation, Upstream Immediate Mute & Recovery Grace
// =========================================================================

test("zone correlation sends ONE Zone DOWN when threshold reached within window and suppresses child DOWN alerts", async () => {
  const store = createMemoryStore({
    zones: [{ id: "z1", name: "OLT-East", type: "olt", muteWindowSeconds: 300, zoneMuteThreshold: 2, recoveryGraceSeconds: 45 }],
    targets: [
      { id: "n1", name: "ONU-1", address: "198.51.100.11", checkSource: "cloud", zoneId: "z1", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 },
      { id: "n2", name: "ONU-2", address: "198.51.100.12", checkSource: "cloud", zoneId: "z1", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 },
      { id: "n3", name: "ONU-3", address: "198.51.100.13", checkSource: "cloud", zoneId: "z1", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 }
    ]
  });

  const t0 = 1_700_000_000_000;
  // Tick 1: only n1 goes DOWN -> individual DOWN sent, zone not yet muted
  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: t0,
    probers: { probeCloud: async (tgt) => ({ ok: tgt.id !== "n1", detail: "" }) },
    alertSender: testAlertSender
  });
  assert.equal(store.data.alertEvents.length, 1);
  assert.equal(store.data.alertEvents[0].type, "down");

  // Tick 2 (+60s, within 300s window): n2 and n3 go DOWN -> ONE zone_down alert, n2 & n3 individual alerts suppressed with muteReason
  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: t0 + 60_000,
    probers: { probeCloud: async () => ({ ok: false, detail: "timeout" }) },
    alertSender: testAlertSender
  });

  const zoneDownEvents = store.data.alertEvents.filter((e) => e.type === "zone_down");
  const indivDownEvents = store.data.alertEvents.filter((e) => e.type === "down");
  assert.equal(zoneDownEvents.length, 1);
  assert.equal(indivDownEvents.length, 1);

  const n2Inc = store.data.incidents.find((i) => i.entityId === "n2");
  const n3Inc = store.data.incidents.find((i) => i.entityId === "n3");
  assert.match(n2Inc.muteReason, /2 nodes down within 5m window/);
  assert.match(n3Inc.muteReason, /3 nodes down within 5m window/);
});

test("upstream target DOWN immediately triggers Zone DOWN and mutes child alerts without waiting for window", async () => {
  const store = createMemoryStore({
    zones: [{ id: "z1", name: "Branch-South", type: "branch", upstreamTargetId: "gw", muteWindowSeconds: 300, zoneMuteThreshold: 5, recoveryGraceSeconds: 45 }],
    targets: [
      { id: "gw", name: "South Gateway", address: "198.51.100.1", checkSource: "cloud", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 },
      { id: "c1", name: "Switch-1", address: "198.51.100.2", checkSource: "cloud", zoneId: "z1", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 }
    ]
  });

  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: 1_700_000_000_000,
    probers: { probeCloud: async () => ({ ok: false, detail: "down" }) },
    alertSender: testAlertSender
  });

  assert.equal(store.data.alertEvents.length, 1);
  assert.equal(store.data.alertEvents[0].type, "zone_down");
  assert.match(store.data.alertEvents[0].payload.text, /Zone DOWN: upstream gateway unreachable/);
  const c1Inc = store.data.incidents.find((i) => i.entityId === "c1");
  assert.match(c1Inc.muteReason, /upstream gateway unreachable/i);
});

test("recovery grace waits recoveryGraceSeconds and cancels pending Zone UP if a node drops during grace", async () => {
  const store = createMemoryStore({
    zones: [{ id: "z1", name: "POP-West", type: "pop", upstreamTargetId: "gw", recoveryGraceSeconds: 45 }],
    targets: [
      { id: "gw", name: "West GW", address: "198.51.100.1", checkSource: "cloud", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 },
      { id: "c1", name: "West Node", address: "198.51.100.2", checkSource: "cloud", zoneId: "z1", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 }
    ]
  });

  const t0 = 1_700_000_000_000;
  // t0: both DOWN -> Zone DOWN
  await runMonitorTickForUser({ uid: "u1", store, nowMs: t0, probers: { probeCloud: async () => ({ ok: false }) }, alertSender: testAlertSender });
  assert.equal(store.data.alertEvents.filter((e) => e.type === "zone_down").length, 1);

  // t0 + 60s: both UP -> grace starts, NO zone_up yet
  await runMonitorTickForUser({ uid: "u1", store, nowMs: t0 + 60_000, probers: { probeCloud: async () => ({ ok: true }) }, alertSender: testAlertSender });
  assert.equal(store.data.alertEvents.filter((e) => e.type === "zone_up").length, 0);
  assert.equal(store.data.states[stateKeyFor("zone", "z1")].recoveryGraceStartedAtMs, t0 + 60_000);

  // t0 + 80s (only 20s into 45s grace): c1 drops back DOWN -> grace CANCELLED!
  await runMonitorTickForUser({
    uid: "u1",
    store,
    nowMs: t0 + 80_000,
    probers: { probeCloud: async (tgt) => ({ ok: tgt.id !== "c1" }) },
    alertSender: testAlertSender
  });
  assert.equal(store.data.states[stateKeyFor("zone", "z1")].recoveryGraceStartedAtMs, null);
  assert.equal(store.data.alertEvents.filter((e) => e.type === "zone_up").length, 0);

  // t0 + 100s: c1 recovers -> new grace starts
  await runMonitorTickForUser({ uid: "u1", store, nowMs: t0 + 100_000, probers: { probeCloud: async () => ({ ok: true }) }, alertSender: testAlertSender });
  assert.equal(store.data.states[stateKeyFor("zone", "z1")].recoveryGraceStartedAtMs, t0 + 100_000);
  assert.equal(store.data.alertEvents.filter((e) => e.type === "zone_up").length, 0);

  // t0 + 130s (30s < 45s): still waiting
  await runMonitorTickForUser({ uid: "u1", store, nowMs: t0 + 130_000, probers: { probeCloud: async () => ({ ok: true }) }, alertSender: testAlertSender });
  assert.equal(store.data.alertEvents.filter((e) => e.type === "zone_up").length, 0);

  // t0 + 146s (46s >= 45s): Zone UP fires with total downtime (146s = 0d 0h 2m 26s)
  await runMonitorTickForUser({ uid: "u1", store, nowMs: t0 + 146_000, probers: { probeCloud: async () => ({ ok: true }) }, alertSender: testAlertSender });
  const zoneUps = store.data.alertEvents.filter((e) => e.type === "zone_up");
  assert.equal(zoneUps.length, 1);
  assert.match(zoneUps[0].payload.text, /0d 0h 2m 26s/);
});

// =========================================================================
// 5. Maintenance Windows Suppression & Metric Recording
// =========================================================================

test("weekly & one-time maintenance windows suppress alerts while recording incidents with maintenanceActive=true", async () => {
  const mon0230Ist = Date.UTC(2026, 5, 14, 21, 0, 0); // Monday 02:30 Asia/Kolkata
  const weeklyWin = {
    id: "m1",
    name: "Weekly Night Maintenance",
    scopeType: "zone",
    scopeId: "z1",
    recurrence: "weekly",
    startTime: "02:00",
    endTime: "04:00",
    daysOfWeek: [1],
    timezone: "Asia/Kolkata",
    recordMetrics: true,
    enabled: true
  };
  assert.equal(isWindowActiveAt(weeklyWin, mon0230Ist), true);
  assert.equal(isWindowActiveAt(weeklyWin, mon0230Ist + 3 * 3600_000), false);

  const store = createMemoryStore({
    zones: [{ id: "z1", name: "Zone A", type: "site" }],
    targets: [{ id: "t1", name: "Host A", address: "198.51.100.5", checkSource: "cloud", zoneId: "z1", consecutiveFailuresToDown: 1, consecutiveSuccessesToUp: 1 }],
    maintenanceWindows: [weeklyWin]
  });

  await runMonitorTickForUser({ uid: "u1", store, nowMs: mon0230Ist, probers: { probeCloud: async () => ({ ok: false }) }, alertSender: testAlertSender });
  assert.equal(store.data.incidents.length, 1);
  assert.equal(store.data.incidents[0].maintenanceActive, true);
  assert.equal(store.data.alertEvents.length, 0);

  await runMonitorTickForUser({ uid: "u1", store, nowMs: mon0230Ist + 120_000, probers: { probeCloud: async () => ({ ok: true }) }, alertSender: testAlertSender });
  assert.equal(store.data.incidents[0].status, "RESOLVED");
  assert.equal(store.data.alertEvents.length, 0);
});

// =========================================================================
// 6. Escalation, Acknowledge, Snooze & Persistence Across Process Restarts
// =========================================================================

test("escalation fires after timeout, stops on acknowledge, and monitor state survives process restart", async () => {
  const t0 = 1_700_000_000_000;
  const store1 = createMemoryStore({
    targets: [
      { id: "t1", name: "Unacked Link", address: "198.51.100.21", checkSource: "cloud", consecutiveFailuresToDown: 1 },
      { id: "t2", name: "Acked Link", address: "198.51.100.22", checkSource: "cloud", consecutiveFailuresToDown: 1 },
      { id: "t3", name: "Snoozed Link", address: "198.51.100.23", checkSource: "cloud", consecutiveFailuresToDown: 1 }
    ],
    snoozes: [{ id: "snz_t3", entityType: "target", entityId: "t3", untilMs: t0 + 1800_000 }],
    settings: { timezone: "Asia/Kolkata", escalationTimeoutMinutes: 10 }
  });

  await runMonitorTickForUser({ uid: "u1", store: store1, nowMs: t0, probers: { probeCloud: async () => ({ ok: false }) }, alertSender: testAlertSender });
  assert.equal(store1.data.incidents.length, 3);
  assert.equal(store1.data.alertEvents.length, 2);

  // Acknowledge t2 before timeout
  const t2Inc = store1.data.incidents.find((i) => i.entityId === "t2");
  t2Inc.acknowledgedBy = "noc@example.com";
  t2Inc.acknowledgedAtMs = t0 + 120_000;

  // Simulate full process restart by serializing & deserializing store JSON
  const persistedSnapshot = JSON.parse(store1.snapshotJson());
  const storeAfterRestart = createMemoryStore(persistedSnapshot);

  // Tick at t0 + 11 minutes -> ONLY t1 escalates (t2 acked, t3 snoozed)
  await runMonitorTickForUser({
    uid: "u1",
    store: storeAfterRestart,
    nowMs: t0 + 11 * 60_000,
    probers: { probeCloud: async () => ({ ok: false }) },
    alertSender: testAlertSender
  });

  const escalations = storeAfterRestart.data.alertEvents.filter((e) => e.type === "escalation");
  assert.equal(escalations.length, 1);
  assert.equal(escalations[0].entityId, "t1");
  assert.equal(escalations[0].toneCategory, "urgent");
  assert.equal(escalations[0].payload.fcm.android.notification.channel_id, "monitor_urgent");
  assert.equal(escalations[0].payload.apns.aps.sound.name, "urgent_alarm.caf");
  assert.equal(storeAfterRestart.data.states[stateKeyFor("target", "t1")].downSinceMs, t0);
});

// =========================================================================
// 7. Encryption, Secret Stripping & Security Validators
// =========================================================================

test("AES-256-GCM encryption round-trips secrets and sanitizeRouterForClient never leaks passwords", () => {
  const prevKey = process.env.MONITOR_ENCRYPTION_KEY;
  process.env.MONITOR_ENCRYPTION_KEY = "unit-test-encryption-key-32-bytes-minimum!";
  try {
    const enc = encryptSecret("MikroTik$ecret123!");
    assert.equal(enc.v, 1);
    assert.equal(decryptSecret(enc), "MikroTik$ecret123!");

    const safe = sanitizeRouterForClient({
      id: "r1",
      name: "Core",
      host: "198.51.100.1",
      username: "monitor",
      encryptedPassword: enc,
      password: "should-never-appear"
    });
    assert.equal(safe.hasPassword, true);
    assert.equal("encryptedPassword" in safe, false);
    assert.equal("password" in safe, false);
  } finally {
    if (prevKey === undefined) delete process.env.MONITOR_ENCRYPTION_KEY;
    else process.env.MONITOR_ENCRYPTION_KEY = prevKey;
  }
});

test("security validators block loopback, metadata IP, and non-HTTPS webhooks", () => {
  assert.equal(isValidHostOrIp("169.254.169.254"), false);
  assert.equal(isValidHostOrIp("127.0.0.1"), false);
  assert.equal(isValidHostOrIp("localhost"), false);
  assert.equal(isValidHostOrIp("203.0.113.10"), true);

  assert.equal(isValidTargetAddress("10.0.0.5", "icmp", "mikrotik"), true);
  assert.equal(isValidTargetAddress("169.254.169.254", "http", "cloud"), false);
  assert.equal(isValidTargetAddress("10.0.0.5", "http", "cloud"), false);

  assert.equal(isSafeWebhookUrl("https://hooks.slack.com/services/T00/B00/XXX"), true);
  assert.equal(isSafeWebhookUrl("http://hooks.slack.com/services/T00/B00/XXX"), false);
  assert.equal(isSafeWebhookUrl("https://169.254.169.254/latest/meta-data"), false);
  assert.equal(isSafeWebhookUrl("https://127.0.0.1/internal"), false);
});

// =========================================================================
// 8. Tone Routing, Push Payloads, Reports & PDF Export
// =========================================================================

test("tone routing & push payloads map event severities accurately", () => {
  assert.equal(resolveToneCategory({ eventType: "zone_down" }), "urgent");
  assert.equal(resolveToneCategory({ eventType: "escalation" }), "urgent");
  assert.equal(resolveToneCategory({ eventType: "down", critical: true }), "urgent");
  assert.equal(resolveToneCategory({ eventType: "down", critical: false }), "standard");
  assert.equal(resolveToneCategory({ eventType: "up" }), "soft");

  const payloads = buildPushPayloads({
    incidentId: "inc_9",
    eventType: "zone_down",
    entityType: "zone",
    entityId: "z1",
    entityName: "POP-1",
    title: "Zone DOWN: POP-1",
    body: "Zone DOWN",
    toneCategory: "urgent",
    toneSettings: { urgent: "siren", urgentMode: "vibrate" }
  });
  assert.equal(payloads.fcm.data.eventType, "zone_down");
  assert.equal(payloads.fcm.android.notification.channel_id, "monitor_urgent_vibrate");
  assert.equal(payloads.apns.aps.sound, undefined);
});

test("reports engine and server-side PDF renderer generate valid report tables and PDF bytes", () => {
  const fromMs = Date.UTC(2026, 5, 1, 0, 0, 0);
  const toMs = Date.UTC(2026, 5, 2, 0, 0, 0);
  const report = buildMonitorReport({
    targets: [{ id: "t1", name: "OLT-1", address: "10.0.0.1", zoneId: "z1", routerId: "r1" }],
    pppSessions: [{ id: "p1", username: "user1", zoneId: "z1", routerId: "r1" }],
    zones: [{ id: "z1", name: "North POP", type: "pop" }],
    routers: [{ id: "r1", name: "Core CCR" }],
    incidents: [
      {
        id: "inc1",
        entityType: "target",
        entityId: "t1",
        entityName: "OLT-1",
        zoneId: "z1",
        routerId: "r1",
        downAtMs: fromMs + 3600_000,
        upAtMs: fromMs + 4200_000,
        durationSeconds: 600,
        maintenanceActive: false,
        faultClassification: FAULT_CLASSIFICATIONS.LOCAL_LINK,
        status: "RESOLVED"
      },
      {
        id: "inc2",
        entityType: "zone",
        entityId: "z1",
        entityName: "North POP",
        zoneId: "z1",
        downAtMs: fromMs + 7200_000,
        upAtMs: fromMs + 7500_000,
        durationSeconds: 300,
        muteReason: "2 nodes down within 5m window",
        maintenanceActive: true,
        status: "RESOLVED"
      }
    ],
    alertEvents: [],
    filters: { fromMs, toMs },
    timezone: "Asia/Kolkata",
    nowMs: toMs
  });

  assert.equal(report.nodeReport.length, 2);
  assert.equal(report.nodeReport[0].totalDowntimeSeconds, 600);
  assert.equal(report.nodeReport[0].totalDowntimeFormatted, "0d 0h 10m 0s");
  assert.equal(report.zoneReport.length, 1);
  assert.equal(report.zoneReport[0].maintenanceActive, true);
  assert.deepEqual(report.zoneReport[0].muteReasons, ["2 nodes down within 5m window"]);

  const mobileSummary = buildMobileReportSummary(report);
  assert.equal(mobileSummary.summary.totalIncidents, 2);

  const pdfBuf = renderMonitorReportPdf(report);
  const pdfStr = pdfBuf.toString("latin1");
  assert.ok(pdfStr.startsWith("%PDF-1.4\n"));
  assert.ok(pdfStr.includes("%%EOF"));
  assert.ok(pdfStr.includes("TeleSchedule Monitor - Uptime & Incident Report"));
  assert.ok(pdfStr.includes("OLT-1"));
  assert.ok(pdfStr.includes("North POP"));
});
