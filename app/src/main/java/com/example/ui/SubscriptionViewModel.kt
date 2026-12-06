package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.BillingConfig
import com.example.data.cloud.DefaultSubscriptionCatalog
import com.example.data.cloud.GatewayCheckoutInitResult
import com.example.data.cloud.PaymentGatewayManager
import com.example.data.cloud.PaymentGatewayType
import com.example.data.cloud.PaymentOrder
import com.example.data.cloud.SubscriptionPlan
import com.example.data.cloud.SubscriptionRepository
import com.example.data.cloud.SubscriptionStatus
import com.example.data.cloud.UserGroup
import com.example.data.cloud.UserSubscription
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ActiveCheckoutSession(
    val order: PaymentOrder,
    val gatewayResult: GatewayCheckoutInitResult
)

data class SubscriptionUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val userId: String = "",
    val userEmail: String = "",
    val userDisplayName: String = "",
    val isAdmin: Boolean = false,
    val subscription: UserSubscription? = null,
    val activePlans: List<SubscriptionPlan> = DefaultSubscriptionCatalog.defaultPlans(),
    val myOrders: List<PaymentOrder> = emptyList(),
    val billingConfig: BillingConfig = BillingConfig(),
    val isProcessingCheckout: Boolean = false,
    val activeCheckout: ActiveCheckoutSession? = null,
    val razorpayConfigured: Boolean = false,
    val payuConfigured: Boolean = false,
    val razorpayModeLabel: String = "",
    val payuModeLabel: String = "",
    // Admin-only realtime streams
    val allSubscribers: List<UserSubscription> = emptyList(),
    val allPaymentOrders: List<PaymentOrder> = emptyList(),
    val allPlans: List<SubscriptionPlan> = emptyList(),
    val userGroups: List<UserGroup> = DefaultSubscriptionCatalog.defaultUserGroups(),
    val cloudSchedulesCount: Int = 0,
    val isAdminBusy: Boolean = false
) {
    fun canUseMobileApp(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val sub = subscription ?: return true // While bootstrapping first load
        return sub.hasValidMobileAccess(isAdmin = false, nowMillis = nowMs)
    }

    fun canUseWebPanel(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val sub = subscription ?: return false
        return sub.hasValidWebAccess(isAdmin = false, nowMillis = nowMs)
    }

    fun canUseBroadcast(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val sub = subscription ?: return true
        return sub.hasBroadcastAccess(isAdmin = false, nowMillis = nowMs)
    }

    fun canUseReportsPolls(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val sub = subscription ?: return true
        return sub.hasReportsPollsAccess(isAdmin = false, nowMillis = nowMs)
    }

    fun canUseCloudSync(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isAdmin) return true
        val sub = subscription ?: return true
        return sub.hasCloudSyncAccess(isAdmin = false, nowMillis = nowMs)
    }

    fun maxAllowedSchedules(): Int {
        if (isAdmin) return 500
        return (subscription?.maxSchedules ?: 3L).toInt().coerceAtLeast(1)
    }
}

/**
 * Per-account ViewModel (keyed by currentUserId via viewModelFactory) managing cloud
 * subscriptions, Indian payment gateway checkout, and Admin Panel operations.
 */
class SubscriptionViewModel(
    private val repository: SubscriptionRepository,
    private val gatewayManager: PaymentGatewayManager,
    private val currentUserId: String,
    private val userEmail: String,
    private val userDisplayName: String,
    private val emailVerified: Boolean
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SubscriptionUiState(
            userId = currentUserId,
            userEmail = userEmail,
            userDisplayName = userDisplayName,
            razorpayConfigured = gatewayManager.isRazorpayConfigured(),
            payuConfigured = gatewayManager.isPayuConfigured(),
            razorpayModeLabel = gatewayManager.razorpayModeLabel(),
            payuModeLabel = gatewayManager.payuModeLabel(testMode = true)
        )
    )
    val uiState: StateFlow<SubscriptionUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val streamJobs = mutableListOf<Job>()

    init {
        bootstrapAccount()
    }

    private fun bootstrapAccount() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val isAdmin = repository.checkIsAdmin(currentUserId, userEmail, emailVerified)
            _uiState.update { it.copy(isAdmin = isAdmin) }

            val ensureRes = repository.ensureUserSubscription(
                uid = currentUserId,
                email = userEmail,
                displayName = userDisplayName,
                isAdmin = isAdmin
            )
            ensureRes.onFailure { err ->
                Log.w(TAG, "Profile bootstrap failed", err)
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Failed to sync cloud profile") }
            }

            if (isAdmin) {
                repository.seedDefaultsIfEmptyForAdmin()
            }

            startUserStreams()
            if (isAdmin) {
                startAdminStreams()
            }
        }
    }

    private fun startUserStreams() {
        streamJobs += viewModelScope.launch {
            repository.observeUserSubscription(currentUserId)
                .catch { error -> handleStreamError("subscription", error) }
                .collect { sub ->
                    _uiState.update { it.copy(isLoading = false, subscription = sub) }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeActivePlans()
                .catch { error -> handleStreamError("plans", error) }
                .collect { plans ->
                    _uiState.update {
                        it.copy(
                            activePlans = plans.ifEmpty { DefaultSubscriptionCatalog.defaultPlans() }
                        )
                    }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeBillingConfig()
                .catch { error -> handleStreamError("billingConfig", error) }
                .collect { config ->
                    _uiState.update {
                        it.copy(
                            billingConfig = config,
                            payuModeLabel = gatewayManager.payuModeLabel(config.payuTestMode)
                        )
                    }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeUserPaymentOrders(currentUserId)
                .catch { error -> handleStreamError("paymentOrders", error) }
                .collect { orders ->
                    _uiState.update { it.copy(myOrders = orders) }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeUserGroups()
                .catch { error -> handleStreamError("userGroups", error) }
                .collect { groups ->
                    _uiState.update {
                        it.copy(userGroups = groups.ifEmpty { DefaultSubscriptionCatalog.defaultUserGroups() })
                    }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeCloudSchedules(currentUserId)
                .catch { error -> handleStreamError("cloudSchedules", error) }
                .collect { cloudList ->
                    _uiState.update { it.copy(cloudSchedulesCount = cloudList.size) }
                }
        }
    }

    private fun startAdminStreams() {
        streamJobs += viewModelScope.launch {
            repository.observeAllSubscribersForAdmin()
                .catch { error -> handleStreamError("adminSubscribers", error) }
                .collect { list ->
                    _uiState.update { it.copy(allSubscribers = list) }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeAllPaymentOrdersForAdmin()
                .catch { error -> handleStreamError("adminOrders", error) }
                .collect { list ->
                    _uiState.update { it.copy(allPaymentOrders = list) }
                }
        }
        streamJobs += viewModelScope.launch {
            repository.observeAllPlansForAdmin()
                .catch { error -> handleStreamError("adminPlans", error) }
                .collect { list ->
                    _uiState.update { it.copy(allPlans = list) }
                }
        }
    }

    private fun handleStreamError(label: String, error: Throwable) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Stream error ($label)", rootError)
        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = rootError.localizedMessage ?: "Cloud sync error ($label)"
            )
        }
    }

    fun clearActiveCheckout() {
        _uiState.update { it.copy(activeCheckout = null) }
    }

    fun startCheckout(plan: SubscriptionPlan, gateway: PaymentGatewayType) {
        viewModelScope.launch {
            if (plan.priceInr <= 0L) {
                _events.tryEmit("Starter Trial is already free — choose a paid plan to upgrade.")
                return@launch
            }
            _uiState.update { it.copy(isProcessingCheckout = true) }
            val orderRef = "TP${System.currentTimeMillis().toString().takeLast(9)}"
            val config = _uiState.value.billingConfig

            val gatewayRes = when (gateway) {
                PaymentGatewayType.UPI_DIRECT -> gatewayManager.buildDirectUpiCheckout(
                    orderRef = orderRef,
                    amountInr = plan.priceInr,
                    planName = plan.name,
                    billingConfig = config
                )

                PaymentGatewayType.RAZORPAY -> gatewayManager.createRazorpayPaymentLink(
                    orderRef = orderRef,
                    amountInr = plan.priceInr,
                    planName = plan.name,
                    customerName = userDisplayName,
                    customerEmail = userEmail
                )

                PaymentGatewayType.PAYU -> gatewayManager.buildPayuCheckout(
                    orderRef = orderRef,
                    amountInr = plan.priceInr,
                    planName = plan.name,
                    customerName = userDisplayName,
                    customerEmail = userEmail,
                    testMode = config.payuTestMode
                )
            }

            if (!gatewayRes.ok) {
                _uiState.update { it.copy(isProcessingCheckout = false) }
                _events.tryEmit(gatewayRes.errorMessage ?: "Payment gateway initialization failed")
                return@launch
            }

            val orderCreateRes = repository.createPaymentOrder(
                plan = plan,
                gateway = gateway,
                gatewayOrderId = gatewayRes.gatewayOrderId,
                paymentUrl = gatewayRes.paymentUrl,
                userEmail = userEmail,
                userName = userDisplayName
            )

            orderCreateRes.onSuccess { order ->
                _uiState.update {
                    it.copy(
                        isProcessingCheckout = false,
                        activeCheckout = ActiveCheckoutSession(order = order, gatewayResult = gatewayRes)
                    )
                }
                _events.tryEmit(gatewayRes.statusMessage)
            }.onFailure { err ->
                _uiState.update { it.copy(isProcessingCheckout = false) }
                _events.tryEmit("Could not record payment order: ${err.localizedMessage ?: "Retry"}")
            }
        }
    }

    fun submitPaymentReference(orderId: String, gatewayRef: String, payerNote: String) {
        viewModelScope.launch {
            val res = repository.submitPaymentReference(orderId, gatewayRef, payerNote)
            res.onSuccess {
                _uiState.update { it.copy(activeCheckout = null) }
                _events.tryEmit("Payment reference submitted! Admin will verify & activate your plan shortly.")
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Failed to submit payment reference")
            }
        }
    }

    fun checkMyRazorpayOrder(order: PaymentOrder) {
        viewModelScope.launch {
            val check = gatewayManager.verifyRazorpayPaymentLink(order.gatewayOrderId)
            if (check.ok && check.isPaid) {
                val ref = check.razorpayPaymentId.ifBlank { order.gatewayOrderId }
                if (order.status == "PENDING") {
                    repository.submitPaymentReference(order.id, ref, "Auto-verified via Razorpay API")
                }
                _events.tryEmit("${check.message} Submitted for instant activation.")
            } else {
                _events.tryEmit(check.message)
            }
        }
    }

    fun buildPayuAutoPostHtml(endpoint: String, fields: Map<String, String>): String =
        gatewayManager.buildPayuAutoPostHtml(endpoint, fields)

    // --- Admin Actions ---

    fun adminVerifyRazorpayOrder(order: PaymentOrder) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = gatewayManager.verifyRazorpayPaymentLink(order.gatewayOrderId)
            _uiState.update { it.copy(isAdminBusy = false) }
            _events.tryEmit(res.message)
        }
    }

    fun adminApprovePayment(order: PaymentOrder, remark: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.approvePaymentAndActivateSubscription(
                order = order,
                adminEmail = userEmail,
                remark = remark
            )
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess {
                _events.tryEmit("Approved ₹${order.amountInr} & activated ${order.planName} for ${order.userEmail}")
            }.onFailure { err ->
                _events.tryEmit("Approve failed: ${err.localizedMessage ?: "Error"}")
            }
        }
    }

    fun adminRejectPayment(orderId: String, reason: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.rejectPaymentOrder(orderId, userEmail, reason)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Payment order rejected") }
                .onFailure { err -> _events.tryEmit("Reject failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun adminUpdateSubscriber(
        user: UserSubscription,
        planId: String,
        planName: String,
        status: SubscriptionStatus,
        webAccessEnabled: Boolean,
        mobileAccessEnabled: Boolean,
        maxSchedules: Long,
        maxBroadcastTargets: Long,
        expiresAtEpochMs: Long,
        adminNote: String,
        userGroupId: String? = user.userGroupId,
        userGroupName: String? = user.userGroupName,
        broadcastEnabled: Boolean? = user.broadcastEnabled,
        reportsPollsEnabled: Boolean? = user.reportsPollsEnabled,
        cloudSyncEnabled: Boolean? = user.cloudSyncEnabled
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.updateUserSubscriptionByAdmin(
                targetUserId = user.userId,
                planId = planId,
                planName = planName,
                status = status,
                webAccessEnabled = webAccessEnabled,
                mobileAccessEnabled = mobileAccessEnabled,
                maxSchedules = maxSchedules,
                maxBroadcastTargets = maxBroadcastTargets,
                expiresAtEpochMs = expiresAtEpochMs,
                adminNote = adminNote,
                userGroupId = userGroupId,
                userGroupName = userGroupName,
                broadcastEnabled = broadcastEnabled,
                reportsPollsEnabled = reportsPollsEnabled,
                cloudSyncEnabled = cloudSyncEnabled
            )
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Updated subscription for ${user.displayName.ifBlank { user.email }}") }
                .onFailure { err -> _events.tryEmit("Update failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun adminSaveUserGroup(group: UserGroup) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.saveUserGroup(group)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Saved User Group \"${group.name}\"") }
                .onFailure { err -> _events.tryEmit("Save User Group failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun adminDeleteUserGroup(groupId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.deleteUserGroup(groupId)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Deleted User Group") }
                .onFailure { err -> _events.tryEmit("Delete group failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun adminAssignUserGroupToClient(user: UserSubscription, group: UserGroup) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.applyUserGroupToSubscriber(user.userId, group)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess {
                _events.tryEmit("Assigned ${user.displayName.ifBlank { user.email }} to group \"${group.name}\"")
            }.onFailure { err ->
                _events.tryEmit("Assign group failed: ${err.localizedMessage ?: "Error"}")
            }
        }
    }

    fun adminApplyGroupToAllMembers(group: UserGroup) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.applyUserGroupToAllMembers(group)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { count ->
                _events.tryEmit("Applied \"${group.name}\" options to $count client(s)")
            }.onFailure { err ->
                _events.tryEmit("Bulk apply failed: ${err.localizedMessage ?: "Error"}")
            }
        }
    }

    fun adminExtendSubscriberDays(user: UserSubscription, extraDays: Long) {
        val now = System.currentTimeMillis()
        val base = if (user.expiresAtEpochMs > now) user.expiresAtEpochMs else now
        val newExpiry = base + extraDays * 86_400_000L
        adminUpdateSubscriber(
            user = user,
            planId = user.planId,
            planName = user.planName,
            status = SubscriptionStatus.ACTIVE,
            webAccessEnabled = user.webAccessEnabled,
            mobileAccessEnabled = true,
            maxSchedules = user.maxSchedules.coerceAtLeast(3L),
            maxBroadcastTargets = user.maxBroadcastTargets.coerceAtLeast(5L),
            expiresAtEpochMs = newExpiry,
            adminNote = user.adminNote
        )
    }

    fun adminSavePlan(plan: SubscriptionPlan) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.saveSubscriptionPlan(plan)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Saved plan \"${plan.name}\" (₹${plan.priceInr})") }
                .onFailure { err -> _events.tryEmit("Save plan failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun adminDeletePlan(planId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.deleteSubscriptionPlan(planId)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Deleted subscription plan") }
                .onFailure { err -> _events.tryEmit("Delete failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun adminSaveBillingConfig(config: BillingConfig) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAdminBusy = true) }
            val res = repository.saveBillingConfig(config)
            _uiState.update { it.copy(isAdminBusy = false) }
            res.onSuccess { _events.tryEmit("Saved Indian payment gateway settings") }
                .onFailure { err -> _events.tryEmit("Save config failed: ${err.localizedMessage ?: "Error"}") }
        }
    }

    fun cancelStreamsForSignOut() {
        streamJobs.forEach { it.cancel() }
        streamJobs.clear()
    }

    override fun onCleared() {
        super.onCleared()
        cancelStreamsForSignOut()
    }

    private companion object {
        const val TAG = "SubscriptionVM"
    }
}
