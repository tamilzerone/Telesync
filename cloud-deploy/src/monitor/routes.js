import express from "express";
import { FieldValue } from "firebase-admin/firestore";
import {
  encryptSecret,
  isSafeWebhookUrl,
  isValidHostOrIp,
  isValidTargetAddress,
  sanitizeRouterForClient
} from "./crypto.js";
import { fetchMikroTikPppState, testMikroTikRouter } from "./mikrotikClient.js";
import {
  createFirestoreMonitorStore,
  DEFAULT_MONITOR_SETTINGS,
  findActiveMaintenanceWindow,
  findActiveSnooze,
  runMonitorTickForUser,
  stateKeyFor
} from "./engine.js";
import { buildMobileReportSummary, buildMonitorReport, renderMonitorReportPdf } from "./reports.js";
import { broadcastMonitorEvent, registerSseClient } from "./sseHub.js";
import { formatDateTimeInTz } from "./formatter.js";

function isSafeDocId(val) {
  return typeof val === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(val);
}

function parseCsvLines(csvText) {
  const lines = String(csvText || "")
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter(Boolean);
  if (!lines.length) return [];

  const splitRow = (line) => {
    const out = [];
    let cur = "";
    let inQuotes = false;
    for (let i = 0; i < line.length; i++) {
      const ch = line[i];
      if (ch === '"') {
        if (inQuotes && line[i + 1] === '"') {
          cur += '"';
          i++;
        } else {
          inQuotes = !inQuotes;
        }
      } else if (ch === "," && !inQuotes) {
        out.push(cur.trim());
        cur = "";
      } else {
        cur += ch;
      }
    }
    out.push(cur.trim());
    return out;
  };

  const first = splitRow(lines[0]).map((h) => h.toLowerCase());
  const hasHeader = first.includes("name") && first.includes("address");
  const headers = hasHeader
    ? first
    : ["name", "address", "protocol", "port", "check_source", "combined_rule", "zone_id", "router_id"];

  const startIdx = hasHeader ? 1 : 0;
  const rows = [];
  for (let i = startIdx; i < lines.length && rows.length < 250; i++) {
    const cols = splitRow(lines[i]);
    const obj = {};
    headers.forEach((h, idx) => {
      obj[h] = cols[idx] ?? "";
    });
    rows.push(obj);
  }
  return rows;
}

/**
 * Resolves the user's effective Monitor RBAC role ("admin" | "owner" | "operator" | "viewer")
 * and permission flags for Acknowledge and Maintenance Window editing.
 */
async function resolveMonitorPermissions(db, req, settings) {
  if (req.isAdmin) {
    return { role: "admin", canAcknowledge: true, canEditMaintenance: true };
  }
  const userSnap = await db.collection("users").doc(req.user.uid).get();
  const userData = userSnap.exists ? userSnap.data() || {} : {};
  const role = String(userData.monitorRole || "owner").toLowerCase();
  const perms = {
    ...DEFAULT_MONITOR_SETTINGS.permissions,
    ...(settings?.permissions || {})
  };
  const ackRoles = Array.isArray(perms.acknowledgeRoles) ? perms.acknowledgeRoles : ["owner", "admin", "operator"];
  const maintRoles = Array.isArray(perms.maintenanceEditRoles) ? perms.maintenanceEditRoles : ["owner", "admin"];

  return {
    role,
    canAcknowledge: ackRoles.includes(role),
    canEditMaintenance: maintRoles.includes(role)
  };
}

export function createMonitorRouter({ db, requireAuth }) {
  const router = express.Router();

  // ---- GET /api/monitor/overview (Initial Load for Web & Mobile) ----
  router.get("/overview", requireAuth, async (req, res) => {
    try {
      const uid = req.user.uid;
      const nowMs = Date.now();
      const userRef = db.collection("users").doc(uid);

      const [
        routersSnap,
        zonesSnap,
        targetsSnap,
        pppSnap,
        maintSnap,
        snoozeSnap,
        incSnap,
        evtSnap,
        stateSnap,
        settingsSnap
      ] = await Promise.all([
        userRef.collection("monitor_routers").get(),
        userRef.collection("monitor_zones").get(),
        userRef.collection("monitor_targets").get(),
        userRef.collection("monitor_ppp_sessions").get(),
        userRef.collection("monitor_maintenance_windows").get(),
        userRef.collection("monitor_snoozes").get(),
        userRef.collection("monitor_incidents").orderBy("downAtMs", "desc").limit(150).get(),
        userRef.collection("monitor_alert_events").orderBy("sentAtMs", "desc").limit(100).get(),
        userRef.collection("monitor_state").get(),
        userRef.collection("monitor_settings").doc("config").get()
      ]);

      const settings = {
        ...DEFAULT_MONITOR_SETTINGS,
        ...(settingsSnap.exists ? settingsSnap.data() : {}),
        tones: {
          ...DEFAULT_MONITOR_SETTINGS.tones,
          ...(settingsSnap.exists ? settingsSnap.data()?.tones || {} : {})
        },
        permissions: {
          ...DEFAULT_MONITOR_SETTINGS.permissions,
          ...(settingsSnap.exists ? settingsSnap.data()?.permissions || {} : {})
        }
      };

      const permissions = await resolveMonitorPermissions(db, req, settings);
      const routers = routersSnap.docs.map((d) => sanitizeRouterForClient({ id: d.id, ...d.data() }));
      const zones = zonesSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
      const maintenanceWindows = maintSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
      const activeSnoozes = snoozeSnap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .filter((s) => Number(s.untilMs || 0) > nowMs);
      const incidents = incSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
      const alertEvents = evtSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
      const stateByKey = new Map(stateSnap.docs.map((d) => [d.id, d.data()]));
      const openIncidentById = new Map(
        incidents.filter((i) => i.status === "OPEN").map((i) => [i.id, i])
      );

      const computeLiveView = (entityType, item) => {
        const st = stateByKey.get(stateKeyFor(entityType, item.id)) || {};
        const maint = findActiveMaintenanceWindow(
          maintenanceWindows,
          { zoneId: item.zoneId || (entityType === "zone" ? item.id : ""), routerId: item.routerId || "" },
          nowMs
        );
        const snz = findActiveSnooze(
          activeSnoozes,
          { entityType, entityId: item.id, zoneId: item.zoneId || "" },
          nowMs
        );
        const rawStatus = st.status || item.status || "UP";
        let displayStatus = rawStatus;
        if (maint && rawStatus !== "DOWN") displayStatus = "MAINTENANCE";
        else if (maint && rawStatus === "DOWN") displayStatus = "MAINTENANCE";
        else if (snz) displayStatus = "SNOOZED";

        const openInc = st.activeIncidentId ? openIncidentById.get(st.activeIncidentId) || null : null;

        return {
          ...item,
          liveStatus: rawStatus,
          displayStatus,
          maintenanceActive: Boolean(maint),
          maintenanceWindowName: maint?.name || "",
          snoozedUntilMs: snz ? Number(snz.untilMs) : null,
          snoozeId: snz?.id || null,
          downSinceMs: st.downSinceMs || openInc?.downAtMs || null,
          downSinceFormatted: (st.downSinceMs || openInc?.downAtMs)
            ? formatDateTimeInTz(st.downSinceMs || openInc?.downAtMs, settings.timezone)
            : "",
          faultClassification: st.lastResult?.faultClassification || openInc?.faultClassification || "",
          lastDetail: st.lastResult?.detail || "",
          lastLatencyMs: st.lastResult?.latencyMs ?? null,
          lastCheckedAtMs: st.lastCheckedAtMs || null,
          activeIncidentId: openInc?.id || null,
          acknowledgedBy: openInc?.acknowledgedBy || null,
          acknowledgedAtMs: openInc?.acknowledgedAtMs || null,
          escalatedAtMs: openInc?.escalatedAtMs || null,
          muteReason: st.muteReason || openInc?.muteReason || null
        };
      };

      const targets = targetsSnap.docs.map((d) => computeLiveView("target", { id: d.id, ...d.data() }));
      const pppSessions = pppSnap.docs.map((d) => computeLiveView("ppp", { id: d.id, ...d.data() }));
      const enrichedZones = zones.map((z) => computeLiveView("zone", z));

      res.json({
        ok: true,
        serverTimeMs: nowMs,
        timezone: settings.timezone,
        permissions,
        settings,
        routers,
        zones: enrichedZones,
        targets,
        pppSessions,
        maintenanceWindows,
        snoozes: activeSnoozes,
        incidents,
        alertEvents
      });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to load monitor overview." });
    }
  });

  // ---- GET /api/monitor/stream (SSE Real-Time Updates) ----
  router.get("/stream", requireAuth, (req, res) => {
    registerSseClient(req.user.uid, res);
  });

  // ---- POST /api/monitor/run-now (Immediate Check Tick) ----
  router.post("/run-now", requireAuth, async (req, res) => {
    try {
      const store = createFirestoreMonitorStore(db, req.user.uid, FieldValue);
      const stats = await runMonitorTickForUser({ uid: req.user.uid, store });
      broadcastMonitorEvent(req.user.uid, "tick_complete", stats);
      res.json({ ok: true, ...stats });
    } catch (err) {
      res.status(500).json({ error: err.message || "Monitor check failed." });
    }
  });

  // ---- ROUTERS CRUD + Test + Sync PPP ----
  router.post("/routers", requireAuth, async (req, res) => {
    try {
      const b = req.body || {};
      const name = String(b.name || "").trim().slice(0, 100);
      const host = String(b.host || "").trim();
      const apiMode = ["rest_https", "rest_http", "api_tls", "api_plain"].includes(String(b.apiMode || ""))
        ? String(b.apiMode)
        : "rest_https";
      const defaultPort = apiMode === "rest_https" ? 443 : apiMode === "rest_http" ? 80 : apiMode === "api_tls" ? 8729 : 8728;
      const apiPort = Math.min(65535, Math.max(1, Number(b.apiPort || defaultPort)));
      const username = String(b.username || "").trim().slice(0, 80);
      const password = String(b.password || "");
      const enabled = b.enabled !== false;

      if (!name) return res.status(400).json({ error: "Router name is required." });
      if (!isValidHostOrIp(host)) return res.status(400).json({ error: "Enter a valid router IP or hostname." });
      if (!username) return res.status(400).json({ error: "Router API username is required." });

      const id = isSafeDocId(b.id) ? b.id : `rtr_${Date.now()}`;
      const ref = db.collection("users").doc(req.user.uid).collection("monitor_routers").doc(id);
      const prev = await ref.get();
      const prevData = prev.exists ? prev.data() : {};

      const encryptedPassword = password
        ? encryptSecret(password)
        : prevData.encryptedPassword || null;
      if (!encryptedPassword) {
        return res.status(400).json({ error: "Router API password is required when creating a router." });
      }

      const doc = {
        userId: req.user.uid,
        name,
        host,
        apiPort,
        apiMode,
        username,
        encryptedPassword,
        status: prevData.status || "UNKNOWN",
        lastSeenAtMs: prevData.lastSeenAtMs || null,
        lastError: prevData.lastError || "",
        enabled,
        createdAt: prev.exists ? prevData.createdAt : FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      };
      await ref.set(doc, { merge: true });
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "routers", id });
      res.json({ ok: true, id, router: sanitizeRouterForClient({ id, ...doc }) });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to save router." });
    }
  });

  router.delete("/routers/:id", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid router ID." });
      await db.collection("users").doc(req.user.uid).collection("monitor_routers").doc(id).delete();
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "routers", id, deleted: true });
      res.json({ ok: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to delete router." });
    }
  });

  router.post("/routers/:id/test", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid router ID." });
      const ref = db.collection("users").doc(req.user.uid).collection("monitor_routers").doc(id);
      const snap = await ref.get();
      if (!snap.exists) return res.status(404).json({ error: "Router not found." });

      try {
        const result = await testMikroTikRouter(snap.data());
        await ref.set(
          { status: "ONLINE", lastSeenAtMs: Date.now(), lastError: "", updatedAt: FieldValue.serverTimestamp() },
          { merge: true }
        );
        broadcastMonitorEvent(req.user.uid, "router_status", { id, status: "ONLINE" });
        res.json({ ok: true, ...result });
      } catch (connErr) {
        const status = connErr.code === "AUTH_ERROR" ? "AUTH_ERROR" : "UNREACHABLE";
        await ref.set(
          { status, lastError: connErr.message, updatedAt: FieldValue.serverTimestamp() },
          { merge: true }
        );
        broadcastMonitorEvent(req.user.uid, "router_status", { id, status, error: connErr.message });
        res.status(400).json({ error: connErr.message, status });
      }
    } catch (err) {
      res.status(500).json({ error: err.message || "Router connection test failed." });
    }
  });

  router.post("/routers/:id/sync-ppp", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid router ID." });
      const userRef = db.collection("users").doc(req.user.uid);
      const rSnap = await userRef.collection("monitor_routers").doc(id).get();
      if (!rSnap.exists) return res.status(404).json({ error: "Router not found." });

      const ppp = await fetchMikroTikPppState(rSnap.data());
      if (ppp.routerUnreachable) {
        return res.status(400).json({ error: ppp.detail || "Router unreachable." });
      }

      const activeByName = new Map(ppp.active.map((a) => [a.name, a]));
      const allNames = Array.from(new Set([...ppp.secrets.map((s) => s.name), ...ppp.active.map((a) => a.name)]));
      let synced = 0;
      for (const username of allNames.slice(0, 300)) {
        const docId = `ppp_${id}_${username.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 60)}`;
        const activeInfo = activeByName.get(username);
        const ref = userRef.collection("monitor_ppp_sessions").doc(docId);
        const prev = await ref.get();
        await ref.set(
          {
            userId: req.user.uid,
            routerId: id,
            username,
            zoneId: prev.exists ? prev.data().zoneId || "" : "",
            enabled: prev.exists ? prev.data().enabled !== false : false,
            critical: prev.exists ? Boolean(prev.data().critical) : false,
            status: activeInfo ? "UP" : "DOWN",
            remoteAddress: activeInfo?.address || "",
            uptime: activeInfo?.uptime || "",
            lastCheckedAtMs: Date.now(),
            createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp()
          },
          { merge: true }
        );
        synced++;
      }
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "pppSessions", routerId: id });
      res.json({ ok: true, synced, activeCount: ppp.active.length, secretsCount: ppp.secrets.length });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to sync PPP sessions." });
    }
  });

  // ---- ZONES CRUD ----
  router.post("/zones", requireAuth, async (req, res) => {
    try {
      const b = req.body || {};
      const name = String(b.name || "").trim().slice(0, 100);
      const type = ["site", "branch", "olt", "pop", "custom"].includes(String(b.type || ""))
        ? String(b.type)
        : "site";
      if (!name) return res.status(400).json({ error: "Zone name is required." });

      const id = isSafeDocId(b.id) ? b.id : `zn_${Date.now()}`;
      const ref = db.collection("users").doc(req.user.uid).collection("monitor_zones").doc(id);
      const prev = await ref.get();
      await ref.set(
        {
          userId: req.user.uid,
          name,
          type,
          upstreamTargetId: isSafeDocId(b.upstreamTargetId) ? b.upstreamTargetId : "",
          muteWindowSeconds: Math.min(3600, Math.max(10, Number(b.muteWindowSeconds ?? 300))),
          zoneMuteThreshold: Math.min(100, Math.max(1, Number(b.zoneMuteThreshold ?? 2))),
          recoveryGraceSeconds: Math.min(1800, Math.max(0, Number(b.recoveryGraceSeconds ?? 45))),
          createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "zones", id });
      res.json({ ok: true, id });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to save zone." });
    }
  });

  router.delete("/zones/:id", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid zone ID." });
      await db.collection("users").doc(req.user.uid).collection("monitor_zones").doc(id).delete();
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "zones", id, deleted: true });
      res.json({ ok: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to delete zone." });
    }
  });

  // ---- TARGETS CRUD + Bulk CSV Import ----
  router.post("/targets", requireAuth, async (req, res) => {
    try {
      const b = req.body || {};
      const name = String(b.name || "").trim().slice(0, 100);
      const address = String(b.address || "").trim();
      const checkSource = ["mikrotik", "cloud", "both"].includes(String(b.checkSource || "").toLowerCase())
        ? String(b.checkSource).toLowerCase()
        : "cloud";
      const protocol = ["icmp", "tcp", "http", "https"].includes(String(b.protocol || "").toLowerCase())
        ? String(b.protocol).toLowerCase()
        : "icmp";
      const combinedRule = String(b.combinedRule || "all_fail").toLowerCase() === "any_fail" ? "any_fail" : "all_fail";

      if (!name) return res.status(400).json({ error: "Target name is required." });
      if (!isValidTargetAddress(address, protocol, checkSource)) {
        return res.status(400).json({ error: "Enter a valid target IP, hostname, or URL (loopback/metadata blocked)." });
      }
      if ((checkSource === "mikrotik" || checkSource === "both") && !isSafeDocId(b.routerId)) {
        return res.status(400).json({ error: "Select a MikroTik router for MikroTik or Both check source." });
      }

      const id = isSafeDocId(b.id) ? b.id : `tgt_${Date.now()}`;
      const ref = db.collection("users").doc(req.user.uid).collection("monitor_targets").doc(id);
      const prev = await ref.get();
      await ref.set(
        {
          userId: req.user.uid,
          name,
          address,
          checkSource,
          routerId: isSafeDocId(b.routerId) ? b.routerId : "",
          protocol,
          port: b.port ? Math.min(65535, Math.max(1, Number(b.port))) : null,
          zoneId: isSafeDocId(b.zoneId) ? b.zoneId : "",
          enabled: b.enabled !== false,
          critical: Boolean(b.critical),
          combinedRule,
          consecutiveFailuresToDown: Math.min(20, Math.max(1, Number(b.consecutiveFailuresToDown ?? 3))),
          consecutiveSuccessesToUp: Math.min(20, Math.max(1, Number(b.consecutiveSuccessesToUp ?? 2))),
          timeoutMs: Math.min(15000, Math.max(1000, Number(b.timeoutMs ?? 4000))),
          createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "targets", id });
      res.json({ ok: true, id });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to save target." });
    }
  });

  router.post("/targets/bulk-csv", requireAuth, async (req, res) => {
    try {
      const rows = parseCsvLines(req.body?.csv || "");
      if (!rows.length) return res.status(400).json({ error: "CSV is empty." });

      const userRef = db.collection("users").doc(req.user.uid);
      const zonesSnap = await userRef.collection("monitor_zones").get();
      const zoneByName = new Map(zonesSnap.docs.map((d) => [String(d.data().name || "").toLowerCase(), d.id]));

      let imported = 0;
      const skipped = [];

      for (const r of rows) {
        const name = String(r.name || "").trim().slice(0, 100);
        const address = String(r.address || "").trim();
        const protocol = ["icmp", "tcp", "http", "https"].includes(String(r.protocol || "icmp").toLowerCase())
          ? String(r.protocol || "icmp").toLowerCase()
          : "icmp";
        const checkSource = ["mikrotik", "cloud", "both"].includes(String(r.check_source || r.checksource || "cloud").toLowerCase())
          ? String(r.check_source || r.checksource || "cloud").toLowerCase()
          : "cloud";

        if (!name || !isValidTargetAddress(address, protocol, checkSource)) {
          skipped.push(`${name || address || "row"}: invalid address`);
          continue;
        }
        const rawZone = String(r.zone_id || r.zone || "").trim();
        const zoneId = isSafeDocId(rawZone) ? rawZone : zoneByName.get(rawZone.toLowerCase()) || "";
        const routerId = isSafeDocId(r.router_id) ? r.router_id : "";

        const id = `tgt_${Date.now()}_${imported}`;
        await userRef.collection("monitor_targets").doc(id).set({
          userId: req.user.uid,
          name,
          address,
          checkSource,
          routerId,
          protocol,
          port: r.port ? Math.min(65535, Math.max(1, Number(r.port))) : null,
          zoneId,
          enabled: true,
          critical: String(r.critical || "").toLowerCase() === "true",
          combinedRule: String(r.combined_rule || "all_fail").toLowerCase() === "any_fail" ? "any_fail" : "all_fail",
          consecutiveFailuresToDown: Math.min(20, Math.max(1, Number(r.failures_to_down || 3))),
          consecutiveSuccessesToUp: Math.min(20, Math.max(1, Number(r.successes_to_up || 2))),
          timeoutMs: 4000,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
        imported++;
      }

      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "targets", imported });
      res.json({ ok: true, imported, skipped });
    } catch (err) {
      res.status(500).json({ error: err.message || "Bulk CSV import failed." });
    }
  });

  router.delete("/targets/:id", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid target ID." });
      await db.collection("users").doc(req.user.uid).collection("monitor_targets").doc(id).delete();
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "targets", id, deleted: true });
      res.json({ ok: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to delete target." });
    }
  });

  // ---- PPP SESSIONS CRUD ----
  router.post("/ppp-sessions", requireAuth, async (req, res) => {
    try {
      const b = req.body || {};
      const routerId = String(b.routerId || "").trim();
      const username = String(b.username || "").trim().slice(0, 100);
      if (!isSafeDocId(routerId)) return res.status(400).json({ error: "Select a valid router." });
      if (!username) return res.status(400).json({ error: "PPP username/secret name is required." });

      const id = isSafeDocId(b.id)
        ? b.id
        : `ppp_${routerId}_${username.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 60)}`;
      const ref = db.collection("users").doc(req.user.uid).collection("monitor_ppp_sessions").doc(id);
      const prev = await ref.get();
      await ref.set(
        {
          userId: req.user.uid,
          routerId,
          username,
          zoneId: isSafeDocId(b.zoneId) ? b.zoneId : "",
          enabled: b.enabled !== false,
          critical: Boolean(b.critical),
          status: prev.exists ? prev.data().status || "UNKNOWN" : "UNKNOWN",
          downSinceMs: prev.exists ? prev.data().downSinceMs || null : null,
          createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "pppSessions", id });
      res.json({ ok: true, id });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to save PPP session." });
    }
  });

  router.delete("/ppp-sessions/:id", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid PPP session ID." });
      await db.collection("users").doc(req.user.uid).collection("monitor_ppp_sessions").doc(id).delete();
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "pppSessions", id, deleted: true });
      res.json({ ok: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to delete PPP session." });
    }
  });

  // ---- MAINTENANCE WINDOWS (RBAC Enforced) ----
  router.post("/maintenance", requireAuth, async (req, res) => {
    try {
      const userRef = db.collection("users").doc(req.user.uid);
      const settingsSnap = await userRef.collection("monitor_settings").doc("config").get();
      const perms = await resolveMonitorPermissions(db, req, settingsSnap.exists ? settingsSnap.data() : {});
      if (!perms.canEditMaintenance) {
        return res.status(403).json({ error: "Your role does not have permission to edit maintenance windows." });
      }

      const b = req.body || {};
      const name = String(b.name || "Scheduled Maintenance").trim().slice(0, 100);
      const scopeType = b.scopeType === "router" ? "router" : "zone";
      const scopeId = String(b.scopeId || "").trim();
      const recurrence = b.recurrence === "weekly" ? "weekly" : "once";
      const timezone = String(b.timezone || "Asia/Kolkata").trim().slice(0, 64);

      if (!isSafeDocId(scopeId)) return res.status(400).json({ error: "Select a valid Zone or Router scope." });

      let startAtMs = null;
      let endAtMs = null;
      let startTime = String(b.startTime || "").trim();
      let endTime = String(b.endTime || "").trim();
      let daysOfWeek = Array.isArray(b.daysOfWeek) ? b.daysOfWeek.map(Number).filter((n) => n >= 1 && n <= 7) : [];

      if (recurrence === "once") {
        startAtMs = Number(b.startAtMs || Date.parse(startTime));
        endAtMs = Number(b.endAtMs || Date.parse(endTime));
        if (!Number.isFinite(startAtMs) || !Number.isFinite(endAtMs) || endAtMs <= startAtMs) {
          return res.status(400).json({ error: "End time must be after start time for one-time maintenance." });
        }
      } else {
        if (!/^\d{1,2}:\d{2}$/.test(startTime) || !/^\d{1,2}:\d{2}$/.test(endTime)) {
          return res.status(400).json({ error: "Provide start and end time in HH:MM format for weekly maintenance." });
        }
        if (!daysOfWeek.length) daysOfWeek = [7];
      }

      const id = isSafeDocId(b.id) ? b.id : `mnt_${Date.now()}`;
      const ref = userRef.collection("monitor_maintenance_windows").doc(id);
      const prev = await ref.get();
      await ref.set(
        {
          userId: req.user.uid,
          name,
          scopeType,
          scopeId,
          recurrence,
          startTime,
          endTime,
          startAtMs,
          endAtMs,
          daysOfWeek,
          timezone,
          recordMetrics: b.recordMetrics !== false,
          enabled: b.enabled !== false,
          createdAt: prev.exists ? prev.data().createdAt : FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "maintenanceWindows", id });
      res.json({ ok: true, id });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to save maintenance window." });
    }
  });

  router.delete("/maintenance/:id", requireAuth, async (req, res) => {
    try {
      const userRef = db.collection("users").doc(req.user.uid);
      const settingsSnap = await userRef.collection("monitor_settings").doc("config").get();
      const perms = await resolveMonitorPermissions(db, req, settingsSnap.exists ? settingsSnap.data() : {});
      if (!perms.canEditMaintenance) {
        return res.status(403).json({ error: "Your role does not have permission to edit maintenance windows." });
      }
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid maintenance ID." });
      await userRef.collection("monitor_maintenance_windows").doc(id).delete();
      broadcastMonitorEvent(req.user.uid, "config_changed", { collection: "maintenanceWindows", id, deleted: true });
      res.json({ ok: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to delete maintenance window." });
    }
  });

  // ---- ESCALATION, CHANNELS, TONES & PERMISSIONS SETTINGS ----
  router.get("/settings", requireAuth, async (req, res) => {
    try {
      const snap = await db.collection("users").doc(req.user.uid).collection("monitor_settings").doc("config").get();
      const settings = {
        ...DEFAULT_MONITOR_SETTINGS,
        ...(snap.exists ? snap.data() : {}),
        tones: { ...DEFAULT_MONITOR_SETTINGS.tones, ...(snap.exists ? snap.data()?.tones || {} : {}) },
        permissions: { ...DEFAULT_MONITOR_SETTINGS.permissions, ...(snap.exists ? snap.data()?.permissions || {} : {}) }
      };
      res.json({ ok: true, settings });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to load monitor settings." });
    }
  });

  router.post("/settings", requireAuth, async (req, res) => {
    try {
      const b = req.body || {};
      const webhookUrl = String(b.webhookUrl || "").trim();
      const discordWebhookUrl = String(b.discordWebhookUrl || "").trim();
      const slackWebhookUrl = String(b.slackWebhookUrl || "").trim();

      if (!isSafeWebhookUrl(webhookUrl)) return res.status(400).json({ error: "Generic Webhook URL must be a valid public HTTPS URL." });
      if (!isSafeWebhookUrl(discordWebhookUrl)) return res.status(400).json({ error: "Discord Webhook URL must be a valid public HTTPS URL." });
      if (!isSafeWebhookUrl(slackWebhookUrl)) return res.status(400).json({ error: "Slack Webhook URL must be a valid public HTTPS URL." });

      const validMode = (v) => (["sound", "vibrate", "mute"].includes(v) ? v : "sound");
      const tonesIn = b.tones || {};
      const permsIn = b.permissions || {};

      const doc = {
        userId: req.user.uid,
        timezone: String(b.timezone || "Asia/Kolkata").trim().slice(0, 64),
        pollIntervalSeconds: Math.min(300, Math.max(15, Number(b.pollIntervalSeconds ?? 30))),
        escalationTimeoutMinutes: Math.min(1440, Math.max(1, Number(b.escalationTimeoutMinutes ?? 10))),
        escalationTargetChatId: String(b.escalationTargetChatId || "").trim().slice(0, 64),
        alertChatId: String(b.alertChatId || "").trim().slice(0, 64),
        webhookUrl,
        discordWebhookUrl,
        slackWebhookUrl,
        tones: {
          urgent: String(tonesIn.urgent || "urgent_alarm").slice(0, 48),
          standard: String(tonesIn.standard || "standard_chime").slice(0, 48),
          soft: String(tonesIn.soft || "soft_ping").slice(0, 48),
          urgentMode: validMode(tonesIn.urgentMode),
          standardMode: validMode(tonesIn.standardMode),
          softMode: validMode(tonesIn.softMode)
        },
        permissions: {
          acknowledgeRoles: Array.isArray(permsIn.acknowledgeRoles)
            ? permsIn.acknowledgeRoles.filter((r) => ["owner", "admin", "operator", "viewer"].includes(r))
            : ["owner", "admin", "operator"],
          maintenanceEditRoles: Array.isArray(permsIn.maintenanceEditRoles)
            ? permsIn.maintenanceEditRoles.filter((r) => ["owner", "admin", "operator", "viewer"].includes(r))
            : ["owner", "admin"]
        },
        updatedAt: FieldValue.serverTimestamp()
      };

      await db.collection("users").doc(req.user.uid).collection("monitor_settings").doc("config").set(doc, { merge: true });
      broadcastMonitorEvent(req.user.uid, "settings_updated", doc);
      res.json({ ok: true, settings: doc });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to save monitor settings." });
    }
  });

  // ---- ACKNOWLEDGE INCIDENT (RBAC Enforced + SSE Broadcast) ----
  router.post("/incidents/:id/acknowledge", requireAuth, async (req, res) => {
    try {
      const userRef = db.collection("users").doc(req.user.uid);
      const settingsSnap = await userRef.collection("monitor_settings").doc("config").get();
      const perms = await resolveMonitorPermissions(db, req, settingsSnap.exists ? settingsSnap.data() : {});
      if (!perms.canAcknowledge) {
        return res.status(403).json({ error: "Your role does not have permission to acknowledge incidents." });
      }

      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid incident ID." });
      const ref = userRef.collection("monitor_incidents").doc(id);
      const snap = await ref.get();
      if (!snap.exists) return res.status(404).json({ error: "Incident not found." });

      const nowMs = Date.now();
      const actor = req.user.email || req.user.name || req.user.uid;
      await ref.set(
        {
          acknowledgedBy: actor,
          acknowledgedAtMs: nowMs,
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
      broadcastMonitorEvent(req.user.uid, "acknowledged", {
        incidentId: id,
        acknowledgedBy: actor,
        acknowledgedAtMs: nowMs
      });
      res.json({ ok: true, incidentId: id, acknowledgedBy: actor, acknowledgedAtMs: nowMs });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to acknowledge incident." });
    }
  });

  // ---- SNOOZE NODE OR ZONE (15m / 30m / 1h / custom) ----
  router.post("/snoozes", requireAuth, async (req, res) => {
    try {
      const b = req.body || {};
      const entityType = ["target", "ppp", "zone"].includes(String(b.entityType || ""))
        ? String(b.entityType)
        : "target";
      const entityId = String(b.entityId || "").trim();
      if (!isSafeDocId(entityId)) return res.status(400).json({ error: "Invalid entity ID." });

      const durationMinutes = Math.min(10080, Math.max(1, Number(b.durationMinutes || 30)));
      const untilMs = Number(b.untilMs || Date.now() + durationMinutes * 60_000);
      const id = `snz_${entityType}_${entityId}`;
      const actor = req.user.email || req.user.uid;

      await db.collection("users").doc(req.user.uid).collection("monitor_snoozes").doc(id).set(
        {
          userId: req.user.uid,
          entityType,
          entityId,
          untilMs,
          createdBy: actor,
          reason: String(b.reason || "").slice(0, 160),
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        },
        { merge: true }
      );
      broadcastMonitorEvent(req.user.uid, "snooze_updated", { id, entityType, entityId, untilMs });
      res.json({ ok: true, id, untilMs });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to create snooze." });
    }
  });

  router.delete("/snoozes/:id", requireAuth, async (req, res) => {
    try {
      const id = String(req.params.id || "").trim();
      if (!isSafeDocId(id)) return res.status(400).json({ error: "Invalid snooze ID." });
      await db.collection("users").doc(req.user.uid).collection("monitor_snoozes").doc(id).delete();
      broadcastMonitorEvent(req.user.uid, "snooze_updated", { id, cleared: true });
      res.json({ ok: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to clear snooze." });
    }
  });

  // ---- REPORTS & PDF EXPORT ----
  async function loadReportData(uid, query) {
    const userRef = db.collection("users").doc(uid);
    const [tSnap, pSnap, zSnap, rSnap, incSnap, evtSnap, cfgSnap] = await Promise.all([
      userRef.collection("monitor_targets").get(),
      userRef.collection("monitor_ppp_sessions").get(),
      userRef.collection("monitor_zones").get(),
      userRef.collection("monitor_routers").get(),
      userRef.collection("monitor_incidents").orderBy("downAtMs", "desc").limit(1000).get(),
      userRef.collection("monitor_alert_events").orderBy("sentAtMs", "desc").limit(1000).get(),
      userRef.collection("monitor_settings").doc("config").get()
    ]);

    const timezone = (cfgSnap.exists ? cfgSnap.data()?.timezone : null) || "Asia/Kolkata";
    const nowMs = Date.now();
    const toMs = query.to ? (Number(query.to) || Date.parse(String(query.to)) || nowMs) : nowMs;
    const fromMs = query.from ? (Number(query.from) || Date.parse(String(query.from)) || toMs - 7 * 86_400_000) : toMs - 7 * 86_400_000;

    return buildMonitorReport({
      targets: tSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      pppSessions: pSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      zones: zSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      routers: rSnap.docs.map((d) => sanitizeRouterForClient({ id: d.id, ...d.data() })),
      incidents: incSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      alertEvents: evtSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
      filters: {
        fromMs,
        toMs,
        zoneId: query.zoneId || "",
        routerId: query.routerId || "",
        entityType: query.entityType || "all",
        entityId: query.entityId || "",
        eventType: query.eventType || "all"
      },
      timezone,
      nowMs
    });
  }

  router.get("/reports", requireAuth, async (req, res) => {
    try {
      const report = await loadReportData(req.user.uid, req.query || {});
      res.json({ ok: true, report });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to generate report." });
    }
  });

  router.get("/reports/summary", requireAuth, async (req, res) => {
    try {
      const report = await loadReportData(req.user.uid, req.query || {});
      res.json({ ok: true, summary: buildMobileReportSummary(report) });
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to generate mobile report summary." });
    }
  });

  router.get("/reports/pdf", requireAuth, async (req, res) => {
    try {
      const report = await loadReportData(req.user.uid, req.query || {});
      const pdfBuf = renderMonitorReportPdf(report);
      const fromSlug = String(report.filters.fromFormatted || "start").slice(0, 10);
      const toSlug = String(report.filters.toFormatted || "end").slice(0, 10);
      const filename = `teleschedule-monitor-report_${fromSlug}_to_${toSlug}.pdf`;
      res.setHeader("Content-Type", "application/pdf");
      res.setHeader("Content-Disposition", `attachment; filename="${filename}"`);
      res.send(pdfBuf);
    } catch (err) {
      res.status(500).json({ error: err.message || "Failed to generate PDF report." });
    }
  });

  return router;
}
