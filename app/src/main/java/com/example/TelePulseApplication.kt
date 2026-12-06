package com.example

import android.app.Application
import com.example.data.cloud.PaymentGatewayManager
import com.example.data.cloud.SubscriptionRepository
import com.example.data.export.BackupExportManager
import com.example.data.local.AppDatabase
import com.example.data.local.BotConfigStore
import com.example.data.local.MessageTemplateEntity
import com.example.data.monitor.MonitorPreferencesStore
import com.example.data.monitor.MonitorRepository
import com.example.data.remote.TelegramApiService
import com.example.data.repository.TelegramRepository
import com.example.webpanel.WebPanelServer
import com.example.worker.MonitorNotificationHelper
import com.example.worker.NotificationHelper
import com.example.worker.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(val application: Application) {
    val database: AppDatabase = AppDatabase.getInstance(application)
    val botConfigStore: BotConfigStore = BotConfigStore(application)
    private val moshi = TelegramApiService.createMoshi()
    private val telegramApiService = TelegramApiService.create(moshi)
    val telegramRepository: TelegramRepository = TelegramRepository(telegramApiService, moshi)
    val reminderScheduler: ReminderScheduler = ReminderScheduler(application)
    val backupExportManager: BackupExportManager = BackupExportManager(moshi)
    val officeOpsSyncManager: com.example.data.repository.OfficeOpsSyncManager =
        com.example.data.repository.OfficeOpsSyncManager(database, botConfigStore, telegramRepository)
    val subscriptionRepository: SubscriptionRepository = SubscriptionRepository(application)
    val paymentGatewayManager: PaymentGatewayManager = PaymentGatewayManager()
    val monitorPreferencesStore: MonitorPreferencesStore = MonitorPreferencesStore(application)
    val monitorRepository: MonitorRepository = MonitorRepository(monitorPreferencesStore)
    val webPanelServer: WebPanelServer = WebPanelServer(
        context = application,
        database = database,
        botConfigStore = botConfigStore,
        telegramRepository = telegramRepository,
        reminderScheduler = reminderScheduler,
        officeOpsSyncManager = officeOpsSyncManager,
        subscriptionRepository = subscriptionRepository,
        paymentGatewayManager = paymentGatewayManager,
        moshi = moshi
    )
}

class TelePulseApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannel(this)
        MonitorNotificationHelper.ensureChannels(this)
        seedDefaultTemplatesOnce()
    }

    private fun seedDefaultTemplatesOnce() {
        appScope.launch {
            if (container.botConfigStore.isTemplatesSeeded()) return@launch
            val dao = container.database.messageTemplateDao()
            if (dao.count() == 0) {
                dao.insertAll(
                    listOf(
                        MessageTemplateEntity(
                            name = "Standup Reminder",
                            category = "Daily",
                            body = "Good morning team! Daily standup starts in 10 minutes ({{time}}). Please share yesterday's progress, today's focus, and any blockers."
                        ),
                        MessageTemplateEntity(
                            name = "Weekly Report",
                            category = "Weekly",
                            body = "Weekly Report Reminder ({{day}}, {{date}}): Please submit your key wins, KPIs, and next week's priorities before 5:00 PM."
                        ),
                        MessageTemplateEntity(
                            name = "Timesheet Cutoff",
                            category = "Admin",
                            body = "Office reminder ({{date}}): Please log and submit your weekly timesheet and leave updates before end of day."
                        ),
                        MessageTemplateEntity(
                            name = "EOD Handoff",
                            category = "Ops",
                            body = "End-of-day handoff ({{time}}): Share any open incidents, pending PRs, or handoff notes for the next shift."
                        )
                    )
                )
            }
            container.botConfigStore.markTemplatesSeeded()
        }
    }
}
