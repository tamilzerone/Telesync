package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SubscriptionStatus(val label: String) {
    TRIAL("Free Trial"),
    ACTIVE("Active"),
    EXPIRED("Expired"),
    SUSPENDED("Suspended");

    companion object {
        fun fromRaw(raw: String?): SubscriptionStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TRIAL
    }
}

enum class PaymentGatewayType(val label: String, val badge: String) {
    UPI_DIRECT("Direct UPI (0% Fee)", "0% Gateway Fee"),
    RAZORPAY("Razorpay (UPI / Cards / NetBanking)", "Instant Link"),
    PAYU("PayU India (Cards / UPI / Wallets)", "Hosted Checkout");

    companion object {
        fun fromRaw(raw: String?): PaymentGatewayType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UPI_DIRECT
    }
}

enum class PaymentOrderStatus(val label: String) {
    PENDING("Awaiting Payment"),
    SUBMITTED("Under Review"),
    APPROVED("Approved & Active"),
    REJECTED("Rejected");

    companion object {
        fun fromRaw(raw: String?): PaymentOrderStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class UserSubscription(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val planId: String = "free_trial",
    val planName: String = "Starter Trial",
    val subscriptionStatus: String = SubscriptionStatus.TRIAL.name,
    val webAccessEnabled: Boolean = false,
    val mobileAccessEnabled: Boolean = true,
    val maxSchedules: Long = 3L,
    val maxBroadcastTargets: Long = 5L,
    val expiresAtEpochMs: Long = 0L,
    val lastPaymentGateway: String = "",
    val lastPaymentRef: String = "",
    val adminNote: String = "",
    val userGroupId: String = "starter_clients",
    val userGroupName: String = "Starter Clients",
    val broadcastEnabled: Boolean = true,
    val reportsPollsEnabled: Boolean = true,
    val cloudSyncEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): SubscriptionStatus = SubscriptionStatus.fromRaw(subscriptionStatus)

    fun effectiveStatus(nowMillis: Long = System.currentTimeMillis()): SubscriptionStatus {
        val raw = statusEnum()
        if (raw == SubscriptionStatus.SUSPENDED) return SubscriptionStatus.SUSPENDED
        if (raw == SubscriptionStatus.EXPIRED) return SubscriptionStatus.EXPIRED
        if (expiresAtEpochMs > 0L && expiresAtEpochMs < nowMillis) return SubscriptionStatus.EXPIRED
        return raw
    }

    fun hasValidMobileAccess(isAdmin: Boolean, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val eff = effectiveStatus(nowMillis)
        return (eff == SubscriptionStatus.ACTIVE || eff == SubscriptionStatus.TRIAL) && mobileAccessEnabled
    }

    fun hasValidWebAccess(isAdmin: Boolean, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val eff = effectiveStatus(nowMillis)
        return (eff == SubscriptionStatus.ACTIVE || eff == SubscriptionStatus.TRIAL) && webAccessEnabled
    }

    fun hasBroadcastAccess(isAdmin: Boolean, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val eff = effectiveStatus(nowMillis)
        return (eff == SubscriptionStatus.ACTIVE || eff == SubscriptionStatus.TRIAL) && broadcastEnabled
    }

    fun hasReportsPollsAccess(isAdmin: Boolean, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val eff = effectiveStatus(nowMillis)
        return (eff == SubscriptionStatus.ACTIVE || eff == SubscriptionStatus.TRIAL) && reportsPollsEnabled
    }

    fun hasCloudSyncAccess(isAdmin: Boolean, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val eff = effectiveStatus(nowMillis)
        return (eff == SubscriptionStatus.ACTIVE || eff == SubscriptionStatus.TRIAL) && cloudSyncEnabled
    }

    fun remainingDays(nowMillis: Long = System.currentTimeMillis()): Int {
        if (expiresAtEpochMs <= nowMillis) return 0
        return (((expiresAtEpochMs - nowMillis) + 86_399_999L) / 86_400_000L).toInt()
    }

    fun formattedExpiry(): String {
        if (expiresAtEpochMs <= 0L) return "Not set"
        return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(expiresAtEpochMs))
    }
}

@Keep
@IgnoreExtraProperties
data class UserGroup(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val webPanelEnabled: Boolean = false,
    val mobileAppEnabled: Boolean = true,
    val broadcastEnabled: Boolean = true,
    val reportsPollsEnabled: Boolean = true,
    val cloudSyncEnabled: Boolean = true,
    val maxSchedules: Long = 10L,
    val maxBroadcastTargets: Long = 20L,
    val sortOrder: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudScheduleRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localId: Long = 0L,
    val title: String = "",
    val message: String = "",
    val scheduleType: String = "REMINDER",
    val label: String = "",
    val scheduleDateIso: String = "",
    val chatIdOverride: String = "",
    val intervalValue: Long = 1L,
    val intervalUnit: String = "DAYS",
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val activeDaysCsv: String = "1,2,3,4,5",
    val parseMode: String = "NONE",
    val silentNotification: Boolean = false,
    val autoPin: Boolean = false,
    val deletePreviousMessage: Boolean = false,
    val actionButtonsSerialized: String = "",
    val pollOptionsSerialized: String = "",
    val pollIsAnonymous: Boolean = false,
    val pollAllowsMultipleAnswers: Boolean = false,
    val enabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudGroupRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val chatId: String = "",
    val targetType: String = "GROUP",
    val topicId: Int = 0,
    val topicName: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudTemplateRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val category: String = "Office",
    val body: String = "",
    val parseMode: String = "NONE",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudHolidayRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateIso: String = "",
    val label: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudTeamMemberRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val telegramUserId: String = "",
    val username: String = "",
    val department: String = "Office",
    val isActive: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudDeliveryLogRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val scheduleTitle: String = "",
    val chatId: String = "",
    val messagePreview: String = "",
    val status: String = "SENT",
    val detail: String = "",
    val timestampMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudTelegramConfig(
    val botToken: String = "",
    val defaultChatId: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SubscriptionPlan(
    @DocumentId val id: String = "",
    val name: String = "",
    val tagline: String = "",
    val priceInr: Long = 0L,
    val durationDays: Long = 30L,
    val webAccessEnabled: Boolean = true,
    val mobileAccessEnabled: Boolean = true,
    val maxSchedules: Long = 25L,
    val maxBroadcastTargets: Long = 50L,
    val featuresCsv: String = "",
    val active: Boolean = true,
    val sortOrder: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun featureList(): List<String> =
        featuresCsv.split("|").map { it.trim() }.filter { it.isNotEmpty() }
}

@Keep
@IgnoreExtraProperties
data class PaymentOrder(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val userName: String = "",
    val planId: String = "",
    val planName: String = "",
    val durationDays: Long = 30L,
    val amountInr: Long = 0L,
    val gateway: String = PaymentGatewayType.UPI_DIRECT.name,
    val status: String = PaymentOrderStatus.PENDING.name,
    val gatewayOrderId: String = "",
    val gatewayRef: String = "",
    val paymentUrl: String = "",
    val payerUpiOrNote: String = "",
    val reviewedByEmail: String = "",
    val adminRemark: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun gatewayEnum(): PaymentGatewayType = PaymentGatewayType.fromRaw(gateway)
    fun statusEnum(): PaymentOrderStatus = PaymentOrderStatus.fromRaw(status)

    fun formattedCreatedAt(): String {
        val ts = createdAt ?: updatedAt ?: return "Just now"
        return SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(ts.toDate())
    }
}

@Keep
@IgnoreExtraProperties
data class BillingConfig(
    @DocumentId val id: String = "billing",
    val merchantName: String = "ZERONE Tech",
    val upiVpa: String = "",
    val upiQrImageDataUrl: String = "",
    val upiEnabled: Boolean = true,
    val razorpayEnabled: Boolean = false,
    val payuEnabled: Boolean = true,
    val payuTestMode: Boolean = true,
    val supportEmail: String = "tamilmaran@gmail.com",
    val trialDays: Long = 7L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

object DefaultSubscriptionCatalog {
    const val BOOTSTRAPPED_ADMIN_EMAIL = "tamilmaran@gmail.com"

    fun defaultUserGroups(): List<UserGroup> = listOf(
        UserGroup(
            id = "starter_clients",
            name = "Starter Clients",
            description = "Mobile app + Cloud TeleSchedule sync for trial & entry clients (up to 3 schedules).",
            webPanelEnabled = false,
            mobileAppEnabled = true,
            broadcastEnabled = true,
            reportsPollsEnabled = true,
            cloudSyncEnabled = true,
            maxSchedules = 3L,
            maxBroadcastTargets = 5L,
            sortOrder = 1L
        ),
        UserGroup(
            id = "pro_clients",
            name = "Pro Office Clients",
            description = "Full Mobile App + PC Web Panel + Multi-Group Broadcasts + Reports & Polls.",
            webPanelEnabled = true,
            mobileAppEnabled = true,
            broadcastEnabled = true,
            reportsPollsEnabled = true,
            cloudSyncEnabled = true,
            maxSchedules = 25L,
            maxBroadcastTargets = 50L,
            sortOrder = 2L
        ),
        UserGroup(
            id = "enterprise_clients",
            name = "Enterprise Clients",
            description = "High-capacity Cloud TeleSchedule, Web Panel & unlimited office automation.",
            webPanelEnabled = true,
            mobileAppEnabled = true,
            broadcastEnabled = true,
            reportsPollsEnabled = true,
            cloudSyncEnabled = true,
            maxSchedules = 500L,
            maxBroadcastTargets = 200L,
            sortOrder = 3L
        )
    )

    fun defaultPlans(): List<SubscriptionPlan> = listOf(
        SubscriptionPlan(
            id = "free_trial",
            name = "Starter Trial",
            tagline = "Evaluate Cloud TeleSchedule on mobile free for 7 days",
            priceInr = 0L,
            durationDays = 7L,
            webAccessEnabled = false,
            mobileAccessEnabled = true,
            maxSchedules = 3L,
            maxBroadcastTargets = 5L,
            featuresCsv = "Android Mobile App|Cloud Schedule Sync|Up to 3 Recurring Schedules|5 Broadcast Targets",
            active = true,
            sortOrder = 1L
        ),
        SubscriptionPlan(
            id = "pro_monthly",
            name = "Pro Office (Monthly)",
            tagline = "Full Mobile App + PC Web Panel + Cloud Sync for growing teams",
            priceInr = 299L,
            durationDays = 30L,
            webAccessEnabled = true,
            mobileAccessEnabled = true,
            maxSchedules = 25L,
            maxBroadcastTargets = 50L,
            featuresCsv = "Android Mobile App + PC Web Panel|Cloud TeleSchedule Auto-Sync|Up to 25 Recurring Schedules|50 Multi-Group Broadcast Targets|Interactive Ack Buttons & Polls",
            active = true,
            sortOrder = 2L
        ),
        SubscriptionPlan(
            id = "business_yearly",
            name = "Business Unlimited (Yearly)",
            tagline = "Best value annual cloud license for multi-department offices",
            priceInr = 2499L,
            durationDays = 365L,
            webAccessEnabled = true,
            mobileAccessEnabled = true,
            maxSchedules = 500L,
            maxBroadcastTargets = 200L,
            featuresCsv = "Android Mobile App + PC Web Panel|Cloud TeleSchedule Auto-Sync|500 Recurring Schedules|200 Broadcast Targets per Blast|Automated Report Collector & Nudges|Priority ZERONE Tech Support",
            active = true,
            sortOrder = 3L
        )
    )
}
