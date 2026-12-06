package com.example.webpanel

import com.squareup.moshi.JsonClass

data class WebPanelState(
    val isRunning: Boolean = false,
    val url: String = "",
    val hostIp: String = "",
    val port: Int = 8765,
    val accessPin: String = "",
    val adminAccessPin: String = "",
    val activeSessionCount: Int = 0,
    val adminSessionCount: Int = 0,
    val errorMessage: String? = null
)

@JsonClass(generateAdapter = true)
data class PinLoginRequest(
    val pin: String = ""
)

@JsonClass(generateAdapter = true)
data class PinLoginResponse(
    val ok: Boolean,
    val token: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class WebActionResponse(
    val ok: Boolean,
    val message: String
)

@JsonClass(generateAdapter = true)
data class WebPauseRequest(
    val paused: Boolean
)

@JsonClass(generateAdapter = true)
data class WebScheduleToggleRequest(
    val enabled: Boolean
)

@JsonClass(generateAdapter = true)
data class WebConfigUpdateRequest(
    val botToken: String? = null,
    val defaultChatId: String = ""
)

@JsonClass(generateAdapter = true)
data class WebScheduleUpsertRequest(
    val id: Long? = null,
    val title: String = "",
    val message: String = "",
    val chatIdOverride: String = "",
    val groupId: Long? = null,
    val messageThreadId: Int? = null,
    val intervalValue: Long = 1L,
    val intervalUnit: String = "DAYS",
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val activeDays: List<Int> = listOf(1, 2, 3, 4, 5),
    val parseMode: String = "NONE",
    val silentNotification: Boolean = false,
    val autoPin: Boolean = false,
    val deletePreviousMessage: Boolean = false,
    val actionButtons: List<String> = emptyList(),
    val extraRecipientIds: List<Long> = emptyList(),
    val isEnabled: Boolean = true
)

@JsonClass(generateAdapter = true)
data class WebRecipientRequest(
    val id: Long? = null,
    val name: String = "",
    val chatId: String = "",
    val targetType: String = "GROUP",
    val topicId: Int? = null,
    val topicName: String = ""
)

@JsonClass(generateAdapter = true)
data class WebTemplateRequest(
    val id: Long? = null,
    val name: String = "",
    val category: String = "Office",
    val body: String = "",
    val parseMode: String = "NONE"
)

@JsonClass(generateAdapter = true)
data class WebHolidayRequest(
    val dateIso: String = "",
    val label: String = ""
)

@JsonClass(generateAdapter = true)
data class WebRosterRequest(
    val id: Long? = null,
    val name: String = "",
    val telegramUserId: String = "",
    val username: String = "",
    val department: String = "Office"
)

@JsonClass(generateAdapter = true)
data class WebRosterToggleRequest(
    val active: Boolean
)

@JsonClass(generateAdapter = true)
data class WebNudgeRequest(
    val scheduleTitle: String = "Office Check-In",
    val nudgeMessage: String = "Friendly reminder: Please submit your update for {{schedule}} when you have a moment!"
)

@JsonClass(generateAdapter = true)
data class WebSummaryRequest(
    val targetChatId: String = "",
    val scheduleTitle: String = "Office Updates"
)

@JsonClass(generateAdapter = true)
data class WebBroadcastRequest(
    val title: String = "Office Broadcast",
    val message: String = "",
    val recipientIds: List<Long> = emptyList(),
    val customChatIds: List<String> = emptyList(),
    val actionButtons: List<String> = emptyList(),
    val silentNotification: Boolean = false,
    val autoPin: Boolean = false
)

@JsonClass(generateAdapter = true)
data class WebBroadcastItemDto(
    val recipientName: String,
    val chatId: String,
    val targetType: String,
    val topicId: Int?,
    val success: Boolean,
    val telegramMessageId: Long?,
    val detail: String
)

@JsonClass(generateAdapter = true)
data class WebBroadcastResponse(
    val ok: Boolean,
    val message: String,
    val total: Int = 0,
    val sent: Int = 0,
    val failed: Int = 0,
    val items: List<WebBroadcastItemDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class WebConfigDto(
    val hasToken: Boolean,
    val defaultChatId: String,
    val botUsername: String,
    val botDisplayName: String,
    val isSchedulerPaused: Boolean,
    val isReady: Boolean
)

@JsonClass(generateAdapter = true)
data class WebScheduleDto(
    val id: Long,
    val title: String,
    val message: String,
    val chatIdOverride: String,
    val groupId: Long?,
    val messageThreadId: Int?,
    val intervalValue: Long,
    val intervalUnit: String,
    val startHour: Int,
    val startMinute: Int,
    val activeDays: List<Int>,
    val activeDaysSummary: String,
    val parseMode: String,
    val silentNotification: Boolean,
    val autoPin: Boolean,
    val deletePreviousMessage: Boolean,
    val skipNextRun: Boolean,
    val actionButtons: List<String>,
    val extraRecipientIds: List<Long>,
    val isEnabled: Boolean,
    val sentCount: Int,
    val lastStatus: String?,
    val lastSentAtFormatted: String,
    val nextRunFormatted: String
)

@JsonClass(generateAdapter = true)
data class WebRecipientDto(
    val id: Long,
    val name: String,
    val chatId: String,
    val targetType: String,
    val topicId: Int?,
    val topicName: String
)

@JsonClass(generateAdapter = true)
data class WebTemplateDto(
    val id: Long,
    val name: String,
    val category: String,
    val body: String,
    val parseMode: String
)

@JsonClass(generateAdapter = true)
data class WebHolidayDto(
    val id: Long,
    val dateIso: String,
    val label: String
)

@JsonClass(generateAdapter = true)
data class WebTeamMemberDto(
    val id: Long,
    val name: String,
    val telegramUserId: String,
    val username: String,
    val department: String,
    val isActive: Boolean
)

@JsonClass(generateAdapter = true)
data class WebCollectedReportDto(
    val id: Long,
    val scheduleTitle: String,
    val senderName: String,
    val senderUserId: String,
    val senderUsername: String,
    val responseText: String,
    val receivedAtFormatted: String
)

@JsonClass(generateAdapter = true)
data class WebPollRecordDto(
    val pollId: String,
    val scheduleTitle: String,
    val question: String,
    val chatId: String,
    val options: List<String>,
    val voteCounts: List<Int>,
    val totalVoters: Int,
    val isClosed: Boolean,
    val createdAtFormatted: String
)

@JsonClass(generateAdapter = true)
data class WebAckRecordDto(
    val id: Long,
    val scheduleTitle: String,
    val userName: String,
    val userId: String,
    val userUsername: String,
    val actionLabel: String,
    val chatId: String,
    val clickedAtFormatted: String
)

@JsonClass(generateAdapter = true)
data class WebLogDto(
    val id: Long,
    val scheduleTitle: String,
    val chatId: String,
    val status: String,
    val detail: String,
    val messagePreview: String,
    val timestampFormatted: String
)

// --- Subscription & Indian Payment Gateway DTOs ---

@JsonClass(generateAdapter = true)
data class WebSubscriptionSummaryDto(
    val userEmail: String,
    val userName: String,
    val planId: String,
    val planName: String,
    val status: String,
    val webAccessEnabled: Boolean,
    val mobileAccessEnabled: Boolean,
    val maxSchedules: Long,
    val remainingDays: Int,
    val expiresFormatted: String,
    val isAdmin: Boolean,
    val userGroupId: String = "starter_clients",
    val userGroupName: String = "Starter Clients",
    val broadcastEnabled: Boolean = true,
    val reportsPollsEnabled: Boolean = true,
    val cloudSyncEnabled: Boolean = true
)

@JsonClass(generateAdapter = true)
data class WebUserGroupDto(
    val id: String,
    val name: String,
    val description: String,
    val webPanelEnabled: Boolean,
    val mobileAppEnabled: Boolean,
    val broadcastEnabled: Boolean,
    val reportsPollsEnabled: Boolean,
    val cloudSyncEnabled: Boolean,
    val maxSchedules: Long,
    val maxBroadcastTargets: Long,
    val sortOrder: Long
)

@JsonClass(generateAdapter = true)
data class WebPlanDto(
    val id: String,
    val name: String,
    val tagline: String,
    val priceInr: Long,
    val durationDays: Long,
    val webAccessEnabled: Boolean,
    val mobileAccessEnabled: Boolean,
    val maxSchedules: Long,
    val maxBroadcastTargets: Long,
    val featuresCsv: String,
    val active: Boolean,
    val sortOrder: Long
)

@JsonClass(generateAdapter = true)
data class WebPaymentOrderDto(
    val id: String,
    val userId: String,
    val userEmail: String,
    val userName: String,
    val planId: String,
    val planName: String,
    val durationDays: Long,
    val amountInr: Long,
    val gateway: String,
    val status: String,
    val gatewayOrderId: String,
    val gatewayRef: String,
    val paymentUrl: String,
    val payerUpiOrNote: String,
    val reviewedByEmail: String,
    val adminRemark: String,
    val createdAtFormatted: String
)

@JsonClass(generateAdapter = true)
data class WebBillingConfigDto(
    val merchantName: String,
    val upiVpa: String,
    val upiEnabled: Boolean,
    val razorpayEnabled: Boolean,
    val payuEnabled: Boolean,
    val payuTestMode: Boolean,
    val supportEmail: String,
    val trialDays: Long,
    val razorpayConfigured: Boolean,
    val payuConfigured: Boolean,
    val razorpayModeLabel: String,
    val payuModeLabel: String
)

@JsonClass(generateAdapter = true)
data class WebSubscriptionOverviewDto(
    val summary: WebSubscriptionSummaryDto,
    val plans: List<WebPlanDto>,
    val orders: List<WebPaymentOrderDto>,
    val billingConfig: WebBillingConfigDto
)

@JsonClass(generateAdapter = true)
data class WebCheckoutRequest(
    val planId: String = "",
    val gateway: String = "UPI_DIRECT"
)

@JsonClass(generateAdapter = true)
data class WebCheckoutResponse(
    val ok: Boolean,
    val message: String,
    val orderId: String = "",
    val gatewayOrderId: String = "",
    val paymentUrl: String = "",
    val upiUri: String = "",
    val amountInr: Long = 0L
)

@JsonClass(generateAdapter = true)
data class WebSubmitPaymentRefRequest(
    val orderId: String = "",
    val gatewayRef: String = "",
    val payerUpiOrNote: String = ""
)

// --- Separate Admin Web Portal DTOs ---

@JsonClass(generateAdapter = true)
data class WebAdminSubscriberDto(
    val userId: String,
    val email: String,
    val displayName: String,
    val planId: String,
    val planName: String,
    val status: String,
    val effectiveStatus: String,
    val webAccessEnabled: Boolean,
    val mobileAccessEnabled: Boolean,
    val maxSchedules: Long,
    val maxBroadcastTargets: Long,
    val expiresAtEpochMs: Long,
    val expiresFormatted: String,
    val remainingDays: Int,
    val lastPaymentGateway: String,
    val lastPaymentRef: String,
    val adminNote: String,
    val userGroupId: String = "starter_clients",
    val userGroupName: String = "Starter Clients",
    val broadcastEnabled: Boolean = true,
    val reportsPollsEnabled: Boolean = true,
    val cloudSyncEnabled: Boolean = true
)

@JsonClass(generateAdapter = true)
data class WebAdminDashboardDto(
    val adminEmail: String,
    val totalUsers: Int,
    val activePaidUsers: Int,
    val pendingPayments: Int,
    val totalRevenueInr: Long,
    val subscribers: List<WebAdminSubscriberDto>,
    val orders: List<WebPaymentOrderDto>,
    val plans: List<WebPlanDto>,
    val userGroups: List<WebUserGroupDto> = emptyList(),
    val billingConfig: WebBillingConfigDto
)

@JsonClass(generateAdapter = true)
data class WebAdminUpdateUserRequest(
    val userId: String = "",
    val planId: String = "pro_monthly",
    val planName: String = "Pro Office",
    val status: String = "ACTIVE",
    val webAccessEnabled: Boolean = true,
    val mobileAccessEnabled: Boolean = true,
    val maxSchedules: Long = 25L,
    val maxBroadcastTargets: Long = 50L,
    val validityDays: Long = 30L,
    val adminNote: String = "",
    val userGroupId: String? = null,
    val userGroupName: String? = null,
    val broadcastEnabled: Boolean? = null,
    val reportsPollsEnabled: Boolean? = null,
    val cloudSyncEnabled: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class WebAdminSaveUserGroupRequest(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val webPanelEnabled: Boolean = false,
    val mobileAppEnabled: Boolean = true,
    val broadcastEnabled: Boolean = true,
    val reportsPollsEnabled: Boolean = true,
    val cloudSyncEnabled: Boolean = true,
    val maxSchedules: Long = 10L,
    val maxBroadcastTargets: Long = 20L,
    val sortOrder: Long = 5L
)

@JsonClass(generateAdapter = true)
data class WebAdminAssignGroupRequest(
    val userId: String = "",
    val groupId: String = ""
)

@JsonClass(generateAdapter = true)
data class WebAdminApplyGroupRequest(
    val groupId: String = ""
)

@JsonClass(generateAdapter = true)
data class WebAdminOrderActionRequest(
    val orderId: String = "",
    val remark: String = ""
)

@JsonClass(generateAdapter = true)
data class WebAdminSavePlanRequest(
    val id: String = "",
    val name: String = "",
    val tagline: String = "",
    val priceInr: Long = 299L,
    val durationDays: Long = 30L,
    val webAccessEnabled: Boolean = true,
    val mobileAccessEnabled: Boolean = true,
    val maxSchedules: Long = 25L,
    val maxBroadcastTargets: Long = 50L,
    val featuresCsv: String = "",
    val active: Boolean = true,
    val sortOrder: Long = 5L
)

@JsonClass(generateAdapter = true)
data class WebAdminSaveBillingConfigRequest(
    val merchantName: String = "ZERONE Tech",
    val upiVpa: String = "",
    val upiEnabled: Boolean = true,
    val razorpayEnabled: Boolean = false,
    val payuEnabled: Boolean = true,
    val payuTestMode: Boolean = true,
    val supportEmail: String = "",
    val trialDays: Long = 7L
)

@JsonClass(generateAdapter = true)
data class WebDashboardDto(
    val config: WebConfigDto,
    val subscription: WebSubscriptionSummaryDto? = null,
    val activeCount: Int,
    val totalSentCount: Int,
    val schedules: List<WebScheduleDto>,
    val groups: List<WebRecipientDto>,
    val templates: List<WebTemplateDto>,
    val holidays: List<WebHolidayDto>,
    val teamMembers: List<WebTeamMemberDto>,
    val collectedReports: List<WebCollectedReportDto>,
    val pollRecords: List<WebPollRecordDto>,
    val ackRecords: List<WebAckRecordDto>,
    val logs: List<WebLogDto>
)
