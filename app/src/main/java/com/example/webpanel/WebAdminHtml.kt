package com.example.webpanel

/**
 * Separate, standalone SaaS Admin Control Web Portal served at GET /admin.
 * Security controls:
 * - Separate 6-digit Admin Access PIN + separate Bearer session token (in JS memory only)
 * - Strictly disabled unless host Firebase user is a verified Admin
 * - Zero external CDN links; strict DOM createElement/textContent rendering (zero innerHTML)
 */
object WebAdminHtml {
    val ADMIN_HTML: String = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>TelePulse SaaS Admin Control Panel — ZERONE Tech</title>
<style>
  :root {
    --bg: #080d16;
    --surface: #101926;
    --surface2: #172336;
    --border: #24354e;
    --accent: #f59e0b;
    --accent-dark: #d97706;
    --emerald: #10b981;
    --cyan: #38bdf8;
    --danger: #ef4444;
    --text: #f8fafc;
    --muted: #94a3b8;
    --radius: 14px;
    --mono: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  }
  * { box-sizing: border-box; }
  body {
    margin: 0;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    background: var(--bg);
    color: var(--text);
    line-height: 1.45;
  }
  .hidden { display: none !important; }
  .wrap { max-width: 1240px; margin: 0 auto; padding: 20px; }
  .login-wrap { min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 20px; }
  .login-card {
    width: 100%; max-width: 430px;
    background: var(--surface); border: 1px solid var(--accent);
    border-radius: 20px; padding: 28px; box-shadow: 0 24px 60px rgba(0,0,0,0.5);
  }
  .brand { font-size: 21px; font-weight: 800; letter-spacing: -0.02em; }
  .brand span { color: var(--accent); }
  .muted { color: var(--muted); font-size: 13px; }
  .pin-input {
    width: 100%; font-family: var(--mono); font-size: 28px; letter-spacing: 0.35em;
    text-align: center; padding: 14px; border-radius: 12px;
    border: 1px solid var(--border); background: var(--bg); color: #fff; margin: 16px 0 12px;
  }
  .topbar {
    display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px;
    background: linear-gradient(135deg, #1b1710, #1f2937);
    border: 1px solid rgba(245,158,11,0.45); border-radius: 18px;
    padding: 16px 20px; margin-bottom: 18px;
  }
  .kpi-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap: 12px; margin-bottom: 18px; }
  .kpi {
    background: var(--surface); border: 1px solid var(--border); border-radius: 14px; padding: 14px 16px;
  }
  .kpi .lbl { font-size: 12px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.05em; }
  .kpi .val { font-size: 26px; font-weight: 800; margin-top: 4px; }
  .tabs { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 18px; }
  .tab {
    background: var(--surface); color: var(--muted); border: 1px solid var(--border);
    border-radius: 12px; padding: 10px 16px; font-size: 14px; font-weight: 600; cursor: pointer;
  }
  .tab.active { background: var(--accent-dark); border-color: var(--accent); color: #fff; }
  .card {
    background: var(--surface); border: 1px solid var(--border);
    border-radius: var(--radius); padding: 18px; margin-bottom: 16px;
  }
  .card h3 { margin: 0 0 12px; font-size: 16px; }
  .item {
    background: var(--surface2); border: 1px solid var(--border);
    border-radius: 12px; padding: 14px; margin-bottom: 10px;
  }
  .row { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
  .between { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 10px; }
  .grow { flex: 1 1 180px; }
  label { display: block; font-size: 12px; color: var(--muted); margin-bottom: 4px; font-weight: 600; }
  input[type="text"], input[type="number"], input[type="password"], select, textarea {
    width: 100%; background: var(--bg); color: var(--text);
    border: 1px solid var(--border); border-radius: 10px; padding: 9px 12px;
    font-size: 13px; font-family: inherit; margin-bottom: 10px;
  }
  .mono { font-family: var(--mono); }
  .btn {
    border: 1px solid var(--border); background: var(--surface2); color: var(--text);
    border-radius: 10px; padding: 8px 13px; font-size: 13px; font-weight: 600; cursor: pointer; min-height: 36px;
  }
  .btn.primary { background: var(--accent-dark); border-color: var(--accent); color: #fff; }
  .btn.ok { background: #059669; border-color: var(--emerald); color: #fff; }
  .btn.danger { background: #991b1b; border-color: var(--danger); color: #fff; }
  .pill {
    display: inline-flex; align-items: center; padding: 4px 10px; border-radius: 999px;
    font-size: 11px; font-weight: 700; border: 1px solid var(--border);
  }
  .pill.ACTIVE, .pill.APPROVED { background: rgba(16,185,129,0.16); border-color: var(--emerald); color: #6ee7b7; }
  .pill.TRIAL, .pill.SUBMITTED { background: rgba(56,189,248,0.16); border-color: var(--cyan); color: #7dd3fc; }
  .pill.PENDING, .pill.EXPIRED { background: rgba(245,158,11,0.16); border-color: var(--accent); color: #fcd34d; }
  .pill.SUSPENDED, .pill.REJECTED { background: rgba(239,68,68,0.16); border-color: var(--danger); color: #fca5a5; }
  .toast {
    position: fixed; right: 20px; bottom: 20px; z-index: 999;
    background: #0f172a; border: 1px solid var(--accent); color: #fff;
    padding: 12px 16px; border-radius: 12px; font-size: 13px; max-width: 420px;
    box-shadow: 0 12px 30px rgba(0,0,0,0.45);
  }
  .grid-2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(340px, 1fr)); gap: 16px; }
</style>
</head>
<body>

<div id="loginView" class="login-wrap">
  <div class="login-card">
    <div class="brand">TelePulse <span>Admin Portal</span></div>
    <p class="muted">Separate SaaS Subscription &amp; Indian Payment Gateway Control Console. Enter the 6-digit Admin PIN displayed inside Android → Admin Panel → Gateways &amp; Web.</p>
    <input id="adminPinInput" class="pin-input" type="password" inputmode="numeric" maxlength="6" placeholder="000000" autocomplete="off">
    <button id="adminLoginBtn" class="btn primary" style="width:100%;padding:12px;">Unlock Admin Portal</button>
    <p id="loginError" class="muted" style="color:#fca5a5;margin-top:10px;"></p>
    <div style="margin-top:14px;border-top:1px solid var(--border);padding-top:12px;">
      <a href="/" style="color:var(--cyan);font-size:12px;text-decoration:none;">← Switch to User Web Console (/)</a>
    </div>
  </div>
</div>

<div id="appView" class="wrap hidden">
  <div class="topbar">
    <div>
      <div class="brand">TelePulse <span>Admin Control Panel</span></div>
      <div id="adminEmailLabel" class="muted">Verified Admin Session</div>
    </div>
    <div class="row">
      <a href="/" class="btn" style="text-decoration:none;">User Panel (/)</a>
      <button id="refreshBtn" class="btn">Refresh</button>
      <button id="logoutBtn" class="btn danger">Lock Admin</button>
    </div>
  </div>

  <div class="kpi-grid">
    <div class="kpi"><div class="lbl">Total Subscribers</div><div id="kpiUsers" class="val" style="color:var(--cyan);">0</div></div>
    <div class="kpi"><div class="lbl">Active Paid Plans</div><div id="kpiPaid" class="val" style="color:var(--emerald);">0</div></div>
    <div class="kpi"><div class="lbl">Pending Approvals</div><div id="kpiPending" class="val" style="color:var(--accent);">0</div></div>
    <div class="kpi"><div class="lbl">Approved Revenue</div><div id="kpiRevenue" class="val" style="color:var(--emerald);">₹0</div></div>
  </div>

  <div class="tabs">
    <button class="tab active" data-tab="subscribers">Subscribers</button>
    <button class="tab" data-tab="groups">User Groups</button>
    <button class="tab" data-tab="payments">Payment Approvals</button>
    <button class="tab" data-tab="plans">INR Plans Manager</button>
    <button class="tab" data-tab="gateways">Indian Payment Gateways</button>
  </div>

  <section id="tab-subscribers">
    <div class="card">
      <div class="between" style="margin-bottom:12px;">
        <h3 style="margin:0;">Subscriber Directory &amp; Live Entitlements</h3>
        <input id="subSearch" type="text" placeholder="Search email, name, plan, group, or status..." style="max-width:300px;margin:0;">
      </div>
      <div id="subscribersList"></div>
    </div>
  </section>

  <section id="tab-groups" class="hidden">
    <div class="grid-2">
      <div class="card">
        <h3>Create / Edit User Group (Option Controls)</h3>
        <p class="muted">Define client groups to control which options (PC Web Panel, Mobile App, Broadcasts, Reports/Polls, Cloud TeleSchedule Sync &amp; schedule quotas) are unlocked for members.</p>
        <label>Group ID (leave blank to auto-generate)</label>
        <input id="grpId" type="text" placeholder="e.g. pro_clients">
        <label>User Group Name</label>
        <input id="grpName" type="text" placeholder="e.g. Pro Office Clients">
        <label>Description</label>
        <input id="grpDesc" type="text" placeholder="Full Mobile + Web Panel + Broadcasts + Cloud Sync">
        <div class="row">
          <div class="grow"><label>Max Schedules</label><input id="grpMaxSch" type="number" value="25"></div>
          <div class="grow"><label>Max Broadcast Targets</label><input id="grpMaxBcast" type="number" value="50"></div>
        </div>
        <div class="row" style="margin-bottom:8px;">
          <label><input id="grpMobile" type="checkbox" checked> Mobile App</label>
          <label><input id="grpWeb" type="checkbox" checked> PC Web Panel</label>
          <label><input id="grpBroadcast" type="checkbox" checked> Multi-Group Broadcast</label>
        </div>
        <div class="row" style="margin-bottom:12px;">
          <label><input id="grpReports" type="checkbox" checked> Reports, Polls &amp; Ack</label>
          <label><input id="grpCloudSync" type="checkbox" checked> Cloud TeleSchedule Sync</label>
        </div>
        <button id="saveGroupBtn" class="btn primary">Save User Group</button>
      </div>
      <div class="card">
        <h3>Configured User Groups</h3>
        <div id="userGroupsList"></div>
      </div>
    </div>
  </section>

  <section id="tab-payments" class="hidden">
    <div class="card">
      <h3>Incoming Payment Orders (Razorpay / PayU / Zero-Fee UPI)</h3>
      <div id="paymentsList"></div>
    </div>
  </section>

  <section id="tab-plans" class="hidden">
    <div class="grid-2">
      <div class="card">
        <h3>Create / Update Subscription Plan (INR)</h3>
        <label>Plan ID (leave blank to auto-generate)</label>
        <input id="planId" type="text" placeholder="e.g. pro_monthly">
        <label>Plan Name</label>
        <input id="planName" type="text" placeholder="e.g. Pro Office (Monthly)">
        <label>Tagline</label>
        <input id="planTagline" type="text" placeholder="Mobile App + PC Web Panel">
        <div class="row">
          <div class="grow"><label>Price (₹ INR)</label><input id="planPrice" type="number" value="299"></div>
          <div class="grow"><label>Duration (Days)</label><input id="planDays" type="number" value="30"></div>
        </div>
        <div class="row">
          <div class="grow"><label>Max Schedules</label><input id="planMaxSch" type="number" value="25"></div>
          <div class="grow"><label>Max Broadcast Targets</label><input id="planMaxBcast" type="number" value="50"></div>
        </div>
        <label>Features (pipe | separated)</label>
        <input id="planFeatures" type="text" value="Android App + PC Web Panel|25 Recurring Schedules|Multi-Group Broadcasts">
        <div class="row" style="margin-bottom:12px;">
          <label><input id="planWeb" type="checkbox" checked> PC Web Panel</label>
          <label><input id="planMobile" type="checkbox" checked> Mobile App</label>
          <label><input id="planActive" type="checkbox" checked> Active / Visible</label>
        </div>
        <button id="savePlanBtn" class="btn primary">Save Plan</button>
      </div>
      <div class="card">
        <h3>Configured Plans</h3>
        <div id="plansList"></div>
      </div>
    </div>
  </section>

  <section id="tab-gateways" class="hidden">
    <div class="card">
      <h3>Indian Payment Gateway Configuration</h3>
      <p class="muted">Zero-Fee Direct UPI collects 100% of INR payments straight to your UPI VPA (0% commission). Razorpay &amp; PayU API secrets are read from AI Studio Secrets (BuildConfig) and never stored in Firestore.</p>
      <div id="gatewaySecretsBadge" class="row" style="margin-bottom:14px;"></div>
      <div class="grid-2">
        <div>
          <label>Merchant / Business Name</label>
          <input id="cfgMerchantName" type="text" placeholder="ZERONE Tech">
          <label>Zero-Fee Direct UPI VPA (e.g. zeronetech@okicici)</label>
          <input id="cfgUpiVpa" type="text" placeholder="yourname@upi">
          <label>Billing Support Email</label>
          <input id="cfgSupportEmail" type="text" placeholder="support@zeronetech.in">
          <label>Free Trial Days</label>
          <input id="cfgTrialDays" type="number" value="7">
        </div>
        <div>
          <label><input id="cfgUpiEnabled" type="checkbox"> Enable Zero-Fee Direct UPI (QR + Intent — Active Now)</label>
          <label><input id="cfgPayuEnabled" type="checkbox"> Enable PayU India Hosted Checkout (Active Now)</label>
          <label><input id="cfgPayuTestMode" type="checkbox"> PayU Sandbox / Test Mode</label>
          <label><input id="cfgRazorpayEnabled" type="checkbox"> Enable Razorpay Payment Links (Disabled by default — enable in future when ready)</label>
          <button id="saveGatewayBtn" class="btn primary" style="margin-top:12px;">Save Gateway Settings</button>
        </div>
      </div>
    </div>
  </section>
</div>

<div id="toast" class="toast hidden"></div>

<script>
(function() {
  let adminToken = null;
  let dashboard = null;
  const $ = (id) => document.getElementById(id);

  function el(tag, cls, text) {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text !== undefined && text !== null) n.textContent = String(text);
    return n;
  }

  function showToast(msg) {
    const t = $("toast");
    t.textContent = msg;
    t.classList.remove("hidden");
    clearTimeout(t._timer);
    t._timer = setTimeout(() => t.classList.add("hidden"), 3800);
  }

  async function api(path, method, body) {
    const opts = { method: method || "GET", headers: {} };
    if (adminToken) opts.headers["Authorization"] = "Bearer " + adminToken;
    if (body !== undefined) {
      opts.headers["Content-Type"] = "application/json";
      opts.body = JSON.stringify(body);
    }
    const res = await fetch(path, opts);
    const data = await res.json().catch(() => ({ ok: false, message: "Invalid JSON response" }));
    if (res.status === 401 && path !== "/api/admin/login") {
      adminToken = null;
      $("appView").classList.add("hidden");
      $("loginView").classList.remove("hidden");
      $("loginError").textContent = "Admin session expired. Unlock again.";
    }
    return { status: res.status, data };
  }

  async function login() {
    const pin = $("adminPinInput").value.trim();
    $("loginError").textContent = "";
    const { data } = await api("/api/admin/login", "POST", { pin });
    if (!data.ok || !data.token) {
      $("loginError").textContent = data.message || "Invalid Admin PIN";
      return;
    }
    adminToken = data.token;
    $("adminPinInput").value = "";
    $("loginView").classList.add("hidden");
    $("appView").classList.remove("hidden");
    await refreshDashboard();
  }

  async function refreshDashboard() {
    const { status, data } = await api("/api/admin/dashboard", "GET");
    if (status !== 200) {
      showToast(data.message || "Failed to load admin data");
      return;
    }
    dashboard = data;
    $("adminEmailLabel").textContent = "Admin: " + data.adminEmail + "  •  Synced with Firebase Firestore";
    $("kpiUsers").textContent = String(data.totalUsers);
    $("kpiPaid").textContent = String(data.activePaidUsers);
    $("kpiPending").textContent = String(data.pendingPayments);
    $("kpiRevenue").textContent = "₹" + String(data.totalRevenueInr);
    renderSubscribers();
    renderUserGroups();
    renderPayments();
    renderPlans();
    renderGateways();
  }

  function renderSubscribers() {
    const container = $("subscribersList");
    container.textContent = "";
    const q = ($("subSearch").value || "").trim().toLowerCase();
    const list = (dashboard.subscribers || []).filter((u) => {
      if (!q) return true;
      return (u.email + " " + u.displayName + " " + u.planName + " " + (u.userGroupName || "") + " " + u.effectiveStatus).toLowerCase().includes(q);
    });
    if (list.length === 0) {
      container.appendChild(el("div", "muted", "No matching subscribers found."));
      return;
    }
    list.forEach((u) => {
      const box = el("div", "item");
      const top = el("div", "between");
      const left = el("div");
      left.appendChild(el("strong", "", (u.displayName || "User") + " — " + u.email));
      left.appendChild(el("div", "muted", u.planName + " • Group: " + (u.userGroupName || "Starter Clients") + " • Expires " + u.expiresFormatted + " (" + u.remainingDays + "d) • Max " + u.maxSchedules + " schedules"));
      top.appendChild(left);
      top.appendChild(el("span", "pill " + u.effectiveStatus, u.effectiveStatus));
      box.appendChild(top);

      box.appendChild(el("div", "muted mono", "Mobile: " + (u.mobileAccessEnabled ? "ON" : "OFF") + " | Web: " + (u.webAccessEnabled ? "ON" : "OFF") + " | Broadcast: " + (u.broadcastEnabled ? "ON" : "OFF") + " | Reports: " + (u.reportsPollsEnabled ? "ON" : "OFF") + " | CloudSync: " + (u.cloudSyncEnabled ? "ON" : "OFF")));

      const grpRow = el("div", "row");
      grpRow.style.marginTop = "8px";
      const grpSel = el("select");
      grpSel.style.maxWidth = "220px";
      grpSel.style.margin = "0";
      (dashboard.userGroups || []).forEach((g) => {
        const opt = document.createElement("option");
        opt.value = g.id;
        opt.textContent = "Group: " + g.name;
        if (g.id === u.userGroupId) opt.selected = true;
        grpSel.appendChild(opt);
      });
      grpRow.appendChild(grpSel);
      const assignGrpBtn = el("button", "btn primary", "Assign User Group");
      assignGrpBtn.onclick = async () => {
        const { data } = await api("/api/admin/user-groups/assign", "POST", {
          userId: u.userId,
          groupId: grpSel.value
        });
        showToast(data.message || "Assigned User Group");
        refreshDashboard();
      };
      grpRow.appendChild(assignGrpBtn);
      box.appendChild(grpRow);

      const controls = el("div", "row");
      controls.style.marginTop = "10px";

      const planSel = el("select");
      planSel.style.maxWidth = "210px";
      planSel.style.margin = "0";
      (dashboard.plans || []).forEach((p) => {
        const opt = document.createElement("option");
        opt.value = p.id;
        opt.textContent = p.name + " (₹" + p.priceInr + ")";
        if (p.id === u.planId) opt.selected = true;
        planSel.appendChild(opt);
      });
      controls.appendChild(planSel);

      const daysInput = el("input");
      daysInput.type = "number";
      daysInput.value = String(Math.max(u.remainingDays || 30, 30));
      daysInput.style.maxWidth = "90px";
      daysInput.style.margin = "0";
      daysInput.title = "Validity days";
      controls.appendChild(daysInput);

      const applyBtn = el("button", "btn ok", "Activate Plan");
      applyBtn.onclick = async () => {
        const chosen = (dashboard.plans || []).find((p) => p.id === planSel.value) || {
          id: u.planId, name: u.planName, webAccessEnabled: true, mobileAccessEnabled: true, maxSchedules: 25, maxBroadcastTargets: 50
        };
        const { data } = await api("/api/admin/users/update", "POST", {
          userId: u.userId,
          planId: chosen.id,
          planName: chosen.name,
          status: "ACTIVE",
          webAccessEnabled: chosen.webAccessEnabled,
          mobileAccessEnabled: chosen.mobileAccessEnabled,
          maxSchedules: chosen.maxSchedules,
          maxBroadcastTargets: chosen.maxBroadcastTargets,
          validityDays: parseInt(daysInput.value, 10) || 30,
          adminNote: "Activated via Web Admin Portal"
        });
        showToast(data.message || "Updated");
        refreshDashboard();
      };
      controls.appendChild(applyBtn);

      const toggleWebBtn = el("button", "btn", u.webAccessEnabled ? "Revoke Web" : "Enable Web");
      toggleWebBtn.onclick = async () => {
        const { data } = await api("/api/admin/users/update", "POST", {
          userId: u.userId,
          planId: u.planId,
          planName: u.planName,
          status: u.status,
          webAccessEnabled: !u.webAccessEnabled,
          mobileAccessEnabled: u.mobileAccessEnabled,
          maxSchedules: u.maxSchedules,
          maxBroadcastTargets: u.maxBroadcastTargets,
          validityDays: Math.max(u.remainingDays, 1),
          adminNote: u.adminNote || ""
        });
        showToast(data.message || "Updated");
        refreshDashboard();
      };
      controls.appendChild(toggleWebBtn);

      const suspBtn = el("button", u.status === "SUSPENDED" ? "btn ok" : "btn danger", u.status === "SUSPENDED" ? "Reactivate" : "Suspend");
      suspBtn.onclick = async () => {
        const { data } = await api("/api/admin/users/update", "POST", {
          userId: u.userId,
          planId: u.planId,
          planName: u.planName,
          status: u.status === "SUSPENDED" ? "ACTIVE" : "SUSPENDED",
          webAccessEnabled: u.webAccessEnabled,
          mobileAccessEnabled: u.mobileAccessEnabled,
          maxSchedules: u.maxSchedules,
          maxBroadcastTargets: u.maxBroadcastTargets,
          validityDays: Math.max(u.remainingDays, 1),
          adminNote: u.adminNote || ""
        });
        showToast(data.message || "Updated");
        refreshDashboard();
      };
      controls.appendChild(suspBtn);

      box.appendChild(controls);
      container.appendChild(box);
    });
  }

  function renderPayments() {
    const container = $("paymentsList");
    container.textContent = "";
    const list = dashboard.orders || [];
    if (list.length === 0) {
      container.appendChild(el("div", "muted", "No payment orders submitted yet."));
      return;
    }
    list.forEach((o) => {
      const box = el("div", "item");
      const top = el("div", "between");
      const left = el("div");
      left.appendChild(el("strong", "", "₹" + o.amountInr + " • " + o.planName + " (" + o.durationDays + "d) — " + o.userEmail));
      left.appendChild(el("div", "muted mono", o.gateway + " • Order: " + o.gatewayOrderId + (o.gatewayRef ? " • UTR/Ref: " + o.gatewayRef : "")));
      top.appendChild(left);
      top.appendChild(el("span", "pill " + o.status, o.status));
      box.appendChild(top);
      if (o.payerUpiOrNote) box.appendChild(el("div", "muted", "Payer Note: " + o.payerUpiOrNote));
      if (o.adminRemark) box.appendChild(el("div", "muted", "Admin Remark: " + o.adminRemark));

      const actions = el("div", "row");
      actions.style.marginTop = "10px";
      if (o.status !== "APPROVED") {
        const approveBtn = el("button", "btn ok", "Approve & Activate Subscription");
        approveBtn.onclick = async () => {
          const { data } = await api("/api/admin/payments/approve", "POST", { orderId: o.id, remark: "Verified in Admin Web Portal" });
          showToast(data.message || "Approved");
          refreshDashboard();
        };
        actions.appendChild(approveBtn);
      }
      if (o.status !== "APPROVED" && o.status !== "REJECTED") {
        const rejectBtn = el("button", "btn danger", "Reject");
        rejectBtn.onclick = async () => {
          const reason = prompt("Reason for rejecting order " + o.gatewayOrderId + ":", "UTR / payment not found");
          if (reason === null) return;
          const { data } = await api("/api/admin/payments/reject", "POST", { orderId: o.id, remark: reason });
          showToast(data.message || "Rejected");
          refreshDashboard();
        };
        actions.appendChild(rejectBtn);
      }
      if (o.gateway === "RAZORPAY" && o.gatewayOrderId && o.gatewayOrderId.startsWith("plink_")) {
        const verifyBtn = el("button", "btn", "Live Verify Razorpay API");
        verifyBtn.onclick = async () => {
          const { data } = await api("/api/admin/payments/verify-razorpay", "POST", { orderId: o.gatewayOrderId });
          showToast(data.message || "Checked");
        };
        actions.appendChild(verifyBtn);
      }
      box.appendChild(actions);
      container.appendChild(box);
    });
  }

  function renderPlans() {
    const container = $("plansList");
    container.textContent = "";
    (dashboard.plans || []).forEach((p) => {
      const box = el("div", "item");
      const top = el("div", "between");
      top.appendChild(el("strong", "", p.name + " — ₹" + p.priceInr + " / " + p.durationDays + "d"));
      top.appendChild(el("span", "pill " + (p.active ? "ACTIVE" : "SUSPENDED"), p.active ? "VISIBLE" : "HIDDEN"));
      box.appendChild(top);
      box.appendChild(el("div", "muted", "ID: " + p.id + " • Web: " + (p.webAccessEnabled ? "YES" : "NO") + " • Mobile: " + (p.mobileAccessEnabled ? "YES" : "NO") + " • Max Schedules: " + p.maxSchedules));
      const row = el("div", "row");
      row.style.marginTop = "8px";
      const editBtn = el("button", "btn", "Load to Editor");
      editBtn.onclick = () => {
        $("planId").value = p.id;
        $("planName").value = p.name;
        $("planTagline").value = p.tagline;
        $("planPrice").value = String(p.priceInr);
        $("planDays").value = String(p.durationDays);
        $("planMaxSch").value = String(p.maxSchedules);
        $("planMaxBcast").value = String(p.maxBroadcastTargets);
        $("planFeatures").value = p.featuresCsv;
        $("planWeb").checked = !!p.webAccessEnabled;
        $("planMobile").checked = !!p.mobileAccessEnabled;
        $("planActive").checked = !!p.active;
      };
      row.appendChild(editBtn);
      if (p.id !== "free_trial") {
        const delBtn = el("button", "btn danger", "Delete");
        delBtn.onclick = async () => {
          const { data } = await api("/api/admin/plans/" + encodeURIComponent(p.id), "DELETE");
          showToast(data.message || "Deleted");
          refreshDashboard();
        };
        row.appendChild(delBtn);
      }
      box.appendChild(row);
      container.appendChild(box);
    });
  }

  function renderGateways() {
    const c = dashboard.billingConfig;
    if (!c) return;
    const badges = $("gatewaySecretsBadge");
    badges.textContent = "";
    badges.appendChild(el("span", "pill " + (c.razorpayConfigured ? "ACTIVE" : "PENDING"), "Razorpay: " + c.razorpayModeLabel));
    badges.appendChild(el("span", "pill " + (c.payuConfigured ? "ACTIVE" : "PENDING"), "PayU: " + c.payuModeLabel));
    badges.appendChild(el("span", "pill " + (c.upiVpa ? "ACTIVE" : "PENDING"), "Direct UPI: " + (c.upiVpa || "Set VPA below")));

    $("cfgMerchantName").value = c.merchantName || "";
    $("cfgUpiVpa").value = c.upiVpa || "";
    $("cfgSupportEmail").value = c.supportEmail || "";
    $("cfgTrialDays").value = String(c.trialDays || 7);
    $("cfgUpiEnabled").checked = !!c.upiEnabled;
    $("cfgRazorpayEnabled").checked = !!c.razorpayEnabled;
    $("cfgPayuEnabled").checked = !!c.payuEnabled;
    $("cfgPayuTestMode").checked = !!c.payuTestMode;
  }

  function renderUserGroups() {
    const container = $("userGroupsList");
    container.textContent = "";
    const groups = dashboard.userGroups || [];
    if (groups.length === 0) {
      container.appendChild(el("div", "muted", "No user groups defined yet."));
      return;
    }
    groups.forEach((g) => {
      const box = el("div", "item");
      const top = el("div", "between");
      top.appendChild(el("strong", "", g.name + " (" + g.id + ")"));
      top.appendChild(el("span", "pill ACTIVE", "Max " + g.maxSchedules + " sch"));
      box.appendChild(top);
      if (g.description) box.appendChild(el("div", "muted", g.description));
      box.appendChild(el("div", "muted mono", "Mobile: " + (g.mobileAppEnabled ? "ON" : "OFF") + " | Web: " + (g.webPanelEnabled ? "ON" : "OFF") + " | Broadcast: " + (g.broadcastEnabled ? "ON" : "OFF") + " | Reports: " + (g.reportsPollsEnabled ? "ON" : "OFF") + " | CloudSync: " + (g.cloudSyncEnabled ? "ON" : "OFF")));
      const row = el("div", "row");
      row.style.marginTop = "8px";
      const editBtn = el("button", "btn", "Load to Editor");
      editBtn.onclick = () => {
        $("grpId").value = g.id;
        $("grpName").value = g.name;
        $("grpDesc").value = g.description || "";
        $("grpMaxSch").value = String(g.maxSchedules);
        $("grpMaxBcast").value = String(g.maxBroadcastTargets);
        $("grpMobile").checked = !!g.mobileAppEnabled;
        $("grpWeb").checked = !!g.webPanelEnabled;
        $("grpBroadcast").checked = !!g.broadcastEnabled;
        $("grpReports").checked = !!g.reportsPollsEnabled;
        $("grpCloudSync").checked = !!g.cloudSyncEnabled;
      };
      row.appendChild(editBtn);

      const applyAllBtn = el("button", "btn ok", "Apply to All Members");
      applyAllBtn.onclick = async () => {
        const { data } = await api("/api/admin/user-groups/apply", "POST", { groupId: g.id });
        showToast(data.message || "Applied group options");
        refreshDashboard();
      };
      row.appendChild(applyAllBtn);

      if (g.id !== "starter_clients") {
        const delBtn = el("button", "btn danger", "Delete");
        delBtn.onclick = async () => {
          const { data } = await api("/api/admin/user-groups/" + encodeURIComponent(g.id), "DELETE");
          showToast(data.message || "Deleted");
          refreshDashboard();
        };
        row.appendChild(delBtn);
      }
      box.appendChild(row);
      container.appendChild(box);
    });
  }

  document.querySelectorAll(".tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".tab").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      const target = btn.getAttribute("data-tab");
      ["subscribers", "groups", "payments", "plans", "gateways"].forEach((t) => {
        $("tab-" + t).classList.toggle("hidden", t !== target);
      });
    });
  });

  $("adminLoginBtn").addEventListener("click", login);
  $("adminPinInput").addEventListener("keydown", (e) => { if (e.key === "Enter") login(); });
  $("refreshBtn").addEventListener("click", refreshDashboard);
  $("subSearch").addEventListener("input", () => dashboard && renderSubscribers());
  $("logoutBtn").addEventListener("click", async () => {
    await api("/api/admin/logout", "POST");
    adminToken = null;
    $("appView").classList.add("hidden");
    $("loginView").classList.remove("hidden");
  });

  $("saveGroupBtn").addEventListener("click", async () => {
    const { data } = await api("/api/admin/user-groups", "POST", {
      id: $("grpId").value.trim(),
      name: $("grpName").value.trim(),
      description: $("grpDesc").value.trim(),
      maxSchedules: parseInt($("grpMaxSch").value, 10) || 25,
      maxBroadcastTargets: parseInt($("grpMaxBcast").value, 10) || 50,
      mobileAppEnabled: $("grpMobile").checked,
      webPanelEnabled: $("grpWeb").checked,
      broadcastEnabled: $("grpBroadcast").checked,
      reportsPollsEnabled: $("grpReports").checked,
      cloudSyncEnabled: $("grpCloudSync").checked,
      sortOrder: 5
    });
    showToast(data.message || "Saved User Group");
    refreshDashboard();
  });

  $("savePlanBtn").addEventListener("click", async () => {
    const { data } = await api("/api/admin/plans", "POST", {
      id: $("planId").value.trim(),
      name: $("planName").value.trim(),
      tagline: $("planTagline").value.trim(),
      priceInr: parseInt($("planPrice").value, 10) || 0,
      durationDays: parseInt($("planDays").value, 10) || 30,
      webAccessEnabled: $("planWeb").checked,
      mobileAccessEnabled: $("planMobile").checked,
      maxSchedules: parseInt($("planMaxSch").value, 10) || 25,
      maxBroadcastTargets: parseInt($("planMaxBcast").value, 10) || 50,
      featuresCsv: $("planFeatures").value.trim(),
      active: $("planActive").checked,
      sortOrder: 5
    });
    showToast(data.message || "Saved plan");
    refreshDashboard();
  });

  $("saveGatewayBtn").addEventListener("click", async () => {
    const { data } = await api("/api/admin/billing-config", "POST", {
      merchantName: $("cfgMerchantName").value.trim(),
      upiVpa: $("cfgUpiVpa").value.trim(),
      supportEmail: $("cfgSupportEmail").value.trim(),
      trialDays: parseInt($("cfgTrialDays").value, 10) || 7,
      upiEnabled: $("cfgUpiEnabled").checked,
      razorpayEnabled: $("cfgRazorpayEnabled").checked,
      payuEnabled: $("cfgPayuEnabled").checked,
      payuTestMode: $("cfgPayuTestMode").checked
    });
    showToast(data.message || "Saved gateway settings");
    refreshDashboard();
  });
})();
</script>
</body>
</html>"""
}
