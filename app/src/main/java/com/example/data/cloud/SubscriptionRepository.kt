package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.HolidayDateEntity
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.ReminderScheduleEntity
import com.example.data.local.TeamMemberEntity
import com.example.data.local.TelegramGroupEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Authenticated Firestore repository managing multi-user SaaS subscriptions, Indian payment orders,
 * editable subscription plans, public billing gateway settings, and Admin controls.
 *
 * CRITICAL: Always connects to the provisioned named Firestore database (`R.string.firestore_database_id`),
 * NEVER the unprovisioned `(default)` database.
 */
class SubscriptionRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun checkIsAdmin(uid: String, email: String?, emailVerified: Boolean): Boolean {
        if (uid.isBlank()) return false
        if (emailVerified && email.equals(DefaultSubscriptionCatalog.BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true)) {
            return true
        }
        return try {
            val doc = db.collection("admins").document(uid).get().await()
            doc.exists()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "admins/$uid")
            false
        }
    }

    /**
     * Ensures the authenticated Google user has a Firestore `/users/{uid}` subscription record.
     * Regular users are strictly bounded by firestore.rules to a 7-day Starter Trial on self-creation.
     */
    suspend fun ensureUserSubscription(
        uid: String,
        email: String,
        displayName: String,
        isAdmin: Boolean
    ): Result<UserSubscription> {
        val path = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Authenticated user mismatch." }
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val existing = snap.toObject(UserSubscription::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                if (existing != null) {
                    val cleanName = displayName.trim().ifBlank { existing.displayName.ifBlank { "TelePulse User" } }.take(120)
                    val cleanEmail = email.trim().ifBlank { existing.email }.take(160)
                    if (cleanName != existing.displayName || cleanEmail != existing.email) {
                        docRef.update(
                            mapOf(
                                "displayName" to cleanName,
                                "email" to cleanEmail,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    return Result.success(existing.copy(displayName = cleanName, email = cleanEmail))
                }
            }

            val now = System.currentTimeMillis()
            val cleanName = displayName.trim().ifBlank { email.substringBefore("@").ifBlank { "Subscriber" } }.take(120)
            val cleanEmail = email.trim().take(160)

            val payload = if (isAdmin) {
                mapOf(
                    "userId" to uid,
                    "email" to cleanEmail,
                    "displayName" to cleanName,
                    "planId" to "business_yearly",
                    "planName" to "Admin Unlimited",
                    "subscriptionStatus" to SubscriptionStatus.ACTIVE.name,
                    "webAccessEnabled" to true,
                    "mobileAccessEnabled" to true,
                    "maxSchedules" to 500L,
                    "maxBroadcastTargets" to 200L,
                    "expiresAtEpochMs" to (now + 3650L * 86_400_000L),
                    "lastPaymentGateway" to "ADMIN_GRANT",
                    "adminNote" to "Super Admin account",
                    "userGroupId" to "enterprise_clients",
                    "userGroupName" to "Enterprise Clients",
                    "broadcastEnabled" to true,
                    "reportsPollsEnabled" to true,
                    "cloudSyncEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                mapOf(
                    "userId" to uid,
                    "email" to cleanEmail,
                    "displayName" to cleanName,
                    "planId" to "free_trial",
                    "planName" to "Starter Trial",
                    "subscriptionStatus" to SubscriptionStatus.TRIAL.name,
                    "webAccessEnabled" to false,
                    "mobileAccessEnabled" to true,
                    "maxSchedules" to 3L,
                    "maxBroadcastTargets" to 5L,
                    "expiresAtEpochMs" to (now + 7L * 86_400_000L),
                    "userGroupId" to "starter_clients",
                    "userGroupName" to "Starter Clients",
                    "broadcastEnabled" to true,
                    "reportsPollsEnabled" to true,
                    "cloudSyncEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            docRef.set(payload).await()
            val created = docRef.get().await()
                .toObject(UserSubscription::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: UserSubscription(
                    id = uid,
                    userId = uid,
                    email = cleanEmail,
                    displayName = cleanName
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeUserSubscription(uid: String): Flow<UserSubscription?> = flow {
        require(uid.isNotBlank()) { "UID cannot be blank" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserSubscription::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeActivePlans(): Flow<List<SubscriptionPlan>> = flow {
        val uid = requireUserId()
        val path = "subscription_plans"
        emitAll(
            db.collection(path)
                .whereEqualTo("active", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(SubscriptionPlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.sortOrder }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeBillingConfig(): Flow<BillingConfig> = flow {
        val uid = requireUserId()
        val path = "app_config/billing"
        emitAll(
            db.collection("app_config").document("billing")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(BillingConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: BillingConfig()
                    } else {
                        BillingConfig()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeUserPaymentOrders(uid: String): Flow<List<PaymentOrder>> = flow {
        require(uid.isNotBlank()) { "UID cannot be blank" }
        val path = "payment_orders"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(PaymentOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- Admin Realtime Streams ---

    fun observeAllSubscribersForAdmin(): Flow<List<UserSubscription>> = flow {
        val uid = requireUserId()
        val path = "users"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserSubscription::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllPaymentOrdersForAdmin(): Flow<List<PaymentOrder>> = flow {
        val uid = requireUserId()
        val path = "payment_orders"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(PaymentOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllPlansForAdmin(): Flow<List<SubscriptionPlan>> = flow {
        val uid = requireUserId()
        val path = "subscription_plans"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(SubscriptionPlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.sortOrder }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- One-Shot Snapshots for Web Panel / Admin Portal ---

    suspend fun getUserSubscriptionSnapshot(uid: String): UserSubscription? {
        if (uid.isBlank()) return null
        return try {
            db.collection("users").document(uid).get().await()
                .toObject(UserSubscription::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "users/$uid")
            null
        }
    }

    suspend fun getActivePlansSnapshot(): List<SubscriptionPlan> {
        return try {
            val list = db.collection("subscription_plans")
                .whereEqualTo("active", true)
                .get().await()
                .toObjects(SubscriptionPlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedBy { it.sortOrder }
            list.ifEmpty { DefaultSubscriptionCatalog.defaultPlans() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "subscription_plans")
            DefaultSubscriptionCatalog.defaultPlans()
        }
    }

    suspend fun getBillingConfigSnapshot(): BillingConfig {
        return try {
            db.collection("app_config").document("billing").get().await()
                .toObject(BillingConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: BillingConfig()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "app_config/billing")
            BillingConfig()
        }
    }

    suspend fun getUserPaymentOrdersSnapshot(uid: String): List<PaymentOrder> {
        if (uid.isBlank()) return emptyList()
        return try {
            db.collection("payment_orders")
                .whereEqualTo("userId", uid)
                .get().await()
                .toObjects(PaymentOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedByDescending { it.createdAt?.seconds ?: 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "payment_orders")
            emptyList()
        }
    }

    suspend fun getAllSubscribersSnapshot(): List<UserSubscription> {
        return try {
            db.collection("users").get().await()
                .toObjects(UserSubscription::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedByDescending { it.updatedAt?.seconds ?: 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users")
            emptyList()
        }
    }

    suspend fun getAllPaymentOrdersSnapshot(): List<PaymentOrder> {
        return try {
            db.collection("payment_orders").get().await()
                .toObjects(PaymentOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedByDescending { it.createdAt?.seconds ?: 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "payment_orders")
            emptyList()
        }
    }

    suspend fun getAllPlansSnapshot(): List<SubscriptionPlan> {
        return try {
            db.collection("subscription_plans").get().await()
                .toObjects(SubscriptionPlan::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedBy { it.sortOrder }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "subscription_plans")
            emptyList()
        }
    }

    // --- Subscriber Checkout Writes ---

    suspend fun createPaymentOrder(
        plan: SubscriptionPlan,
        gateway: PaymentGatewayType,
        gatewayOrderId: String,
        paymentUrl: String,
        userEmail: String,
        userName: String
    ): Result<PaymentOrder> {
        val orderId = "ord_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "payment_orders/$orderId"
        return try {
            val uid = requireUserId()
            require(plan.priceInr in 1L..500_000L) { "Plan price must be between ₹1 and ₹500,000." }
            val cleanOrderId = gatewayOrderId.trim().ifBlank { orderId }.take(160)
            val cleanPlanId = sanitizeDocId(plan.id.ifBlank { "pro_monthly" })
            val payload = linkedMapOf<String, Any?>(
                "userId" to uid,
                "userEmail" to userEmail.trim().take(160),
                "userName" to userName.trim().ifBlank { "Subscriber" }.take(120),
                "planId" to cleanPlanId,
                "planName" to plan.name.trim().ifBlank { "Subscription" }.take(80),
                "durationDays" to plan.durationDays.coerceIn(1L, 3650L),
                "amountInr" to plan.priceInr.coerceIn(1L, 500_000L),
                "gateway" to gateway.name,
                "status" to PaymentOrderStatus.PENDING.name,
                "gatewayOrderId" to cleanOrderId,
                "paymentUrl" to paymentUrl.trim().take(1000).takeIf { it.isNotEmpty() },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("payment_orders").document(orderId).set(payload).await()
            val created = db.collection("payment_orders").document(orderId).get().await()
                .toObject(PaymentOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: PaymentOrder(
                    id = orderId,
                    userId = uid,
                    userEmail = userEmail,
                    userName = userName,
                    planId = cleanPlanId,
                    planName = plan.name,
                    durationDays = plan.durationDays,
                    amountInr = plan.priceInr,
                    gateway = gateway.name,
                    status = PaymentOrderStatus.PENDING.name,
                    gatewayOrderId = cleanOrderId,
                    paymentUrl = paymentUrl
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun submitPaymentReference(
        orderId: String,
        gatewayRef: String,
        payerUpiOrNote: String
    ): Result<Unit> {
        val path = "payment_orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Order ID is required." }
            val cleanRef = gatewayRef.trim().take(160)
            require(cleanRef.length >= 4) { "Enter a valid Payment ID or 12-digit UPI UTR reference." }
            val updates = linkedMapOf<String, Any?>(
                "status" to PaymentOrderStatus.SUBMITTED.name,
                "gatewayRef" to cleanRef,
                "payerUpiOrNote" to payerUpiOrNote.trim().take(200),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("payment_orders").document(orderId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Admin Mutations ---

    suspend fun seedDefaultsIfEmptyForAdmin(): Result<Unit> {
        return try {
            requireUserId()
            val plansSnap = db.collection("subscription_plans").get().await()
            if (plansSnap.isEmpty) {
                for (plan in DefaultSubscriptionCatalog.defaultPlans()) {
                    saveSubscriptionPlan(plan).getOrThrow()
                }
            }
            val groupsSnap = db.collection("user_groups").get().await()
            if (groupsSnap.isEmpty) {
                for (group in DefaultSubscriptionCatalog.defaultUserGroups()) {
                    saveUserGroup(group).getOrThrow()
                }
            }
            val configRef = db.collection("app_config").document("billing")
            if (!configRef.get().await().exists()) {
                saveBillingConfig(
                    BillingConfig(
                        merchantName = "ZERONE Tech",
                        upiVpa = "",
                        upiEnabled = true,
                        razorpayEnabled = false,
                        payuEnabled = true,
                        payuTestMode = true,
                        supportEmail = auth.currentUser?.email ?: DefaultSubscriptionCatalog.BOOTSTRAPPED_ADMIN_EMAIL,
                        trialDays = 7L
                    )
                ).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "subscription_plans")
            Result.failure(e)
        }
    }

    suspend fun approvePaymentAndActivateSubscription(
        order: PaymentOrder,
        adminEmail: String,
        remark: String
    ): Result<Unit> {
        val orderPath = "payment_orders/${order.id}"
        return try {
            requireUserId()
            require(order.id.isNotBlank() && order.userId.isNotBlank()) { "Invalid payment order." }

            val planDoc = db.collection("subscription_plans").document(order.planId).get().await()
                .toObject(SubscriptionPlan::class.java)
            val fallbackPlan = DefaultSubscriptionCatalog.defaultPlans().firstOrNull { it.id == order.planId }
            val resolvedPlan = planDoc ?: fallbackPlan

            val userDoc = db.collection("users").document(order.userId).get().await()
                .toObject(UserSubscription::class.java)

            val now = System.currentTimeMillis()
            val baseTime = if (userDoc != null && userDoc.expiresAtEpochMs > now && userDoc.statusEnum() == SubscriptionStatus.ACTIVE) {
                userDoc.expiresAtEpochMs
            } else {
                now
            }
            val durationDays = (resolvedPlan?.durationDays ?: order.durationDays).coerceIn(1L, 3650L)
            val newExpiry = baseTime + durationDays * 86_400_000L

            val batch = db.batch()
            val orderRef = db.collection("payment_orders").document(order.id)
            batch.update(
                orderRef,
                mapOf(
                    "status" to PaymentOrderStatus.APPROVED.name,
                    "reviewedByEmail" to adminEmail.trim().take(160),
                    "adminRemark" to remark.trim().ifBlank { "Payment verified & subscription activated" }.take(400),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            val userRef = db.collection("users").document(order.userId)
            val webAccess = resolvedPlan?.webAccessEnabled ?: true
            val mobileAccess = resolvedPlan?.mobileAccessEnabled ?: true
            val maxSchedules = (resolvedPlan?.maxSchedules ?: 25L).coerceIn(1L, 5000L)
            val maxTargets = (resolvedPlan?.maxBroadcastTargets ?: 50L).coerceIn(1L, 500L)
            val paymentRefLabel = order.gatewayRef.ifBlank { order.gatewayOrderId }.take(160)

            if (userDoc != null) {
                batch.update(
                    userRef,
                    mapOf(
                        "planId" to sanitizeDocId(order.planId),
                        "planName" to (resolvedPlan?.name ?: order.planName).take(80),
                        "subscriptionStatus" to SubscriptionStatus.ACTIVE.name,
                        "webAccessEnabled" to webAccess,
                        "mobileAccessEnabled" to mobileAccess,
                        "maxSchedules" to maxSchedules,
                        "maxBroadcastTargets" to maxTargets,
                        "expiresAtEpochMs" to newExpiry,
                        "lastPaymentGateway" to order.gateway.take(40),
                        "lastPaymentRef" to paymentRefLabel,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    userRef,
                    mapOf(
                        "userId" to order.userId,
                        "email" to order.userEmail.take(160),
                        "displayName" to order.userName.ifBlank { "Subscriber" }.take(120),
                        "planId" to sanitizeDocId(order.planId),
                        "planName" to (resolvedPlan?.name ?: order.planName).take(80),
                        "subscriptionStatus" to SubscriptionStatus.ACTIVE.name,
                        "webAccessEnabled" to webAccess,
                        "mobileAccessEnabled" to mobileAccess,
                        "maxSchedules" to maxSchedules,
                        "maxBroadcastTargets" to maxTargets,
                        "expiresAtEpochMs" to newExpiry,
                        "lastPaymentGateway" to order.gateway.take(40),
                        "lastPaymentRef" to paymentRefLabel,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, orderPath)
            Result.failure(e)
        }
    }

    suspend fun rejectPaymentOrder(
        orderId: String,
        adminEmail: String,
        reason: String
    ): Result<Unit> {
        val path = "payment_orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Order ID required" }
            db.collection("payment_orders").document(orderId).update(
                mapOf(
                    "status" to PaymentOrderStatus.REJECTED.name,
                    "reviewedByEmail" to adminEmail.trim().take(160),
                    "adminRemark" to reason.trim().ifBlank { "Payment could not be verified" }.take(400),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserSubscriptionByAdmin(
        targetUserId: String,
        planId: String,
        planName: String,
        status: SubscriptionStatus,
        webAccessEnabled: Boolean,
        mobileAccessEnabled: Boolean,
        maxSchedules: Long,
        maxBroadcastTargets: Long,
        expiresAtEpochMs: Long,
        adminNote: String,
        userGroupId: String? = null,
        userGroupName: String? = null,
        broadcastEnabled: Boolean? = null,
        reportsPollsEnabled: Boolean? = null,
        cloudSyncEnabled: Boolean? = null
    ): Result<Unit> {
        val path = "users/$targetUserId"
        return try {
            requireUserId()
            require(targetUserId.isNotBlank()) { "Target user ID required" }
            val updates = linkedMapOf<String, Any>(
                "planId" to sanitizeDocId(planId),
                "planName" to planName.trim().ifBlank { "Custom Plan" }.take(80),
                "subscriptionStatus" to status.name,
                "webAccessEnabled" to webAccessEnabled,
                "mobileAccessEnabled" to mobileAccessEnabled,
                "maxSchedules" to maxSchedules.coerceIn(0L, 5000L),
                "maxBroadcastTargets" to maxBroadcastTargets.coerceIn(0L, 500L),
                "expiresAtEpochMs" to expiresAtEpochMs.coerceAtLeast(0L),
                "adminNote" to adminNote.trim().take(500),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!userGroupId.isNullOrBlank()) {
                updates["userGroupId"] = sanitizeDocId(userGroupId)
            }
            if (!userGroupName.isNullOrBlank()) {
                updates["userGroupName"] = userGroupName.trim().take(80)
            }
            if (broadcastEnabled != null) {
                updates["broadcastEnabled"] = broadcastEnabled
            }
            if (reportsPollsEnabled != null) {
                updates["reportsPollsEnabled"] = reportsPollsEnabled
            }
            if (cloudSyncEnabled != null) {
                updates["cloudSyncEnabled"] = cloudSyncEnabled
            }
            db.collection("users").document(targetUserId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- User Groups (Option Control per Client Group) ---

    fun observeUserGroups(): Flow<List<UserGroup>> = flow {
        val uid = requireUserId()
        val path = "user_groups"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserGroup::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.sortOrder }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getUserGroupsSnapshot(): List<UserGroup> {
        return try {
            val list = db.collection("user_groups").get().await()
                .toObjects(UserGroup::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedBy { it.sortOrder }
            list.ifEmpty { DefaultSubscriptionCatalog.defaultUserGroups() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "user_groups")
            DefaultSubscriptionCatalog.defaultUserGroups()
        }
    }

    suspend fun saveUserGroup(group: UserGroup): Result<Unit> {
        val docId = sanitizeDocId(
            group.id.ifBlank {
                group.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank {
                    "group_${System.currentTimeMillis()}"
                }
            }
        )
        val path = "user_groups/$docId"
        return try {
            requireUserId()
            val ref = db.collection("user_groups").document(docId)
            val existing = ref.get().await()
            val common = mapOf(
                "name" to group.name.trim().ifBlank { "Client Group" }.take(80),
                "description" to group.description.trim().take(240),
                "webPanelEnabled" to group.webPanelEnabled,
                "mobileAppEnabled" to group.mobileAppEnabled,
                "broadcastEnabled" to group.broadcastEnabled,
                "reportsPollsEnabled" to group.reportsPollsEnabled,
                "cloudSyncEnabled" to group.cloudSyncEnabled,
                "maxSchedules" to group.maxSchedules.coerceIn(1L, 5000L),
                "maxBroadcastTargets" to group.maxBroadcastTargets.coerceIn(1L, 500L),
                "sortOrder" to group.sortOrder.coerceIn(0L, 100L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                ref.update(common).await()
            } else {
                ref.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteUserGroup(groupId: String): Result<Unit> {
        val cleanId = sanitizeDocId(groupId)
        val path = "user_groups/$cleanId"
        return try {
            requireUserId()
            db.collection("user_groups").document(cleanId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun applyUserGroupToSubscriber(targetUserId: String, group: UserGroup): Result<Unit> {
        val path = "users/$targetUserId"
        return try {
            requireUserId()
            require(targetUserId.isNotBlank()) { "Target user ID required" }
            val cleanGroupId = sanitizeDocId(group.id.ifBlank { group.name })
            db.collection("users").document(targetUserId).update(
                mapOf(
                    "userGroupId" to cleanGroupId,
                    "userGroupName" to group.name.trim().ifBlank { "Client Group" }.take(80),
                    "webAccessEnabled" to group.webPanelEnabled,
                    "mobileAccessEnabled" to group.mobileAppEnabled,
                    "broadcastEnabled" to group.broadcastEnabled,
                    "reportsPollsEnabled" to group.reportsPollsEnabled,
                    "cloudSyncEnabled" to group.cloudSyncEnabled,
                    "maxSchedules" to group.maxSchedules.coerceIn(1L, 5000L),
                    "maxBroadcastTargets" to group.maxBroadcastTargets.coerceIn(1L, 500L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun applyUserGroupToAllMembers(group: UserGroup): Result<Int> {
        val cleanGroupId = sanitizeDocId(group.id.ifBlank { group.name })
        return try {
            requireUserId()
            val members = db.collection("users")
                .whereEqualTo("userGroupId", cleanGroupId)
                .get().await()
            if (members.isEmpty) return Result.success(0)
            val batch = db.batch()
            for (doc in members.documents) {
                batch.update(
                    doc.reference,
                    mapOf(
                        "userGroupName" to group.name.trim().ifBlank { "Client Group" }.take(80),
                        "webAccessEnabled" to group.webPanelEnabled,
                        "mobileAccessEnabled" to group.mobileAppEnabled,
                        "broadcastEnabled" to group.broadcastEnabled,
                        "reportsPollsEnabled" to group.reportsPollsEnabled,
                        "cloudSyncEnabled" to group.cloudSyncEnabled,
                        "maxSchedules" to group.maxSchedules.coerceIn(1L, 5000L),
                        "maxBroadcastTargets" to group.maxBroadcastTargets.coerceIn(1L, 500L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(members.size())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users")
            Result.failure(e)
        }
    }

    // --- Cloud TeleSchedule Sync (/users/{uid}/cloud_schedules/{scheduleId}) ---

    fun observeCloudSchedules(uid: String): Flow<List<CloudScheduleRecord>> = flow {
        require(uid.isNotBlank()) { "UID cannot be blank" }
        val path = "users/$uid/cloud_schedules"
        emitAll(
            db.collection("users").document(uid).collection("cloud_schedules")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(CloudScheduleRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.localId }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getAllCloudSchedulesSnapshot(uid: String): List<CloudScheduleRecord> {
        if (uid.isBlank()) return emptyList()
        return try {
            db.collection("users").document(uid).collection("cloud_schedules")
                .get().await()
                .toObjects(CloudScheduleRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedBy { it.localId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$uid/cloud_schedules")
            emptyList()
        }
    }

    suspend fun upsertCloudSchedule(uid: String, entity: ReminderScheduleEntity): Result<Unit> {
        if (uid.isBlank() || entity.id <= 0L) return Result.success(Unit)
        val docId = "sch_${entity.id}"
        val path = "users/$uid/cloud_schedules/$docId"
        return try {
            val activeUid = auth.currentUser?.uid
            if (activeUid.isNullOrBlank()) return Result.success(Unit)
            val ref = db.collection("users").document(uid).collection("cloud_schedules").document(docId)
            val existing = ref.get().await()
            val safeUnit = entity.intervalUnit.uppercase().takeIf { it in listOf("MINUTES", "HOURS", "DAYS", "WEEKS") } ?: "DAYS"
            val safeParseMode = entity.parseMode.uppercase().takeIf { it in listOf("NONE", "HTML", "MARKDOWN_V2") } ?: "NONE"
            val common = mapOf(
                "userId" to uid,
                "localId" to entity.id.coerceAtLeast(0L),
                "title" to entity.title.trim().ifBlank { "Untitled Schedule" }.take(160),
                "message" to entity.message.trim().ifBlank { "Scheduled reminder" }.take(4096),
                "scheduleType" to entity.scheduleType.trim().ifBlank { "REMINDER" }.take(40),
                "chatIdOverride" to entity.chatIdOverride.trim().take(64),
                "intervalValue" to entity.intervalValue.coerceIn(1L, 3650L),
                "intervalUnit" to safeUnit,
                "startHour" to entity.startHour.coerceIn(0, 23),
                "startMinute" to entity.startMinute.coerceIn(0, 59),
                "activeDaysCsv" to entity.activeDaysCsv.trim().take(32),
                "parseMode" to safeParseMode,
                "silentNotification" to entity.silentNotification,
                "autoPin" to entity.autoPin,
                "deletePreviousMessage" to entity.deletePreviousMessage,
                "actionButtonsSerialized" to entity.actionButtonsSerialized.trim().take(512),
                "pollOptionsSerialized" to entity.pollOptionsSerialized.trim().take(1024),
                "pollIsAnonymous" to entity.pollIsAnonymous,
                "pollAllowsMultipleAnswers" to entity.pollAllowsMultipleAnswers,
                "enabled" to entity.isEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                ref.update(common).await()
            } else {
                ref.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudSchedule(uid: String, localId: Long): Result<Unit> {
        if (uid.isBlank() || localId <= 0L) return Result.success(Unit)
        val docId = "sch_$localId"
        val path = "users/$uid/cloud_schedules/$docId"
        return try {
            if (auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
            val col = db.collection("users").document(uid).collection("cloud_schedules")
            col.document(docId).delete().await()
            runCatching { col.document("sched_$localId").delete().await() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Synced Workspace Collections (Bot Config, Groups, Templates, Holidays, Team Roster) ---

    suspend fun saveCloudTelegramConfig(uid: String, botToken: String, defaultChatId: String): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid != uid) return Result.success(Unit)
        val path = "users/$uid/private_cloud_config/telegram"
        return try {
            db.collection("users").document(uid)
                .collection("private_cloud_config").document("telegram")
                .set(
                    mapOf(
                        "botToken" to botToken.trim().take(128),
                        "defaultChatId" to defaultChatId.trim().take(64),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun getCloudTelegramConfig(uid: String): CloudTelegramConfig? {
        if (uid.isBlank() || auth.currentUser?.uid != uid) return null
        return try {
            val snap = db.collection("users").document(uid)
                .collection("private_cloud_config").document("telegram").get().await()
            if (snap.exists()) snap.toObject(CloudTelegramConfig::class.java) else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getAllCloudGroupsSnapshot(uid: String): List<CloudGroupRecord> {
        if (uid.isBlank()) return emptyList()
        return try {
            db.collection("users").document(uid).collection("cloud_groups").get().await()
                .toObjects(CloudGroupRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun upsertCloudGroup(uid: String, entity: TelegramGroupEntity): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("grp_${entity.chatId}")
        return try {
            db.collection("users").document(uid).collection("cloud_groups").document(docId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "name" to entity.name.trim().ifBlank { "Recipient" }.take(100),
                        "chatId" to entity.chatId.trim().take(64),
                        "targetType" to if (entity.targetType.equals("INDIVIDUAL", true)) "INDIVIDUAL" else "GROUP",
                        "topicId" to (entity.topicId ?: 0).coerceAtLeast(0),
                        "topicName" to entity.topicName.trim().take(80),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCloudGroup(uid: String, chatId: String): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("grp_$chatId")
        return try {
            db.collection("users").document(uid).collection("cloud_groups").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllCloudTemplatesSnapshot(uid: String): List<CloudTemplateRecord> {
        if (uid.isBlank()) return emptyList()
        return try {
            db.collection("users").document(uid).collection("cloud_templates").get().await()
                .toObjects(CloudTemplateRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun upsertCloudTemplate(uid: String, entity: MessageTemplateEntity): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("tpl_${entity.name.lowercase()}")
        val safeMode = entity.parseMode.uppercase().takeIf { it in listOf("NONE", "HTML", "MARKDOWN_V2") } ?: "NONE"
        return try {
            db.collection("users").document(uid).collection("cloud_templates").document(docId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "name" to entity.name.trim().ifBlank { "Template" }.take(100),
                        "category" to entity.category.trim().ifBlank { "Office" }.take(48),
                        "body" to entity.body.trim().take(4096),
                        "parseMode" to safeMode,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCloudTemplate(uid: String, templateName: String): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("tpl_${templateName.lowercase()}")
        return try {
            db.collection("users").document(uid).collection("cloud_templates").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllCloudHolidaysSnapshot(uid: String): List<CloudHolidayRecord> {
        if (uid.isBlank()) return emptyList()
        return try {
            db.collection("users").document(uid).collection("cloud_holidays").get().await()
                .toObjects(CloudHolidayRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun upsertCloudHoliday(uid: String, entity: HolidayDateEntity): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("hol_${entity.dateIso.replace('-', '_')}")
        return try {
            db.collection("users").document(uid).collection("cloud_holidays").document(docId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "dateIso" to entity.dateIso.trim().take(16),
                        "label" to entity.label.trim().ifBlank { "Holiday" }.take(100),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCloudHoliday(uid: String, dateIso: String): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("hol_${dateIso.replace('-', '_')}")
        return try {
            db.collection("users").document(uid).collection("cloud_holidays").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllCloudTeamMembersSnapshot(uid: String): List<CloudTeamMemberRecord> {
        if (uid.isBlank()) return emptyList()
        return try {
            db.collection("users").document(uid).collection("cloud_team_members").get().await()
                .toObjects(CloudTeamMemberRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun upsertCloudTeamMember(uid: String, entity: TeamMemberEntity): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("mem_${entity.telegramUserId}")
        return try {
            db.collection("users").document(uid).collection("cloud_team_members").document(docId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "name" to entity.name.trim().ifBlank { "Member" }.take(100),
                        "telegramUserId" to entity.telegramUserId.trim().take(64),
                        "username" to entity.username.trim().take(64),
                        "department" to entity.department.trim().take(64),
                        "isActive" to entity.isActive,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCloudTeamMember(uid: String, telegramUserId: String): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return Result.success(Unit)
        val docId = sanitizeDocId("mem_$telegramUserId")
        return try {
            db.collection("users").document(uid).collection("cloud_team_members").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveSubscriptionPlan(plan: SubscriptionPlan): Result<Unit> {
        val docId = sanitizeDocId(
            plan.id.ifBlank {
                plan.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank {
                    "plan_${System.currentTimeMillis()}"
                }
            }
        )
        val path = "subscription_plans/$docId"
        return try {
            requireUserId()
            val ref = db.collection("subscription_plans").document(docId)
            val existing = ref.get().await()
            val cleanName = plan.name.trim().ifBlank { "Plan" }.take(80)
            val cleanTagline = plan.tagline.trim().take(200)
            val cleanFeatures = plan.featuresCsv.trim().take(1000)

            if (existing.exists()) {
                ref.update(
                    mapOf(
                        "name" to cleanName,
                        "tagline" to cleanTagline,
                        "priceInr" to plan.priceInr.coerceIn(0L, 500_000L),
                        "durationDays" to plan.durationDays.coerceIn(1L, 3650L),
                        "webAccessEnabled" to plan.webAccessEnabled,
                        "mobileAccessEnabled" to plan.mobileAccessEnabled,
                        "maxSchedules" to plan.maxSchedules.coerceIn(1L, 5000L),
                        "maxBroadcastTargets" to plan.maxBroadcastTargets.coerceIn(1L, 500L),
                        "featuresCsv" to cleanFeatures,
                        "active" to plan.active,
                        "sortOrder" to plan.sortOrder.coerceIn(0L, 100L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "name" to cleanName,
                        "tagline" to cleanTagline,
                        "priceInr" to plan.priceInr.coerceIn(0L, 500_000L),
                        "durationDays" to plan.durationDays.coerceIn(1L, 3650L),
                        "webAccessEnabled" to plan.webAccessEnabled,
                        "mobileAccessEnabled" to plan.mobileAccessEnabled,
                        "maxSchedules" to plan.maxSchedules.coerceIn(1L, 5000L),
                        "maxBroadcastTargets" to plan.maxBroadcastTargets.coerceIn(1L, 500L),
                        "featuresCsv" to cleanFeatures,
                        "active" to plan.active,
                        "sortOrder" to plan.sortOrder.coerceIn(0L, 100L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSubscriptionPlan(planId: String): Result<Unit> {
        val cleanId = sanitizeDocId(planId)
        val path = "subscription_plans/$cleanId"
        return try {
            requireUserId()
            db.collection("subscription_plans").document(cleanId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveBillingConfig(config: BillingConfig): Result<Unit> {
        val path = "app_config/billing"
        return try {
            requireUserId()
            val ref = db.collection("app_config").document("billing")
            val existing = ref.get().await()
            val cleanQr = config.upiQrImageDataUrl.trim()
            val validQr = if (cleanQr.isEmpty() || (cleanQr.length <= 450_000 && Regex("^data:image/(png|jpeg|jpg|webp);base64,[A-Za-z0-9+/=]+$").matches(cleanQr))) {
                cleanQr
            } else {
                ""
            }
            val common = mapOf(
                "merchantName" to config.merchantName.trim().ifBlank { "ZERONE Tech" }.take(100),
                "upiVpa" to config.upiVpa.trim().take(120),
                "upiQrImageDataUrl" to validQr,
                "upiEnabled" to config.upiEnabled,
                "razorpayEnabled" to config.razorpayEnabled,
                "payuEnabled" to config.payuEnabled,
                "payuTestMode" to config.payuTestMode,
                "supportEmail" to config.supportEmail.trim().take(160),
                "trialDays" to config.trialDays.coerceIn(0L, 90L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                ref.update(common).await()
            } else {
                ref.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "item_${System.currentTimeMillis()}" }
    }
}
