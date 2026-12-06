package com.example.webpanel

/**
 * Self-contained single-page PC browser console served directly from the Android device.
 * Security design:
 * - Zero external CDN links (strict CSP default-src 'self')
 * - Bearer session token kept in closure memory only (never localStorage/cookies)
 * - Strictly uses DOM createElement + textContent (zero innerHTML with dynamic data)
 */
object WebPanelHtml {
    val INDEX_HTML: String = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>TelePulse PC Web Console</title>
<style>
  :root {
    --bg: #0b1320;
    --surface: #111c2e;
    --surface2: #17253d;
    --border: #243858;
    --primary: #38bdf8;
    --primary-dark: #0284c7;
    --emerald: #10b981;
    --amber: #f59e0b;
    --danger: #ef4444;
    --text: #f1f5f9;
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
  .wrap { max-width: 1180px; margin: 0 auto; padding: 20px; }
  .login-wrap {
    min-height: 100vh;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 20px;
  }
  .login-card {
    width: 100%;
    max-width: 420px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 20px;
    padding: 28px;
    box-shadow: 0 20px 50px rgba(0,0,0,0.4);
  }
  .brand { font-size: 22px; font-weight: 800; letter-spacing: -0.02em; color: #fff; }
  .brand span { color: var(--primary); }
  .muted { color: var(--muted); font-size: 13px; }
  .pin-input {
    width: 100%;
    font-family: var(--mono);
    font-size: 28px;
    letter-spacing: 0.35em;
    text-align: center;
    padding: 14px;
    border-radius: 12px;
    border: 1px solid var(--border);
    background: var(--bg);
    color: #fff;
    margin: 16px 0 12px;
  }
  .topbar {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    background: linear-gradient(135deg, #0f2544, #143661);
    border: 1px solid var(--border);
    border-radius: 18px;
    padding: 16px 20px;
    margin-bottom: 18px;
  }
  .stats-row { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
  .pill {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 6px 12px;
    border-radius: 999px;
    font-size: 12px;
    font-weight: 600;
    background: rgba(255,255,255,0.08);
    border: 1px solid rgba(255,255,255,0.14);
  }
  .pill.ok { background: rgba(16,185,129,0.18); border-color: rgba(16,185,129,0.5); color: #6ee7b7; }
  .pill.warn { background: rgba(245,158,11,0.18); border-color: rgba(245,158,11,0.5); color: #fcd34d; }
  .pill.err { background: rgba(239,68,68,0.18); border-color: rgba(239,68,68,0.5); color: #fca5a5; }
  .tabs {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    margin-bottom: 18px;
  }
  .tab {
    background: var(--surface);
    color: var(--muted);
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 10px 16px;
    font-size: 14px;
    font-weight: 600;
    cursor: pointer;
  }
  .tab.active {
    background: var(--primary-dark);
    border-color: var(--primary);
    color: #fff;
  }
  .grid-2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(360px, 1fr)); gap: 16px; }
  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    padding: 18px;
    margin-bottom: 16px;
  }
  .card h3 { margin: 0 0 12px; font-size: 16px; color: #fff; }
  .card h4 { margin: 12px 0 8px; font-size: 14px; color: #e2e8f0; }
  label { display: block; font-size: 12px; color: var(--muted); margin-bottom: 5px; font-weight: 600; }
  input[type="text"], input[type="password"], input[type="number"], input[type="date"], select, textarea {
    width: 100%;
    background: var(--bg);
    color: var(--text);
    border: 1px solid var(--border);
    border-radius: 10px;
    padding: 10px 12px;
    font-size: 14px;
    font-family: inherit;
    margin-bottom: 12px;
  }
  textarea { min-height: 84px; resize: vertical; }
  .mono { font-family: var(--mono); }
  .row { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
  .row > .grow { flex: 1 1 160px; }
  .btn {
    border: 1px solid var(--border);
    background: var(--surface2);
    color: var(--text);
    border-radius: 10px;
    padding: 9px 14px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    min-height: 38px;
  }
  .btn:hover { filter: brightness(1.1); }
  .btn:disabled { opacity: 0.55; cursor: not-allowed; }
  .btn.primary { background: var(--primary-dark); border-color: var(--primary); color: #fff; }
  .btn.success { background: #047857; border-color: var(--emerald); color: #fff; }
  .btn.warn { background: #b45309; border-color: var(--amber); color: #fff; }
  .btn.danger { background: rgba(239,68,68,0.16); border-color: rgba(239,68,68,0.5); color: #fca5a5; }
  .btn.sm { padding: 6px 10px; font-size: 12px; min-height: 32px; }
  .chips { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 12px; }
  .chip {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    padding: 5px 10px;
    border-radius: 999px;
    font-size: 12px;
    border: 1px solid var(--border);
    background: var(--bg);
    color: var(--muted);
    cursor: pointer;
    user-select: none;
  }
  .chip.active {
    background: rgba(56,189,248,0.2);
    border-color: var(--primary);
    color: #fff;
  }
  .item-list { display: flex; flex-direction: column; gap: 10px; }
  .item {
    background: var(--surface2);
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 13px;
  }
  .item-head {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    align-items: center;
    gap: 8px;
    margin-bottom: 6px;
  }
  .item-title { font-weight: 700; font-size: 15px; color: #fff; }
  .item-meta { font-size: 12px; color: var(--muted); }
  .item-body { font-size: 13px; color: #cbd5e1; white-space: pre-wrap; margin: 6px 0 8px; }
  .bar-track {
    width: 100%;
    height: 8px;
    border-radius: 999px;
    background: var(--bg);
    overflow: hidden;
    margin: 4px 0 8px;
  }
  .bar-fill {
    height: 100%;
    background: var(--primary);
    border-radius: 999px;
  }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, td { text-align: left; padding: 9px 10px; border-bottom: 1px solid var(--border); vertical-align: top; }
  th { color: var(--muted); font-size: 12px; text-transform: uppercase; letter-spacing: 0.04em; }
  .toast {
    position: fixed;
    right: 20px;
    bottom: 20px;
    max-width: 420px;
    padding: 12px 16px;
    border-radius: 12px;
    background: #0f2942;
    border: 1px solid var(--primary);
    color: #fff;
    font-size: 13px;
    font-weight: 600;
    box-shadow: 0 12px 30px rgba(0,0,0,0.45);
    z-index: 99;
  }
  .toast.err { background: #3b1318; border-color: var(--danger); color: #fecaca; }
  .check-row { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; font-size: 13px; color: #e2e8f0; cursor: pointer; }
  .check-row input { width: auto; margin: 0; }
</style>
</head>
<body>

<div id="loginView" class="login-wrap">
  <div class="login-card">
    <div class="brand">Tele<span>Pulse</span> PC Console</div>
    <p class="muted">Enter the 6-digit Access PIN shown on your Android device to manage schedules, multi-target broadcasts, reports, polls, and button acknowledgements.</p>
    <input id="pinInput" class="pin-input" type="password" inputmode="numeric" maxlength="6" placeholder="••••••" autocomplete="off">
    <div id="loginError" class="muted hidden" style="color:#fca5a5;margin-bottom:10px;"></div>
    <button id="loginBtn" class="btn primary" style="width:100%">Unlock Console</button>
  </div>
</div>

<div id="appView" class="wrap hidden">
  <div class="topbar">
    <div>
      <div class="brand">Tele<span>Pulse</span> PC Console</div>
      <div id="botSubtitle" class="muted">Connected to Android device</div>
    </div>
    <div class="stats-row">
      <span id="statPlan" class="pill ok">Plan</span>
      <span id="statActive" class="pill ok">0 Active</span>
      <span id="statSent" class="pill">0 Sent</span>
      <span id="statAcks" class="pill">0 Acks</span>
      <a id="adminPortalLink" href="/admin" target="_blank" rel="noopener noreferrer" class="btn sm warn hidden" style="text-decoration:none;">Admin Portal</a>
      <button id="manualPdfBtn" class="btn sm primary" type="button">Manual (PDF)</button>
      <button id="pauseToggleBtn" class="btn sm warn">Pause All</button>
      <button id="refreshBtn" class="btn sm">Refresh</button>
      <button id="logoutBtn" class="btn sm danger">Lock</button>
    </div>
  </div>

  <div id="webLockedBanner" class="card hidden" style="border-color:rgba(245,158,11,0.6);background:rgba(180,83,9,0.16);">
    <div class="row" style="justify-content:space-between;">
      <div>
        <strong style="color:#fcd34d;">PC Web Panel Requires an Active Subscription</strong>
        <div id="webLockedText" class="muted" style="margin-top:4px;color:#fde68a;">Upgrade to Pro Office or Business Yearly via Zero-Fee Direct UPI, Razorpay, or PayU India to unlock PC Web Panel actions.</div>
      </div>
      <button id="goToBillingBtn" class="btn warn" type="button">Upgrade Now</button>
    </div>
  </div>

  <div class="tabs" id="tabBar">
    <button class="tab active" data-tab="schedules">Schedules</button>
    <button class="tab" data-tab="broadcast">Broadcast</button>
    <button class="tab" data-tab="ops">Reports, Polls &amp; Acks</button>
    <button class="tab" data-tab="library">Groups, IDs &amp; Templates</button>
    <button class="tab" data-tab="bot">Bot Setup &amp; Test</button>
    <button class="tab" data-tab="logs">Delivery Logs</button>
    <button class="tab" data-tab="billing">Subscription &amp; Plans</button>
  </div>

  <!-- TAB 1: SCHEDULES -->
  <section id="tab-schedules">
    <div class="grid-2">
      <div class="card">
        <h3 id="schedFormTitle">Create Recurring Schedule</h3>
        <input id="schedId" type="hidden">
        <label for="schedTitle">Reminder Title</label>
        <input id="schedTitle" type="text" placeholder="e.g., Daily Morning Standup">

        <label for="schedMsg">Message Content</label>
        <textarea id="schedMsg" placeholder="Supports {{date}}, {{time}}, {{day}}"></textarea>

        <div class="row">
          <div class="grow">
            <label for="schedGroup">Primary Saved Recipient</label>
            <select id="schedGroup"></select>
          </div>
          <div class="grow">
            <label for="schedChat">Or Primary Chat / User ID</label>
            <input id="schedChat" type="text" class="mono" placeholder="Blank = Default Chat ID">
          </div>
        </div>

        <label>Additional Broadcast Targets (Multi-Group / Multi-User)</label>
        <div id="schedExtraRecipients" class="chips"></div>

        <label>Interactive Acknowledge / Action Buttons (Telegram Inline Buttons)</label>
        <div id="schedBtnPresets" class="chips"></div>
        <div class="row" style="margin-bottom:10px;">
          <input id="schedCustomBtn" type="text" placeholder="Custom button label (e.g., Reviewed)" style="margin:0;flex:1;">
          <button id="schedAddBtn" class="btn sm" type="button">Add Button</button>
        </div>
        <div id="schedSelectedBtns" class="chips"></div>

        <div class="row">
          <div class="grow">
            <label for="schedTopic">Forum Topic ID (optional)</label>
            <input id="schedTopic" type="number" class="mono" placeholder="e.g., 42">
          </div>
          <div class="grow">
            <label for="schedParse">Parse Mode</label>
            <select id="schedParse">
              <option value="NONE">Plain Text</option>
              <option value="HTML">HTML</option>
              <option value="MARKDOWN_V2">MarkdownV2</option>
            </select>
          </div>
        </div>

        <div class="row">
          <div class="grow">
            <label for="schedEvery">Every</label>
            <input id="schedEvery" type="number" min="1" value="1">
          </div>
          <div class="grow">
            <label for="schedUnit">Unit</label>
            <select id="schedUnit">
              <option value="MINUTES">Minutes (min 15)</option>
              <option value="HOURS">Hours</option>
              <option value="DAYS" selected>Days</option>
            </select>
          </div>
          <div class="grow">
            <label for="schedHour">Hour (0–23)</label>
            <input id="schedHour" type="number" min="0" max="23" value="9">
          </div>
          <div class="grow">
            <label for="schedMinute">Min (0–59)</label>
            <input id="schedMinute" type="number" min="0" max="59" value="0">
          </div>
        </div>

        <label>Active Days</label>
        <div id="schedDays" class="chips"></div>

        <label class="check-row"><input id="schedSilent" type="checkbox"> Send silently (no notification sound)</label>
        <label class="check-row"><input id="schedAutoPin" type="checkbox"> Auto-pin latest announcement in group</label>
        <label class="check-row"><input id="schedDeletePrev" type="checkbox"> Auto-delete previous reminder</label>
        <label class="check-row"><input id="schedEnabled" type="checkbox" checked> Schedule enabled immediately</label>

        <div class="row" style="margin-top:12px;">
          <button id="schedSaveBtn" class="btn primary" type="button">Save &amp; Schedule</button>
          <button id="schedResetBtn" class="btn" type="button">Reset Form</button>
        </div>
      </div>

      <div class="card">
        <h3>Configured Schedules</h3>
        <div id="schedulesList" class="item-list"></div>
      </div>
    </div>
  </section>

  <!-- TAB 2: MULTI-GROUP & MULTI-USER BROADCAST -->
  <section id="tab-broadcast" class="hidden">
    <div class="grid-2">
      <div class="card">
        <h3>One-Time Multi-Group &amp; Multi-User Broadcast</h3>
        <p class="muted">Select multiple saved groups and individual Telegram IDs, attach optional clickable Acknowledge/Done buttons, and track every recipient in the delivery checklist.</p>

        <label for="bcTitle">Broadcast Title</label>
        <input id="bcTitle" type="text" placeholder="e.g., Office Maintenance Window">

        <label for="bcTemplate">Quick-Fill From Template (Optional)</label>
        <select id="bcTemplate"></select>

        <label for="bcMsg">Announcement Message</label>
        <textarea id="bcMsg" placeholder="Supports {{date}}, {{time}}, {{day}}"></textarea>

        <div class="row" style="justify-content:space-between;margin-bottom:6px;">
          <label style="margin:0;">Select Saved Recipients</label>
          <div class="row">
            <button id="bcSelectAllBtn" class="btn sm" type="button">All</button>
            <button id="bcSelectGroupsBtn" class="btn sm" type="button">Groups</button>
            <button id="bcSelectIndivBtn" class="btn sm" type="button">Users</button>
            <button id="bcClearSelBtn" class="btn sm" type="button">Clear</button>
          </div>
        </div>
        <div id="bcRecipientsChips" class="chips"></div>

        <label for="bcCustomIds">Extra Custom Chat / User IDs (comma-separated, optional)</label>
        <input id="bcCustomIds" type="text" class="mono" placeholder="-1001234567890, 548291034">

        <label>Attach Interactive Acknowledge Buttons (Optional)</label>
        <div id="bcBtnPresets" class="chips"></div>
        <div class="row" style="margin-bottom:10px;">
          <input id="bcCustomBtn" type="text" placeholder="Custom button label" style="margin:0;flex:1;">
          <button id="bcAddBtn" class="btn sm" type="button">Add</button>
        </div>
        <div id="bcSelectedBtns" class="chips"></div>

        <label class="check-row"><input id="bcSilent" type="checkbox"> Send silently</label>
        <label class="check-row"><input id="bcAutoPin" type="checkbox"> Auto-pin in group chats</label>

        <button id="bcSendBtn" class="btn success" style="width:100%;margin-top:8px;" type="button">Send Broadcast Now</button>
      </div>

      <div class="card">
        <h3>Per-Recipient Delivery Checklist</h3>
        <div id="bcSummary" class="muted" style="margin-bottom:12px;">Send a broadcast to see real-time delivery status for each group and individual recipient.</div>
        <div style="overflow-x:auto;">
          <table>
            <thead>
              <tr><th>Status</th><th>Recipient</th><th>Chat ID</th><th>Detail</th></tr>
            </thead>
            <tbody id="bcChecklistBody"></tbody>
          </table>
        </div>
      </div>
    </div>
  </section>

  <!-- TAB 3: REPORTS, POLLS, ACKS & ROSTER -->
  <section id="tab-ops" class="hidden">
    <div class="card">
      <div class="row" style="justify-content:space-between;">
        <div>
          <h3 style="margin-bottom:4px;">Office Operations Sync &amp; Actions</h3>
          <div class="muted">Pull latest Telegram replies, poll vote counts, and interactive button clicks from your bot.</div>
        </div>
        <div class="row">
          <button id="opsSyncBtn" class="btn primary" type="button">Sync Replies, Polls &amp; Clicks</button>
          <button id="opsNudgeBtn" class="btn warn" type="button">Nudge Missing Members</button>
        </div>
      </div>
      <div class="row" style="margin-top:12px;">
        <input id="opsSummaryChat" type="text" class="mono" placeholder="Manager Summary Chat ID (blank = Default)" style="margin:0;flex:1;">
        <button id="opsSummaryBtn" class="btn success" type="button">Send Manager Summary</button>
      </div>
    </div>

    <div class="grid-2">
      <div class="card">
        <div class="row" style="justify-content:space-between;">
          <h3>Interactive Button Acknowledgements</h3>
          <button id="clearAcksBtn" class="btn sm danger" type="button">Clear Acks</button>
        </div>
        <div id="acksSummaryChips" class="chips"></div>
        <div style="overflow-x:auto;">
          <table>
            <thead><tr><th>Person</th><th>Clicked</th><th>Reminder</th><th>Time</th></tr></thead>
            <tbody id="acksTableBody"></tbody>
          </table>
        </div>
      </div>

      <div class="card">
        <div class="row" style="justify-content:space-between;">
          <h3>Collected Team Reports</h3>
          <button id="clearReportsBtn" class="btn sm danger" type="button">Clear Reports</button>
        </div>
        <div id="reportsList" class="item-list"></div>
      </div>
    </div>

    <div class="grid-2">
      <div class="card">
        <h3>Check-In Polls</h3>
        <div id="pollsList" class="item-list"></div>
      </div>

      <div class="card">
        <h3>Team Roster (Individual Telegram IDs)</h3>
        <div class="row">
          <div class="grow">
            <label for="rosterName">Member Name</label>
            <input id="rosterName" type="text" placeholder="e.g., Priya Nair">
          </div>
          <div class="grow">
            <label for="rosterUid">Telegram User ID (digits)</label>
            <input id="rosterUid" type="text" class="mono" placeholder="548291034">
          </div>
        </div>
        <div class="row">
          <div class="grow">
            <label for="rosterUser">Username (optional)</label>
            <input id="rosterUser" type="text" placeholder="@priya">
          </div>
          <div class="grow">
            <label for="rosterDept">Department</label>
            <input id="rosterDept" type="text" value="Office">
          </div>
        </div>
        <button id="rosterSaveBtn" class="btn primary" type="button" style="margin-bottom:14px;">Add Roster Member</button>
        <div id="rosterList" class="item-list"></div>
      </div>
    </div>
  </section>

  <!-- TAB 4: GROUPS, IDS, TEMPLATES & HOLIDAYS -->
  <section id="tab-library" class="hidden">
    <div class="grid-2">
      <div class="card">
        <h3>Saved Groups &amp; Individual Telegram IDs</h3>
        <div class="row">
          <div class="grow">
            <label for="grpName">Name</label>
            <input id="grpName" type="text" placeholder="e.g., Engineering Group or Alice">
          </div>
          <div class="grow">
            <label for="grpType">Type</label>
            <select id="grpType">
              <option value="GROUP">Group / Channel</option>
              <option value="INDIVIDUAL">Individual User ID</option>
            </select>
          </div>
        </div>
        <div class="row">
          <div class="grow">
            <label for="grpChatId">Telegram Chat / User ID</label>
            <input id="grpChatId" type="text" class="mono" placeholder="-1001234567890 or 548291034">
          </div>
          <div class="grow">
            <label for="grpTopicId">Forum Topic ID (optional)</label>
            <input id="grpTopicId" type="number" class="mono" placeholder="42">
          </div>
        </div>
        <button id="grpSaveBtn" class="btn primary" type="button" style="margin-bottom:14px;">Save Recipient</button>
        <div id="groupsList" class="item-list"></div>
      </div>

      <div class="card">
        <h3>Message Templates</h3>
        <div class="row">
          <div class="grow">
            <label for="tplName">Template Name</label>
            <input id="tplName" type="text" placeholder="e.g., Weekly Ops Check">
          </div>
          <div class="grow">
            <label for="tplCat">Category</label>
            <input id="tplCat" type="text" value="Office">
          </div>
        </div>
        <label for="tplBody">Body</label>
        <textarea id="tplBody" placeholder="Message body..."></textarea>
        <button id="tplSaveBtn" class="btn primary" type="button" style="margin-bottom:14px;">Save Template</button>
        <div id="templatesList" class="item-list"></div>

        <h4 style="margin-top:18px;">Company Holidays (Auto-Skip)</h4>
        <div class="row">
          <input id="holDate" type="date" style="margin:0;flex:1;">
          <input id="holLabel" type="text" placeholder="Holiday label" style="margin:0;flex:1;">
          <button id="holSaveBtn" class="btn sm primary" type="button">Add</button>
        </div>
        <div id="holidaysList" class="item-list" style="margin-top:10px;"></div>
      </div>
    </div>
  </section>

  <!-- TAB 5: BOT SETUP -->
  <section id="tab-bot" class="hidden">
    <div class="card" style="max-width:640px;">
      <h3>Telegram Bot Credentials</h3>
      <p class="muted">For security, the stored Bot Token is never sent back to the browser. Leave Bot Token blank to keep the existing token on your Android phone.</p>
      <label for="cfgToken">New Bot Token (optional update)</label>
      <input id="cfgToken" type="password" class="mono" placeholder="123456789:ABCdefGHI..." autocomplete="off">
      <label for="cfgChat">Default Group or Individual Chat ID</label>
      <input id="cfgChat" type="text" class="mono" placeholder="-1001234567890 or 548291034">
      <div class="row">
        <button id="cfgSaveBtn" class="btn primary" type="button">Save Credentials</button>
        <button id="cfgVerifyBtn" class="btn" type="button">Verify Bot</button>
        <button id="cfgTestBtn" class="btn success" type="button">Send Test Message</button>
      </div>
    </div>
  </section>

  <!-- TAB 6: LOGS -->
  <section id="tab-logs" class="hidden">
    <div class="card">
      <h3>Recent Delivery Telemetry</h3>
      <div style="overflow-x:auto;">
        <table>
          <thead><tr><th>Time</th><th>Title</th><th>Chat ID</th><th>Status</th><th>Detail</th></tr></thead>
          <tbody id="logsTableBody"></tbody>
        </table>
      </div>
    </div>
  </section>

  <!-- TAB 7: SUBSCRIPTION & INDIAN PAYMENT GATEWAYS -->
  <section id="tab-billing" class="hidden">
    <div class="card">
      <div class="row" style="justify-content:space-between;">
        <div>
          <h3 id="subPlanHeading" style="margin-bottom:4px;">Your Subscription</h3>
          <div id="subPlanMeta" class="muted">Synced with Firebase Firestore across Mobile App &amp; PC Web Panel</div>
        </div>
        <div class="row">
          <span id="subStatusPill" class="pill ok">ACTIVE</span>
          <button id="subRefreshBtn" class="btn sm" type="button">Sync Plan</button>
        </div>
      </div>
    </div>

    <div id="activeWebCheckoutCard" class="card hidden" style="border-color:rgba(56,189,248,0.6);">
      <h3 id="webCheckoutTitle">Complete Payment</h3>
      <div id="webCheckoutDetail" class="muted" style="margin-bottom:10px;"></div>
      <div id="webCheckoutLinkRow" class="row" style="margin-bottom:12px;"></div>
      <label for="webUtrInput">Enter Payment ID / 12-Digit UPI UTR Reference</label>
      <input id="webUtrInput" type="text" class="mono" placeholder="e.g., 432198765432 or pay_P8xYz...">
      <label for="webPayerNoteInput">Payer UPI ID or Note (Optional)</label>
      <input id="webPayerNoteInput" type="text" placeholder="e.g., name@okaxis">
      <div class="row">
        <button id="webSubmitRefBtn" class="btn success" type="button">Submit Payment Reference</button>
        <button id="webCancelCheckoutBtn" class="btn" type="button">Close</button>
      </div>
    </div>

    <div class="grid-2">
      <div class="card">
        <h3>Choose Indian Payment Gateway</h3>
        <div id="webGatewayRadios" class="chips"></div>
        <div id="webGatewayHint" class="muted" style="margin-bottom:14px;">Zero-Fee Direct UPI (0% fee), Razorpay INR, or PayU India.</div>
        <h3>Available INR Subscription Plans</h3>
        <div id="webPlansList" class="item-list"></div>
      </div>

      <div class="card">
        <h3>My Payment Orders &amp; Receipts</h3>
        <div id="webOrdersList" class="item-list"></div>
      </div>
    </div>
  </section>
</div>

<div id="toast" class="toast hidden"></div>

<script>
(function() {
  "use strict";
  let authToken = "";
  let dashboard = null;
  const DAY_LABELS = [
    [1, "Mon"], [2, "Tue"], [3, "Wed"], [4, "Thu"], [5, "Fri"], [6, "Sat"], [7, "Sun"]
  ];
  const BTN_PRESETS = ["Mark Done", "Acknowledged", "Need 15m", "In Progress", "Need Help"];

  let schedSelectedDays = new Set([1, 2, 3, 4, 5]);
  let schedSelectedExtraIds = new Set();
  let schedActionButtons = [];
  let bcSelectedIds = new Set();
  let bcActionButtons = [];

  const el = (id) => document.getElementById(id);
  let toastTimer = null;

  function showToast(msg, isErr) {
    const t = el("toast");
    t.textContent = msg;
    t.className = isErr ? "toast err" : "toast";
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.className = "toast hidden"; }, 4200);
  }

  async function api(method, path, bodyObj) {
    const headers = { "Content-Type": "application/json" };
    if (authToken) headers["Authorization"] = "Bearer " + authToken;
    const res = await fetch(path, {
      method: method,
      headers: headers,
      body: bodyObj !== undefined ? JSON.stringify(bodyObj) : undefined
    });
    let data = {};
    try { data = await res.json(); } catch (_) {}
    if (res.status === 401 && path !== "/api/login") {
      authToken = "";
      el("appView").classList.add("hidden");
      el("loginView").classList.remove("hidden");
      showToast(data.message || "Session expired. Please unlock again.", true);
      throw new Error("Unauthorized");
    }
    if (!res.ok) {
      throw new Error(data.message || ("HTTP " + res.status));
    }
    return data;
  }

  function clearNode(node) {
    while (node.firstChild) node.removeChild(node.firstChild);
  }

  function makeBtn(label, cls, onClick) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = "btn " + cls;
    b.textContent = label;
    b.addEventListener("click", onClick);
    return b;
  }

  function makePill(text, extraCls) {
    const s = document.createElement("span");
    s.className = "pill" + (extraCls ? " " + extraCls : "");
    s.textContent = text;
    return s;
  }

  let billingOverview = null;
  let selectedGateway = "UPI_DIRECT";
  let activeCheckoutOrderId = "";

  function switchTab(target) {
    document.querySelectorAll("#tabBar .tab").forEach((t) => {
      t.classList.toggle("active", t.getAttribute("data-tab") === target);
    });
    ["schedules", "broadcast", "ops", "library", "bot", "logs", "billing"].forEach((name) => {
      el("tab-" + name).classList.toggle("hidden", name !== target);
    });
    if (target === "billing") {
      refreshBillingOverview();
    }
  }

  // --- Tabs ---
  document.querySelectorAll("#tabBar .tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      switchTab(btn.getAttribute("data-tab"));
    });
  });

  el("goToBillingBtn").addEventListener("click", () => switchTab("billing"));

  // --- Login & Logout ---
  async function doLogin() {
    const pin = el("pinInput").value.trim();
    const errEl = el("loginError");
    errEl.classList.add("hidden");
    if (pin.length < 6) {
      errEl.textContent = "Enter all 6 digits from your Android screen.";
      errEl.classList.remove("hidden");
      return;
    }
    try {
      const resp = await api("POST", "/api/login", { pin: pin });
      if (resp.ok && resp.token) {
        authToken = resp.token;
        el("pinInput").value = "";
        el("loginView").classList.add("hidden");
        el("appView").classList.remove("hidden");
        await refreshDashboard();
      }
    } catch (e) {
      errEl.textContent = e.message || "Unlock failed";
      errEl.classList.remove("hidden");
    }
  }
  el("loginBtn").addEventListener("click", doLogin);
  el("pinInput").addEventListener("keydown", (e) => { if (e.key === "Enter") doLogin(); });

  el("logoutBtn").addEventListener("click", async () => {
    try { await api("POST", "/api/logout", {}); } catch (_) {}
    authToken = "";
    el("appView").classList.add("hidden");
    el("loginView").classList.remove("hidden");
  });

  el("refreshBtn").addEventListener("click", () => refreshDashboard(true));

  el("manualPdfBtn").addEventListener("click", async () => {
    const btn = el("manualPdfBtn");
    btn.disabled = true;
    try {
      const res = await fetch("/api/manual.pdf", {
        method: "GET",
        headers: authToken ? { "Authorization": "Bearer " + authToken } : {}
      });
      if (!res.ok) throw new Error("Failed to download PDF manual (HTTP " + res.status + ")");
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = "TelePulse_User_Manual_ZERONE_Tech.pdf";
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 4000);
      showToast("Downloaded TelePulse User Manual (PDF)");
    } catch (e) {
      showToast(e.message || "PDF download failed", true);
    } finally {
      btn.disabled = false;
    }
  });

  el("pauseToggleBtn").addEventListener("click", async () => {
    if (!dashboard) return;
    try {
      const nextPaused = !dashboard.config.isSchedulerPaused;
      const res = await api("POST", "/api/scheduler/pause", { paused: nextPaused });
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  // --- Render Chip Helpers ---
  function renderDayChips() {
    const host = el("schedDays");
    clearNode(host);
    DAY_LABELS.forEach(([num, lbl]) => {
      const c = document.createElement("span");
      c.className = "chip" + (schedSelectedDays.has(num) ? " active" : "");
      c.textContent = lbl;
      c.addEventListener("click", () => {
        if (schedSelectedDays.has(num) && schedSelectedDays.size > 1) schedSelectedDays.delete(num);
        else schedSelectedDays.add(num);
        renderDayChips();
      });
      host.appendChild(c);
    });
  }

  function renderButtonPicker(presetHostId, selectedHostId, listRef) {
    const presetHost = el(presetHostId);
    const selHost = el(selectedHostId);
    clearNode(presetHost);
    clearNode(selHost);

    BTN_PRESETS.forEach((lbl) => {
      const active = listRef.includes(lbl);
      const c = document.createElement("span");
      c.className = "chip" + (active ? " active" : "");
      c.textContent = (active ? "✓ " : "+ ") + lbl;
      c.addEventListener("click", () => {
        const idx = listRef.indexOf(lbl);
        if (idx >= 0) listRef.splice(idx, 1);
        else if (listRef.length < 6) listRef.push(lbl);
        renderButtonPicker(presetHostId, selectedHostId, listRef);
      });
      presetHost.appendChild(c);
    });

    listRef.forEach((lbl, idx) => {
      const c = document.createElement("span");
      c.className = "chip active";
      c.textContent = lbl + " ×";
      c.title = "Click to remove";
      c.addEventListener("click", () => {
        listRef.splice(idx, 1);
        renderButtonPicker(presetHostId, selectedHostId, listRef);
      });
      selHost.appendChild(c);
    });
  }

  el("schedAddBtn").addEventListener("click", () => {
    const val = el("schedCustomBtn").value.trim().slice(0, 44);
    if (!val) return;
    if (schedActionButtons.length >= 6) { showToast("Max 6 interactive buttons.", true); return; }
    if (!schedActionButtons.includes(val)) schedActionButtons.push(val);
    el("schedCustomBtn").value = "";
    renderButtonPicker("schedBtnPresets", "schedSelectedBtns", schedActionButtons);
  });

  el("bcAddBtn").addEventListener("click", () => {
    const val = el("bcCustomBtn").value.trim().slice(0, 44);
    if (!val) return;
    if (bcActionButtons.length >= 6) { showToast("Max 6 interactive buttons.", true); return; }
    if (!bcActionButtons.includes(val)) bcActionButtons.push(val);
    el("bcCustomBtn").value = "";
    renderButtonPicker("bcBtnPresets", "bcSelectedBtns", bcActionButtons);
  });

  function renderExtraRecipientsChips() {
    const host = el("schedExtraRecipients");
    clearNode(host);
    const groups = (dashboard && dashboard.groups) || [];
    if (!groups.length) {
      const m = document.createElement("span");
      m.className = "muted";
      m.textContent = "Save groups or individual IDs in the Library tab to fan out schedules to multiple targets.";
      host.appendChild(m);
      return;
    }
    groups.forEach((g) => {
      const active = schedSelectedExtraIds.has(g.id);
      const c = document.createElement("span");
      c.className = "chip" + (active ? " active" : "");
      c.textContent = (active ? "✓ " : "") + g.name + (g.targetType === "INDIVIDUAL" ? " (User)" : " (Group)");
      c.addEventListener("click", () => {
        if (schedSelectedExtraIds.has(g.id)) schedSelectedExtraIds.delete(g.id);
        else schedSelectedExtraIds.add(g.id);
        renderExtraRecipientsChips();
      });
      host.appendChild(c);
    });
  }

  function renderBroadcastRecipientChips() {
    const host = el("bcRecipientsChips");
    clearNode(host);
    const groups = (dashboard && dashboard.groups) || [];
    if (!groups.length) {
      const m = document.createElement("span");
      m.className = "muted";
      m.textContent = "No saved recipients yet. Add groups/users in Library or enter custom Chat IDs below.";
      host.appendChild(m);
      return;
    }
    groups.forEach((g) => {
      const active = bcSelectedIds.has(g.id);
      const c = document.createElement("span");
      c.className = "chip" + (active ? " active" : "");
      c.textContent = (active ? "✓ " : "") + g.name + " [" + g.chatId + "]";
      c.addEventListener("click", () => {
        if (bcSelectedIds.has(g.id)) bcSelectedIds.delete(g.id);
        else bcSelectedIds.add(g.id);
        renderBroadcastRecipientChips();
      });
      host.appendChild(c);
    });
  }

  el("bcSelectAllBtn").addEventListener("click", () => {
    bcSelectedIds = new Set(((dashboard && dashboard.groups) || []).map((g) => g.id));
    renderBroadcastRecipientChips();
  });
  el("bcSelectGroupsBtn").addEventListener("click", () => {
    bcSelectedIds = new Set(((dashboard && dashboard.groups) || []).filter((g) => g.targetType !== "INDIVIDUAL").map((g) => g.id));
    renderBroadcastRecipientChips();
  });
  el("bcSelectIndivBtn").addEventListener("click", () => {
    bcSelectedIds = new Set(((dashboard && dashboard.groups) || []).filter((g) => g.targetType === "INDIVIDUAL").map((g) => g.id));
    renderBroadcastRecipientChips();
  });
  el("bcClearSelBtn").addEventListener("click", () => {
    bcSelectedIds.clear();
    renderBroadcastRecipientChips();
  });

  // --- Schedule Form Actions ---
  function resetScheduleForm() {
    el("schedId").value = "";
    el("schedFormTitle").textContent = "Create Recurring Schedule";
    el("schedTitle").value = "";
    el("schedMsg").value = "";
    el("schedGroup").value = "";
    el("schedChat").value = "";
    el("schedTopic").value = "";
    el("schedParse").value = "NONE";
    el("schedEvery").value = "1";
    el("schedUnit").value = "DAYS";
    el("schedHour").value = "9";
    el("schedMinute").value = "0";
    el("schedSilent").checked = false;
    el("schedAutoPin").checked = false;
    el("schedDeletePrev").checked = false;
    el("schedEnabled").checked = true;
    schedSelectedDays = new Set([1, 2, 3, 4, 5]);
    schedSelectedExtraIds = new Set();
    schedActionButtons = [];
    renderDayChips();
    renderExtraRecipientsChips();
    renderButtonPicker("schedBtnPresets", "schedSelectedBtns", schedActionButtons);
  }

  el("schedResetBtn").addEventListener("click", resetScheduleForm);

  el("schedGroup").addEventListener("change", () => {
    const val = el("schedGroup").value;
    if (!val || !dashboard) return;
    const found = dashboard.groups.find((g) => String(g.id) === val);
    if (found) {
      el("schedChat").value = found.chatId;
      el("schedTopic").value = found.topicId ? String(found.topicId) : "";
    }
  });

  el("schedSaveBtn").addEventListener("click", async () => {
    try {
      const idVal = el("schedId").value ? Number(el("schedId").value) : null;
      const grpVal = el("schedGroup").value ? Number(el("schedGroup").value) : null;
      const topicVal = el("schedTopic").value ? Number(el("schedTopic").value) : null;
      const payload = {
        id: idVal,
        title: el("schedTitle").value,
        message: el("schedMsg").value,
        groupId: grpVal,
        chatIdOverride: el("schedChat").value,
        messageThreadId: topicVal,
        intervalValue: Number(el("schedEvery").value) || 1,
        intervalUnit: el("schedUnit").value,
        startHour: Number(el("schedHour").value) || 0,
        startMinute: Number(el("schedMinute").value) || 0,
        activeDays: Array.from(schedSelectedDays).sort((a, b) => a - b),
        parseMode: el("schedParse").value,
        silentNotification: el("schedSilent").checked,
        autoPin: el("schedAutoPin").checked,
        deletePreviousMessage: el("schedDeletePrev").checked,
        actionButtons: schedActionButtons.slice(),
        extraRecipientIds: Array.from(schedSelectedExtraIds),
        isEnabled: el("schedEnabled").checked
      };
      const res = await api("POST", "/api/schedules", payload);
      showToast(res.message);
      resetScheduleForm();
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  // --- Broadcast Send ---
  el("bcTemplate").addEventListener("change", () => {
    const id = el("bcTemplate").value;
    if (!id || !dashboard) return;
    const tpl = dashboard.templates.find((t) => String(t.id) === id);
    if (tpl) {
      if (!el("bcTitle").value.trim()) el("bcTitle").value = tpl.name;
      el("bcMsg").value = tpl.body;
    }
  });

  el("bcSendBtn").addEventListener("click", async () => {
    const btn = el("bcSendBtn");
    btn.disabled = true;
    btn.textContent = "Sending Broadcast...";
    try {
      const customList = el("bcCustomIds").value
        .split(",")
        .map((s) => s.trim())
        .filter((s) => s.length > 0);
      const res = await api("POST", "/api/broadcast", {
        title: el("bcTitle").value || "Office Broadcast",
        message: el("bcMsg").value,
        recipientIds: Array.from(bcSelectedIds),
        customChatIds: customList,
        actionButtons: bcActionButtons.slice(),
        silentNotification: el("bcSilent").checked,
        autoPin: el("bcAutoPin").checked
      });
      showToast(res.message, !res.ok);
      el("bcSummary").textContent = res.message;
      const tbody = el("bcChecklistBody");
      clearNode(tbody);
      (res.items || []).forEach((it) => {
        const tr = document.createElement("tr");
        const tdSt = document.createElement("td");
        tdSt.appendChild(makePill(it.success ? "SENT" : "FAILED", it.success ? "ok" : "err"));
        const tdName = document.createElement("td");
        tdName.textContent = it.recipientName + " (" + it.targetType + ")";
        const tdChat = document.createElement("td");
        tdChat.className = "mono";
        tdChat.textContent = it.chatId + (it.topicId ? " #" + it.topicId : "");
        const tdDet = document.createElement("td");
        tdDet.textContent = it.detail;
        tr.append(tdSt, tdName, tdChat, tdDet);
        tbody.appendChild(tr);
      });
      await refreshDashboard();
    } catch (e) {
      showToast(e.message, true);
    } finally {
      btn.disabled = false;
      btn.textContent = "Send Broadcast Now";
    }
  });

  // --- Office Ops Actions ---
  el("opsSyncBtn").addEventListener("click", async () => {
    const btn = el("opsSyncBtn");
    btn.disabled = true;
    try {
      const res = await api("POST", "/api/ops/sync", {});
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
    finally { btn.disabled = false; }
  });

  el("opsNudgeBtn").addEventListener("click", async () => {
    const btn = el("opsNudgeBtn");
    btn.disabled = true;
    try {
      const res = await api("POST", "/api/ops/nudge", {});
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
    finally { btn.disabled = false; }
  });

  el("opsSummaryBtn").addEventListener("click", async () => {
    const btn = el("opsSummaryBtn");
    btn.disabled = true;
    try {
      const res = await api("POST", "/api/ops/summary", {
        targetChatId: el("opsSummaryChat").value.trim()
      });
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
    finally { btn.disabled = false; }
  });

  el("clearAcksBtn").addEventListener("click", async () => {
    try {
      const res = await api("DELETE", "/api/acks");
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  el("clearReportsBtn").addEventListener("click", async () => {
    try {
      const res = await api("DELETE", "/api/reports");
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  el("rosterSaveBtn").addEventListener("click", async () => {
    try {
      const res = await api("POST", "/api/roster", {
        name: el("rosterName").value,
        telegramUserId: el("rosterUid").value,
        username: el("rosterUser").value,
        department: el("rosterDept").value
      });
      showToast(res.message);
      el("rosterName").value = "";
      el("rosterUid").value = "";
      el("rosterUser").value = "";
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  // --- Library Actions ---
  el("grpSaveBtn").addEventListener("click", async () => {
    try {
      const topicVal = el("grpTopicId").value ? Number(el("grpTopicId").value) : null;
      const res = await api("POST", "/api/groups", {
        name: el("grpName").value,
        targetType: el("grpType").value,
        chatId: el("grpChatId").value,
        topicId: topicVal
      });
      showToast(res.message);
      el("grpName").value = "";
      el("grpChatId").value = "";
      el("grpTopicId").value = "";
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  el("tplSaveBtn").addEventListener("click", async () => {
    try {
      const res = await api("POST", "/api/templates", {
        name: el("tplName").value,
        category: el("tplCat").value,
        body: el("tplBody").value,
        parseMode: "NONE"
      });
      showToast(res.message);
      el("tplName").value = "";
      el("tplBody").value = "";
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  el("holSaveBtn").addEventListener("click", async () => {
    try {
      const res = await api("POST", "/api/holidays", {
        dateIso: el("holDate").value,
        label: el("holLabel").value
      });
      showToast(res.message);
      el("holLabel").value = "";
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  // --- Bot Config Actions ---
  el("cfgSaveBtn").addEventListener("click", async () => {
    try {
      const res = await api("POST", "/api/config", {
        botToken: el("cfgToken").value.trim() || null,
        defaultChatId: el("cfgChat").value.trim()
      });
      showToast(res.message);
      el("cfgToken").value = "";
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  el("cfgVerifyBtn").addEventListener("click", async () => {
    try {
      const res = await api("POST", "/api/config/verify", {
        botToken: el("cfgToken").value.trim() || null,
        defaultChatId: el("cfgChat").value.trim()
      });
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  el("cfgTestBtn").addEventListener("click", async () => {
    try {
      const res = await api("POST", "/api/config/test", {
        botToken: el("cfgToken").value.trim() || null,
        defaultChatId: el("cfgChat").value.trim()
      });
      showToast(res.message);
      await refreshDashboard();
    } catch (e) { showToast(e.message, true); }
  });

  // --- Main Dashboard Render ---
  async function refreshDashboard(notify) {
    try {
      dashboard = await api("GET", "/api/dashboard");
      renderAll();
      if (notify) showToast("Dashboard synced with Android device");
    } catch (e) {
      if (e.message !== "Unauthorized") showToast(e.message, true);
    }
  }

  function renderAll() {
    if (!dashboard) return;
    const cfg = dashboard.config;
    const sub = dashboard.subscription;
    el("botSubtitle").textContent = cfg.botUsername
      ? ("Bot @" + cfg.botUsername + " • Default Chat: " + (cfg.defaultChatId || "None"))
      : (cfg.hasToken ? ("Token saved • Default Chat: " + (cfg.defaultChatId || "None")) : "Bot token not configured yet");
    if (sub) {
      el("statPlan").textContent = sub.planName + " (" + sub.status + ")";
      el("statPlan").className = "pill " + (sub.webAccessEnabled || sub.isAdmin ? "ok" : "warn");
      el("adminPortalLink").classList.toggle("hidden", !sub.isAdmin);
      const locked = !sub.webAccessEnabled && !sub.isAdmin;
      el("webLockedBanner").classList.toggle("hidden", !locked);
      if (locked) {
        el("webLockedText").textContent = "Current plan: " + sub.planName + " (" + sub.status + "). Upgrade via Zero-Fee Direct UPI, Razorpay, or PayU India to unlock PC Web Panel actions.";
      }
    }
    el("statActive").textContent = dashboard.activeCount + " Active";
    el("statSent").textContent = dashboard.totalSentCount + " Sent";
    el("statAcks").textContent = (dashboard.ackRecords || []).length + " Acks";
    el("pauseToggleBtn").textContent = cfg.isSchedulerPaused ? "Resume All" : "Pause All";
    el("cfgChat").value = cfg.defaultChatId || "";

    // Group dropdown for Schedule form
    const grpSel = el("schedGroup");
    const prevGrp = grpSel.value;
    clearNode(grpSel);
    const defOpt = document.createElement("option");
    defOpt.value = "";
    defOpt.textContent = "Default Chat (" + (cfg.defaultChatId || "Not Set") + ")";
    grpSel.appendChild(defOpt);
    (dashboard.groups || []).forEach((g) => {
      const o = document.createElement("option");
      o.value = String(g.id);
      o.textContent = g.name + " [" + g.chatId + "]";
      grpSel.appendChild(o);
    });
    grpSel.value = prevGrp;

    // Template dropdown for Broadcast
    const bcTpl = el("bcTemplate");
    clearNode(bcTpl);
    const tplNone = document.createElement("option");
    tplNone.value = "";
    tplNone.textContent = "— Select a saved template —";
    bcTpl.appendChild(tplNone);
    (dashboard.templates || []).forEach((t) => {
      const o = document.createElement("option");
      o.value = String(t.id);
      o.textContent = t.name + " (" + t.category + ")";
      bcTpl.appendChild(o);
    });

    renderExtraRecipientsChips();
    renderBroadcastRecipientChips();
    renderSchedulesList();
    renderOpsTab();
    renderLibraryTab();
    renderLogsTab();
  }

  function renderSchedulesList() {
    const list = el("schedulesList");
    clearNode(list);
    const items = dashboard.schedules || [];
    if (!items.length) {
      const m = document.createElement("div");
      m.className = "muted";
      m.textContent = "No recurring schedules yet. Create one on the left.";
      list.appendChild(m);
      return;
    }
    items.forEach((s) => {
      const card = document.createElement("div");
      card.className = "item";

      const head = document.createElement("div");
      head.className = "item-head";
      const title = document.createElement("div");
      title.className = "item-title";
      title.textContent = s.title;
      const pills = document.createElement("div");
      pills.className = "row";
      pills.appendChild(makePill(s.isEnabled ? "ACTIVE" : "PAUSED", s.isEnabled ? "ok" : "warn"));
      if (s.extraRecipientIds && s.extraRecipientIds.length) {
        pills.appendChild(makePill("+" + s.extraRecipientIds.length + " targets"));
      }
      if (s.actionButtons && s.actionButtons.length) {
        pills.appendChild(makePill(s.actionButtons.length + " buttons"));
      }
      head.append(title, pills);

      const meta = document.createElement("div");
      meta.className = "item-meta";
      meta.textContent = "Every " + s.intervalValue + " " + s.intervalUnit.toLowerCase() +
        " • " + String(s.startHour).padStart(2, "0") + ":" + String(s.startMinute).padStart(2, "0") +
        " • " + s.activeDaysSummary + " • Next: " + s.nextRunFormatted;

      const body = document.createElement("div");
      body.className = "item-body";
      body.textContent = s.message;

      const actions = document.createElement("div");
      actions.className = "row";
      actions.appendChild(makeBtn("Send Now", "sm primary", async () => {
        try {
          const r = await api("POST", "/api/schedules/" + s.id + "/send", {});
          showToast(r.message);
          await refreshDashboard();
        } catch (e) { showToast(e.message, true); }
      }));
      actions.appendChild(makeBtn(s.isEnabled ? "Pause" : "Enable", "sm", async () => {
        try {
          const r = await api("POST", "/api/schedules/" + s.id + "/toggle", { enabled: !s.isEnabled });
          showToast(r.message);
          await refreshDashboard();
        } catch (e) { showToast(e.message, true); }
      }));
      actions.appendChild(makeBtn("Edit", "sm", () => {
        el("schedId").value = String(s.id);
        el("schedFormTitle").textContent = "Edit Schedule: " + s.title;
        el("schedTitle").value = s.title;
        el("schedMsg").value = s.message;
        el("schedGroup").value = s.groupId ? String(s.groupId) : "";
        el("schedChat").value = s.chatIdOverride || "";
        el("schedTopic").value = s.messageThreadId ? String(s.messageThreadId) : "";
        el("schedParse").value = s.parseMode || "NONE";
        el("schedEvery").value = String(s.intervalValue);
        el("schedUnit").value = s.intervalUnit;
        el("schedHour").value = String(s.startHour);
        el("schedMinute").value = String(s.startMinute);
        el("schedSilent").checked = !!s.silentNotification;
        el("schedAutoPin").checked = !!s.autoPin;
        el("schedDeletePrev").checked = !!s.deletePreviousMessage;
        el("schedEnabled").checked = !!s.isEnabled;
        schedSelectedDays = new Set(s.activeDays || [1, 2, 3, 4, 5]);
        schedSelectedExtraIds = new Set(s.extraRecipientIds || []);
        schedActionButtons = (s.actionButtons || []).slice();
        renderDayChips();
        renderExtraRecipientsChips();
        renderButtonPicker("schedBtnPresets", "schedSelectedBtns", schedActionButtons);
        window.scrollTo({ top: 0, behavior: "smooth" });
      }));
      actions.appendChild(makeBtn("Delete", "sm danger", async () => {
        try {
          const r = await api("DELETE", "/api/schedules/" + s.id);
          showToast(r.message);
          await refreshDashboard();
        } catch (e) { showToast(e.message, true); }
      }));

      card.append(head, meta, body, actions);
      list.appendChild(card);
    });
  }

  function renderOpsTab() {
    // Acks summary + table
    const acks = dashboard.ackRecords || [];
    const ackChips = el("acksSummaryChips");
    clearNode(ackChips);
    const counts = {};
    acks.forEach((a) => { counts[a.actionLabel] = (counts[a.actionLabel] || 0) + 1; });
    Object.keys(counts).forEach((lbl) => {
      ackChips.appendChild(makePill(lbl + ": " + counts[lbl], "ok"));
    });

    const ackBody = el("acksTableBody");
    clearNode(ackBody);
    if (!acks.length) {
      const tr = document.createElement("tr");
      const td = document.createElement("td");
      td.colSpan = 4;
      td.className = "muted";
      td.textContent = "No button clicks recorded yet. Attach action buttons to a schedule or broadcast, then click Sync.";
      tr.appendChild(td);
      ackBody.appendChild(tr);
    } else {
      acks.forEach((a) => {
        const tr = document.createElement("tr");
        const tdU = document.createElement("td");
        tdU.textContent = a.userName + (a.userUsername ? " (@" + a.userUsername + ")" : "");
        const tdA = document.createElement("td");
        tdA.appendChild(makePill(a.actionLabel, "ok"));
        const tdS = document.createElement("td");
        tdS.textContent = a.scheduleTitle;
        const tdT = document.createElement("td");
        tdT.className = "muted";
        tdT.textContent = a.clickedAtFormatted;
        tr.append(tdU, tdA, tdS, tdT);
        ackBody.appendChild(tr);
      });
    }

    // Collected Reports
    const rList = el("reportsList");
    clearNode(rList);
    const reports = dashboard.collectedReports || [];
    if (!reports.length) {
      const m = document.createElement("div");
      m.className = "muted";
      m.textContent = "No team replies collected yet.";
      rList.appendChild(m);
    } else {
      reports.forEach((r) => {
        const card = document.createElement("div");
        card.className = "item";
        const h = document.createElement("div");
        h.className = "item-head";
        const nm = document.createElement("div");
        nm.className = "item-title";
        nm.textContent = r.senderName;
        const tm = document.createElement("div");
        tm.className = "item-meta";
        tm.textContent = r.scheduleTitle + " • " + r.receivedAtFormatted;
        h.append(nm, tm);
        const body = document.createElement("div");
        body.className = "item-body";
        body.textContent = r.responseText;
        card.append(h, body);
        rList.appendChild(card);
      });
    }

    // Polls
    const pList = el("pollsList");
    clearNode(pList);
    const polls = dashboard.pollRecords || [];
    if (!polls.length) {
      const m = document.createElement("div");
      m.className = "muted";
      m.textContent = "No check-in polls tracked yet.";
      pList.appendChild(m);
    } else {
      polls.forEach((p) => {
        const card = document.createElement("div");
        card.className = "item";
        const h = document.createElement("div");
        h.className = "item-head";
        const q = document.createElement("div");
        q.className = "item-title";
        q.textContent = p.question;
        const del = makeBtn("Remove", "sm danger", async () => {
          try {
            const res = await api("DELETE", "/api/polls/" + encodeURIComponent(p.pollId));
            showToast(res.message);
            await refreshDashboard();
          } catch (e) { showToast(e.message, true); }
        });
        h.append(q, del);
        const meta = document.createElement("div");
        meta.className = "item-meta";
        meta.textContent = p.totalVoters + " voter(s) • " + p.chatId + " • " + p.createdAtFormatted;
        card.append(h, meta);
        const total = Math.max(p.totalVoters || 0, (p.voteCounts || []).reduce((a, b) => a + b, 0));
        (p.options || []).forEach((opt, i) => {
          const v = (p.voteCounts && p.voteCounts[i]) || 0;
          const pct = total > 0 ? Math.round((v / total) * 100) : 0;
          const lbl = document.createElement("div");
          lbl.className = "item-meta";
          lbl.style.marginTop = "6px";
          lbl.textContent = opt + " — " + v + " (" + pct + "%)";
          const track = document.createElement("div");
          track.className = "bar-track";
          const fill = document.createElement("div");
          fill.className = "bar-fill";
          fill.style.width = pct + "%";
          track.appendChild(fill);
          card.append(lbl, track);
        });
        pList.appendChild(card);
      });
    }

    // Team Roster
    const tmList = el("rosterList");
    clearNode(tmList);
    const members = dashboard.teamMembers || [];
    if (!members.length) {
      const m = document.createElement("div");
      m.className = "muted";
      m.textContent = "Team Roster is empty. Add colleagues with numeric Telegram User IDs above.";
      tmList.appendChild(m);
    } else {
      members.forEach((m) => {
        const card = document.createElement("div");
        card.className = "item";
        const h = document.createElement("div");
        h.className = "item-head";
        const info = document.createElement("div");
        const nm = document.createElement("div");
        nm.className = "item-title";
        nm.textContent = m.name + " (" + m.department + ")";
        const mt = document.createElement("div");
        mt.className = "item-meta mono";
        mt.textContent = "ID " + m.telegramUserId + (m.username ? " • @" + m.username : "");
        info.append(nm, mt);
        const btns = document.createElement("div");
        btns.className = "row";
        btns.appendChild(makeBtn(m.isActive ? "Active" : "Paused", m.isActive ? "sm success" : "sm warn", async () => {
          try {
            const res = await api("POST", "/api/roster/" + m.id + "/toggle", { active: !m.isActive });
            showToast(res.message);
            await refreshDashboard();
          } catch (e) { showToast(e.message, true); }
        }));
        btns.appendChild(makeBtn("Delete", "sm danger", async () => {
          try {
            const res = await api("DELETE", "/api/roster/" + m.id);
            showToast(res.message);
            await refreshDashboard();
          } catch (e) { showToast(e.message, true); }
        }));
        h.append(info, btns);
        card.appendChild(h);
        tmList.appendChild(card);
      });
    }
  }

  function renderLibraryTab() {
    const gList = el("groupsList");
    clearNode(gList);
    (dashboard.groups || []).forEach((g) => {
      const card = document.createElement("div");
      card.className = "item";
      const h = document.createElement("div");
      h.className = "item-head";
      const info = document.createElement("div");
      const nm = document.createElement("div");
      nm.className = "item-title";
      nm.textContent = g.name;
      const mt = document.createElement("div");
      mt.className = "item-meta mono";
      mt.textContent = g.targetType + " • " + g.chatId + (g.topicId ? " • Topic #" + g.topicId : "");
      info.append(nm, mt);
      const del = makeBtn("Remove", "sm danger", async () => {
        try {
          const r = await api("DELETE", "/api/groups/" + g.id);
          showToast(r.message);
          await refreshDashboard();
        } catch (e) { showToast(e.message, true); }
      });
      h.append(info, del);
      card.appendChild(h);
      gList.appendChild(card);
    });

    const tList = el("templatesList");
    clearNode(tList);
    (dashboard.templates || []).forEach((t) => {
      const card = document.createElement("div");
      card.className = "item";
      const h = document.createElement("div");
      h.className = "item-head";
      const nm = document.createElement("div");
      nm.className = "item-title";
      nm.textContent = t.name + " (" + t.category + ")";
      const del = makeBtn("Delete", "sm danger", async () => {
        try {
          const r = await api("DELETE", "/api/templates/" + t.id);
          showToast(r.message);
          await refreshDashboard();
        } catch (e) { showToast(e.message, true); }
      });
      h.append(nm, del);
      const bd = document.createElement("div");
      bd.className = "item-body";
      bd.textContent = t.body;
      card.append(h, bd);
      tList.appendChild(card);
    });

    const hList = el("holidaysList");
    clearNode(hList);
    (dashboard.holidays || []).forEach((hol) => {
      const card = document.createElement("div");
      card.className = "item";
      const h = document.createElement("div");
      h.className = "item-head";
      const nm = document.createElement("div");
      nm.className = "item-title";
      nm.textContent = hol.label + " (" + hol.dateIso + ")";
      const del = makeBtn("Remove", "sm danger", async () => {
        try {
          const r = await api("DELETE", "/api/holidays/" + hol.id);
          showToast(r.message);
          await refreshDashboard();
        } catch (e) { showToast(e.message, true); }
      });
      h.append(nm, del);
      card.appendChild(h);
      hList.appendChild(card);
    });
  }

  function renderLogsTab() {
    const tbody = el("logsTableBody");
    clearNode(tbody);
    (dashboard.logs || []).forEach((l) => {
      const tr = document.createElement("tr");
      const tdT = document.createElement("td");
      tdT.className = "muted";
      tdT.textContent = l.timestampFormatted;
      const tdTitle = document.createElement("td");
      tdTitle.textContent = l.scheduleTitle;
      const tdChat = document.createElement("td");
      tdChat.className = "mono";
      tdChat.textContent = l.chatId;
      const tdSt = document.createElement("td");
      tdSt.appendChild(makePill(l.status, l.status === "SENT" ? "ok" : "err"));
      const tdDet = document.createElement("td");
      tdDet.textContent = l.detail;
      tr.append(tdT, tdTitle, tdChat, tdSt, tdDet);
      tbody.appendChild(tr);
    });
  }

  // --- Subscription & Indian Payment Gateways Tab ---
  async function refreshBillingOverview() {
    try {
      billingOverview = await api("GET", "/api/subscription/overview");
      renderBillingTab();
    } catch (e) {
      if (e.message !== "Unauthorized") showToast(e.message, true);
    }
  }

  function renderBillingTab() {
    if (!billingOverview) return;
    const s = billingOverview.summary;
    const cfg = billingOverview.billingConfig;
    el("subPlanHeading").textContent = s.planName + " • Group: " + (s.userGroupName || "Starter Clients") + (s.userEmail ? (" — " + s.userEmail) : "");
    el("subPlanMeta").textContent = "Mobile: " + (s.mobileAccessEnabled ? "ON" : "LOCKED") +
      " • Web Panel: " + (s.webAccessEnabled ? "ON" : "LOCKED") +
      " • Broadcast: " + (s.broadcastEnabled ? "ON" : "OFF") +
      " • Reports/Polls: " + (s.reportsPollsEnabled ? "ON" : "OFF") +
      " • Cloud Sync: " + (s.cloudSyncEnabled ? "ON" : "OFF") +
      " • Max Schedules: " + s.maxSchedules +
      " • Expires: " + s.expiresFormatted + " (" + s.remainingDays + "d left)";
    el("subStatusPill").textContent = s.status;
    el("subStatusPill").className = "pill " + (s.status === "ACTIVE" || s.isAdmin ? "ok" : (s.status === "TRIAL" ? "warn" : "err"));

    const gwHost = el("webGatewayRadios");
    clearNode(gwHost);
    const gateways = [
      { id: "UPI_DIRECT", label: "Zero-Fee Direct UPI (0% Fee)", enabled: cfg.upiEnabled },
      { id: "PAYU", label: "PayU India Checkout", enabled: cfg.payuEnabled },
      { id: "RAZORPAY", label: "Razorpay (Future Update)", enabled: cfg.razorpayEnabled }
    ];
    const enabledGateways = gateways.filter((g) => g.enabled);
    if (enabledGateways.length && !enabledGateways.some((g) => g.id === selectedGateway)) {
      selectedGateway = enabledGateways[0].id;
    }
    enabledGateways.forEach((g) => {
      const chip = document.createElement("span");
      chip.className = "chip" + (selectedGateway === g.id ? " active" : "");
      chip.textContent = (selectedGateway === g.id ? "✓ " : "") + g.label;
      chip.addEventListener("click", () => {
        selectedGateway = g.id;
        renderBillingTab();
      });
      gwHost.appendChild(chip);
    });
    const rzpNote = cfg.razorpayEnabled ? "" : " • Razorpay disabled for now (will be enabled in a future update).";
    el("webGatewayHint").textContent = (selectedGateway === "UPI_DIRECT"
      ? ("Direct UPI VPA: " + (cfg.upiVpa || "Ask Admin to configure UPI VPA in /admin"))
      : selectedGateway === "RAZORPAY"
        ? ("Razorpay status: " + cfg.razorpayModeLabel)
        : ("PayU India status: " + cfg.payuModeLabel)) + rzpNote;

    const pList = el("webPlansList");
    clearNode(pList);
    (billingOverview.plans || []).forEach((p) => {
      const card = document.createElement("div");
      card.className = "item";
      const h = document.createElement("div");
      h.className = "item-head";
      const title = document.createElement("div");
      title.className = "item-title";
      title.textContent = p.name + " — ₹" + p.priceInr + " / " + p.durationDays + "d";
      h.append(title, makePill(p.webAccessEnabled ? "Mobile + PC Web" : "Mobile Only", p.webAccessEnabled ? "ok" : "warn"));
      const meta = document.createElement("div");
      meta.className = "item-meta";
      meta.textContent = p.tagline + " • Up to " + p.maxSchedules + " schedules";
      card.append(h, meta);

      if (p.featuresCsv) {
        const feats = document.createElement("div");
        feats.className = "item-body";
        feats.textContent = p.featuresCsv.split("|").map((x) => "• " + x.trim()).join("\n");
        card.appendChild(feats);
      }
      if (p.priceInr > 0) {
        const payBtn = makeBtn("Pay ₹" + p.priceInr + " via " + selectedGateway.replace("_", " "), "sm primary", async () => {
          payBtn.disabled = true;
          try {
            const resp = await api("POST", "/api/subscription/checkout", {
              planId: p.id,
              gateway: selectedGateway
            });
            showToast(resp.message);
            showWebCheckoutBox(resp, p.name, selectedGateway, cfg.upiVpa);
            await refreshBillingOverview();
          } catch (e) {
            showToast(e.message, true);
          } finally {
            payBtn.disabled = false;
          }
        });
        card.appendChild(payBtn);
      }
      pList.appendChild(card);
    });

    const oList = el("webOrdersList");
    clearNode(oList);
    const orders = billingOverview.orders || [];
    if (!orders.length) {
      const m = document.createElement("div");
      m.className = "muted";
      m.textContent = "No payment orders yet. Select an INR plan on the left to upgrade.";
      oList.appendChild(m);
    } else {
      orders.forEach((o) => {
        const card = document.createElement("div");
        card.className = "item";
        const h = document.createElement("div");
        h.className = "item-head";
        const title = document.createElement("div");
        title.className = "item-title";
        title.textContent = "₹" + o.amountInr + " • " + o.planName;
        const cls = o.status === "APPROVED" ? "ok" : (o.status === "REJECTED" ? "err" : "warn");
        h.append(title, makePill(o.status, cls));
        const meta = document.createElement("div");
        meta.className = "item-meta mono";
        meta.textContent = o.gateway + " • Order " + o.gatewayOrderId + (o.gatewayRef ? (" • Ref: " + o.gatewayRef) : "") + " • " + o.createdAtFormatted;
        card.append(h, meta);
        if (o.adminRemark) {
          const rm = document.createElement("div");
          rm.className = "item-meta";
          rm.textContent = "Admin: " + o.adminRemark;
          card.appendChild(rm);
        }
        if (o.status === "PENDING") {
          const refBtn = makeBtn("Submit UTR / Payment Ref", "sm primary", () => {
            showWebCheckoutBox({
              orderId: o.id,
              gatewayOrderId: o.gatewayOrderId,
              paymentUrl: o.paymentUrl || "",
              upiUri: o.gateway === "UPI_DIRECT" ? (o.paymentUrl || "") : "",
              amountInr: o.amountInr,
              message: "Submit your payment reference for order " + o.gatewayOrderId
            }, o.planName, o.gateway, cfg.upiVpa);
          });
          refBtn.style.marginTop = "8px";
          card.appendChild(refBtn);
        }
        oList.appendChild(card);
      });
    }
  }

  function showWebCheckoutBox(resp, planName, gateway, upiVpa) {
    activeCheckoutOrderId = resp.orderId || "";
    el("activeWebCheckoutCard").classList.remove("hidden");
    el("webCheckoutTitle").textContent = "Complete Payment — ₹" + resp.amountInr + " (" + planName + ")";
    el("webCheckoutDetail").textContent = (gateway === "UPI_DIRECT")
      ? ("Pay ₹" + resp.amountInr + " to UPI ID: " + (upiVpa || "Merchant UPI") + " (Order " + resp.gatewayOrderId + ") using GPay, PhonePe, Paytm, or BHIM, then submit your 12-digit UTR below.")
      : (resp.message || ("Order " + resp.gatewayOrderId));
    const linkRow = el("webCheckoutLinkRow");
    clearNode(linkRow);
    if (resp.paymentUrl && (resp.paymentUrl.startsWith("https://") || resp.paymentUrl.startsWith("/payu-launch/"))) {
      const a = document.createElement("a");
      a.href = resp.paymentUrl;
      a.target = "_blank";
      a.rel = "noopener noreferrer";
      a.className = "btn primary";
      a.style.textDecoration = "none";
      a.textContent = gateway === "PAYU" ? "Open PayU India Checkout" : "Open Razorpay Payment Page";
      linkRow.appendChild(a);
    }
    if (resp.upiUri) {
      const upiPill = makePill("UPI ID: " + (upiVpa || ""), "ok");
      linkRow.appendChild(upiPill);
    }
    el("webUtrInput").value = "";
    el("webPayerNoteInput").value = "";
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  el("subRefreshBtn").addEventListener("click", async () => {
    await refreshDashboard();
    await refreshBillingOverview();
    showToast("Synced subscription status from Firestore");
  });

  el("webCancelCheckoutBtn").addEventListener("click", () => {
    activeCheckoutOrderId = "";
    el("activeWebCheckoutCard").classList.add("hidden");
  });

  el("webSubmitRefBtn").addEventListener("click", async () => {
    if (!activeCheckoutOrderId) return;
    const refVal = el("webUtrInput").value.trim();
    if (refVal.length < 4) {
      showToast("Enter a valid 12-digit UPI UTR or gateway Payment ID.", true);
      return;
    }
    try {
      const r = await api("POST", "/api/subscription/submit-ref", {
        orderId: activeCheckoutOrderId,
        gatewayRef: refVal,
        payerUpiOrNote: el("webPayerNoteInput").value.trim()
      });
      showToast(r.message);
      el("activeWebCheckoutCard").classList.add("hidden");
      activeCheckoutOrderId = "";
      await refreshBillingOverview();
    } catch (e) {
      showToast(e.message, true);
    }
  });

  // Initial static chip renders
  renderDayChips();
  renderButtonPicker("schedBtnPresets", "schedSelectedBtns", schedActionButtons);
  renderButtonPicker("bcBtnPresets", "bcSelectedBtns", bcActionButtons);
})();
</script>
</body>
</html>
""".trimIndent()
}
