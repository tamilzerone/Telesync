/**
 * TeleSchedule Monitor Web Panel Controller
 * Implements: Live Dashboard (SSE), Routers, Targets + Bulk CSV, PPP Sessions,
 * Zones, Maintenance Windows, Escalation & Tones, and Reports + Chart.js + PDF Export.
 */

const $ = (id) => document.getElementById(id);

function el(tag, attrs = {}, text = null) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === "class") node.className = v;
    else if (k === "style") node.setAttribute("style", v);
    else if (k.startsWith("data-")) node.setAttribute(k, v);
    else node[k] = v;
  }
  if (text !== null && text !== undefined) node.textContent = String(text);
  return node;
}

function toast(msg) {
  if (window.__teleScheduleMonitorBridge?.toast) {
    window.__teleScheduleMonitorBridge.toast(msg);
  } else {
    const t = $("toast");
    if (!t) return;
    t.textContent = msg;
    t.style.display = "block";
    clearTimeout(window.__toastTimer);
    window.__toastTimer = setTimeout(() => { t.style.display = "none"; }, 4200);
  }
}

async function getToken() {
  if (!window.__teleScheduleMonitorBridge?.getToken) return "";
  return window.__teleScheduleMonitorBridge.getToken();
}

async function monApi(url, opts = {}) {
  const token = await getToken();
  if (!token) throw new Error("Sign in with Google to use Monitor.");
  const res = await fetch(url, {
    ...opts,
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`,
      ...(opts.headers || {})
    }
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
  return data;
}

let monState = null;
let monLoaded = false;
let sseAbortController = null;
let sseReconnectTimer = null;
let barChart = null;
let lineChart = null;
let lastReportData = null;

function fmtCountdown(untilMs) {
  const rem = Math.max(0, Math.floor((Number(untilMs) - Date.now()) / 1000));
  if (rem <= 0) return "expired";
  const h = Math.floor(rem / 3600);
  const m = Math.floor((rem % 3600) / 60);
  const s = rem % 60;
  return h > 0 ? `${h}h ${m}m ${s}s` : `${m}m ${s}s`;
}

function fmtDuration(sec) {
  const total = Math.max(0, Math.floor(Number(sec || 0)));
  const d = Math.floor(total / 86400);
  const h = Math.floor((total % 86400) / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  return `${d}d ${h}h ${m}m ${s}s`;
}

function statusPill(status) {
  const s = String(status || "UNKNOWN").toUpperCase();
  let cls = "pill";
  if (s === "DOWN" || s === "AUTH_ERROR") cls = "pill danger";
  else if (s === "UNKNOWN" || s === "UNREACHABLE") cls = "pill warn";
  else if (s === "MAINTENANCE" || s === "SNOOZED") cls = "pill info";
  return el("span", { class: cls }, s);
}

function switchMonSubTab(name) {
  document.querySelectorAll("#monSubTabs .tab").forEach((b) => {
    b.classList.toggle("active", b.dataset.montab === name);
  });
  document.querySelectorAll("div[id^='montab-']").forEach((d) => d.classList.add("hidden"));
  const target = $(`montab-${name}`);
  if (target) target.classList.remove("hidden");
  if (name === "reports" && !lastReportData && monLoaded) {
    runReport().catch(() => {});
  }
}

function populateSelect(selectEl, items, { blankLabel = "— None —", valueKey = "id", labelFn = (x) => x.name } = {}) {
  if (!selectEl) return;
  const prev = selectEl.value;
  selectEl.textContent = "";
  if (blankLabel !== null) selectEl.appendChild(el("option", { value: "" }, blankLabel));
  items.forEach((item) => {
    selectEl.appendChild(el("option", { value: item[valueKey] }, labelFn(item)));
  });
  if (prev && Array.from(selectEl.options).some((o) => o.value === prev)) {
    selectEl.value = prev;
  }
}

function populateAllDropdowns() {
  const routers = monState?.routers || [];
  const zones = monState?.zones || [];
  const targets = monState?.targets || [];

  populateSelect($("monLiveFilterZone"), zones, { blankLabel: "All Zones" });
  populateSelect($("monTargetRouter"), routers, { blankLabel: "— Select Router —", labelFn: (r) => `${r.name} (${r.host})` });
  populateSelect($("monTargetZone"), zones, { blankLabel: "— No Zone —" });
  populateSelect($("monPppRouter"), routers, { blankLabel: "— Select Router —", labelFn: (r) => `${r.name} (${r.host})` });
  populateSelect($("monPppZone"), zones, { blankLabel: "— No Zone —" });
  populateSelect($("monPppFilterRouter"), routers, { blankLabel: "All Routers", labelFn: (r) => r.name });
  populateSelect($("monZoneUpstream"), targets, { blankLabel: "— None (Window Correlation Only) —", labelFn: (t) => `${t.name} (${t.address})` });
  populateSelect($("monRepZone"), zones, { blankLabel: "All Zones" });
  populateSelect($("monRepRouter"), routers, { blankLabel: "All Routers" });
  syncMaintScopeDropdown();
}

function syncMaintScopeDropdown() {
  const type = $("monMaintScopeType")?.value || "zone";
  const items = type === "router" ? (monState?.routers || []) : (monState?.zones || []);
  populateSelect($("monMaintScopeId"), items, {
    blankLabel: type === "router" ? "— Select Router —" : "— Select Zone —",
    labelFn: (x) => x.name
  });
}

// ---- Renderers ----

function renderLiveDashboard() {
  const targets = monState?.targets || [];
  const ppps = monState?.pppSessions || [];
  const zones = monState?.zones || [];
  const perms = monState?.permissions || { role: "owner", canAcknowledge: true, canEditMaintenance: true };
  const zoneMap = new Map(zones.map((z) => [z.id, z.name]));

  $("monRolePill").textContent = `Role: ${perms.role}`;
  $("monLastUpdated").textContent = `Timezone: ${monState?.timezone || "Asia/Kolkata"} • Updated ${new Date().toLocaleTimeString()}`;

  const rows = [
    ...zones.map((z) => ({ kind: "zone", name: z.name, subtitle: `Zone (${z.type})`, zoneId: z.id, item: z })),
    ...targets.map((t) => ({
      kind: "target",
      name: t.name,
      subtitle: `${t.address} • ${String(t.protocol || "icmp").toUpperCase()} • ${t.checkSource}${t.zoneId ? ` • ${zoneMap.get(t.zoneId) || ""}` : ""}`,
      zoneId: t.zoneId || "",
      item: t
    })),
    ...ppps.map((p) => ({
      kind: "ppp",
      name: `PPP: ${p.username}`,
      subtitle: `${p.remoteAddress || "Offline"}${p.zoneId ? ` • ${zoneMap.get(p.zoneId) || ""}` : ""}`,
      zoneId: p.zoneId || "",
      item: p
    }))
  ];

  let upC = 0, downC = 0, unkC = 0, mutedC = 0;
  for (const r of rows) {
    const st = r.item.displayStatus || "UP";
    if (st === "DOWN") downC++;
    else if (st === "UNKNOWN") unkC++;
    else if (st === "MAINTENANCE" || st === "SNOOZED") mutedC++;
    else upC++;
  }
  $("monKpiUp").textContent = String(upC);
  $("monKpiDown").textContent = String(downC);
  $("monKpiUnknown").textContent = String(unkC);
  $("monKpiMuted").textContent = String(mutedC);

  const filterStatus = $("monLiveFilterStatus")?.value || "ALL";
  const filterZone = $("monLiveFilterZone")?.value || "";
  const filtered = rows.filter((r) => {
    if (filterStatus !== "ALL" && r.item.displayStatus !== filterStatus) return false;
    if (filterZone && r.zoneId !== filterZone) return false;
    return true;
  });

  const tbody = $("monLiveTableBody");
  tbody.textContent = "";
  if (!filtered.length) {
    const tr = el("tr");
    tr.appendChild(el("td", { colspan: "5", class: "muted" }, "No monitored items match the filter. Add Routers, Targets, or Zones to start monitoring."));
    tbody.appendChild(tr);
  } else {
    filtered.forEach(({ kind, name, subtitle, item }) => {
      const tr = el("tr");

      // Col 1: Entity
      const td1 = el("td");
      td1.appendChild(el("strong", {}, name));
      if (item.critical) {
        td1.appendChild(document.createTextNode(" "));
        td1.appendChild(el("span", { class: "pill danger", style: "font-size:10px;padding:2px 6px;" }, "CRITICAL"));
      }
      td1.appendChild(el("div", { class: "muted", style: "font-size:11.5px;" }, subtitle));
      tr.appendChild(td1);

      // Col 2: Status
      const td2 = el("td");
      td2.appendChild(statusPill(item.displayStatus));
      if (item.liveStatus && item.liveStatus !== item.displayStatus) {
        td2.appendChild(el("div", { class: "muted", style: "font-size:11px;margin-top:3px;" }, `Raw: ${item.liveStatus}`));
      }
      tr.appendChild(td2);

      // Col 3: Fault classification
      const td3 = el("td");
      if (item.faultClassification) {
        td3.appendChild(el("div", { style: "font-weight:600;font-size:12px;" }, item.faultClassification));
      }
      if (item.muteReason) {
        td3.appendChild(el("div", { class: "pill info", style: "margin-top:4px;font-size:10.5px;" }, item.muteReason));
      }
      if (item.maintenanceActive) {
        td3.appendChild(el("div", { class: "muted", style: "font-size:11px;" }, `Maintenance: ${item.maintenanceWindowName || "Active"}`));
      }
      if (item.lastDetail) {
        td3.appendChild(el("div", { class: "muted", style: "font-size:11px;" }, item.lastDetail));
      }
      tr.appendChild(td3);

      // Col 4: Down Since / Snooze Countdown
      const td4 = el("td");
      if (item.downSinceFormatted) {
        td4.appendChild(el("div", { style: "font-size:12px;" }, `Down: ${item.downSinceFormatted}`));
      }
      if (item.acknowledgedBy) {
        td4.appendChild(el("div", { class: "pill", style: "margin-top:4px;font-size:10.5px;" }, `Ack by ${item.acknowledgedBy}`));
      } else if (item.escalatedAtMs) {
        td4.appendChild(el("div", { class: "pill danger", style: "margin-top:4px;font-size:10.5px;" }, "ESCALATED"));
      }
      if (item.snoozedUntilMs) {
        td4.appendChild(
          el("div", {
            class: "pill info",
            style: "margin-top:4px;font-size:10.5px;",
            "data-snooze-until": String(item.snoozedUntilMs)
          }, `Snoozed: ${fmtCountdown(item.snoozedUntilMs)}`)
        );
      }
      tr.appendChild(td4);

      // Col 5: Actions
      const td5 = el("td");
      const acts = el("div", { class: "row" });

      if (item.activeIncidentId && !item.acknowledgedAtMs && perms.canAcknowledge) {
        const bAck = el("button", { class: "btn btn-sm" }, "Acknowledge");
        bAck.onclick = async () => {
          try {
            await monApi(`/api/monitor/incidents/${encodeURIComponent(item.activeIncidentId)}/acknowledge`, { method: "POST" });
            toast("Incident acknowledged — escalation timer stopped.");
            await refreshMonitor();
          } catch (e) { toast(e.message); }
        };
        acts.appendChild(bAck);
      }

      if (item.snoozeId) {
        const bUnsnz = el("button", { class: "btn btn-ghost btn-sm" }, "Unsnooze");
        bUnsnz.onclick = async () => {
          try {
            await monApi(`/api/monitor/snoozes/${encodeURIComponent(item.snoozeId)}`, { method: "DELETE" });
            toast("Snooze cleared.");
            await refreshMonitor();
          } catch (e) { toast(e.message); }
        };
        acts.appendChild(bUnsnz);
      } else {
        const snzSel = el("select", { style: "width:auto;padding:5px 7px;font-size:11.5px;" });
        [
          ["", "Snooze..."],
          ["15", "Snooze 15m"],
          ["30", "Snooze 30m"],
          ["60", "Snooze 1h"],
          ["custom", "Custom mins..."]
        ].forEach(([v, l]) => snzSel.appendChild(el("option", { value: v }, l)));
        snzSel.onchange = async () => {
          let mins = snzSel.value;
          if (!mins) return;
          if (mins === "custom") {
            mins = prompt("Snooze duration in minutes (1–10080):", "120");
            if (!mins) { snzSel.value = ""; return; }
          }
          const num = Number(mins);
          if (!Number.isFinite(num) || num < 1) { snzSel.value = ""; return; }
          try {
            await monApi("/api/monitor/snoozes", {
              method: "POST",
              body: JSON.stringify({ entityType: kind, entityId: item.id, durationMinutes: num })
            });
            toast(`Snoozed ${name} for ${num}m.`);
            await refreshMonitor();
          } catch (e) { toast(e.message); }
          finally { snzSel.value = ""; }
        };
        acts.appendChild(snzSel);
      }
      td5.appendChild(acts);
      tr.appendChild(td5);
      tbody.appendChild(tr);
    });
  }

  // Recent Incidents
  const incWrap = $("monRecentIncidents");
  incWrap.textContent = "";
  const incs = (monState?.incidents || []).slice(0, 15);
  if (!incs.length) {
    incWrap.appendChild(el("p", { class: "muted" }, "No incidents recorded yet."));
  } else {
    incs.forEach((inc) => {
      const box = el("div", { class: "item" });
      const top = el("div", { class: "row-between" });
      top.appendChild(el("strong", {}, `${inc.entityName} (${inc.entityType})`));
      top.appendChild(statusPill(inc.status === "OPEN" ? "DOWN" : "UP"));
      box.appendChild(top);
      const details = [
        inc.faultClassification || "",
        inc.durationSeconds != null ? `Downtime: ${fmtDuration(inc.durationSeconds)}` : "Ongoing",
        inc.maintenanceActive ? "Maintenance" : "",
        inc.muteReason ? `Muted: ${inc.muteReason}` : "",
        inc.acknowledgedBy ? `Ack: ${inc.acknowledgedBy}` : ""
      ].filter(Boolean).join(" • ");
      box.appendChild(el("div", { class: "muted", style: "font-size:12px;margin-top:4px;" }, details));
      if (inc.status === "OPEN" && !inc.acknowledgedAtMs && perms.canAcknowledge) {
        const b = el("button", { class: "btn btn-sm", style: "margin-top:6px;" }, "Acknowledge");
        b.onclick = async () => {
          try {
            await monApi(`/api/monitor/incidents/${encodeURIComponent(inc.id)}/acknowledge`, { method: "POST" });
            toast("Incident acknowledged.");
            await refreshMonitor();
          } catch (e) { toast(e.message); }
        };
        box.appendChild(b);
      }
      incWrap.appendChild(box);
    });
  }

  // Recent Alert Events
  const evtWrap = $("monRecentAlerts");
  evtWrap.textContent = "";
  const evts = (monState?.alertEvents || []).slice(0, 15);
  if (!evts.length) {
    evtWrap.appendChild(el("p", { class: "muted" }, "No outbound alerts yet."));
  } else {
    evts.forEach((ev) => {
      const box = el("div", { class: "item" });
      const top = el("div", { class: "row-between" });
      top.appendChild(el("strong", {}, ev.payload?.title || `${ev.type}: ${ev.entityId}`));
      top.appendChild(el("span", { class: "pill info" }, `${ev.toneCategory || "standard"} (${ev.deliveryMode || "sound"})`));
      box.appendChild(top);
      box.appendChild(el("div", { class: "muted", style: "font-size:12px;margin-top:4px;white-space:pre-line;" }, ev.payload?.text || ""));
      box.appendChild(el("div", { class: "muted", style: "font-size:11px;margin-top:4px;" }, `Channels: ${(ev.channels || []).join(", ")}`));
      evtWrap.appendChild(box);
    });
  }
}

function renderRouters() {
  const list = monState?.routers || [];
  $("monRouterCount").textContent = String(list.length);
  const wrap = $("monRoutersList");
  wrap.textContent = "";
  if (!list.length) {
    wrap.appendChild(el("p", { class: "muted" }, "No MikroTik routers added yet."));
    return;
  }
  list.forEach((r) => {
    const card = el("div", { class: "item" });
    const top = el("div", { class: "row-between" });
    const info = el("div");
    info.appendChild(el("strong", {}, r.name));
    info.appendChild(el("div", { class: "muted", style: "font-size:12px;" }, `${r.host}:${r.apiPort} • ${r.apiMode} • user: ${r.username}`));
    if (r.lastError) info.appendChild(el("div", { style: "color:#fca5a5;font-size:11.5px;margin-top:3px;" }, r.lastError));
    top.append(info, statusPill(r.status === "ONLINE" ? "UP" : r.status));
    card.appendChild(top);

    const acts = el("div", { class: "row", style: "margin-top:8px;" });
    const bTest = el("button", { class: "btn btn-sm" }, "Test Connection");
    bTest.onclick = async () => {
      bTest.disabled = true;
      try {
        const res = await monApi(`/api/monitor/routers/${encodeURIComponent(r.id)}/test`, { method: "POST" });
        toast(`Router OK: ${res.identity || r.name} (${res.version || "RouterOS"})`);
        await refreshMonitor();
      } catch (e) { toast(e.message); await refreshMonitor(); }
      finally { bTest.disabled = false; }
    };

    const bSyncPpp = el("button", { class: "btn btn-ghost btn-sm" }, "Sync PPP");
    bSyncPpp.onclick = async () => {
      bSyncPpp.disabled = true;
      try {
        const res = await monApi(`/api/monitor/routers/${encodeURIComponent(r.id)}/sync-ppp`, { method: "POST" });
        toast(`Synced ${res.synced} PPP sessions (${res.activeCount} active).`);
        await refreshMonitor();
      } catch (e) { toast(e.message); }
      finally { bSyncPpp.disabled = false; }
    };

    const bEdit = el("button", { class: "btn btn-ghost btn-sm" }, "Edit");
    bEdit.onclick = () => {
      $("monRouterId").value = r.id;
      $("monRouterName").value = r.name || "";
      $("monRouterHost").value = r.host || "";
      $("monRouterApiMode").value = r.apiMode || "rest_https";
      $("monRouterPort").value = r.apiPort || 443;
      $("monRouterUser").value = r.username || "";
      $("monRouterPass").value = "";
      $("monRouterEnabled").checked = r.enabled !== false;
      $("monRouterFormTitle").textContent = `Edit Router: ${r.name}`;
      $("btnMonRouterReset").classList.remove("hidden");
    };

    const bDel = el("button", { class: "btn btn-danger btn-sm" }, "Delete");
    bDel.onclick = async () => {
      if (!confirm(`Delete router "${r.name}"?`)) return;
      await monApi(`/api/monitor/routers/${encodeURIComponent(r.id)}`, { method: "DELETE" });
      toast("Router deleted.");
      await refreshMonitor();
    };

    acts.append(bTest, bSyncPpp, bEdit, bDel);
    card.appendChild(acts);
    wrap.appendChild(card);
  });
}

function renderTargets() {
  const list = monState?.targets || [];
  const zoneMap = new Map((monState?.zones || []).map((z) => [z.id, z.name]));
  const routerMap = new Map((monState?.routers || []).map((r) => [r.id, r.name]));
  $("monTargetCount").textContent = String(list.length);
  const wrap = $("monTargetsList");
  wrap.textContent = "";
  if (!list.length) {
    wrap.appendChild(el("p", { class: "muted" }, "No ping targets configured yet."));
    return;
  }
  list.forEach((t) => {
    const card = el("div", { class: "item" });
    const top = el("div", { class: "row-between" });
    const info = el("div");
    info.appendChild(el("strong", {}, `${t.name} (${t.address})`));
    const meta = [
      String(t.protocol || "icmp").toUpperCase() + (t.port ? `:${t.port}` : ""),
      `source: ${t.checkSource}`,
      t.routerId ? `router: ${routerMap.get(t.routerId) || t.routerId}` : "",
      t.zoneId ? `zone: ${zoneMap.get(t.zoneId) || t.zoneId}` : "",
      `rule: ${t.combinedRule}`,
      `fail:${t.consecutiveFailuresToDown}/ok:${t.consecutiveSuccessesToUp}`
    ].filter(Boolean).join(" • ");
    info.appendChild(el("div", { class: "muted", style: "font-size:12px;" }, meta));
    top.append(info, statusPill(t.displayStatus));
    card.appendChild(top);

    const acts = el("div", { class: "row", style: "margin-top:8px;" });
    const bEdit = el("button", { class: "btn btn-ghost btn-sm" }, "Edit");
    bEdit.onclick = () => {
      $("monTargetId").value = t.id;
      $("monTargetName").value = t.name || "";
      $("monTargetAddress").value = t.address || "";
      $("monTargetProtocol").value = t.protocol || "icmp";
      $("monTargetPort").value = t.port || "";
      $("monTargetSource").value = t.checkSource || "cloud";
      $("monTargetRouter").value = t.routerId || "";
      $("monTargetZone").value = t.zoneId || "";
      $("monTargetRule").value = t.combinedRule || "all_fail";
      $("monTargetFailThresh").value = t.consecutiveFailuresToDown ?? 3;
      $("monTargetSuccThresh").value = t.consecutiveSuccessesToUp ?? 2;
      $("monTargetEnabled").checked = t.enabled !== false;
      $("monTargetCritical").checked = Boolean(t.critical);
      $("monTargetFormTitle").textContent = `Edit Target: ${t.name}`;
      $("btnMonTargetReset").classList.remove("hidden");
    };
    const bDel = el("button", { class: "btn btn-danger btn-sm" }, "Delete");
    bDel.onclick = async () => {
      if (!confirm(`Delete target "${t.name}"?`)) return;
      await monApi(`/api/monitor/targets/${encodeURIComponent(t.id)}`, { method: "DELETE" });
      toast("Target deleted.");
      await refreshMonitor();
    };
    acts.append(bEdit, bDel);
    card.appendChild(acts);
    wrap.appendChild(card);
  });
}

function renderPppSessions() {
  const filterRouter = $("monPppFilterRouter")?.value || "";
  const all = monState?.pppSessions || [];
  const list = filterRouter ? all.filter((p) => p.routerId === filterRouter) : all;
  const routerMap = new Map((monState?.routers || []).map((r) => [r.id, r.name]));
  const zones = monState?.zones || [];

  $("monPppCount").textContent = String(list.length);
  const wrap = $("monPppList");
  wrap.textContent = "";
  if (!list.length) {
    wrap.appendChild(el("p", { class: "muted" }, "No PPP sessions yet. Use 'Sync PPP' on a Router or add manually."));
    return;
  }
  list.forEach((p) => {
    const card = el("div", { class: "item" });
    const top = el("div", { class: "row-between" });
    const info = el("div");
    info.appendChild(el("strong", {}, p.username));
    info.appendChild(el("div", { class: "muted", style: "font-size:12px;" },
      `Router: ${routerMap.get(p.routerId) || p.routerId} • IP: ${p.remoteAddress || "—"} • Uptime: ${p.uptime || "—"}`
    ));
    top.append(info, statusPill(p.displayStatus));
    card.appendChild(top);

    const acts = el("div", { class: "row", style: "margin-top:8px;" });
    const bToggle = el("button", { class: p.enabled !== false ? "btn btn-sm" : "btn btn-ghost btn-sm" }, p.enabled !== false ? "Monitoring: ON" : "Monitoring: OFF");
    bToggle.onclick = async () => {
      await monApi("/api/monitor/ppp-sessions", {
        method: "POST",
        body: JSON.stringify({ ...p, enabled: p.enabled === false })
      });
      toast(`PPP ${p.username} monitoring ${p.enabled === false ? "enabled" : "paused"}.`);
      await refreshMonitor();
    };

    const zSel = el("select", { style: "width:auto;padding:5px 8px;font-size:12px;" });
    zSel.appendChild(el("option", { value: "" }, "No Zone"));
    zones.forEach((z) => {
      const opt = el("option", { value: z.id }, z.name);
      if (z.id === p.zoneId) opt.selected = true;
      zSel.appendChild(opt);
    });
    zSel.onchange = async () => {
      await monApi("/api/monitor/ppp-sessions", {
        method: "POST",
        body: JSON.stringify({ ...p, zoneId: zSel.value })
      });
      toast(`Assigned zone for ${p.username}.`);
      await refreshMonitor();
    };

    const bDel = el("button", { class: "btn btn-danger btn-sm" }, "Delete");
    bDel.onclick = async () => {
      await monApi(`/api/monitor/ppp-sessions/${encodeURIComponent(p.id)}`, { method: "DELETE" });
      toast("PPP session removed.");
      await refreshMonitor();
    };
    acts.append(bToggle, zSel, bDel);
    card.appendChild(acts);
    wrap.appendChild(card);
  });
}

function renderZones() {
  const list = monState?.zones || [];
  const targetMap = new Map((monState?.targets || []).map((t) => [t.id, t.name]));
  $("monZoneCount").textContent = String(list.length);
  const wrap = $("monZonesList");
  wrap.textContent = "";
  if (!list.length) {
    wrap.appendChild(el("p", { class: "muted" }, "No zones configured yet."));
    return;
  }
  list.forEach((z) => {
    const memberTargets = (monState?.targets || []).filter((t) => t.zoneId === z.id).length;
    const memberPpps = (monState?.pppSessions || []).filter((p) => p.zoneId === z.id).length;
    const card = el("div", { class: "item" });
    const top = el("div", { class: "row-between" });
    const info = el("div");
    info.appendChild(el("strong", {}, `${z.name} [${z.type}]`));
    info.appendChild(el("div", { class: "muted", style: "font-size:12px;" },
      `Window: ${z.muteWindowSeconds}s • Threshold: ${z.zoneMuteThreshold} • Grace: ${z.recoveryGraceSeconds}s • Members: ${memberTargets} targets, ${memberPpps} PPP`
    ));
    if (z.upstreamTargetId) {
      info.appendChild(el("div", { class: "muted", style: "font-size:12px;" }, `Upstream Gateway: ${targetMap.get(z.upstreamTargetId) || z.upstreamTargetId}`));
    }
    top.append(info, statusPill(z.displayStatus));
    card.appendChild(top);

    const acts = el("div", { class: "row", style: "margin-top:8px;" });
    const bEdit = el("button", { class: "btn btn-ghost btn-sm" }, "Edit");
    bEdit.onclick = () => {
      $("monZoneId").value = z.id;
      $("monZoneName").value = z.name || "";
      $("monZoneType").value = z.type || "site";
      $("monZoneUpstream").value = z.upstreamTargetId || "";
      $("monZoneMuteWin").value = z.muteWindowSeconds ?? 300;
      $("monZoneMuteThresh").value = z.zoneMuteThreshold ?? 2;
      $("monZoneGrace").value = z.recoveryGraceSeconds ?? 45;
      $("monZoneFormTitle").textContent = `Edit Zone: ${z.name}`;
      $("btnMonZoneReset").classList.remove("hidden");
    };
    const bDel = el("button", { class: "btn btn-danger btn-sm" }, "Delete");
    bDel.onclick = async () => {
      if (!confirm(`Delete zone "${z.name}"?`)) return;
      await monApi(`/api/monitor/zones/${encodeURIComponent(z.id)}`, { method: "DELETE" });
      toast("Zone deleted.");
      await refreshMonitor();
    };
    acts.append(bEdit, bDel);
    card.appendChild(acts);
    wrap.appendChild(card);
  });
}

function renderMaintenance() {
  const list = monState?.maintenanceWindows || [];
  const perms = monState?.permissions || { canEditMaintenance: true };
  const zoneMap = new Map((monState?.zones || []).map((z) => [z.id, z.name]));
  const routerMap = new Map((monState?.routers || []).map((r) => [r.id, r.name]));

  $("btnMonSaveMaint").disabled = !perms.canEditMaintenance;
  $("monMaintPermNote").textContent = perms.canEditMaintenance
    ? "Alerts are suppressed during maintenance while incidents continue to be recorded with maintenanceActive = true."
    : "Read-only: Your role does not have permission to edit maintenance windows.";

  $("monMaintCount").textContent = String(list.length);
  const wrap = $("monMaintList");
  wrap.textContent = "";
  if (!list.length) {
    wrap.appendChild(el("p", { class: "muted" }, "No maintenance windows scheduled."));
    return;
  }
  const dayNames = { 1: "Mon", 2: "Tue", 3: "Wed", 4: "Thu", 5: "Fri", 6: "Sat", 7: "Sun" };
  list.forEach((m) => {
    const scopeName = m.scopeType === "router" ? (routerMap.get(m.scopeId) || m.scopeId) : (zoneMap.get(m.scopeId) || m.scopeId);
    const card = el("div", { class: "item row-between" });
    const info = el("div");
    info.appendChild(el("strong", {}, m.name));
    const timing = m.recurrence === "weekly"
      ? `Weekly (${(m.daysOfWeek || []).map((d) => dayNames[d] || d).join(",")}) ${m.startTime}–${m.endTime} [${m.timezone}]`
      : `Once: ${m.startTime || new Date(m.startAtMs).toISOString()} → ${m.endTime || new Date(m.endAtMs).toISOString()}`;
    info.appendChild(el("div", { class: "muted", style: "font-size:12px;" }, `${m.scopeType}: ${scopeName} • ${timing}`));
    card.appendChild(info);

    if (perms.canEditMaintenance) {
      const bDel = el("button", { class: "btn btn-danger btn-sm" }, "Delete");
      bDel.onclick = async () => {
        await monApi(`/api/monitor/maintenance/${encodeURIComponent(m.id)}`, { method: "DELETE" });
        toast("Maintenance window deleted.");
        await refreshMonitor();
      };
      card.appendChild(bDel);
    }
    wrap.appendChild(card);
  });
}

function renderSettings() {
  const s = monState?.settings;
  if (!s) return;
  $("monSetTz").value = s.timezone || "Asia/Kolkata";
  $("monSetPollSec").value = s.pollIntervalSeconds ?? 30;
  $("monSetEscMin").value = s.escalationTimeoutMinutes ?? 10;
  $("monSetAlertChat").value = s.alertChatId || "";
  $("monSetEscChat").value = s.escalationTargetChatId || "";
  $("monSetWebhook").value = s.webhookUrl || "";
  $("monSetDiscord").value = s.discordWebhookUrl || "";
  $("monSetSlack").value = s.slackWebhookUrl || "";

  const t = s.tones || {};
  $("monToneUrgent").value = t.urgent || "urgent_alarm";
  $("monToneUrgentMode").value = t.urgentMode || "sound";
  $("monToneStandard").value = t.standard || "standard_chime";
  $("monToneStandardMode").value = t.standardMode || "sound";
  $("monToneSoft").value = t.soft || "soft_ping";
  $("monToneSoftMode").value = t.softMode || "sound";

  const ackRoles = new Set(s.permissions?.acknowledgeRoles || ["owner", "admin", "operator"]);
  document.querySelectorAll("#monPermAckRoles input[type='checkbox']").forEach((cb) => {
    cb.checked = ackRoles.has(cb.value);
  });
  const maintRoles = new Set(s.permissions?.maintenanceEditRoles || ["owner", "admin"]);
  document.querySelectorAll("#monPermMaintRoles input[type='checkbox']").forEach((cb) => {
    cb.checked = maintRoles.has(cb.value);
  });
}

function renderAllMonitorViews() {
  populateAllDropdowns();
  renderLiveDashboard();
  renderRouters();
  renderTargets();
  renderPppSessions();
  renderZones();
  renderMaintenance();
  renderSettings();
}

// ---- Reports + Chart.js + PDF Export ----

function buildReportQueryString() {
  const params = new URLSearchParams();
  const fromVal = $("monRepFrom")?.value;
  const toVal = $("monRepTo")?.value;
  if (fromVal) params.set("from", String(Date.parse(fromVal)));
  if (toVal) params.set("to", String(Date.parse(toVal)));
  if ($("monRepZone")?.value) params.set("zoneId", $("monRepZone").value);
  if ($("monRepRouter")?.value) params.set("routerId", $("monRepRouter").value);
  if ($("monRepEntityType")?.value) params.set("entityType", $("monRepEntityType").value);
  if ($("monRepEventType")?.value) params.set("eventType", $("monRepEventType").value);
  return params.toString();
}

async function runReport() {
  const qs = buildReportQueryString();
  const res = await monApi(`/api/monitor/reports?${qs}`);
  lastReportData = res.report;
  const rep = res.report;

  $("monRepSummaryText").textContent =
    `${rep.summary.totalIncidents} incidents • Total downtime ${rep.summary.totalDowntimeFormatted} • Avg availability ${rep.summary.avgAvailabilityPct}%`;

  // Render Chart.js Bar & Line Charts
  if (typeof window.Chart !== "undefined") {
    const barCtx = $("monChartDowntimeBar")?.getContext("2d");
    if (barCtx) {
      if (barChart) barChart.destroy();
      barChart = new window.Chart(barCtx, {
        type: "bar",
        data: {
          labels: rep.charts.downtimeBar.labels.length ? rep.charts.downtimeBar.labels : ["No Data"],
          datasets: [{
            label: "Downtime (minutes)",
            data: rep.charts.downtimeBar.valuesMinutes.length ? rep.charts.downtimeBar.valuesMinutes : [0],
            backgroundColor: "#00b894",
            borderRadius: 6
          }]
        },
        options: {
          responsive: true,
          plugins: { legend: { labels: { color: "#edf4ff" } } },
          scales: {
            x: { ticks: { color: "#8ea5c4" }, grid: { color: "#243754" } },
            y: { beginAtZero: true, ticks: { color: "#8ea5c4" }, grid: { color: "#243754" } }
          }
        }
      });
    }

    const lineCtx = $("monChartOutageLine")?.getContext("2d");
    if (lineCtx) {
      if (lineChart) lineChart.destroy();
      lineChart = new window.Chart(lineCtx, {
        type: "line",
        data: {
          labels: rep.charts.outageTimeline.labels.length ? rep.charts.outageTimeline.labels : ["No Data"],
          datasets: [{
            label: "Outages",
            data: rep.charts.outageTimeline.counts.length ? rep.charts.outageTimeline.counts : [0],
            borderColor: "#ef4444",
            backgroundColor: "rgba(239,68,68,0.18)",
            fill: true,
            tension: 0.25
          }]
        },
        options: {
          responsive: true,
          plugins: { legend: { labels: { color: "#edf4ff" } } },
          scales: {
            x: { ticks: { color: "#8ea5c4" }, grid: { color: "#243754" } },
            y: { beginAtZero: true, ticks: { stepSize: 1, color: "#8ea5c4" }, grid: { color: "#243754" } }
          }
        }
      });
    }
  }

  // Node Table
  const nb = $("monRepNodeBody");
  nb.textContent = "";
  if (!rep.nodeReport.length) {
    const tr = el("tr");
    tr.appendChild(el("td", { colspan: "6", class: "muted" }, "No node rows in this filter range."));
    nb.appendChild(tr);
  } else {
    rep.nodeReport.forEach((n) => {
      const tr = el("tr");
      tr.appendChild(el("td", {}, n.name));
      tr.appendChild(el("td", {}, String(n.entityType || "").toUpperCase()));
      tr.appendChild(el("td", {}, String(n.incidentCount)));
      tr.appendChild(el("td", {}, n.totalDowntimeFormatted));
      tr.appendChild(el("td", {}, `${n.availabilityPct}%`));
      const tdHist = el("td");
      if (!n.incidents.length) {
        tdHist.textContent = "—";
      } else {
        n.incidents.slice(0, 5).forEach((inc) => {
          tdHist.appendChild(el("div", { style: "font-size:11.5px;margin-bottom:3px;" },
            `${inc.downAtFormatted} → ${inc.upAtFormatted} (${inc.durationFormatted})${inc.maintenanceActive ? " [MAINT]" : ""}`
          ));
        });
      }
      tr.appendChild(tdHist);
      nb.appendChild(tr);
    });
  }

  // Zone Table
  const zb = $("monRepZoneBody");
  zb.textContent = "";
  if (!rep.zoneReport.length) {
    const tr = el("tr");
    tr.appendChild(el("td", { colspan: "6", class: "muted" }, "No zone rows in this filter range."));
    zb.appendChild(tr);
  } else {
    rep.zoneReport.forEach((z) => {
      const tr = el("tr");
      tr.appendChild(el("td", {}, `${z.name} (${z.type})`));
      tr.appendChild(el("td", {}, String(z.incidentCount)));
      tr.appendChild(el("td", {}, z.totalDowntimeFormatted));
      tr.appendChild(el("td", {}, String(z.affectedCount)));
      tr.appendChild(el("td", {}, (z.muteReasons || []).join("; ") || "—"));
      tr.appendChild(el("td", {}, z.maintenanceActive ? "Yes" : "No"));
      zb.appendChild(tr);
    });
  }
}

async function exportReportPdf() {
  const token = await getToken();
  if (!token) throw new Error("Sign in first.");
  const qs = buildReportQueryString();
  const res = await fetch(`/api/monitor/reports/pdf?${qs}`, {
    headers: { Authorization: `Bearer ${token}` }
  });
  if (!res.ok) {
    const err = await res.json().catch(() => ({}));
    throw new Error(err.error || `PDF export failed (${res.status})`);
  }
  const cd = res.headers.get("content-disposition") || "";
  const match = cd.match(/filename="([^"]+)"/);
  const filename = match ? match[1] : "teleschedule-monitor-report.pdf";
  const blob = await res.blob();
  const objUrl = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = objUrl;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(objUrl);
  toast(`Downloaded ${filename}`);
}

// ---- Authenticated SSE Live Stream (No token in URL query!) ----

function stopSseStream() {
  if (sseReconnectTimer) {
    clearTimeout(sseReconnectTimer);
    sseReconnectTimer = null;
  }
  if (sseAbortController) {
    sseAbortController.abort();
    sseAbortController = null;
  }
}

async function startSseStream() {
  stopSseStream();
  const token = await getToken();
  if (!token) return;

  const pill = $("monSsePill");
  sseAbortController = new AbortController();
  try {
    const res = await fetch("/api/monitor/stream", {
      headers: { Authorization: `Bearer ${token}` },
      signal: sseAbortController.signal
    });
    if (!res.ok || !res.body) throw new Error(`SSE HTTP ${res.status}`);
    if (pill) {
      pill.textContent = "Live SSE: Connected";
      pill.className = "pill";
    }
    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buffer = "";

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const chunks = buffer.split("\n\n");
      buffer = chunks.pop() || "";
      for (const chunk of chunks) {
        const lines = chunk.split("\n");
        let eventName = "message";
        for (const l of lines) {
          if (l.startsWith("event:")) eventName = l.slice(6).trim();
        }
        if (["state_change", "alert", "acknowledged", "snooze_updated", "config_changed", "router_status", "tick_complete"].includes(eventName)) {
          refreshMonitor().catch(() => {});
        }
      }
    }
  } catch (err) {
    if (err?.name === "AbortError") return;
    if (pill) {
      pill.textContent = "Live SSE: Reconnecting...";
      pill.className = "pill warn";
    }
    sseReconnectTimer = setTimeout(() => {
      if (window.__teleScheduleMonitorBridge?.isSignedIn?.()) startSseStream();
    }, 5000);
  }
}

async function refreshMonitor() {
  const data = await monApi("/api/monitor/overview");
  monState = data;
  monLoaded = true;
  renderAllMonitorViews();
}

// ---- Wire Up Event Listeners ----

function initMonitorModule() {
  // Default report dates (last 7 days)
  const now = new Date();
  const weekAgo = new Date(now.getTime() - 7 * 86400_000);
  const toLocalInput = (d) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
  if ($("monRepFrom")) $("monRepFrom").value = toLocalInput(weekAgo);
  if ($("monRepTo")) $("monRepTo").value = toLocalInput(now);

  // Sub-tabs
  document.querySelectorAll("#monSubTabs .tab").forEach((b) => {
    b.onclick = () => switchMonSubTab(b.dataset.montab);
  });

  // Live filters
  if ($("monLiveFilterStatus")) $("monLiveFilterStatus").onchange = renderLiveDashboard;
  if ($("monLiveFilterZone")) $("monLiveFilterZone").onchange = renderLiveDashboard;
  if ($("monPppFilterRouter")) $("monPppFilterRouter").onchange = renderPppSessions;

  // Snooze live countdown ticker (every 1 second)
  setInterval(() => {
    document.querySelectorAll("[data-snooze-until]").forEach((node) => {
      const untilMs = Number(node.getAttribute("data-snooze-until") || 0);
      if (untilMs > 0) node.textContent = `Snoozed: ${fmtCountdown(untilMs)}`;
    });
  }, 1000);

  // Run Check Now & Refresh
  $("btnMonRunNow").onclick = async () => {
    $("btnMonRunNow").disabled = true;
    try {
      const s = await monApi("/api/monitor/run-now", { method: "POST" });
      toast(`Checked ${s.targetsChecked} targets & ${s.pppChecked} PPP (${s.alertsSent} alerts).`);
      await refreshMonitor();
    } catch (e) { toast(e.message); }
    finally { $("btnMonRunNow").disabled = false; }
  };

  $("btnMonRefresh").onclick = () => refreshMonitor().then(() => toast("Monitor refreshed.")).catch((e) => toast(e.message));

  // Router API mode default port sync
  $("monRouterApiMode").onchange = () => {
    const defaults = { rest_https: 443, rest_http: 80, api_tls: 8729, api_plain: 8728 };
    $("monRouterPort").value = defaults[$("monRouterApiMode").value] || 443;
  };

  // Save & Reset Router
  $("btnMonRouterReset").onclick = () => {
    $("monRouterId").value = "";
    $("monRouterName").value = "";
    $("monRouterHost").value = "";
    $("monRouterUser").value = "";
    $("monRouterPass").value = "";
    $("monRouterFormTitle").textContent = "Add MikroTik Router";
    $("btnMonRouterReset").classList.add("hidden");
  };

  $("btnMonSaveRouter").onclick = async () => {
    try {
      await monApi("/api/monitor/routers", {
        method: "POST",
        body: JSON.stringify({
          id: $("monRouterId").value.trim() || undefined,
          name: $("monRouterName").value.trim(),
          host: $("monRouterHost").value.trim(),
          apiMode: $("monRouterApiMode").value,
          apiPort: Number($("monRouterPort").value || 443),
          username: $("monRouterUser").value.trim(),
          password: $("monRouterPass").value,
          enabled: $("monRouterEnabled").checked
        })
      });
      toast("Router saved securely.");
      $("btnMonRouterReset").click();
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  // Save & Reset Target + Bulk CSV
  $("btnMonTargetReset").onclick = () => {
    $("monTargetId").value = "";
    $("monTargetName").value = "";
    $("monTargetAddress").value = "";
    $("monTargetPort").value = "";
    $("monTargetFormTitle").textContent = "Add Ping Target";
    $("btnMonTargetReset").classList.add("hidden");
  };

  $("btnMonSaveTarget").onclick = async () => {
    try {
      await monApi("/api/monitor/targets", {
        method: "POST",
        body: JSON.stringify({
          id: $("monTargetId").value.trim() || undefined,
          name: $("monTargetName").value.trim(),
          address: $("monTargetAddress").value.trim(),
          protocol: $("monTargetProtocol").value,
          port: $("monTargetPort").value ? Number($("monTargetPort").value) : null,
          checkSource: $("monTargetSource").value,
          routerId: $("monTargetRouter").value,
          zoneId: $("monTargetZone").value,
          combinedRule: $("monTargetRule").value,
          consecutiveFailuresToDown: Number($("monTargetFailThresh").value || 3),
          consecutiveSuccessesToUp: Number($("monTargetSuccThresh").value || 2),
          enabled: $("monTargetEnabled").checked,
          critical: $("monTargetCritical").checked
        })
      });
      toast("Target saved.");
      $("btnMonTargetReset").click();
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  $("monTargetCsvFile").onchange = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    $("monTargetCsvText").value = await file.text();
    e.target.value = "";
  };

  $("btnMonImportCsv").onclick = async () => {
    try {
      const res = await monApi("/api/monitor/targets/bulk-csv", {
        method: "POST",
        body: JSON.stringify({ csv: $("monTargetCsvText").value })
      });
      toast(`Imported ${res.imported} target(s)${res.skipped?.length ? ` (${res.skipped.length} skipped)` : ""}.`);
      $("monTargetCsvText").value = "";
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  // Save PPP Session
  $("btnMonSavePpp").onclick = async () => {
    try {
      await monApi("/api/monitor/ppp-sessions", {
        method: "POST",
        body: JSON.stringify({
          id: $("monPppId").value.trim() || undefined,
          routerId: $("monPppRouter").value,
          username: $("monPppUsername").value.trim(),
          zoneId: $("monPppZone").value,
          enabled: $("monPppEnabled").checked,
          critical: $("monPppCritical").checked
        })
      });
      toast("PPP session saved.");
      $("monPppId").value = "";
      $("monPppUsername").value = "";
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  // Save & Reset Zone
  $("btnMonZoneReset").onclick = () => {
    $("monZoneId").value = "";
    $("monZoneName").value = "";
    $("monZoneFormTitle").textContent = "Create Zone";
    $("btnMonZoneReset").classList.add("hidden");
  };

  $("btnMonSaveZone").onclick = async () => {
    try {
      await monApi("/api/monitor/zones", {
        method: "POST",
        body: JSON.stringify({
          id: $("monZoneId").value.trim() || undefined,
          name: $("monZoneName").value.trim(),
          type: $("monZoneType").value,
          upstreamTargetId: $("monZoneUpstream").value,
          muteWindowSeconds: Number($("monZoneMuteWin").value || 300),
          zoneMuteThreshold: Number($("monZoneMuteThresh").value || 2),
          recoveryGraceSeconds: Number($("monZoneGrace").value || 45)
        })
      });
      toast("Zone saved.");
      $("btnMonZoneReset").click();
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  // Maintenance controls
  $("monMaintScopeType").onchange = syncMaintScopeDropdown;
  $("monMaintRecurrence").onchange = () => {
    const isWeekly = $("monMaintRecurrence").value === "weekly";
    $("monMaintOnceFields").classList.toggle("hidden", isWeekly);
    $("monMaintWeeklyFields").classList.toggle("hidden", !isWeekly);
  };

  $("btnMonSaveMaint").onclick = async () => {
    try {
      const recurrence = $("monMaintRecurrence").value;
      const daysOfWeek = Array.from(document.querySelectorAll("#monMaintDaysRow input:checked")).map((c) => Number(c.value));
      await monApi("/api/monitor/maintenance", {
        method: "POST",
        body: JSON.stringify({
          id: $("monMaintId").value.trim() || undefined,
          name: $("monMaintName").value.trim(),
          scopeType: $("monMaintScopeType").value,
          scopeId: $("monMaintScopeId").value,
          recurrence,
          timezone: $("monMaintTz").value.trim() || "Asia/Kolkata",
          startTime: recurrence === "weekly" ? $("monMaintStartHm").value : $("monMaintStartDt").value,
          endTime: recurrence === "weekly" ? $("monMaintEndHm").value : $("monMaintEndDt").value,
          startAtMs: recurrence === "once" ? Date.parse($("monMaintStartDt").value) : null,
          endAtMs: recurrence === "once" ? Date.parse($("monMaintEndDt").value) : null,
          daysOfWeek,
          recordMetrics: $("monMaintRecordMetrics").checked,
          enabled: $("monMaintEnabled").checked
        })
      });
      toast("Maintenance window saved.");
      $("monMaintName").value = "";
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  // Save Monitor Settings
  $("btnMonSaveSettings").onclick = async () => {
    try {
      const acknowledgeRoles = Array.from(document.querySelectorAll("#monPermAckRoles input:checked")).map((c) => c.value);
      const maintenanceEditRoles = Array.from(document.querySelectorAll("#monPermMaintRoles input:checked")).map((c) => c.value);
      await monApi("/api/monitor/settings", {
        method: "POST",
        body: JSON.stringify({
          timezone: $("monSetTz").value.trim() || "Asia/Kolkata",
          pollIntervalSeconds: Number($("monSetPollSec").value || 30),
          escalationTimeoutMinutes: Number($("monSetEscMin").value || 10),
          alertChatId: $("monSetAlertChat").value.trim(),
          escalationTargetChatId: $("monSetEscChat").value.trim(),
          webhookUrl: $("monSetWebhook").value.trim(),
          discordWebhookUrl: $("monSetDiscord").value.trim(),
          slackWebhookUrl: $("monSetSlack").value.trim(),
          tones: {
            urgent: $("monToneUrgent").value.trim() || "urgent_alarm",
            urgentMode: $("monToneUrgentMode").value,
            standard: $("monToneStandard").value.trim() || "standard_chime",
            standardMode: $("monToneStandardMode").value,
            soft: $("monToneSoft").value.trim() || "soft_ping",
            softMode: $("monToneSoftMode").value
          },
          permissions: { acknowledgeRoles, maintenanceEditRoles }
        })
      });
      toast("Monitor settings, tones & permissions saved.");
      await refreshMonitor();
    } catch (e) { toast(e.message); }
  };

  // Reports
  $("btnMonRunReport").onclick = () => runReport().then(() => toast("Report generated.")).catch((e) => toast(e.message));
  $("btnMonExportPdf").onclick = () => exportReportPdf().catch((e) => toast(e.message));

  // Lifecycle hooks from main index.html auth & tab switcher
  window.addEventListener("teleschedule:auth-change", (e) => {
    if (e.detail?.signedIn) {
      refreshMonitor().catch(() => {});
      startSseStream();
    } else {
      stopSseStream();
      monState = null;
      monLoaded = false;
    }
  });

  window.addEventListener("teleschedule:tab-change", (e) => {
    if (e.detail?.tab === "monitor" && window.__teleScheduleMonitorBridge?.isSignedIn?.()) {
      refreshMonitor().catch((err) => toast(err.message));
      if (!sseAbortController) startSseStream();
    }
  });
}

initMonitorModule();
