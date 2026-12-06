package com.example.data.export

import android.content.Context
import com.example.R
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin PDF 1.4 generator for the TelePulse Complete Illustrated User Manual (9 Pages).
 *
 * Covers every option across TelePulse with both embedded high-resolution JPEG illustrations
 * and crisp native PDF vector architecture/workflow diagrams.
 * Attribution: Created by Thamizh Maran, ZERONE Tech.
 */
object ManualPdfBuilder {

    private const val TOTAL_PAGES = 9
    private const val AUTHOR_CREDIT = "Created by Thamizh Maran, ZERONE Tech"

    data class ManualImages(
        val heroBannerJpeg: ByteArray? = null,
        val botSetupDiagramJpeg: ByteArray? = null,
        val widgetControlsDiagramJpeg: ByteArray? = null,
        val workflowDiagramJpeg: ByteArray? = null
    )

    fun loadImagesFromResources(context: Context): ManualImages = ManualImages(
        heroBannerJpeg = readRawDrawableBytes(context, R.drawable.img_schedule_hero),
        botSetupDiagramJpeg = readRawDrawableBytes(context, R.drawable.img_manual_bot_setup),
        widgetControlsDiagramJpeg = readRawDrawableBytes(context, R.drawable.img_manual_widget_controls),
        workflowDiagramJpeg = readRawDrawableBytes(context, R.drawable.img_manual_workflow)
    )

    private fun readRawDrawableBytes(context: Context, resId: Int): ByteArray? = try {
        context.resources.openRawResource(resId).use { it.readBytes() }
    } catch (_: Exception) {
        null
    }

    fun buildManualPdf(images: ManualImages): ByteArray {
        val doc = SimplePdfDocument(pageWidth = 595.28f, pageHeight = 841.89f)

        val imgHero = images.heroBannerJpeg?.let { doc.addJpegImage("ImHero", it) }
        val imgBotSetup = images.botSetupDiagramJpeg?.let { doc.addJpegImage("ImSetup", it) }
        val imgWidget = images.widgetControlsDiagramJpeg?.let { doc.addJpegImage("ImWidget", it) }
        val imgWorkflow = images.workflowDiagramJpeg?.let { doc.addJpegImage("ImWork", it) }

        buildPage1CoverAndNavigationMap(doc, imgHero)
        buildPage2BotSetupAndChatIds(doc, imgBotSetup)
        buildPage3SchedulesCalendarAndWidget(doc, imgWidget)
        buildPage4InteractiveAckButtons(doc)
        buildPage5MultiTargetBroadcasts(doc)
        buildPage6ReportCollectorAndNudges(doc, imgWorkflow)
        buildPage7AttendanceCheckInPolls(doc)
        buildPage8PcWebPanelAndQrConnect(doc)
        buildPage9LibraryBackupTroubleshootingAndCredits(doc)

        return doc.toByteArray()
    }

    // -------------------------------------------------------------------------
    // PAGE 1: COVER, ATTRIBUTION, QUICK START & FULL NAVIGATION MAP
    // -------------------------------------------------------------------------
    private fun buildPage1CoverAndNavigationMap(doc: SimplePdfDocument, heroImg: PdfImageRef?) {
        val p = doc.newPage()

        // Deep Ocean Navy Hero Header Block
        p.fillRect(0f, 0f, p.width, 266f, Rgb.NAVY)
        p.fillRect(0f, 262f, p.width, 5f, Rgb.CYAN)

        if (heroImg != null) {
            p.drawImageBox(heroImg, x = 36f, y = 22f, maxW = 523f, maxH = 112f, borderColor = Rgb.CYAN)
        }

        val titleY = if (heroImg != null) 158f else 64f
        p.drawText("TELEPULSE", x = 36f, y = titleY, font = PdfFont.BOLD, size = 28f, color = Rgb.WHITE)
        p.drawText(
            "Complete Office User Manual & Illustrated Diagrams Guide",
            x = 36f,
            y = titleY + 23f,
            font = PdfFont.BOLD,
            size = 13f,
            color = Rgb.LIGHT_CYAN
        )
        p.drawText(
            "Recurring Telegram Schedules, Interactive Buttons, Multi-Target Broadcasts, Reports, Polls & PC Web Panel",
            x = 36f,
            y = titleY + 41f,
            font = PdfFont.REGULAR,
            size = 9.2f,
            color = Rgb.SLATE_200
        )

        // Prominent Author Attribution Pill inside Cover Banner
        p.fillRect(36f, titleY + 54f, 278f, 24f, Rgb.EMERALD)
        p.drawText(
            AUTHOR_CREDIT,
            x = 48f,
            y = titleY + 69.5f,
            font = PdfFont.BOLD,
            size = 10.5f,
            color = Rgb.WHITE
        )

        var y = 288f
        y = p.drawSectionHeading("Welcome to TelePulse", y)
        y = p.drawParagraph(
            "TelePulse turns your Android phone into a dependable office Telegram automation hub backed by Android WorkManager and the official Telegram Bot API. Schedule reminders, collect team reports with automatic missing-member nudges, attach clickable Acknowledge/Done buttons, broadcast to multiple groups and users at once, run attendance polls, and manage everything comfortably from a PC browser.",
            y = y
        )

        y += 4f
        y = p.drawCalloutBox(
            title = "5-Minute Quick Start Checklist",
            bullets = listOf(
                "Step 1 (Setup Tab): Create a Telegram bot via @BotFather, paste your Bot Token, tap 'Detect Recent Chats' to pick your default Group/User ID, and tap 'Test Connection'.",
                "Step 2 (Library Tab): Save your office Groups, Forum Topics, Individual User IDs, reusable Message Templates, and Company Holidays.",
                "Step 3 (Schedules / Broadcast): Tap '+ New Schedule' for recurring jobs (with optional inline buttons & extra targets) or tap 'Broadcast' for a one-time multi-target announcement.",
                "Step 4 (Reports & PC Web): Add team members to the Roster to unlock auto-nudges, track button clicks under Reports -> Acks, or open 'PC Web' to manage everything from a desktop browser."
            ),
            y = y,
            accent = Rgb.EMERALD,
            bg = Rgb.EMERALD_TINT
        )

        y += 4f
        y = p.drawSectionHeading("Complete App Navigation Map (5 Tabs + 2 Consoles)", y)
        y = p.drawTable(
            headers = listOf("Screen / Tab", "Included Options & Features", "Best Used For"),
            colWidths = listOf(96f, 244f, 183f),
            rows = listOf(
                listOf("Schedules Tab", "Master Pause/Resume switch, Dispatch Status card, Quick Broadcast banner, Saved Templates strip, Recurring Jobs.", "Monitoring next runs, toggling jobs, snoozing (Skip Next), or firing Send Now."),
                listOf("Reports Tab", "4-part Operations Hub: Reports (Replies & Nudges), Polls (sendPoll votes), Acks (button clicks), and Team Roster.", "Syncing replies/polls/clicks, nudging missing staff, sending Manager Digests & CSV."),
                listOf("Library Tab", "Recipients Directory (Groups, Topics, Individual IDs), Message Templates, and Company Holidays.", "Organizing departments, reusable templates, and holiday auto-skip dates."),
                listOf("Logs Tab", "Full local Room delivery telemetry with timestamps, Chat IDs, Telegram message IDs, and CSV export.", "Auditing sent messages, checking skipped holidays, or diagnosing errors."),
                listOf("Setup Tab", "Bot Token & Chat ID pairing, Verify Bot, Test Connection, Detect Chats, JSON/CSV Backup, Delivery Alerts, PDF Manual.", "Initial bot setup, device backups, notifications, and exporting this guide."),
                listOf("Broadcast / PC Web", "Full-screen Multi-Target Broadcast console (with delivery checklist) & PIN-protected LAN PC Web Panel + QR Code.", "Sending instant multi-group announcements and configuring from a PC browser.")
            ),
            y = y
        )

        p.drawFooter(pageNum = 1, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 2: CHAPTER 1 -- TELEGRAM BOT SETUP & CHAT IDS
    // -------------------------------------------------------------------------
    private fun buildPage2BotSetupAndChatIds(doc: SimplePdfDocument, botSetupImg: PdfImageRef?) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 1: Telegram Bot Setup & Chat IDs", "Setup Tab")

        if (botSetupImg != null) {
            p.drawImageBox(botSetupImg, x = 36f, y = y, maxW = 523f, maxH = 152f, borderColor = Rgb.SLATE_300)
            y += 160f
            p.drawText(
                "Figure 1: Three-step Telegram bot pairing -- create token in @BotFather, add bot to group/DM, and verify delivery.",
                x = 36f,
                y = y,
                font = PdfFont.REGULAR,
                size = 8.5f,
                color = Rgb.SLATE_600
            )
            y += 16f
        }

        y = p.drawSectionHeading("Step-by-Step: Pair Your Official Telegram Bot", y)
        y = p.drawNumberedStep(
            1,
            "Create a Bot in @BotFather",
            "Open Telegram, search @BotFather (verified blue checkmark), and send /newbot. Enter a display name (e.g., 'ZERONE Office Bot') and a username ending in 'bot'. Copy the HTTP API token (format: 123456789:ABCdefGHIjklMNOpqrsTUVwxyz).",
            y
        )
        y = p.drawNumberedStep(
            2,
            "Add Bot to Groups & Set Group Privacy",
            "Add your bot to each office group. To enable Auto-Pin, Auto-Delete, and Report Reply Collection, promote the bot to Group Admin (or open @BotFather -> /setprivacy -> Disable). For private Individual DMs and Nudges, ask each teammate to open your bot and tap Start (/start) once.",
            y
        )
        y = p.drawNumberedStep(
            3,
            "Verify, Detect Chats & Test Connection",
            "In TelePulse -> Setup tab, paste your Bot Token (extra spaces/newlines are trimmed automatically). Tap 'Detect Recent Chats' after sending one message in your group or bot DM to auto-fill Chat IDs or save them to Library. Tap 'Verify Bot' (calls getMe) and 'Test Connection' (sends a live message) to confirm end-to-end delivery.",
            y
        )

        y += 2f
        y = p.drawSectionHeading("Telegram Target ID Formats & Setup Options", y)
        y = p.drawTable(
            headers = listOf("Recipient / Option", "Format / Example", "Behavior in TelePulse"),
            colWidths = listOf(122f, 134f, 267f),
            rows = listOf(
                listOf("Office Supergroup", "-1001982345678", "Negative ID starting with -100. Supports Polls, Inline Buttons, Auto-Pin, Auto-Delete, and Forum Topics."),
                listOf("Forum Topic Thread", "Chat: -100198... | Topic: 42", "Optional message_thread_id routes announcements directly into one specific topic channel (e.g., #Engineering)."),
                listOf("Individual User ID", "548291034", "Positive digits only. Sends private Direct Messages (DM). Required for Team Roster missing-submission nudges."),
                listOf("Public Channel/Group", "@office_updates", "Starts with @. Bot must be added as an administrator with Post Messages right."),
                listOf("Delivery Notifications", "Toggle Switch (Setup)", "Shows a local Android notification whenever WorkManager dispatches a scheduled reminder in the background."),
                listOf("Wipe Credentials", "Clear Button (Setup)", "Permanently deletes stored Bot Token and Default Chat ID from private on-device DataStore.")
            ),
            y = y
        )

        y += 4f
        y = p.drawCalloutBox(
            title = "Security & Token Privacy",
            bullets = listOf(
                "Bot Tokens are stored privately on-device in Android DataStore, are never exported in JSON backups, and are never returned to the PC Web Panel browser."
            ),
            y = y,
            accent = Rgb.AMBER,
            bg = Rgb.AMBER_TINT
        )

        p.drawFooter(pageNum = 2, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 3: CHAPTER 2 -- RECURRING SCHEDULES, HOLIDAYS & HOME WIDGET
    // -------------------------------------------------------------------------
    private fun buildPage3SchedulesCalendarAndWidget(doc: SimplePdfDocument, widgetImg: PdfImageRef?) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 2: Recurring Schedules, Holidays & Widget", "Schedules Tab")

        if (widgetImg != null) {
            p.drawImageBox(widgetImg, x = 36f, y = y, maxW = 523f, maxH = 148f, borderColor = Rgb.SLATE_300)
            y += 156f
            p.drawText(
                "Figure 2: Weekday & company holiday calendar filtering paired with the one-tap Android Home Screen Widget.",
                x = 36f,
                y = y,
                font = PdfFont.REGULAR,
                size = 8.5f,
                color = Rgb.SLATE_600
            )
            y += 16f
        }

        y = p.drawSectionHeading("All Schedule Editor Options Explained", y)
        y = p.drawBulletList(
            listOf(
                "Automation Mode: Select Reminder (text + optional inline buttons), Report (reply collector + cutoff auto-nudge + manager digest), or Poll (native Telegram check-in poll).",
                "Load / Save Templates: Pick any saved template chip at the top to pre-fill the message, or tap 'Save Template' inside the editor to reuse your message later.",
                "Primary & Multi-Target Recipients: Pick a saved Group/Topic/Individual or type a custom Chat ID, then optionally select extra groups/users under 'Also Broadcast To (Multi-Target)'.",
                "Recurring Interval (WorkManager): Choose quick chips (15 min, 30 min, 1 hr, 2 hrs, 6 hrs, Daily, Weekly) or type a custom interval. Android WorkManager enforces a 15-minute minimum.",
                "Active Days & Clock Anchor: Toggle circular weekday pills (M T W T F S S) or presets (Mon-Fri, M/W/F, Every Day) and set your 24-hour clock anchor. Holidays saved in Library are skipped automatically.",
                "Dynamic Placeholders: Tap {{date}}, {{time}}, or {{day}} chips to inject live dates/times at dispatch (e.g., 'Standup ({{day}}, {{date}}) at {{time}}').",
                "Parse Mode & Chat Hygiene: Choose Plain Text, HTML, or MarkdownV2. Toggle 'Auto-Pin Latest Announcement', 'Auto-Delete Previous Reminder', and 'Send Silently' (no sound)."
            ),
            y = y
        )

        y += 2f
        y = p.drawCalloutBox(
            title = "Dashboard Controls & Home Screen Widget",
            bullets = listOf(
                "Master Pause / Resume Switch: Flip 'Background Scheduler' OFF on the Schedules screen to pause every WorkManager job cleanly without losing settings.",
                "Per-Card Quick Actions: Toggle individual schedules ON/OFF, tap 'Send Now' for immediate background dispatch, tap 'Skip Next' to snooze one upcoming run, or Edit/Delete.",
                "Home Screen Widget: Long-press your Android home screen -> Widgets -> TelePulse. Displays your next scheduled reminder plus one-tap 'Skip Next' and 'Send Now' buttons."
            ),
            y = y,
            accent = Rgb.CYAN,
            bg = Rgb.CYAN_TINT
        )

        p.drawFooter(pageNum = 3, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 4: CHAPTER 3 -- INTERACTIVE ACKNOWLEDGE / "DONE" BUTTONS
    // -------------------------------------------------------------------------
    private fun buildPage4InteractiveAckButtons(doc: SimplePdfDocument) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 3: Interactive Acknowledge / Done Buttons", "Reports > Acks")

        // Vector Diagram: Figure 3
        y = drawInteractiveButtonsDiagram(p, y)
        p.drawText(
            "Figure 3: End-to-end flow for clickable Telegram inline buttons -- attach buttons, capture callback_query clicks, and audit in Acks.",
            x = 36f,
            y = y + 4f,
            font = PdfFont.REGULAR,
            size = 8.5f,
            color = Rgb.SLATE_600
        )
        y += 20f

        y = p.drawSectionHeading("Attaching Clickable Buttons to Reminders & Broadcasts", y)
        y = p.drawNumberedStep(
            1,
            "Select Preset or Custom Button Labels (Up to 6 Buttons)",
            "Inside Schedule Editor (Reminder or Report mode), Broadcast Screen, or the PC Web Panel, tap preset chips ('Mark Done', 'Acknowledged', 'Need 15m', 'In Progress', 'Need Help') or type any custom label (up to 44 characters, e.g., 'Reviewed' or 'Escalate') and tap '+'. Tap any selected chip's 'X' to remove it.",
            y
        )
        y = p.drawNumberedStep(
            2,
            "Telegram Renders Native Inline Keyboard Buttons",
            "When TelePulse sends the message, it attaches a Telegram reply_markup inline_keyboard (arranged cleanly in rows of 2 buttons). Each button carries a compact callback payload linking the click back to the schedule and button label.",
            y
        )
        y = p.drawNumberedStep(
            3,
            "Sync Clicks & Track Exactly Who Tapped Each Button",
            "Open Reports -> Acks tab (or click 'Sync Replies, Polls & Clicks' in the PC Web Console) and tap 'Sync Clicks'. TelePulse fetches callback_query updates, immediately answers Telegram with a 'Recorded: <Button>' confirmation toast to clear the user's loading spinner, and saves each person's Name, @username, Button Clicked, Reminder Title, Chat ID, and Timestamp.",
            y
        )

        y += 4f
        y = p.drawSectionHeading("Tracking & Managing Acknowledgements (Reports -> Acks)", y)
        y = p.drawBulletList(
            listOf(
                "Live Summary Counters: Emerald counter pills at the top of Reports -> Acks automatically tally clicks per button label (e.g., 'Mark Done: 8', 'Need 15m: 2').",
                "Roster Name Resolution: If the teammate is saved in your Team Roster, TelePulse automatically labels their click with their full Roster display name alongside their Telegram @username.",
                "Deduplicated Storage: Repeated syncs never double-count the same Telegram callback click ID. Tap 'Clear' anytime to start fresh for a new day or sprint."
            ),
            y = y
        )

        y += 4f
        y = p.drawCalloutBox(
            title = "Worked Example: Server Backup / Compliance Check-In",
            bullets = listOf(
                "Schedule: 'Daily Backup Verification' at 10:00 AM Mon-Fri -> Operations Group.",
                "Attached Buttons: 'Mark Done', 'Need 15m', 'Need Help'.",
                "Result: Engineers tap 'Mark Done' right inside Telegram without cluttering the chat with extra replies. Managers open Reports -> Acks (or PC Web Panel) and immediately see who confirmed and at what exact time."
            ),
            y = y,
            accent = Rgb.EMERALD,
            bg = Rgb.EMERALD_TINT
        )

        p.drawFooter(pageNum = 4, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 5: CHAPTER 4 -- MULTI-GROUP & MULTI-USER BROADCASTS
    // -------------------------------------------------------------------------
    private fun buildPage5MultiTargetBroadcasts(doc: SimplePdfDocument) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 4: Multi-Group & Multi-User Broadcasts", "Broadcast")

        // Vector Diagram: Figure 4
        y = drawBroadcastFanOutDiagram(p, y)
        p.drawText(
            "Figure 4: Multi-target fan-out sends one announcement to selected groups, topics, and users with a per-recipient delivery checklist.",
            x = 36f,
            y = y + 4f,
            font = PdfFont.REGULAR,
            size = 8.5f,
            color = Rgb.SLATE_600
        )
        y += 20f

        y = p.drawSectionHeading("Two Ways to Send Multi-Target Announcements", y)
        y = p.drawTable(
            headers = listOf("Broadcast Mode", "Where to Find It", "How It Works"),
            colWidths = listOf(115f, 130f, 278f),
            rows = listOf(
                listOf(
                    "One-Time Broadcast\n(With Checklist)",
                    "Schedules tab -> 'Broadcast' card\nOR PC Web Panel -> 'Broadcast' tab",
                    "Pick any combination of saved Groups, Forum Topics, Individual User IDs, and comma-separated custom Chat IDs. Attach optional inline buttons, Silent/Auto-Pin toggles, and click Send to view a live per-recipient Sent/Failed checklist."
                ),
                listOf(
                    "Scheduled Recurring\nMulti-Target Fan-Out",
                    "Schedule Editor -> 'Also Broadcast To'\nOR PC Web Panel -> Schedules tab",
                    "Keep one primary target and tap extra recipient chips under 'Also Broadcast To'. Every time WorkManager runs the schedule, TelePulse fans out to all selected targets (automatically deduplicating duplicate Chat/Topic pairs)."
                )
            ),
            y = y
        )

        y += 6f
        y = p.drawSectionHeading("One-Time Broadcast Screen Options", y)
        y = p.drawBulletList(
            listOf(
                "Quick Filter Chips: Tap 'All', 'Groups Only', 'Individuals Only', or 'Clear' to select target cohorts in one tap.",
                "Recipient Checkboxes & Custom IDs: Toggle individual saved groups/users and optionally enter extra comma-separated Chat IDs or User IDs (e.g., '-1001234567890, 548291034').",
                "Template Quick-Fill & Placeholders: Tap any saved template chip to populate the broadcast body, and insert {{date}}, {{time}}, or {{day}} dynamically.",
                "Interactive Buttons & Delivery Options: Attach up to 6 Acknowledge/Done buttons, toggle 'Send Silently' for quiet notices, or enable 'Auto-Pin in Group Chats' (automatically skipped for individual DMs).",
                "Live Per-Recipient Delivery Checklist: Immediately after sending, TelePulse displays a status card listing every recipient with a green check + Telegram message ID (#msg) or a red error explanation (e.g., 403 user hasn't started bot), and records every recipient in Delivery Logs."
            ),
            y = y
        )

        y += 4f
        y = p.drawCalloutBox(
            title = "Pro Tip: Preventing Duplicate Deliveries",
            bullets = listOf(
                "TelePulse automatically deduplicates recipients by Chat ID + Forum Topic ID before sending, so even if a group is selected both as a saved recipient and typed as a custom ID, it only receives the announcement once."
            ),
            y = y,
            accent = Rgb.CYAN,
            bg = Rgb.CYAN_TINT
        )

        p.drawFooter(pageNum = 5, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 6: CHAPTER 5 -- REPORT COLLECTOR, TEAM ROSTER & FOLLOW-UP NUDGES
    // -------------------------------------------------------------------------
    private fun buildPage6ReportCollectorAndNudges(doc: SimplePdfDocument, workflowImg: PdfImageRef?) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 5: Report Collector, Roster & Auto-Nudges", "Reports Tab")

        if (workflowImg != null) {
            p.drawImageBox(workflowImg, x = 36f, y = y, maxW = 523f, maxH = 148f, borderColor = Rgb.SLATE_300)
            y += 156f
            p.drawText(
                "Figure 5: Automated report collection loop -- prompt group, gather replies, privately nudge missing roster members, and send digest.",
                x = 36f,
                y = y,
                font = PdfFont.REGULAR,
                size = 8.5f,
                color = Rgb.SLATE_600
            )
            y += 16f
        }

        y = p.drawSectionHeading("End-to-End Report Collection Workflow", y)
        y = p.drawNumberedStep(
            1,
            "Maintain Your Team Roster (Reports -> Roster)",
            "Add teammates with Display Name, numeric Individual Telegram User ID, optional @username, and Department. Already saved individuals in Library? Tap 'From Directory' to import them in one tap. Use the Active switch on each member to temporarily exclude staff who are on vacation.",
            y
        )
        y = p.drawNumberedStep(
            2,
            "Configure a Report Collector Schedule",
            "Tap 'New Collector' in Reports (or '+ New Schedule' -> Mode: Report). Enable 'Auto-Nudge Missing Team Members', pick a Cutoff Delay (30 min, 1 hr, 2 hrs, or 3 hrs), customize the Private Follow-Up Nudge message (supports {{name}} & {{schedule}}), and optionally set an Auto-Send Manager Summary Chat ID.",
            y
        )
        y = p.drawNumberedStep(
            3,
            "Cutoff Sync, Missing-Member Nudges & Manager Digest",
            "When the cutoff timer expires (or whenever you tap 'Sync Replies'), TelePulse collects all team replies via getUpdates, updates the visual Submission Tracker progress bar (e.g., 4/5 in), privately DMs only pending Roster members, and compiles a single Manager Digest summary.",
            y
        )

        y += 4f
        y = p.drawCalloutBox(
            title = "On-Demand Controls in Reports -> Reports",
            bullets = listOf(
                "Sync Replies: Immediately pulls new Telegram replies, poll votes, and button acknowledgements.",
                "Manager Digest: Opens a quick dialog to compile recent replies + pending member names and send one formatted summary to any manager Chat ID.",
                "Nudge Missing Member(s) Privately: Sends personalized private Telegram DMs only to active Roster members who have not yet submitted.",
                "Export CSV / Clear: Save all collected team reports as a spreadsheet (.csv) with formula-injection protection, or clear old cycles."
            ),
            y = y,
            accent = Rgb.EMERALD,
            bg = Rgb.EMERALD_TINT
        )

        p.drawFooter(pageNum = 6, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 7: CHAPTER 6 -- ATTENDANCE & CHECK-IN POLLS (sendPoll)
    // -------------------------------------------------------------------------
    private fun buildPage7AttendanceCheckInPolls(doc: SimplePdfDocument) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 6: Attendance & Check-In Polls (sendPoll)", "Reports > Polls")

        // Vector Diagram: Figure 6
        y = drawPollLifecycleDiagram(p, y)
        p.drawText(
            "Figure 6: Native Telegram sendPoll workflow -- schedule from presets or custom options and sync live vote counts into progress bars.",
            x = 36f,
            y = y + 4f,
            font = PdfFont.REGULAR,
            size = 8.5f,
            color = Rgb.SLATE_600
        )
        y += 20f

        y = p.drawSectionHeading("Scheduling & Tracking Native Telegram Polls", y)
        y = p.drawBulletList(
            listOf(
                "Quick Office Presets: Open Reports -> Polls and tap any preset card (Morning Attendance Check-In, Office Lunch Headcount, or Standup Readiness) to open a pre-filled Poll schedule.",
                "Custom Question & 2-10 Options: Switch Schedule Editor Mode to 'Poll', write your question (with {{date}}, {{day}}, {{time}}), and add between 2 and 10 answer options.",
                "Voting Settings: Keep 'Anonymous Voting' OFF for named office attendance roll calls, or turn it ON for anonymous team feedback. Toggle 'Allow Multiple Answers' if teammates can pick more than one option.",
                "Live Vote Breakdown: Tap 'Sync Poll Votes' (or sync in the PC Web Panel) to update total voter counts and visual percentage bars for every option. Tap the trash icon to archive old polls."
            ),
            y = y
        )

        y += 4f
        y = p.drawSectionHeading("Ready-to-Use Office Check-In Poll Examples", y)
        y = p.drawTable(
            headers = listOf("Office Use Case", "Schedule", "Question & Options"),
            colWidths = listOf(122f, 96f, 305f),
            rows = listOf(
                listOf("Morning Attendance", "Daily 09:00\nMon-Fri", "Q: Good morning! Where are you working from today ({{date}})?\nOptions: In Office | Work From Home | On Leave | Half Day"),
                listOf("Office Lunch Headcount", "Daily 11:00\nMon-Fri", "Q: Team lunch headcount for {{day}} ({{date}}) -- who's joining?\nOptions: Joining Team Lunch | Bringing Own Lunch | Out of Office"),
                listOf("Standup Readiness", "Daily 09:15\nMon-Fri", "Q: Daily Standup status check ({{time}}):\nOptions: On Track | Need Help / Blocked | Async Update Only"),
                listOf("Friday Sprint Pulse", "Weekly Fri\n15:30", "Q: How was your sprint week ({{date}})?\nOptions: Smooth Sailing | Busy But Good | Need Support Next Week")
            ),
            y = y
        )

        y += 6f
        y = p.drawCalloutBox(
            title = "Poll Best Practices",
            bullets = listOf(
                "Pair a daily Attendance Poll with 'Auto-Delete Previous Reminder' so yesterday's poll is automatically removed when today's new poll arrives.",
                "Because Telegram delivers poll count updates via getUpdates, avoid running another webhook or bot script on the same Bot Token simultaneously."
            ),
            y = y,
            accent = Rgb.CYAN,
            bg = Rgb.CYAN_TINT
        )

        p.drawFooter(pageNum = 7, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 8: CHAPTER 7 -- PC WEB PANEL & QR QUICK-CONNECT
    // -------------------------------------------------------------------------
    private fun buildPage8PcWebPanelAndQrConnect(doc: SimplePdfDocument) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 7: PC Web Panel & QR Quick-Connect", "PC Web Panel")

        // Vector Diagram: Figure 7
        y = drawPcWebPanelArchitectureDiagram(p, y)
        p.drawText(
            "Figure 7: Local LAN PC Web Panel architecture -- connect via Wi-Fi URL, scannable QR Code, or USB port forwarding with 6-digit PIN.",
            x = 36f,
            y = y + 4f,
            font = PdfFont.REGULAR,
            size = 8.5f,
            color = Rgb.SLATE_600
        )
        y += 20f

        y = p.drawSectionHeading("Connecting Your PC Browser in 3 Steps", y)
        y = p.drawNumberedStep(
            1,
            "Start the Embedded Server on Android",
            "Tap the 'PC Web' pill on the Schedules hero banner (or open Setup -> 'Open PC Web Panel') and tap 'Start PC Web Panel'. TelePulse starts a local HTTP server (default port 8765) and generates a fresh 6-digit Access PIN.",
            y
        )
        y = p.drawNumberedStep(
            2,
            "Open the URL or Scan the Quick-Connect QR Code",
            "Type the shown http://<phone-ip>:8765 address into Chrome, Edge, or Firefox on a PC on the same Wi-Fi, OR scan the built-in Quick-Connect QR Code from a tablet/second device. On restricted corporate Wi-Fi, connect via USB and run: adb forward tcp:8765 tcp:8765 then open http://localhost:8765.",
            y
        )
        y = p.drawNumberedStep(
            3,
            "Unlock With the 6-Digit PIN & Manage Everything",
            "Enter the 6-digit PIN shown on your phone. All changes sync immediately with Room, Android WorkManager, and your Home Screen Widget. Tap 'Rotate PIN' or 'Disconnect All PCs' on your phone anytime to revoke browser sessions instantly.",
            y
        )

        y += 2f
        y = p.drawSectionHeading("All 6 Desktop Console Tabs", y)
        y = p.drawTable(
            headers = listOf("Desktop Tab", "Available PC Controls"),
            colWidths = listOf(148f, 375f),
            rows = listOf(
                listOf("1. Schedules", "Create, edit, pause/enable, delete, and Send Now for schedules -- including Interactive Action Buttons & Multi-Target extra recipients."),
                listOf("2. Broadcast", "Select multiple groups/users (All/Groups/Users), add custom Chat IDs, pick templates & inline buttons, send, and view the live Checklist table."),
                listOf("3. Reports, Polls & Acks", "One-click Sync Replies/Polls/Clicks, Nudge Missing Members, Send Manager Summary, audit Button Acknowledgements table, view Poll vote bars, and manage Team Roster."),
                listOf("4. Groups, IDs & Templates", "Add/remove saved Groups, Forum Topics, Individual User IDs, Message Templates, and Company Holidays."),
                listOf("5. Bot Setup & Test", "Update Default Chat ID or Bot Token (stored token is never sent back to browser), Verify Bot, and Send Test Message."),
                listOf("6. Delivery Logs & Manual", "Review recent delivery telemetry table and click 'User Manual (PDF)' in the top bar to download this complete guide directly onto your PC.")
            ),
            y = y
        )

        p.drawFooter(pageNum = 8, totalPages = TOTAL_PAGES)
    }

    // -------------------------------------------------------------------------
    // PAGE 9: CHAPTER 8 -- LIBRARY, BACKUP, LOGS, TROUBLESHOOTING & CREDITS
    // -------------------------------------------------------------------------
    private fun buildPage9LibraryBackupTroubleshootingAndCredits(doc: SimplePdfDocument) {
        val p = doc.newPage()
        var y = p.drawPageHeader("Chapter 8: Library, Backup, Logs & Troubleshooting", "Library / Logs")

        y = p.drawSectionHeading("Workspace Library, Backup & Delivery Telemetry", y)
        y = p.drawBulletList(
            listOf(
                "Recipients Directory (Library -> Groups & IDs): Store named Groups, Forum Topics (#thread), and Individual Teammates for one-tap selection across Schedules and Broadcasts.",
                "Message Templates & Holidays (Library): Maintain reusable office message templates and a Company Holidays calendar so automated schedules never disturb staff on holidays.",
                "Shareable JSON Backup (Setup -> Backup & Export): Export schedules, recipients, templates, and holidays as a .json file (up to 2 MB on import). Your private Bot Token is strictly excluded.",
                "CSV Spreadsheets & Delivery Logs (Logs / Reports / Setup): Inspect full dispatch telemetry (timestamps, Telegram message IDs, Sent/Failed/Skipped statuses) and export logs or reports to Excel/Sheets-safe CSV files."
            ),
            y = y
        )

        y += 4f
        y = p.drawSectionHeading("Complete Troubleshooting Reference", y)
        y = p.drawTable(
            headers = listOf("Symptom or Error", "Likely Cause", "How to Fix It"),
            colWidths = listOf(138f, 148f, 237f),
            rows = listOf(
                listOf("400: chat not found", "Wrong Chat ID, bot not in group, or user hasn't started bot.", "Add bot to group (or ask user to tap /start), send a message, and use 'Detect Recent Chats'."),
                listOf("401: Unauthorized", "Bot Token typo or revoked token in @BotFather.", "Copy exact token from @BotFather, paste in Setup (spaces auto-trimmed), and tap 'Verify Bot'."),
                listOf("Group replies missing", "Telegram Group Privacy Mode is still ON.", "In @BotFather run /setprivacy -> select bot -> Disable (or make bot Group Admin), then Sync."),
                listOf("Button clicks not showing", "Updates not polled yet or another webhook active.", "Tap 'Sync Clicks' under Reports -> Acks (or PC Web Panel) and ensure no external webhook uses the same bot token."),
                listOf("Auto-Pin / Delete fails", "Bot lacks Group Admin rights.", "In Telegram Group Settings -> Administrators, grant 'Pin Messages' and 'Delete Messages'."),
                listOf("403 Forbidden on DM/Nudge", "User never messaged the bot or blocked it.", "Ask the teammate to open your bot in Telegram and tap Start (/start) once."),
                listOf("PC browser can't reach URL", "Different Wi-Fi subnets or AP client isolation.", "Put PC & phone on the same Wi-Fi, or connect via USB and run 'adb forward tcp:8765 tcp:8765' -> http://localhost:8765."),
                listOf("Schedule runs slightly late", "Android Doze / Battery Optimization.", "Open Android Settings -> Apps -> TelePulse -> Battery -> set to 'Unrestricted'.")
            ),
            y = y
        )

        y += 10f
        // Prominent Attribution & Credits Banner at the end of the manual
        val bannerH = 66f
        p.fillRect(36f, y, p.width - 72f, bannerH, Rgb.NAVY)
        p.fillRect(36f, y, 6f, bannerH, Rgb.EMERALD)
        p.drawText(
            "TELEPULSE -- COMPLETE OFFICE TELEGRAM AUTOMATION SUITE",
            x = 54f,
            y = y + 20f,
            font = PdfFont.BOLD,
            size = 10.5f,
            color = Rgb.LIGHT_CYAN
        )
        p.drawText(
            AUTHOR_CREDIT,
            x = 54f,
            y = y + 39f,
            font = PdfFont.BOLD,
            size = 13f,
            color = Rgb.WHITE
        )
        p.drawText(
            "Export a fresh copy of this manual anytime from Setup -> Complete User Manual (PDF) or the PC Web Console.",
            x = 54f,
            y = y + 55f,
            font = PdfFont.REGULAR,
            size = 8.5f,
            color = Rgb.SLATE_200
        )

        p.drawFooter(pageNum = 9, totalPages = TOTAL_PAGES)
    }

    // =========================================================================
    // NATIVE PDF VECTOR DIAGRAMS (SHARP AT ANY ZOOM LEVEL)
    // =========================================================================

    private fun drawInteractiveButtonsDiagram(p: PdfPageCanvas, topY: Float): Float {
        val x = 36f
        val w = 523f
        val h = 136f
        p.fillRect(x, topY, w, h, Rgb.SLATE_100)
        p.strokeRect(x, topY, w, h, Rgb.SLATE_300, 0.9f)

        p.drawText(
            "INTERACTIVE INLINE BUTTONS & ACKNOWLEDGEMENT PIPELINE",
            x = x + 12f,
            y = topY + 16f,
            font = PdfFont.BOLD,
            size = 8.8f,
            color = Rgb.NAVY
        )

        val boxY = topY + 28f
        val boxH = 92f
        val boxW = 112f
        val gap = 16f

        // Node 1
        val x1 = x + 12f
        p.drawDiagramNode(
            x = x1, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.NAVY, headerTitle = "1. ATTACH",
            lines = listOf("Schedule or", "Broadcast adds", "up to 6 buttons:", "[Mark Done]", "[Need 15m]")
        )
        p.drawRightArrow(x1 + boxW + 2f, boxY + boxH / 2f, x1 + boxW + gap - 2f, Rgb.CYAN)

        // Node 2
        val x2 = x1 + boxW + gap
        p.drawDiagramNode(
            x = x2, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.CYAN, headerTitle = "2. TELEGRAM",
            lines = listOf("Message sent", "with clickable", "inline_keyboard.", "Teammates tap", "in 1 click.")
        )
        p.drawRightArrow(x2 + boxW + 2f, boxY + boxH / 2f, x2 + boxW + gap - 2f, Rgb.CYAN)

        // Node 3
        val x3 = x2 + boxW + gap
        p.drawDiagramNode(
            x = x3, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.AMBER, headerTitle = "3. SYNC CLICKS",
            lines = listOf("getUpdates reads", "callback_query &", "sends toast:", "'Recorded:", "Mark Done'")
        )
        p.drawRightArrow(x3 + boxW + 2f, boxY + boxH / 2f, x3 + boxW + gap - 2f, Rgb.EMERALD)

        // Node 4
        val x4 = x3 + boxW + gap
        p.drawDiagramNode(
            x = x4, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.EMERALD, headerTitle = "4. ACKS AUDIT",
            lines = listOf("Saved in Room.", "View totals &", "who clicked in", "Reports -> Acks", "& PC Web Panel.")
        )

        return topY + h + 8f
    }

    private fun drawBroadcastFanOutDiagram(p: PdfPageCanvas, topY: Float): Float {
        val x = 36f
        val w = 523f
        val h = 152f
        p.fillRect(x, topY, w, h, Rgb.SLATE_100)
        p.strokeRect(x, topY, w, h, Rgb.SLATE_300, 0.9f)

        p.drawText(
            "MULTI-GROUP & MULTI-USER BROADCAST FAN-OUT ARCHITECTURE",
            x = x + 12f,
            y = topY + 16f,
            font = PdfFont.BOLD,
            size = 8.8f,
            color = Rgb.NAVY
        )

        // Left Composer Box
        val compX = x + 12f
        val compY = topY + 30f
        val compW = 148f
        val compH = 108f
        p.drawDiagramNode(
            x = compX, y = compY, w = compW, h = compH,
            headerBg = Rgb.NAVY, headerTitle = "BROADCAST COMPOSER",
            lines = listOf("Title + Message", "{{date}} / {{time}}", "Optional Buttons", "Silent / Auto-Pin", "Deduplicates IDs")
        )

        // Middle Recipients Stack (3 rows)
        val midX = compX + compW + 28f
        val midW = 152f
        val rowH = 30f
        val targets = listOf(
            Triple("Engineering Group", "-100198... (Group)", Rgb.CYAN),
            Triple("HR Announcements", "-100204... #Topic 42", Rgb.CYAN),
            Triple("Priya & Ops Lead", "548291034 (User DM)", Rgb.EMERALD)
        )
        targets.forEachIndexed { idx, (name, sub, accent) ->
            val ry = compY + idx * 39f
            p.drawRightArrow(compX + compW + 2f, ry + rowH / 2f, midX - 2f, accent)
            p.fillRect(midX, ry, midW, rowH, Rgb.WHITE)
            p.fillRect(midX, ry, 4f, rowH, accent)
            p.strokeRect(midX, ry, midW, rowH, Rgb.SLATE_300, 0.7f)
            p.drawText(name, x = midX + 9f, y = ry + 12f, font = PdfFont.BOLD, size = 8.3f, color = Rgb.NAVY)
            p.drawText(sub, x = midX + 9f, y = ry + 23.5f, font = PdfFont.MONO, size = 7.4f, color = Rgb.SLATE_600)
            p.drawRightArrow(midX + midW + 2f, ry + rowH / 2f, midX + midW + 24f, Rgb.EMERALD)
        }

        // Right Checklist Box
        val chkX = midX + midW + 26f
        val chkW = 145f
        p.drawDiagramNode(
            x = chkX, y = compY, w = chkW, h = compH,
            headerBg = Rgb.EMERALD, headerTitle = "DELIVERY CHECKLIST",
            lines = listOf("[OK] Eng Group #412", "[OK] HR #42   #413", "[OK] Priya DM #414", "Failed rows show", "exact API reason.")
        )

        return topY + h + 8f
    }

    private fun drawPollLifecycleDiagram(p: PdfPageCanvas, topY: Float): Float {
        val x = 36f
        val w = 523f
        val h = 128f
        p.fillRect(x, topY, w, h, Rgb.SLATE_100)
        p.strokeRect(x, topY, w, h, Rgb.SLATE_300, 0.9f)

        p.drawText(
            "NATIVE TELEGRAM CHECK-IN POLL AUTOMATION FLOW",
            x = x + 12f,
            y = topY + 16f,
            font = PdfFont.BOLD,
            size = 8.8f,
            color = Rgb.NAVY
        )

        val boxY = topY + 28f
        val boxH = 86f
        val boxW = 152f
        val gap = 21f

        val x1 = x + 12f
        p.drawDiagramNode(
            x = x1, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.NAVY, headerTitle = "1. POLL SCHEDULE",
            lines = listOf("Preset or Custom", "2 to 10 Options", "Named or Anonymous", "WorkManager Trigger")
        )
        p.drawRightArrow(x1 + boxW + 3f, boxY + boxH / 2f, x1 + boxW + gap - 3f, Rgb.CYAN)

        val x2 = x1 + boxW + gap
        p.drawDiagramNode(
            x = x2, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.CYAN, headerTitle = "2. TELEGRAM sendPoll",
            lines = listOf("Interactive poll card", "posted to Group/Topic.", "Staff tap option in", "1 second (no typing).")
        )
        p.drawRightArrow(x2 + boxW + 3f, boxY + boxH / 2f, x2 + boxW + gap - 3f, Rgb.EMERALD)

        val x3 = x2 + boxW + gap
        p.drawDiagramNode(
            x = x3, y = boxY, w = boxW, h = boxH,
            headerBg = Rgb.EMERALD, headerTitle = "3. LIVE VOTE BARS",
            lines = listOf("Sync Poll Votes reads", "getUpdates poll counts", "& updates Reports ->", "Polls + PC Web Panel.")
        )

        return topY + h + 8f
    }

    private fun drawPcWebPanelArchitectureDiagram(p: PdfPageCanvas, topY: Float): Float {
        val x = 36f
        val w = 523f
        val h = 156f
        p.fillRect(x, topY, w, h, Rgb.SLATE_100)
        p.strokeRect(x, topY, w, h, Rgb.SLATE_300, 0.9f)

        p.drawText(
            "PC WEB PANEL & QR QUICK-CONNECT ARCHITECTURE (LOCAL LAN / USB)",
            x = x + 12f,
            y = topY + 16f,
            font = PdfFont.BOLD,
            size = 8.8f,
            color = Rgb.NAVY
        )

        val topRowY = topY + 28f
        val boxH = 74f

        // Left: Android Phone
        val x1 = x + 12f
        val w1 = 156f
        p.drawDiagramNode(
            x = x1, y = topRowY, w = w1, h = boxH,
            headerBg = Rgb.NAVY, headerTitle = "ANDROID (TELEPULSE)",
            lines = listOf("LAN Server :8765", "QR Code + 6-Digit PIN", "Room DB + WorkManager")
        )

        // Middle: Transport Pill
        val x2 = x1 + w1 + 14f
        val w2 = 158f
        p.drawRightArrow(x1 + w1 + 1f, topRowY + boxH / 2f, x2 - 2f, Rgb.CYAN)
        p.fillRect(x2, topRowY + 6f, w2, boxH - 12f, Rgb.CYAN_TINT)
        p.strokeRect(x2, topRowY + 6f, w2, boxH - 12f, Rgb.CYAN, 0.9f)
        p.drawText("Same Wi-Fi OR USB adb", x = x2 + 12f, y = topRowY + 24f, font = PdfFont.BOLD, size = 8.5f, color = Rgb.NAVY)
        p.drawText("http://<ip>:8765", x = x2 + 12f, y = topRowY + 38f, font = PdfFont.MONO, size = 8f, color = Rgb.SLATE_700)
        p.drawText("Bearer Token (RAM only)", x = x2 + 12f, y = topRowY + 52f, font = PdfFont.REGULAR, size = 8f, color = Rgb.SLATE_600)

        // Right: PC Browser
        val x3 = x2 + w2 + 14f
        val w3 = 157f
        p.drawRightArrow(x2 + w2 + 1f, topRowY + boxH / 2f, x3 - 2f, Rgb.EMERALD)
        p.drawDiagramNode(
            x = x3, y = topRowY, w = w3, h = boxH,
            headerBg = Rgb.EMERALD, headerTitle = "PC WEB CONSOLE",
            lines = listOf("Chrome / Edge / Firefox", "PIN Lockout Protection", "Zero Bot Token Exposure")
        )

        // Bottom strip: 6 tabs
        val stripY = topRowY + boxH + 12f
        val tabNames = listOf("1. Schedules", "2. Broadcast", "3. Reports/Acks", "4. Library", "5. Bot Setup", "6. Logs/PDF")
        val tabW = 79f
        val tabGap = 5f
        tabNames.forEachIndexed { idx, name ->
            val tx = x + 12f + idx * (tabW + tabGap)
            p.fillRect(tx, stripY, tabW, 24f, Rgb.WHITE)
            p.fillRect(tx, stripY, tabW, 3f, Rgb.CYAN)
            p.strokeRect(tx, stripY, tabW, 24f, Rgb.SLATE_300, 0.6f)
            p.drawText(name, x = tx + 6f, y = stripY + 15.5f, font = PdfFont.BOLD, size = 7.6f, color = Rgb.NAVY)
        }

        return topY + h + 8f
    }

    // =========================================================================
    // LOW-LEVEL PURE-KOTLIN PDF 1.4 WRITER & LAYOUT ENGINE
    // =========================================================================

    private data class Rgb(val r: Float, val g: Float, val b: Float) {
        companion object {
            val NAVY = Rgb(8f / 255f, 39f / 255f, 67f / 255f)
            val CYAN = Rgb(14f / 255f, 165f / 255f, 233f / 255f)
            val LIGHT_CYAN = Rgb(125f / 255f, 211f / 255f, 252f / 255f)
            val CYAN_TINT = Rgb(240f / 255f, 249f / 255f, 255f / 255f)
            val EMERALD = Rgb(16f / 255f, 185f / 255f, 129f / 255f)
            val EMERALD_TINT = Rgb(236f / 255f, 253f / 255f, 245f / 255f)
            val AMBER = Rgb(217f / 255f, 119f / 255f, 6f / 255f)
            val AMBER_TINT = Rgb(255f / 255f, 251f / 255f, 235f / 255f)
            val WHITE = Rgb(1f, 1f, 1f)
            val SLATE_100 = Rgb(241f / 255f, 245f / 255f, 249f / 255f)
            val SLATE_200 = Rgb(226f / 255f, 232f / 255f, 240f / 255f)
            val SLATE_300 = Rgb(203f / 255f, 213f / 255f, 225f / 255f)
            val SLATE_600 = Rgb(71f / 255f, 85f / 255f, 105f / 255f)
            val SLATE_700 = Rgb(51f / 255f, 65f / 255f, 85f / 255f)
            val SLATE_900 = Rgb(15f / 255f, 23f / 255f, 42f / 255f)
        }
    }

    private enum class PdfFont(val pdfName: String, val avgWidthFactor: Float) {
        REGULAR("F1", 0.52f),
        BOLD("F2", 0.56f),
        MONO("F3", 0.60f)
    }

    private data class PdfImageRef(
        val name: String,
        val widthPx: Int,
        val heightPx: Int,
        val colorSpace: String,
        val jpegBytes: ByteArray
    )

    private class SimplePdfDocument(
        val pageWidth: Float,
        val pageHeight: Float
    ) {
        private val pages = mutableListOf<PdfPageCanvas>()
        private val images = mutableListOf<PdfImageRef>()

        fun newPage(): PdfPageCanvas {
            val canvas = PdfPageCanvas(pageWidth, pageHeight)
            pages.add(canvas)
            return canvas
        }

        fun addJpegImage(name: String, jpegBytes: ByteArray): PdfImageRef? {
            val info = parseJpegHeader(jpegBytes) ?: return null
            val ref = PdfImageRef(
                name = name,
                widthPx = info.first,
                heightPx = info.second,
                colorSpace = when (info.third) {
                    1 -> "/DeviceGray"
                    4 -> "/DeviceCMYK"
                    else -> "/DeviceRGB"
                },
                jpegBytes = jpegBytes
            )
            images.add(ref)
            return ref
        }

        private fun parseJpegHeader(data: ByteArray): Triple<Int, Int, Int>? {
            if (data.size < 4) return null
            if ((data[0].toInt() and 0xFF) != 0xFF || (data[1].toInt() and 0xFF) != 0xD8) return null
            var i = 2
            while (i + 3 < data.size) {
                while (i < data.size && (data[i].toInt() and 0xFF) != 0xFF) i++
                while (i < data.size && (data[i].toInt() and 0xFF) == 0xFF) i++
                if (i >= data.size) break
                val marker = data[i].toInt() and 0xFF
                i++
                if (marker == 0xD9 || marker == 0xDA) break
                if (i + 1 >= data.size) break
                val segLen = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
                if (segLen < 2 || i + segLen > data.size) break
                val isSof = (marker in 0xC0..0xC3) || (marker in 0xC5..0xC7) ||
                    (marker in 0xC9..0xCB) || (marker in 0xCD..0xCF)
                if (isSof && segLen >= 8) {
                    val height = ((data[i + 3].toInt() and 0xFF) shl 8) or (data[i + 4].toInt() and 0xFF)
                    val width = ((data[i + 5].toInt() and 0xFF) shl 8) or (data[i + 6].toInt() and 0xFF)
                    val components = data[i + 7].toInt() and 0xFF
                    if (width > 0 && height > 0) return Triple(width, height, components)
                }
                i += segLen
            }
            return null
        }

        fun toByteArray(): ByteArray {
            val objects = mutableListOf<ByteArray>()
            fun strBytes(s: String): ByteArray = s.toByteArray(StandardCharsets.ISO_8859_1)

            val firstImageObjId = 6
            val firstPageObjId = firstImageObjId + images.size
            val pageObjIds = pages.indices.map { idx -> firstPageObjId + idx * 2 }

            // 1: Catalog
            objects.add(strBytes("<< /Type /Catalog /Pages 2 0 R >>"))

            // 2: Pages
            val kidsStr = pageObjIds.joinToString(" ") { "$it 0 R" }
            objects.add(strBytes("<< /Type /Pages /Kids [ $kidsStr ] /Count ${pages.size} >>"))

            // 3-5: Standard Type1 Fonts with WinAnsiEncoding
            objects.add(strBytes("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"))
            objects.add(strBytes("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"))
            objects.add(strBytes("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>"))

            // Image XObjects
            val xObjectEntries = StringBuilder()
            images.forEachIndexed { idx, img ->
                val objId = firstImageObjId + idx
                xObjectEntries.append("/${img.name} $objId 0 R ")
                val header = "<< /Type /XObject /Subtype /Image /Width ${img.widthPx} /Height ${img.heightPx} " +
                    "/ColorSpace ${img.colorSpace} /BitsPerComponent 8 /Filter /DCTDecode /Length ${img.jpegBytes.size} >>\nstream\n"
                val footer = "\nendstream"
                val baos = ByteArrayOutputStream(header.length + img.jpegBytes.size + footer.length)
                baos.write(strBytes(header))
                baos.write(img.jpegBytes)
                baos.write(strBytes(footer))
                objects.add(baos.toByteArray())
            }

            val resourcesDict = buildString {
                append("<< /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >>")
                if (images.isNotEmpty()) {
                    append(" /XObject << $xObjectEntries>>")
                }
                append(" >>")
            }

            // Pages + Content Streams
            pages.forEachIndexed { idx, page ->
                val contentObjId = firstPageObjId + idx * 2 + 1
                val pageDict = "<< /Type /Page /Parent 2 0 R /MediaBox [ 0 0 ${fmt(pageWidth)} ${fmt(pageHeight)} ] " +
                    "/Resources $resourcesDict /Contents $contentObjId 0 R >>"
                objects.add(strBytes(pageDict))

                val streamBytes = strBytes(page.buildStream())
                val streamHeader = "<< /Length ${streamBytes.size} >>\nstream\n"
                val streamFooter = "\nendstream"
                val baos = ByteArrayOutputStream(streamHeader.length + streamBytes.size + streamFooter.length)
                baos.write(strBytes(streamHeader))
                baos.write(streamBytes)
                baos.write(strBytes(streamFooter))
                objects.add(baos.toByteArray())
            }

            // Info dictionary object (Author & Title PDF metadata)
            val infoObjId = objects.size + 1
            objects.add(
                strBytes(
                    "<< /Title (TelePulse Complete User Manual) " +
                        "/Author (Thamizh Maran, ZERONE Tech) " +
                        "/Creator (TelePulse - ZERONE Tech) >>"
                )
            )

            // Assemble final PDF file with exact xref offsets
            val out = ByteArrayOutputStream()
            out.write(strBytes("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n"))

            val offsets = IntArray(objects.size + 1)
            objects.forEachIndexed { index, objBody ->
                val objNum = index + 1
                offsets[objNum] = out.size()
                out.write(strBytes("$objNum 0 obj\n"))
                out.write(objBody)
                out.write(strBytes("\nendobj\n"))
            }

            val xrefOffset = out.size()
            out.write(strBytes("xref\n0 ${objects.size + 1}\n"))
            out.write(strBytes("0000000000 65535 f \n"))
            for (objNum in 1..objects.size) {
                val offStr = offsets[objNum].toString().padStart(10, '0')
                out.write(strBytes("$offStr 00000 n \n"))
            }
            out.write(
                strBytes(
                    "trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info $infoObjId 0 R >>\n" +
                        "startxref\n$xrefOffset\n%%EOF\n"
                )
            )
            return out.toByteArray()
        }
    }

    private class PdfPageCanvas(
        val width: Float,
        val height: Float
    ) {
        private val sb = StringBuilder()
        private val marginX = 36f
        private val contentWidth = width - marginX * 2f

        fun buildStream(): String = sb.toString()

        private fun pdfY(topY: Float): Float = height - topY

        fun fillRect(x: Float, topY: Float, w: Float, h: Float, color: Rgb) {
            val bottomPdfY = height - (topY + h)
            sb.append("${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} rg ")
            sb.append("${fmt(x)} ${fmt(bottomPdfY)} ${fmt(w)} ${fmt(h)} re f\n")
        }

        fun strokeRect(x: Float, topY: Float, w: Float, h: Float, color: Rgb, lineWidth: Float = 0.75f) {
            val bottomPdfY = height - (topY + h)
            sb.append("${fmt(lineWidth)} w ")
            sb.append("${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} RG ")
            sb.append("${fmt(x)} ${fmt(bottomPdfY)} ${fmt(w)} ${fmt(h)} re S\n")
        }

        fun drawHorizontalLine(x1: Float, x2: Float, topY: Float, color: Rgb, lineWidth: Float = 0.75f) {
            val py = pdfY(topY)
            sb.append("${fmt(lineWidth)} w ")
            sb.append("${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} RG ")
            sb.append("${fmt(x1)} ${fmt(py)} m ${fmt(x2)} ${fmt(py)} l S\n")
        }

        fun drawRightArrow(x1: Float, topY: Float, x2: Float, color: Rgb) {
            val py = pdfY(topY)
            val head = 4.2f
            sb.append("1.4 w ${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} RG ")
            sb.append("${fmt(x1)} ${fmt(py)} m ${fmt(x2 - head)} ${fmt(py)} l S\n")
            sb.append("${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} rg ")
            sb.append("${fmt(x2)} ${fmt(py)} m ${fmt(x2 - head - 1.5f)} ${fmt(py + 3.2f)} l ${fmt(x2 - head - 1.5f)} ${fmt(py - 3.2f)} l f\n")
        }

        fun drawDiagramNode(
            x: Float,
            y: Float,
            w: Float,
            h: Float,
            headerBg: Rgb,
            headerTitle: String,
            lines: List<String>
        ) {
            val headerH = 20f
            fillRect(x, y, w, h, Rgb.WHITE)
            fillRect(x, y, w, headerH, headerBg)
            strokeRect(x, y, w, h, headerBg, 0.85f)
            drawText(headerTitle, x = x + 7f, y = y + 13.5f, font = PdfFont.BOLD, size = 7.8f, color = Rgb.WHITE)
            var ly = y + headerH + 13f
            lines.forEach { line ->
                drawText(line, x = x + 7f, y = ly, font = PdfFont.REGULAR, size = 8.0f, color = Rgb.SLATE_900)
                ly += 11.5f
            }
        }

        fun drawText(
            text: String,
            x: Float,
            y: Float,
            font: PdfFont = PdfFont.REGULAR,
            size: Float = 10f,
            color: Rgb = Rgb.SLATE_900
        ) {
            val baselinePdfY = pdfY(y)
            sb.append("BT /${font.pdfName} ${fmt(size)} Tf ")
            sb.append("${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} rg ")
            sb.append("1 0 0 1 ${fmt(x)} ${fmt(baselinePdfY)} Tm ")
            sb.append("(${escapePdfText(text)}) Tj ET\n")
        }

        fun drawImageBox(
            img: PdfImageRef,
            x: Float,
            y: Float,
            maxW: Float,
            maxH: Float,
            borderColor: Rgb? = null
        ) {
            val imgAspect = img.widthPx.toFloat() / img.heightPx.toFloat().coerceAtLeast(1f)
            var drawW = maxW
            var drawH = drawW / imgAspect
            if (drawH > maxH) {
                drawH = maxH
                drawW = drawH * imgAspect
            }
            val offsetX = x + (maxW - drawW) / 2f
            val offsetY = y + (maxH - drawH) / 2f
            val bottomPdfY = height - (offsetY + drawH)

            fillRect(x, y, maxW, maxH, Rgb.WHITE)
            sb.append("q ")
            sb.append("${fmt(drawW)} 0 0 ${fmt(drawH)} ${fmt(offsetX)} ${fmt(bottomPdfY)} cm ")
            sb.append("/${img.name} Do Q\n")
            if (borderColor != null) {
                strokeRect(x, y, maxW, maxH, borderColor, 0.9f)
            }
        }

        fun drawPageHeader(title: String, tabBadge: String): Float {
            fillRect(0f, 0f, width, 56f, Rgb.NAVY)
            fillRect(0f, 56f, width, 3.5f, Rgb.CYAN)
            drawText(title, x = marginX, y = 35f, font = PdfFont.BOLD, size = 14f, color = Rgb.WHITE)

            val badgeW = (tabBadge.length * 5.6f + 18f).coerceAtLeast(66f)
            val badgeX = width - marginX - badgeW
            fillRect(badgeX, 19f, badgeW, 20f, Rgb.CYAN)
            drawText(tabBadge, x = badgeX + 9f, y = 32.5f, font = PdfFont.BOLD, size = 8.5f, color = Rgb.WHITE)
            return 74f
        }

        fun drawFooter(pageNum: Int, totalPages: Int) {
            drawHorizontalLine(marginX, width - marginX, height - 38f, Rgb.SLATE_300, 0.6f)
            drawText(
                "TelePulse User Manual  |  $AUTHOR_CREDIT",
                x = marginX,
                y = height - 22f,
                font = PdfFont.REGULAR,
                size = 8.4f,
                color = Rgb.SLATE_600
            )
            val pageStr = "Page $pageNum of $totalPages"
            drawText(
                pageStr,
                x = width - marginX - 58f,
                y = height - 22f,
                font = PdfFont.BOLD,
                size = 8.4f,
                color = Rgb.NAVY
            )
        }

        fun drawSectionHeading(title: String, y: Float): Float {
            fillRect(marginX, y - 11f, 4f, 15f, Rgb.CYAN)
            drawText(title, x = marginX + 10f, y = y + 1f, font = PdfFont.BOLD, size = 12f, color = Rgb.NAVY)
            drawHorizontalLine(marginX, width - marginX, y + 7f, Rgb.SLATE_200, 0.7f)
            return y + 20f
        }

        fun drawParagraph(
            text: String,
            y: Float,
            x: Float = marginX,
            maxW: Float = contentWidth,
            font: PdfFont = PdfFont.REGULAR,
            size: Float = 9.3f,
            lineHeight: Float = 13.0f,
            color: Rgb = Rgb.SLATE_900
        ): Float {
            var curY = y
            wrapText(text, maxW, font, size).forEach { line ->
                drawText(line, x = x, y = curY, font = font, size = size, color = color)
                curY += lineHeight
            }
            return curY + 3f
        }

        fun drawBulletList(items: List<String>, y: Float, size: Float = 9.0f): Float {
            var curY = y
            val lineHeight = 12.6f
            items.forEach { item ->
                val colonIdx = item.indexOf(':')
                fillRect(marginX + 3f, curY - 5.5f, 4.5f, 4.5f, Rgb.CYAN)
                if (colonIdx in 1..44) {
                    val lead = item.substring(0, colonIdx + 1)
                    val rest = item.substring(colonIdx + 1).trimStart()
                    val fullWrapped = wrapText("$lead $rest", contentWidth - 16f, PdfFont.REGULAR, size)
                    fullWrapped.forEachIndexed { idx, line ->
                        if (idx == 0 && line.startsWith(lead)) {
                            drawText(lead, x = marginX + 14f, y = curY, font = PdfFont.BOLD, size = size, color = Rgb.NAVY)
                            val leadW = estimateWidth(lead, PdfFont.BOLD, size) + 3f
                            val remainder = line.removePrefix(lead).trimStart()
                            if (remainder.isNotEmpty()) {
                                drawText(remainder, x = marginX + 14f + leadW, y = curY, font = PdfFont.REGULAR, size = size, color = Rgb.SLATE_900)
                            }
                        } else {
                            drawText(line, x = marginX + 14f, y = curY, font = PdfFont.REGULAR, size = size, color = Rgb.SLATE_900)
                        }
                        curY += lineHeight
                    }
                } else {
                    wrapText(item, contentWidth - 16f, PdfFont.REGULAR, size).forEach { line ->
                        drawText(line, x = marginX + 14f, y = curY, font = PdfFont.REGULAR, size = size, color = Rgb.SLATE_900)
                        curY += lineHeight
                    }
                }
                curY += 3f
            }
            return curY
        }

        fun drawNumberedStep(stepNumber: Int, title: String, body: String, y: Float): Float {
            fillRect(marginX, y - 11f, 20f, 18f, Rgb.NAVY)
            drawText(stepNumber.toString(), x = marginX + 7f, y = y + 1.5f, font = PdfFont.BOLD, size = 10f, color = Rgb.WHITE)
            drawText(title, x = marginX + 28f, y = y + 1f, font = PdfFont.BOLD, size = 10.2f, color = Rgb.NAVY)
            val nextY = drawParagraph(
                text = body,
                y = y + 14.5f,
                x = marginX + 28f,
                maxW = contentWidth - 28f,
                font = PdfFont.REGULAR,
                size = 9.0f,
                lineHeight = 12.6f,
                color = Rgb.SLATE_700
            )
            return nextY + 3f
        }

        fun drawCalloutBox(
            title: String,
            bullets: List<String>,
            y: Float,
            accent: Rgb,
            bg: Rgb
        ): Float {
            val innerW = contentWidth - 28f
            val wrappedBullets = bullets.map { wrapText(it, innerW - 10f, PdfFont.REGULAR, 8.8f) }
            val totalLines = wrappedBullets.sumOf { it.size }
            val boxHeight = 26f + totalLines * 12.2f + bullets.size * 3.0f + 5f

            fillRect(marginX, y, contentWidth, boxHeight, bg)
            fillRect(marginX, y, 4.5f, boxHeight, accent)
            strokeRect(marginX, y, contentWidth, boxHeight, accent, 0.5f)

            drawText(title, x = marginX + 14f, y = y + 16f, font = PdfFont.BOLD, size = 10f, color = Rgb.NAVY)
            var curY = y + 30f
            wrappedBullets.forEach { lines ->
                fillRect(marginX + 14f, curY - 4.8f, 3.5f, 3.5f, accent)
                lines.forEach { line ->
                    drawText(line, x = marginX + 23f, y = curY, font = PdfFont.REGULAR, size = 8.8f, color = Rgb.SLATE_900)
                    curY += 12.2f
                }
                curY += 3.0f
            }
            return y + boxHeight + 7f
        }

        fun drawTable(
            headers: List<String>,
            colWidths: List<Float>,
            rows: List<List<String>>,
            y: Float
        ): Float {
            val totalW = colWidths.sum()
            var curY = y
            val headerH = 21f

            fillRect(marginX, curY, totalW, headerH, Rgb.NAVY)
            var colX = marginX
            headers.forEachIndexed { idx, header ->
                drawText(header, x = colX + 6f, y = curY + 14f, font = PdfFont.BOLD, size = 8.6f, color = Rgb.WHITE)
                colX += colWidths[idx]
            }
            curY += headerH

            val fontSize = 8.3f
            val lineH = 11.4f
            rows.forEachIndexed { rowIdx, row ->
                val wrappedCols = row.mapIndexed { colIdx, cell ->
                    cell.split("\n").flatMap { segment ->
                        wrapText(segment, colWidths[colIdx] - 12f, if (colIdx == 0) PdfFont.BOLD else PdfFont.REGULAR, fontSize)
                    }
                }
                val maxLines = wrappedCols.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                val rowH = maxLines * lineH + 9f

                val rowBg = if (rowIdx % 2 == 0) Rgb.WHITE else Rgb.SLATE_100
                fillRect(marginX, curY, totalW, rowH, rowBg)
                strokeRect(marginX, curY, totalW, rowH, Rgb.SLATE_200, 0.5f)

                var cx = marginX
                wrappedCols.forEachIndexed { colIdx, lines ->
                    val cellFont = if (colIdx == 0) PdfFont.BOLD else PdfFont.REGULAR
                    val cellColor = if (colIdx == 0) Rgb.NAVY else Rgb.SLATE_900
                    var ly = curY + 12.5f
                    lines.forEach { line ->
                        drawText(line, x = cx + 6f, y = ly, font = cellFont, size = fontSize, color = cellColor)
                        ly += lineH
                    }
                    cx += colWidths[colIdx]
                }
                curY += rowH
            }
            return curY + 5f
        }

        private fun estimateWidth(text: String, font: PdfFont, size: Float): Float {
            var units = 0f
            for (ch in text) {
                units += when {
                    ch == ' ' -> 0.28f
                    ch in "ilI.,:;!'|()[]" -> 0.27f
                    ch in "rtfj" -> 0.34f
                    ch in "MWmw@" -> 0.84f
                    ch.isUpperCase() -> 0.66f
                    else -> font.avgWidthFactor
                }
            }
            return units * size
        }

        private fun wrapText(text: String, maxW: Float, font: PdfFont, size: Float): List<String> {
            val clean = text.trim()
            if (clean.isEmpty()) return listOf("")
            val words = clean.split(Regex("\\s+"))
            val lines = mutableListOf<String>()
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (estimateWidth(candidate, font, size) <= maxW) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) lines.add(current.toString())
                    current = StringBuilder(word)
                }
            }
            if (current.isNotEmpty()) lines.add(current.toString())
            return lines
        }
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)

    private fun escapePdfText(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '(' -> sb.append("\\(")
                ')' -> sb.append("\\)")
                '\u2014' -> sb.append("\\227")
                '\u2013' -> sb.append("\\226")
                '\u2022' -> sb.append("\\225")
                '\u2018', '\u2019' -> sb.append("'")
                '\u201C', '\u201D' -> sb.append("\"")
                '\u2192' -> sb.append("->")
                else -> if (ch.code in 32..126) sb.append(ch) else sb.append(' ')
            }
        }
        return sb.toString()
    }
}
