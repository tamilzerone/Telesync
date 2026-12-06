import { formatDateTimeInTz, formatDowntimeDuration } from "./formatter.js";

/**
 * Computes Node-level report, Zone-level report, Chart series,
 * and Mobile Read-Only Summary from persisted Monitor collections.
 */
export function buildMonitorReport({
  targets = [],
  pppSessions = [],
  zones = [],
  routers = [],
  incidents = [],
  alertEvents = [],
  filters = {},
  timezone = "Asia/Kolkata",
  nowMs = Date.now()
}) {
  const toMs = Number(filters.toMs || nowMs);
  const fromMs = Number(filters.fromMs || toMs - 7 * 86_400_000);
  const windowDurationSec = Math.max(1, Math.floor((toMs - fromMs) / 1000));

  const zoneFilter = String(filters.zoneId || "").trim();
  const routerFilter = String(filters.routerId || "").trim();
  const entityTypeFilter = String(filters.entityType || "").trim().toLowerCase();
  const entityIdFilter = String(filters.entityId || "").trim();
  const eventTypeFilter = String(filters.eventType || "all").trim().toLowerCase();

  const zoneById = new Map(zones.map((z) => [z.id, z]));
  const routerById = new Map(routers.map((r) => [r.id, r]));

  // Filter alert events if eventType filter is specified
  const matchingIncidentIdsByEvent =
    eventTypeFilter && eventTypeFilter !== "all"
      ? new Set(
          alertEvents
            .filter((e) => String(e.type || "").toLowerCase() === eventTypeFilter)
            .filter((e) => Number(e.sentAtMs || 0) >= fromMs && Number(e.sentAtMs || 0) <= toMs)
            .map((e) => e.incidentId)
        )
      : null;

  // Compute overlap of each incident with [fromMs, toMs]
  const filteredIncidents = incidents
    .filter((inc) => {
      const start = Number(inc.downAtMs || 0);
      const end = Number(inc.upAtMs || nowMs);
      if (end < fromMs || start > toMs) return false;
      if (zoneFilter && inc.zoneId !== zoneFilter && !(inc.entityType === "zone" && inc.entityId === zoneFilter)) {
        return false;
      }
      if (routerFilter && inc.routerId !== routerFilter) return false;
      if (entityTypeFilter && entityTypeFilter !== "all" && inc.entityType !== entityTypeFilter) return false;
      if (entityIdFilter && inc.entityId !== entityIdFilter) return false;
      if (matchingIncidentIdsByEvent && !matchingIncidentIdsByEvent.has(inc.id)) return false;
      return true;
    })
    .map((inc) => {
      const clampedStart = Math.max(fromMs, Number(inc.downAtMs || fromMs));
      const rawEnd = inc.upAtMs ? Number(inc.upAtMs) : Math.min(toMs, nowMs);
      const clampedEnd = Math.min(toMs, Math.max(clampedStart, rawEnd));
      const overlapSeconds = Math.max(0, Math.floor((clampedEnd - clampedStart) / 1000));
      const fullDurationSec =
        inc.durationSeconds !== null && inc.durationSeconds !== undefined
          ? Number(inc.durationSeconds)
          : Math.max(0, Math.floor(((inc.upAtMs || nowMs) - Number(inc.downAtMs || nowMs)) / 1000));

      return {
        ...inc,
        overlapSeconds,
        fullDurationSeconds: fullDurationSec,
        downAtFormatted: formatDateTimeInTz(inc.downAtMs, timezone),
        upAtFormatted: inc.upAtMs ? formatDateTimeInTz(inc.upAtMs, timezone) : "Ongoing",
        durationFormatted: formatDowntimeDuration(fullDurationSec)
      };
    })
    .sort((a, b) => Number(b.downAtMs || 0) - Number(a.downAtMs || 0));

  // ---- Node-Level Report (Targets + PPP Sessions) ----
  const nodeCatalog = [
    ...targets.map((t) => ({
      entityType: "target",
      entityId: t.id,
      name: t.name,
      address: t.address,
      zoneId: t.zoneId || "",
      zoneName: t.zoneId ? zoneById.get(t.zoneId)?.name || "" : "",
      routerId: t.routerId || "",
      routerName: t.routerId ? routerById.get(t.routerId)?.name || "" : ""
    })),
    ...pppSessions.map((p) => ({
      entityType: "ppp",
      entityId: p.id,
      name: `PPP: ${p.username}`,
      address: p.username,
      zoneId: p.zoneId || "",
      zoneName: p.zoneId ? zoneById.get(p.zoneId)?.name || "" : "",
      routerId: p.routerId || "",
      routerName: p.routerId ? routerById.get(p.routerId)?.name || "" : ""
    }))
  ].filter((n) => {
    if (zoneFilter && n.zoneId !== zoneFilter) return false;
    if (routerFilter && n.routerId !== routerFilter) return false;
    if (entityTypeFilter && entityTypeFilter !== "all" && n.entityType !== entityTypeFilter) return false;
    if (entityIdFilter && n.entityId !== entityIdFilter) return false;
    return true;
  });

  const nodeReport = nodeCatalog.map((node) => {
    const nodeIncs = filteredIncidents.filter(
      (i) => i.entityType === node.entityType && i.entityId === node.entityId
    );
    const totalDowntimeSeconds = nodeIncs.reduce((sum, i) => sum + i.overlapSeconds, 0);
    const availabilityPct = Number(
      Math.max(0, Math.min(100, ((windowDurationSec - totalDowntimeSeconds) / windowDurationSec) * 100)).toFixed(3)
    );
    return {
      ...node,
      incidentCount: nodeIncs.length,
      maintenanceIncidents: nodeIncs.filter((i) => i.maintenanceActive).length,
      totalDowntimeSeconds,
      totalDowntimeFormatted: formatDowntimeDuration(totalDowntimeSeconds),
      availabilityPct,
      incidents: nodeIncs.map((i) => ({
        id: i.id,
        downAtMs: i.downAtMs,
        upAtMs: i.upAtMs,
        downAtFormatted: i.downAtFormatted,
        upAtFormatted: i.upAtFormatted,
        durationSeconds: i.fullDurationSeconds,
        durationFormatted: i.durationFormatted,
        faultClassification: i.faultClassification || "",
        muteReason: i.muteReason || "",
        maintenanceActive: Boolean(i.maintenanceActive),
        acknowledgedBy: i.acknowledgedBy || ""
      }))
    };
  });

  // ---- Zone-Level Report ----
  const filteredZones = zones.filter((z) => (!zoneFilter ? true : z.id === zoneFilter));
  const zoneReport = filteredZones.map((zone) => {
    const zIncs = filteredIncidents.filter((i) => i.entityType === "zone" && i.entityId === zone.id);
    const childIncs = filteredIncidents.filter((i) => i.entityType !== "zone" && i.zoneId === zone.id);
    const totalDowntimeSeconds = zIncs.reduce((sum, i) => sum + i.overlapSeconds, 0);
    const affectedNodesSet = new Set(childIncs.map((c) => `${c.entityType}:${c.entityId}`));
    const maxAffected = Math.max(
      affectedNodesSet.size,
      ...zIncs.map((z) => Number(z.affectedEntityCount || 0)),
      0
    );
    const muteReasons = Array.from(
      new Set([...zIncs, ...childIncs].map((i) => i.muteReason).filter(Boolean))
    );
    const hasMaintenance = [...zIncs, ...childIncs].some((i) => i.maintenanceActive);
    const availabilityPct = Number(
      Math.max(0, Math.min(100, ((windowDurationSec - totalDowntimeSeconds) / windowDurationSec) * 100)).toFixed(3)
    );

    return {
      zoneId: zone.id,
      name: zone.name,
      type: zone.type || "site",
      incidentCount: zIncs.length,
      childIncidentCount: childIncs.length,
      affectedCount: maxAffected,
      totalDowntimeSeconds,
      totalDowntimeFormatted: formatDowntimeDuration(totalDowntimeSeconds),
      availabilityPct,
      muteReasons,
      maintenanceActive: hasMaintenance,
      incidents: zIncs.map((i) => ({
        id: i.id,
        downAtFormatted: i.downAtFormatted,
        upAtFormatted: i.upAtFormatted,
        durationFormatted: i.durationFormatted,
        muteReason: i.muteReason || "",
        maintenanceActive: Boolean(i.maintenanceActive),
        affectedEntityCount: i.affectedEntityCount || 0
      }))
    };
  });

  // ---- Chart Series ----
  const barItems = [
    ...nodeReport.map((n) => ({ label: n.name, type: n.entityType, downtimeSeconds: n.totalDowntimeSeconds })),
    ...zoneReport.map((z) => ({ label: `[Zone] ${z.name}`, type: "zone", downtimeSeconds: z.totalDowntimeSeconds }))
  ]
    .sort((a, b) => b.downtimeSeconds - a.downtimeSeconds)
    .slice(0, 15);

  const hourlyMode = toMs - fromMs <= 48 * 3600_000;
  const bucketMs = hourlyMode ? 3600_000 : 86_400_000;
  const bucketCounts = new Map();
  const startBucket = Math.floor(fromMs / bucketMs) * bucketMs;
  const endBucket = Math.floor(toMs / bucketMs) * bucketMs;
  for (let t = startBucket; t <= endBucket && bucketCounts.size < 90; t += bucketMs) {
    bucketCounts.set(t, 0);
  }
  for (const inc of filteredIncidents) {
    const b = Math.floor(Number(inc.downAtMs || fromMs) / bucketMs) * bucketMs;
    if (bucketCounts.has(b)) {
      bucketCounts.set(b, bucketCounts.get(b) + 1);
    }
  }

  const outageTimeline = Array.from(bucketCounts.entries()).map(([ts, count]) => {
    const formatted = formatDateTimeInTz(ts, timezone);
    return {
      bucketMs: ts,
      label: hourlyMode ? formatted.slice(5, 16) : formatted.slice(0, 10),
      count
    };
  });

  const avgAvailabilityPct = nodeReport.length
    ? Number((nodeReport.reduce((s, n) => s + n.availabilityPct, 0) / nodeReport.length).toFixed(3))
    : 100;
  const totalDowntimeAllSec = filteredIncidents.reduce((s, i) => s + i.overlapSeconds, 0);

  return {
    generatedAtMs: nowMs,
    generatedAtFormatted: formatDateTimeInTz(nowMs, timezone),
    timezone,
    filters: {
      fromMs,
      toMs,
      fromFormatted: formatDateTimeInTz(fromMs, timezone),
      toFormatted: formatDateTimeInTz(toMs, timezone),
      zoneId: zoneFilter,
      routerId: routerFilter,
      entityType: entityTypeFilter || "all",
      entityId: entityIdFilter,
      eventType: eventTypeFilter || "all"
    },
    summary: {
      totalNodes: nodeReport.length,
      totalZones: zoneReport.length,
      totalIncidents: filteredIncidents.length,
      openIncidents: filteredIncidents.filter((i) => i.status === "OPEN").length,
      maintenanceIncidents: filteredIncidents.filter((i) => i.maintenanceActive).length,
      avgAvailabilityPct,
      totalDowntimeSeconds: totalDowntimeAllSec,
      totalDowntimeFormatted: formatDowntimeDuration(totalDowntimeAllSec)
    },
    nodeReport,
    zoneReport,
    charts: {
      downtimeBar: {
        labels: barItems.map((b) => b.label),
        valuesMinutes: barItems.map((b) => Number((b.downtimeSeconds / 60).toFixed(2))),
        types: barItems.map((b) => b.type)
      },
      outageTimeline: {
        labels: outageTimeline.map((p) => p.label),
        counts: outageTimeline.map((p) => p.count)
      }
    }
  };
}

/**
 * Compact read-only summary payload for the Mobile App Reports screen.
 */
export function buildMobileReportSummary(report) {
  return {
    generatedAtMs: report.generatedAtMs,
    generatedAtFormatted: report.generatedAtFormatted,
    timezone: report.timezone,
    range: {
      fromFormatted: report.filters.fromFormatted,
      toFormatted: report.filters.toFormatted
    },
    summary: report.summary,
    topAffectedNodes: [...report.nodeReport]
      .sort((a, b) => b.totalDowntimeSeconds - a.totalDowntimeSeconds)
      .slice(0, 10)
      .map((n) => ({
        entityType: n.entityType,
        entityId: n.entityId,
        name: n.name,
        zoneName: n.zoneName,
        availabilityPct: n.availabilityPct,
        incidentCount: n.incidentCount,
        totalDowntimeFormatted: n.totalDowntimeFormatted
      })),
    zones: report.zoneReport.map((z) => ({
      zoneId: z.zoneId,
      name: z.name,
      type: z.type,
      incidentCount: z.incidentCount,
      affectedCount: z.affectedCount,
      availabilityPct: z.availabilityPct,
      totalDowntimeFormatted: z.totalDowntimeFormatted,
      maintenanceActive: z.maintenanceActive,
      muteReasons: z.muteReasons
    })),
    outageTimeline: report.charts.outageTimeline
  };
}

// ---- Zero-Dependency Standards-Compliant PDF 1.4 Generator with Vector Charts ----

function pdfEscape(str) {
  return String(str ?? "")
    .replace(/[^\x20-\x7E]/g, " ")
    .replace(/\\/g, "\\\\")
    .replace(/\(/g, "\\(")
    .replace(/\)/g, "\\)");
}

function truncate(str, max) {
  const s = String(str ?? "");
  return s.length > max ? `${s.slice(0, max - 1)}~` : s;
}

/**
 * Renders a multi-page PDF 1.4 Buffer containing:
 * - Header + filter parameters
 * - KPI summary strip
 * - Embedded Vector Bar Chart (Downtime across Nodes & Zones)
 * - Embedded Vector Line Chart (Outage counts over time)
 * - Node-Level Availability & Incident Table
 * - Zone-Level Correlation & Downtime Table
 */
export function renderMonitorReportPdf(report) {
  const PAGE_W = 595.28; // A4 portrait width (pt)
  const PAGE_H = 841.89; // A4 portrait height (pt)
  const MARGIN = 36;
  const CONTENT_W = PAGE_W - MARGIN * 2;

  const pages = [];
  let cmds = [];
  let y = PAGE_H - MARGIN;

  const pushPage = () => {
    pages.push(cmds.join("\n"));
    cmds = [];
    y = PAGE_H - MARGIN;
  };

  const ensureSpace = (needed) => {
    if (y - needed < MARGIN + 20) {
      pushPage();
    }
  };

  const drawText = (x, ty, text, size = 9, bold = false, rgb = [0.1, 0.14, 0.22]) => {
    const font = bold ? "F2" : "F1";
    cmds.push(
      `BT /${font} ${size} Tf ${rgb[0]} ${rgb[1]} ${rgb[2]} rg 1 0 0 1 ${x.toFixed(2)} ${ty.toFixed(2)} Tm (${pdfEscape(text)}) Tj ET`
    );
  };

  const fillRect = (x, ry, w, h, rgb) => {
    cmds.push(`${rgb[0]} ${rgb[1]} ${rgb[2]} rg ${x.toFixed(2)} ${ry.toFixed(2)} ${w.toFixed(2)} ${h.toFixed(2)} re f`);
  };

  const strokeLine = (x1, y1, x2, y2, rgb = [0.82, 0.86, 0.91], width = 0.7) => {
    cmds.push(
      `${width} w ${rgb[0]} ${rgb[1]} ${rgb[2]} RG ${x1.toFixed(2)} ${y1.toFixed(2)} m ${x2.toFixed(2)} ${y2.toFixed(2)} l S`
    );
  };

  // ---- Page 1 Banner ----
  fillRect(MARGIN, y - 54, CONTENT_W, 54, [0.07, 0.13, 0.24]);
  drawText(MARGIN + 14, y - 22, "TeleSchedule Monitor - Uptime & Incident Report", 14, true, [1, 1, 1]);
  drawText(
    MARGIN + 14,
    y - 38,
    `Range: ${report.filters.fromFormatted} to ${report.filters.toFormatted} (${report.timezone})`,
    8.5,
    false,
    [0.75, 0.85, 0.96]
  );
  drawText(
    MARGIN + 14,
    y - 49,
    `Filters: Zone=${report.filters.zoneId || "ALL"} | Router=${report.filters.routerId || "ALL"} | Type=${report.filters.entityType} | Event=${report.filters.eventType} | Generated: ${report.generatedAtFormatted}`,
    7.5,
    false,
    [0.65, 0.78, 0.92]
  );
  y -= 68;

  // ---- KPI Cards ----
  const kpis = [
    ["Avg Availability", `${report.summary.avgAvailabilityPct}%`],
    ["Total Incidents", `${report.summary.totalIncidents} (${report.summary.openIncidents} open)`],
    ["Total Downtime", report.summary.totalDowntimeFormatted],
    ["Maint. Incidents", String(report.summary.maintenanceIncidents)]
  ];
  const kpiW = (CONTENT_W - 18) / 4;
  kpis.forEach(([label, val], idx) => {
    const kx = MARGIN + idx * (kpiW + 6);
    fillRect(kx, y - 40, kpiW, 40, [0.94, 0.96, 0.98]);
    drawText(kx + 8, y - 14, label, 8, false, [0.35, 0.42, 0.52]);
    drawText(kx + 8, y - 30, truncate(val, 22), 10.5, true, [0.06, 0.12, 0.22]);
  });
  y -= 56;

  // ---- Embedded Vector Bar Chart: Downtime (minutes) across Nodes & Zones ----
  const barLabels = (report.charts?.downtimeBar?.labels || []).slice(0, 8);
  const barVals = (report.charts?.downtimeBar?.valuesMinutes || []).slice(0, 8);
  const barTypes = (report.charts?.downtimeBar?.types || []).slice(0, 8);

  ensureSpace(155);
  drawText(MARGIN, y, "Downtime Comparison (Minutes) - Top Nodes & Zones", 10.5, true);
  y -= 10;
  const chartH = 110;
  const chartBottom = y - chartH;
  fillRect(MARGIN, chartBottom, CONTENT_W, chartH, [0.97, 0.98, 0.99]);
  strokeLine(MARGIN, chartBottom, MARGIN + CONTENT_W, chartBottom, [0.7, 0.76, 0.84], 0.8);

  if (barLabels.length === 0) {
    drawText(MARGIN + 14, chartBottom + 50, "No downtime recorded in selected range.", 9, false, [0.4, 0.48, 0.58]);
  } else {
    const maxVal = Math.max(1, ...barVals);
    const slotW = (CONTENT_W - 24) / barLabels.length;
    barLabels.forEach((lbl, i) => {
      const val = Number(barVals[i] || 0);
      const bh = Math.max(2, (val / maxVal) * (chartH - 32));
      const bx = MARGIN + 12 + i * slotW + 4;
      const bw = Math.max(12, slotW - 12);
      const color = barTypes[i] === "zone" ? [0.94, 0.35, 0.35] : [0.0, 0.65, 0.55];
      fillRect(bx, chartBottom + 16, bw, bh, color);
      drawText(bx, chartBottom + 16 + bh + 3, `${val}m`, 7, true, [0.15, 0.2, 0.3]);
      drawText(bx, chartBottom + 5, truncate(lbl, 11), 6.5, false, [0.3, 0.38, 0.48]);
    });
  }
  y = chartBottom - 20;

  // ---- Embedded Vector Line Chart: Outage Counts Over Time ----
  const lineLabels = report.charts?.outageTimeline?.labels || [];
  const lineCounts = report.charts?.outageTimeline?.counts || [];

  ensureSpace(145);
  drawText(MARGIN, y, "Outage Count Trend Over Time", 10.5, true);
  y -= 10;
  const lineH = 100;
  const lineBottom = y - lineH;
  fillRect(MARGIN, lineBottom, CONTENT_W, lineH, [0.97, 0.98, 0.99]);
  strokeLine(MARGIN, lineBottom + 16, MARGIN + CONTENT_W, lineBottom + 16, [0.7, 0.76, 0.84], 0.8);

  if (lineCounts.length < 2) {
    drawText(MARGIN + 14, lineBottom + 45, "Insufficient data points for trend line.", 9, false, [0.4, 0.48, 0.58]);
  } else {
    const maxC = Math.max(1, ...lineCounts);
    const stepX = (CONTENT_W - 28) / (lineCounts.length - 1);
    const pts = lineCounts.map((c, i) => ({
      x: MARGIN + 14 + i * stepX,
      y: lineBottom + 18 + (c / maxC) * (lineH - 34),
      label: lineLabels[i],
      c
    }));
    for (let i = 1; i < pts.length; i++) {
      strokeLine(pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y, [0.05, 0.52, 0.85], 1.5);
    }
    const labelStride = Math.max(1, Math.ceil(pts.length / 7));
    pts.forEach((pt, i) => {
      fillRect(pt.x - 2, pt.y - 2, 4, 4, [0.05, 0.52, 0.85]);
      if (i % labelStride === 0 || i === pts.length - 1) {
        drawText(pt.x - 12, lineBottom + 5, truncate(pt.label, 10), 6.5, false, [0.3, 0.38, 0.48]);
      }
    });
  }
  y = lineBottom - 22;

  // ---- Node-Level Table ----
  ensureSpace(60);
  drawText(MARGIN, y, "Node-Level Availability & Downtime Report (Targets & PPP Sessions)", 10.5, true);
  y -= 16;

  const drawNodeHeader = () => {
    fillRect(MARGIN, y - 14, CONTENT_W, 16, [0.12, 0.2, 0.33]);
    drawText(MARGIN + 6, y - 10, "Node / Session", 8, true, [1, 1, 1]);
    drawText(MARGIN + 155, y - 10, "Type", 8, true, [1, 1, 1]);
    drawText(MARGIN + 205, y - 10, "Zone", 8, true, [1, 1, 1]);
    drawText(MARGIN + 295, y - 10, "Avail %", 8, true, [1, 1, 1]);
    drawText(MARGIN + 350, y - 10, "Incidents", 8, true, [1, 1, 1]);
    drawText(MARGIN + 410, y - 10, "Total Downtime", 8, true, [1, 1, 1]);
    y -= 20;
  };

  drawNodeHeader();
  if (!report.nodeReport.length) {
    drawText(MARGIN + 6, y, "No targets or PPP sessions match the selected filters.", 8.5, false, [0.4, 0.45, 0.55]);
    y -= 16;
  } else {
    for (const n of report.nodeReport) {
      ensureSpace(22 + Math.min(3, n.incidents.length) * 11);
      if (y > PAGE_H - MARGIN - 10) drawNodeHeader();
      drawText(MARGIN + 6, y, truncate(n.name, 26), 8.5, true);
      drawText(MARGIN + 155, y, n.entityType.toUpperCase(), 8);
      drawText(MARGIN + 205, y, truncate(n.zoneName || "-", 16), 8);
      drawText(MARGIN + 295, y, `${n.availabilityPct}%`, 8, true);
      drawText(MARGIN + 350, y, String(n.incidentCount), 8);
      drawText(MARGIN + 410, y, n.totalDowntimeFormatted, 8);
      y -= 12;

      for (const inc of n.incidents.slice(0, 3)) {
        const line = `  - Down: ${inc.downAtFormatted} | Up: ${inc.upAtFormatted} | Dur: ${inc.durationFormatted}${inc.maintenanceActive ? " [MAINT]" : ""}${inc.faultClassification ? ` | ${inc.faultClassification}` : ""}`;
        drawText(MARGIN + 10, y, truncate(line, 102), 7.2, false, [0.35, 0.42, 0.52]);
        y -= 10;
      }
      strokeLine(MARGIN, y + 4, MARGIN + CONTENT_W, y + 4);
      y -= 6;
    }
  }

  // ---- Zone-Level Table ----
  y -= 10;
  ensureSpace(60);
  drawText(MARGIN, y, "Zone-Level Correlation & Outage Report", 10.5, true);
  y -= 16;

  const drawZoneHeader = () => {
    fillRect(MARGIN, y - 14, CONTENT_W, 16, [0.12, 0.2, 0.33]);
    drawText(MARGIN + 6, y - 10, "Zone Name", 8, true, [1, 1, 1]);
    drawText(MARGIN + 135, y - 10, "Type", 8, true, [1, 1, 1]);
    drawText(MARGIN + 185, y - 10, "Incidents", 8, true, [1, 1, 1]);
    drawText(MARGIN + 235, y - 10, "Affected", 8, true, [1, 1, 1]);
    drawText(MARGIN + 290, y - 10, "Downtime", 8, true, [1, 1, 1]);
    drawText(MARGIN + 385, y - 10, "Mute Reason / Maint", 8, true, [1, 1, 1]);
    y -= 20;
  };

  drawZoneHeader();
  if (!report.zoneReport.length) {
    drawText(MARGIN + 6, y, "No zones match the selected filters.", 8.5, false, [0.4, 0.45, 0.55]);
    y -= 16;
  } else {
    for (const z of report.zoneReport) {
      ensureSpace(22);
      if (y > PAGE_H - MARGIN - 10) drawZoneHeader();
      const tag = `${z.muteReasons.slice(0, 2).join("; ") || "-"}${z.maintenanceActive ? " [MAINT]" : ""}`;
      drawText(MARGIN + 6, y, truncate(z.name, 22), 8.5, true);
      drawText(MARGIN + 135, y, z.type, 8);
      drawText(MARGIN + 185, y, String(z.incidentCount), 8);
      drawText(MARGIN + 235, y, String(z.affectedCount), 8);
      drawText(MARGIN + 290, y, z.totalDowntimeFormatted, 8);
      drawText(MARGIN + 385, y, truncate(tag, 28), 7.5, false, [0.3, 0.38, 0.48]);
      y -= 14;
      strokeLine(MARGIN, y + 4, MARGIN + CONTENT_W, y + 4);
      y -= 4;
    }
  }

  pushPage();

  // ---- Assemble PDF 1.4 binary structure ----
  const objects = [];
  const addObj = (body) => {
    objects.push(body);
    return objects.length;
  };

  const fontRegularId = addObj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
  const fontBoldId = addObj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>");
  const pagesObjId = addObj(""); // placeholder
  const pageIds = [];

  for (const streamText of pages) {
    const streamBuf = Buffer.from(streamText, "utf8");
    const contentId = addObj(
      `<< /Length ${streamBuf.length} >>\nstream\n${streamText}\nendstream`
    );
    const pageId = addObj(
      `<< /Type /Page /Parent ${pagesObjId} 0 R /MediaBox [0 0 ${PAGE_W.toFixed(2)} ${PAGE_H.toFixed(2)}] /Resources << /Font << /F1 ${fontRegularId} 0 R /F2 ${fontBoldId} 0 R >> >> /Contents ${contentId} 0 R >>`
    );
    pageIds.push(pageId);
  }

  objects[pagesObjId - 1] = `<< /Type /Pages /Kids [${pageIds.map((id) => `${id} 0 R`).join(" ")}] /Count ${pageIds.length} >>`;
  const catalogId = addObj(`<< /Type /Catalog /Pages ${pagesObjId} 0 R >>`);

  const chunks = ["%PDF-1.4\n"];
  const offsets = [0];
  let byteOffset = Buffer.byteLength(chunks[0], "utf8");

  for (let i = 0; i < objects.length; i++) {
    offsets.push(byteOffset);
    const entry = `${i + 1} 0 obj\n${objects[i]}\nendobj\n`;
    chunks.push(entry);
    byteOffset += Buffer.byteLength(entry, "utf8");
  }

  const xrefStart = byteOffset;
  chunks.push(`xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`);
  for (let i = 1; i <= objects.length; i++) {
    chunks.push(`${String(offsets[i]).padStart(10, "0")} 00000 n \n`);
  }
  chunks.push(
    `trailer\n<< /Size ${objects.length + 1} /Root ${catalogId} 0 R >>\nstartxref\n${xrefStart}\n%%EOF\n`
  );

  return Buffer.from(chunks.join(""), "utf8");
}
