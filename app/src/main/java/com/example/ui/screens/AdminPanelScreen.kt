package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.cloud.BillingConfig
import com.example.data.cloud.PaymentGatewayType
import com.example.data.cloud.PaymentOrder
import com.example.data.cloud.PaymentOrderStatus
import com.example.data.cloud.SubscriptionPlan
import com.example.data.cloud.SubscriptionStatus
import com.example.data.cloud.UserGroup
import com.example.data.cloud.UserSubscription
import com.example.ui.SubscriptionUiState
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.DeepOceanNavy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald
import com.example.webpanel.QrCodeMatrix
import com.example.webpanel.WebPanelState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    subState: SubscriptionUiState,
    webPanelState: WebPanelState,
    onStartWebPanel: () -> Unit,
    onRegenerateAdminPin: () -> Unit,
    onApprovePayment: (PaymentOrder, String) -> Unit,
    onRejectPayment: (String, String) -> Unit,
    onVerifyRazorpayOrder: (PaymentOrder) -> Unit,
    onUpdateSubscriber: (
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
        userGroupId: String?,
        userGroupName: String?,
        broadcastEnabled: Boolean?,
        reportsPollsEnabled: Boolean?,
        cloudSyncEnabled: Boolean?
    ) -> Unit,
    onExtendSubscriberDays: (UserSubscription, Long) -> Unit,
    onSaveUserGroup: (UserGroup) -> Unit,
    onDeleteUserGroup: (String) -> Unit,
    onAssignUserGroup: (UserSubscription, UserGroup) -> Unit,
    onApplyGroupToAllMembers: (UserGroup) -> Unit,
    onSavePlan: (SubscriptionPlan) -> Unit,
    onDeletePlan: (String) -> Unit,
    onSaveBillingConfig: (BillingConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var editingUser by remember { mutableStateOf<UserSubscription?>(null) }
    var editingPlan by remember { mutableStateOf<SubscriptionPlan?>(null) }
    var creatingNewPlan by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<UserGroup?>(null) }
    var creatingNewGroup by remember { mutableStateOf(false) }
    var rejectingOrder by remember { mutableStateOf<PaymentOrder?>(null) }

    fun copyText(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch { snackbarHostState.showSnackbar("Copied $label") }
    }

    // Edit subscriber dialog
    val userToEdit = editingUser
    if (userToEdit != null) {
        EditSubscriberDialog(
            user = userToEdit,
            plans = subState.allPlans.ifEmpty { subState.activePlans },
            userGroups = subState.userGroups,
            onSave = { planId, planName, status, web, mobile, maxSch, maxBcast, expires, note, grpId, grpName, bcast, reports, cloud ->
                onUpdateSubscriber(
                    userToEdit, planId, planName, status, web, mobile, maxSch, maxBcast, expires, note,
                    grpId, grpName, bcast, reports, cloud
                )
                editingUser = null
            },
            onDismiss = { editingUser = null }
        )
    }

    // User Group editor dialog
    if (editingGroup != null || creatingNewGroup) {
        EditUserGroupDialog(
            initialGroup = editingGroup,
            onSave = { grp ->
                onSaveUserGroup(grp)
                editingGroup = null
                creatingNewGroup = false
            },
            onDismiss = {
                editingGroup = null
                creatingNewGroup = false
            }
        )
    }

    // Plan editor dialog
    if (editingPlan != null || creatingNewPlan) {
        EditPlanDialog(
            initialPlan = editingPlan,
            onSave = { plan ->
                onSavePlan(plan)
                editingPlan = null
                creatingNewPlan = false
            },
            onDismiss = {
                editingPlan = null
                creatingNewPlan = false
            }
        )
    }

    // Reject order dialog
    val orderToReject = rejectingOrder
    if (orderToReject != null) {
        var reason by remember { mutableStateOf("UTR / payment reference not found in bank statement") }
        AlertDialog(
            onDismissRequest = { rejectingOrder = null },
            title = { Text("Reject Payment Order?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${orderToReject.userEmail} • ₹${orderToReject.amountInr} (${orderToReject.planName})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Rejection Reason") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRejectPayment(orderToReject.id, reason)
                        rejectingOrder = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Reject Order")
                }
            },
            dismissButton = {
                TextButton(onClick = { rejectingOrder = null }) { Text("Cancel") }
            }
        )
    }

    val totalSubscribers = subState.allSubscribers.size
    val activePaidCount = subState.allSubscribers.count {
        it.effectiveStatus() == SubscriptionStatus.ACTIVE && it.planId != "free_trial"
    }
    val pendingPaymentsCount = subState.allPaymentOrders.count {
        it.statusEnum() in listOf(PaymentOrderStatus.PENDING, PaymentOrderStatus.SUBMITTED)
    }
    val totalRevenueInr = subState.allPaymentOrders
        .filter { it.statusEnum() == PaymentOrderStatus.APPROVED }
        .sumOf { it.amountInr }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SaaS Admin Control Panel", fontWeight = FontWeight.ExtraBold)
                        Text(
                            text = "TelePulse Subscriptions & Indian Gateways",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("admin_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                modifier = Modifier.widthIn(max = 760.dp)
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Clients ($totalSubscribers)") },
                    icon = { Icon(Icons.Filled.Group, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("User Groups (${subState.userGroups.size})") },
                    icon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Payments ($pendingPaymentsCount)") },
                    icon = { Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("Plans (${subState.allPlans.size})") },
                    icon = { Icon(Icons.Filled.CurrencyRupee, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    text = { Text("Gateways & Web") },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                when (selectedTab) {
                    0 -> AdminSubscribersTab(
                        subscribers = subState.allSubscribers,
                        userGroups = subState.userGroups,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        totalSubscribers = totalSubscribers,
                        activePaidCount = activePaidCount,
                        pendingPaymentsCount = pendingPaymentsCount,
                        totalRevenueInr = totalRevenueInr,
                        onEditUser = { editingUser = it },
                        onAssignGroup = onAssignUserGroup,
                        onExtendDays = onExtendSubscriberDays,
                        onToggleSuspend = { user ->
                            val nextStatus = if (user.statusEnum() == SubscriptionStatus.SUSPENDED) {
                                SubscriptionStatus.ACTIVE
                            } else {
                                SubscriptionStatus.SUSPENDED
                            }
                            onUpdateSubscriber(
                                user,
                                user.planId,
                                user.planName,
                                nextStatus,
                                user.webAccessEnabled,
                                user.mobileAccessEnabled,
                                user.maxSchedules,
                                user.maxBroadcastTargets,
                                user.expiresAtEpochMs,
                                user.adminNote,
                                user.userGroupId,
                                user.userGroupName,
                                user.broadcastEnabled,
                                user.reportsPollsEnabled,
                                user.cloudSyncEnabled
                            )
                        }
                    )

                    1 -> AdminUserGroupsTab(
                        groups = subState.userGroups,
                        subscribers = subState.allSubscribers,
                        onAddGroup = {
                            editingGroup = null
                            creatingNewGroup = true
                        },
                        onEditGroup = {
                            editingGroup = it
                            creatingNewGroup = false
                        },
                        onApplyToAllMembers = onApplyGroupToAllMembers,
                        onDeleteGroup = onDeleteUserGroup
                    )

                    2 -> AdminPaymentsTab(
                        orders = subState.allPaymentOrders,
                        razorpayConfigured = subState.razorpayConfigured,
                        onVerifyRazorpay = onVerifyRazorpayOrder,
                        onApprove = { order -> onApprovePayment(order, "Approved by Admin") },
                        onReject = { order -> rejectingOrder = order }
                    )

                    3 -> AdminPlansTab(
                        plans = subState.allPlans,
                        onAddPlan = {
                            editingPlan = null
                            creatingNewPlan = true
                        },
                        onEditPlan = {
                            editingPlan = it
                            creatingNewPlan = false
                        },
                        onDeletePlan = onDeletePlan
                    )

                    4 -> AdminGatewaysAndWebTab(
                        subState = subState,
                        webPanelState = webPanelState,
                        onSaveBillingConfig = onSaveBillingConfig,
                        onStartWebPanel = onStartWebPanel,
                        onRegenerateAdminPin = onRegenerateAdminPin,
                        onCopy = ::copyText
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminSubscribersTab(
    subscribers: List<UserSubscription>,
    userGroups: List<UserGroup>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    totalSubscribers: Int,
    activePaidCount: Int,
    pendingPaymentsCount: Int,
    totalRevenueInr: Long,
    onEditUser: (UserSubscription) -> Unit,
    onAssignGroup: (UserSubscription, UserGroup) -> Unit,
    onExtendDays: (UserSubscription, Long) -> Unit,
    onToggleSuspend: (UserSubscription) -> Unit
) {
    val filtered = remember(subscribers, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) subscribers
        else subscribers.filter {
            it.email.lowercase().contains(q) ||
                it.displayName.lowercase().contains(q) ||
                it.planName.lowercase().contains(q) ||
                it.userGroupName.lowercase().contains(q) ||
                it.subscriptionStatus.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "kpi_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    AdminKpiCard("Total Clients", "$totalSubscribers", ElectricCyan, Modifier.weight(1f))
                    AdminKpiCard("Active Paid", "$activePaidCount", PulseEmerald, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    AdminKpiCard("Pending Orders", "$pendingPaymentsCount", CautionAmber, Modifier.weight(1f))
                    AdminKpiCard("Total Revenue", "₹$totalRevenueInr", PulseEmerald, Modifier.weight(1f))
                }
            }
        }

        item(key = "search_box") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search by email, name, plan, group, or status...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_subscriber_search")
            )
        }

        if (filtered.isEmpty()) {
            item(key = "empty_subs") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No matching clients found.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(filtered, key = { it.userId.ifBlank { it.id } }) { user ->
                val eff = user.effectiveStatus()
                val statusColor = when (eff) {
                    SubscriptionStatus.ACTIVE -> PulseEmerald
                    SubscriptionStatus.TRIAL -> ElectricCyan
                    SubscriptionStatus.EXPIRED -> CautionAmber
                    SubscriptionStatus.SUSPENDED -> MaterialTheme.colorScheme.error
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.displayName.ifBlank { "Unnamed Client" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = user.email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = statusColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, statusColor)
                            ) {
                                Text(
                                    text = eff.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = "${user.planName} • Group: ${user.userGroupName.ifBlank { "Starter Clients" }} • Expires ${user.formattedExpiry()} (${user.remainingDays()}d)",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "Mobile: ${if (user.mobileAccessEnabled) "ON" else "OFF"} • Web: ${if (user.webAccessEnabled) "ON" else "OFF"} • Broadcast: ${if (user.broadcastEnabled) "ON" else "OFF"} • Reports: ${if (user.reportsPollsEnabled) "ON" else "OFF"} • Cloud: ${if (user.cloudSyncEnabled) "ON" else "OFF"} • Max ${user.maxSchedules} sch",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (userGroups.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                userGroups.take(3).forEach { grp ->
                                    FilterChip(
                                        selected = user.userGroupId == grp.id,
                                        onClick = { onAssignGroup(user, grp) },
                                        label = { Text(grp.name.substringBefore(" "), maxLines = 1) }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { onEditUser(user) }) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Manage")
                            }
                            OutlinedButton(onClick = { onExtendDays(user, 30L) }) {
                                Text("+30d")
                            }
                            OutlinedButton(onClick = { onToggleSuspend(user) }) {
                                Text(if (user.statusEnum() == SubscriptionStatus.SUSPENDED) "Reactivate" else "Suspend")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminUserGroupsTab(
    groups: List<UserGroup>,
    subscribers: List<UserSubscription>,
    onAddGroup: () -> Unit,
    onEditGroup: (UserGroup) -> Unit,
    onApplyToAllMembers: (UserGroup) -> Unit,
    onDeleteGroup: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "add_group_btn") {
            Button(
                onClick = onAddGroup,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("admin_add_user_group_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Create New Client User Group")
            }
        }

        items(groups, key = { it.id.ifBlank { it.name } }) { group ->
            val memberCount = subscribers.count { it.userGroupId == group.id }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${group.name} ($memberCount clients)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            if (group.description.isNotBlank()) {
                                Text(
                                    text = group.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row {
                            IconButton(onClick = { onEditGroup(group) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit group")
                            }
                            if (group.id != "starter_clients") {
                                IconButton(onClick = { onDeleteGroup(group.id) }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete group")
                                }
                            }
                        }
                    }

                    Text(
                        text = "Mobile: ${if (group.mobileAppEnabled) "ON" else "OFF"} • Web Panel: ${if (group.webPanelEnabled) "ON" else "OFF"} • Broadcast: ${if (group.broadcastEnabled) "ON" else "OFF"} • Reports/Polls: ${if (group.reportsPollsEnabled) "ON" else "OFF"} • Cloud Sync: ${if (group.cloudSyncEnabled) "ON" else "OFF"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Quota: Max ${group.maxSchedules} schedules • Max ${group.maxBroadcastTargets} broadcast targets",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    FilledTonalButton(
                        onClick = { onApplyToAllMembers(group) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Push Group Options to All $memberCount Member(s)")
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminPaymentsTab(
    orders: List<PaymentOrder>,
    razorpayConfigured: Boolean,
    onVerifyRazorpay: (PaymentOrder) -> Unit,
    onApprove: (PaymentOrder) -> Unit,
    onReject: (PaymentOrder) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (orders.isEmpty()) {
            item(key = "no_orders") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No subscriber payment orders received yet. Orders created via Direct UPI, Razorpay, or PayU India appear here in real time.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(orders, key = { it.id }) { order ->
                val st = order.statusEnum()
                val badgeColor = when (st) {
                    PaymentOrderStatus.APPROVED -> PulseEmerald
                    PaymentOrderStatus.SUBMITTED -> ElectricCyan
                    PaymentOrderStatus.PENDING -> CautionAmber
                    PaymentOrderStatus.REJECTED -> MaterialTheme.colorScheme.error
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "₹${order.amountInr} • ${order.planName} (${order.durationDays}d)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${order.userName} (${order.userEmail})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = badgeColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, badgeColor)
                            ) {
                                Text(
                                    text = st.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = "Gateway: ${order.gatewayEnum().label} • Order: ${order.gatewayOrderId}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily
                        )
                        if (order.gatewayRef.isNotBlank()) {
                            Text(
                                text = "Submitted UTR / Payment ID: ${order.gatewayRef}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (order.payerUpiOrNote.isNotBlank()) {
                            Text(
                                text = "Payer note: ${order.payerUpiOrNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (st != PaymentOrderStatus.APPROVED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onApprove(order) },
                                    colors = ButtonDefaults.buttonColors(containerColor = PulseEmerald)
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Approve & Activate")
                                }
                                if (st != PaymentOrderStatus.REJECTED) {
                                    OutlinedButton(onClick = { onReject(order) }) {
                                        Text("Reject")
                                    }
                                }
                            }
                        }

                        if (order.gatewayEnum() == PaymentGatewayType.RAZORPAY && razorpayConfigured && order.gatewayOrderId.startsWith("plink_")) {
                            OutlinedButton(onClick = { onVerifyRazorpay(order) }) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Live Verify with Razorpay API")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminPlansTab(
    plans: List<SubscriptionPlan>,
    onAddPlan: () -> Unit,
    onEditPlan: (SubscriptionPlan) -> Unit,
    onDeletePlan: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "add_plan_btn") {
            Button(
                onClick = onAddPlan,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("admin_add_plan_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Create New INR Subscription Plan")
            }
        }

        items(plans, key = { it.id }) { plan ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${plan.name} — ₹${plan.priceInr} / ${plan.durationDays}d",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "ID: ${plan.id} • ${if (plan.active) "Visible" else "Hidden"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row {
                            IconButton(onClick = { onEditPlan(plan) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit plan")
                            }
                            if (plan.id != "free_trial") {
                                IconButton(onClick = { onDeletePlan(plan.id) }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete plan")
                                }
                            }
                        }
                    }
                    Text(
                        text = "Mobile: ${if (plan.mobileAccessEnabled) "YES" else "NO"} • PC Web Panel: ${if (plan.webAccessEnabled) "YES" else "NO"} • Max Schedules: ${plan.maxSchedules}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminGatewaysAndWebTab(
    subState: SubscriptionUiState,
    webPanelState: WebPanelState,
    onSaveBillingConfig: (BillingConfig) -> Unit,
    onStartWebPanel: () -> Unit,
    onRegenerateAdminPin: () -> Unit,
    onCopy: (String, String) -> Unit
) {
    val context = LocalContext.current
    val cfg = subState.billingConfig
    var merchantName by remember(cfg.merchantName) { mutableStateOf(cfg.merchantName) }
    var upiVpa by remember(cfg.upiVpa) { mutableStateOf(cfg.upiVpa) }
    var upiQrImageDataUrl by remember(cfg.upiQrImageDataUrl) { mutableStateOf(cfg.upiQrImageDataUrl) }
    var qrUploadStatus by remember { mutableStateOf<String?>(null) }
    var supportEmail by remember(cfg.supportEmail) { mutableStateOf(cfg.supportEmail) }
    var upiEnabled by remember(cfg.upiEnabled) { mutableStateOf(cfg.upiEnabled) }
    var razorpayEnabled by remember(cfg.razorpayEnabled) { mutableStateOf(cfg.razorpayEnabled) }
    var payuEnabled by remember(cfg.payuEnabled) { mutableStateOf(cfg.payuEnabled) }
    var payuTestMode by remember(cfg.payuTestMode) { mutableStateOf(cfg.payuTestMode) }

    val qrPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val encoded = encodeUriToCompressedQrDataUrl(context, uri)
            if (encoded != null) {
                upiQrImageDataUrl = encoded
                qrUploadStatus = "QR picture ready (${encoded.length / 1024} KB). Tap Save Gateway Settings to publish."
            } else {
                qrUploadStatus = "Could not process selected image. Choose a PNG or JPG QR screenshot."
            }
        }
    }

    val liveUpiQr = remember(upiVpa, merchantName) {
        val pa = upiVpa.trim()
        if (pa.isNotBlank()) {
            val pn = Uri.encode(merchantName.trim().ifBlank { "ZERONE Tech" })
            QrCodeMatrix.encode("upi://pay?pa=${Uri.encode(pa)}&pn=$pn&cu=INR")
        } else null
    }
    val uploadedQrBitmap = remember(upiQrImageDataUrl) {
        decodeQrDataUrlToImageBitmap(upiQrImageDataUrl)
    }

    val adminUrl = if (webPanelState.isRunning && webPanelState.url.isNotBlank()) "${webPanelState.url}/admin" else ""
    val adminQr = remember(adminUrl) { if (adminUrl.isNotBlank()) QrCodeMatrix.encode(adminUrl) else null }

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Separate PC Web Admin Portal card
        item(key = "web_admin_portal_card") {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Computer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(
                                text = "Separate PC Web Admin Portal (/admin)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Dedicated desktop admin console for managing subscriptions & payment approvals.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (!webPanelState.isRunning) {
                        Button(
                            onClick = onStartWebPanel,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Start Web Server (Launches / & /admin)")
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DeepOceanNavy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("ADMIN PORTAL URL", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                                        Text(adminUrl, style = MaterialTheme.typography.titleSmall, fontFamily = MonoFontFamily, color = Color.White)
                                    }
                                    IconButton(onClick = { onCopy("Admin Portal URL", adminUrl) }) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy URL", tint = Color.White)
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("SEPARATE ADMIN PIN", style = MaterialTheme.typography.labelSmall, color = CautionAmber)
                                        Text(
                                            text = webPanelState.adminAccessPin.ifBlank { "—" },
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { onCopy("Admin PIN", webPanelState.adminAccessPin) }) {
                                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Admin PIN", tint = Color.White)
                                        }
                                        IconButton(onClick = onRegenerateAdminPin) {
                                            Icon(Icons.Filled.Refresh, contentDescription = "Rotate Admin PIN", tint = Color.White)
                                        }
                                    }
                                }
                            }
                        }

                        if (adminQr != null) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    QrMatrixCanvas(
                                        matrix = adminQr,
                                        modifier = Modifier
                                            .padding(10.dp)
                                            .size(150.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Indian Payment Gateway Settings
        item(key = "gateway_config_card") {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Indian Payment Gateways",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = merchantName,
                        onValueChange = { merchantName = it },
                        label = { Text("Merchant / Business Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = upiVpa,
                        onValueChange = { upiVpa = it },
                        label = { Text("Zero-Fee Direct UPI ID (e.g. zeronetech@okicici)") },
                        supportingText = { Text("0% transaction fee — auto-generates scannable UPI QR on Web & Android.") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_upi_vpa_input")
                    )

                    // Live UPI QR Preview & Custom QR Picture Upload
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Client UPI QR Code (Auto-Generated & Custom Picture)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        qrPhotoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("admin_upload_upi_qr_button")
                                ) {
                                    Text("Upload UPI QR Picture")
                                }
                                if (upiQrImageDataUrl.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            upiQrImageDataUrl = ""
                                            qrUploadStatus = "Uploaded QR cleared. Tap Save to apply."
                                        },
                                        modifier = Modifier.testTag("admin_remove_upi_qr_button")
                                    ) {
                                        Text("Remove")
                                    }
                                }
                            }
                            if (!qrUploadStatus.isNullOrBlank()) {
                                Text(
                                    text = qrUploadStatus!!,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (uploadedQrBitmap != null || liveUpiQr != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (uploadedQrBitmap != null) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color.White,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                            ) {
                                                Image(
                                                    bitmap = uploadedQrBitmap,
                                                    contentDescription = "Uploaded Merchant UPI QR",
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier
                                                        .padding(8.dp)
                                                        .size(124.dp)
                                                )
                                            }
                                            Text(
                                                text = "Uploaded QR",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (liveUpiQr != null) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color.White,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                            ) {
                                                QrMatrixCanvas(
                                                    matrix = liveUpiQr,
                                                    modifier = Modifier
                                                        .padding(8.dp)
                                                        .size(124.dp)
                                                )
                                            }
                                            Text(
                                                text = "Auto UPI QR",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = supportEmail,
                        onValueChange = { supportEmail = it },
                        label = { Text("Billing Support Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    GatewaySwitchRow("Zero-Fee Direct UPI", "0% fee instant NPCI QR & UPI apps", upiEnabled) { upiEnabled = it }
                    GatewaySwitchRow("Razorpay (INR Payment Links)", subState.razorpayModeLabel, razorpayEnabled) { razorpayEnabled = it }
                    GatewaySwitchRow("PayU India Hosted Checkout", subState.payuModeLabel, payuEnabled) { payuEnabled = it }
                    GatewaySwitchRow("PayU Sandbox / Test Mode", "Use test.payu.in instead of secure.payu.in", payuTestMode) { payuTestMode = it }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "API secrets (RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET, PAYU_MERCHANT_KEY, PAYU_MERCHANT_SALT) are managed securely via the AI Studio Secrets panel — never stored in Firestore.",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Button(
                        onClick = {
                            onSaveBillingConfig(
                                cfg.copy(
                                    merchantName = merchantName,
                                    upiVpa = upiVpa,
                                    upiQrImageDataUrl = upiQrImageDataUrl,
                                    supportEmail = supportEmail,
                                    upiEnabled = upiEnabled,
                                    razorpayEnabled = razorpayEnabled,
                                    payuEnabled = payuEnabled,
                                    payuTestMode = payuTestMode
                                )
                            )
                            qrUploadStatus = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("admin_save_gateway_config_button")
                    ) {
                        Text("Save Gateway Settings", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GatewaySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AdminKpiCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = accent)
        }
    }
}

@Composable
private fun EditSubscriberDialog(
    user: UserSubscription,
    plans: List<SubscriptionPlan>,
    userGroups: List<UserGroup>,
    onSave: (
        planId: String,
        planName: String,
        status: SubscriptionStatus,
        webAccessEnabled: Boolean,
        mobileAccessEnabled: Boolean,
        maxSchedules: Long,
        maxBroadcastTargets: Long,
        expiresAtEpochMs: Long,
        adminNote: String,
        userGroupId: String?,
        userGroupName: String?,
        broadcastEnabled: Boolean?,
        reportsPollsEnabled: Boolean?,
        cloudSyncEnabled: Boolean?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var planId by remember { mutableStateOf(user.planId) }
    var planName by remember { mutableStateOf(user.planName) }
    var status by remember { mutableStateOf(user.statusEnum()) }
    var webAccess by remember { mutableStateOf(user.webAccessEnabled) }
    var mobileAccess by remember { mutableStateOf(user.mobileAccessEnabled) }
    var broadcastEnabled by remember { mutableStateOf(user.broadcastEnabled) }
    var reportsPollsEnabled by remember { mutableStateOf(user.reportsPollsEnabled) }
    var cloudSyncEnabled by remember { mutableStateOf(user.cloudSyncEnabled) }
    var userGroupId by remember { mutableStateOf(user.userGroupId.ifBlank { "starter_clients" }) }
    var userGroupName by remember { mutableStateOf(user.userGroupName.ifBlank { "Starter Clients" }) }
    var maxSchedulesStr by remember { mutableStateOf(user.maxSchedules.toString()) }
    var maxBroadcastStr by remember { mutableStateOf(user.maxBroadcastTargets.toString()) }
    var validityDaysStr by remember { mutableStateOf(user.remainingDays().coerceAtLeast(30).toString()) }
    var adminNote by remember { mutableStateOf(user.adminNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage ${user.displayName.ifBlank { user.email }}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Assign User Group (Sets Option Permissions):", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    userGroups.take(3).forEach { grp ->
                        FilterChip(
                            selected = userGroupId == grp.id,
                            onClick = {
                                userGroupId = grp.id
                                userGroupName = grp.name
                                webAccess = grp.webPanelEnabled
                                mobileAccess = grp.mobileAppEnabled
                                broadcastEnabled = grp.broadcastEnabled
                                reportsPollsEnabled = grp.reportsPollsEnabled
                                cloudSyncEnabled = grp.cloudSyncEnabled
                                maxSchedulesStr = grp.maxSchedules.toString()
                                maxBroadcastStr = grp.maxBroadcastTargets.toString()
                            },
                            label = { Text(grp.name.substringBefore(" ")) }
                        )
                    }
                }

                Text("Quick-Apply Plan Preset:", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    plans.take(3).forEach { p ->
                        FilterChip(
                            selected = planId == p.id,
                            onClick = {
                                planId = p.id
                                planName = p.name
                                webAccess = p.webAccessEnabled
                                mobileAccess = p.mobileAccessEnabled
                                maxSchedulesStr = p.maxSchedules.toString()
                                maxBroadcastStr = p.maxBroadcastTargets.toString()
                                validityDaysStr = p.durationDays.toString()
                                status = if (p.priceInr == 0L) SubscriptionStatus.TRIAL else SubscriptionStatus.ACTIVE
                            },
                            label = { Text(p.name.substringBefore(" (")) }
                        )
                    }
                }

                Text("Subscription Status:", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SubscriptionStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.name) }
                        )
                    }
                }

                GatewaySwitchRow("PC Web Panel Access", "Allow login to PC browser console", webAccess) { webAccess = it }
                GatewaySwitchRow("Mobile App Access", "Allow scheduling on Android", mobileAccess) { mobileAccess = it }
                GatewaySwitchRow("Multi-Group Broadcast", "Allow instant multi-chat blasts", broadcastEnabled) { broadcastEnabled = it }
                GatewaySwitchRow("Reports, Polls & Ack", "Allow team report collection & polls", reportsPollsEnabled) { reportsPollsEnabled = it }
                GatewaySwitchRow("Cloud TeleSchedule Sync", "Auto-sync schedules to Firebase Cloud", cloudSyncEnabled) { cloudSyncEnabled = it }

                OutlinedTextField(
                    value = validityDaysStr,
                    onValueChange = { validityDaysStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Set Validity (Days from Today)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxSchedulesStr,
                        onValueChange = { maxSchedulesStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Max Schedules") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxBroadcastStr,
                        onValueChange = { maxBroadcastStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Max Broadcasts") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = adminNote,
                    onValueChange = { adminNote = it },
                    label = { Text("Admin Note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val days = validityDaysStr.toLongOrNull()?.coerceIn(0L, 3650L) ?: 30L
                    val expires = System.currentTimeMillis() + days * 86_400_000L
                    val maxSch = maxSchedulesStr.toLongOrNull()?.coerceIn(0L, 5000L) ?: 25L
                    val maxBcast = maxBroadcastStr.toLongOrNull()?.coerceIn(0L, 500L) ?: 50L
                    onSave(
                        planId, planName, status, webAccess, mobileAccess, maxSch, maxBcast, expires, adminNote,
                        userGroupId, userGroupName, broadcastEnabled, reportsPollsEnabled, cloudSyncEnabled
                    )
                }
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EditUserGroupDialog(
    initialGroup: UserGroup?,
    onSave: (UserGroup) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialGroup?.name ?: "") }
    var description by remember { mutableStateOf(initialGroup?.description ?: "") }
    var webPanelEnabled by remember { mutableStateOf(initialGroup?.webPanelEnabled ?: true) }
    var mobileAppEnabled by remember { mutableStateOf(initialGroup?.mobileAppEnabled ?: true) }
    var broadcastEnabled by remember { mutableStateOf(initialGroup?.broadcastEnabled ?: true) }
    var reportsPollsEnabled by remember { mutableStateOf(initialGroup?.reportsPollsEnabled ?: true) }
    var cloudSyncEnabled by remember { mutableStateOf(initialGroup?.cloudSyncEnabled ?: true) }
    var maxSchStr by remember { mutableStateOf((initialGroup?.maxSchedules ?: 25L).toString()) }
    var maxBcastStr by remember { mutableStateOf((initialGroup?.maxBroadcastTargets ?: 50L).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialGroup == null) "New Client User Group" else "Edit User Group") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("User Group Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxSchStr,
                        onValueChange = { maxSchStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Max Schedules") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxBcastStr,
                        onValueChange = { maxBcastStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Max Targets") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                GatewaySwitchRow("Mobile App Access", "Allow Android client app", mobileAppEnabled) { mobileAppEnabled = it }
                GatewaySwitchRow("PC Web Panel Access", "Unlock desktop browser panel", webPanelEnabled) { webPanelEnabled = it }
                GatewaySwitchRow("Multi-Group Broadcast", "Allow instant multi-chat broadcasts", broadcastEnabled) { broadcastEnabled = it }
                GatewaySwitchRow("Reports, Polls & Ack", "Allow office report collector & polls", reportsPollsEnabled) { reportsPollsEnabled = it }
                GatewaySwitchRow("Cloud TeleSchedule Sync", "Auto-sync schedules in Firebase Cloud", cloudSyncEnabled) { cloudSyncEnabled = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        UserGroup(
                            id = initialGroup?.id ?: "",
                            name = name.trim().ifBlank { "Custom Group" },
                            description = description.trim(),
                            webPanelEnabled = webPanelEnabled,
                            mobileAppEnabled = mobileAppEnabled,
                            broadcastEnabled = broadcastEnabled,
                            reportsPollsEnabled = reportsPollsEnabled,
                            cloudSyncEnabled = cloudSyncEnabled,
                            maxSchedules = maxSchStr.toLongOrNull()?.coerceIn(1L, 5000L) ?: 25L,
                            maxBroadcastTargets = maxBcastStr.toLongOrNull()?.coerceIn(1L, 500L) ?: 50L,
                            sortOrder = initialGroup?.sortOrder ?: 5L
                        )
                    )
                },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Save Group")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EditPlanDialog(
    initialPlan: SubscriptionPlan?,
    onSave: (SubscriptionPlan) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialPlan?.name ?: "") }
    var tagline by remember { mutableStateOf(initialPlan?.tagline ?: "") }
    var priceStr by remember { mutableStateOf((initialPlan?.priceInr ?: 299L).toString()) }
    var daysStr by remember { mutableStateOf((initialPlan?.durationDays ?: 30L).toString()) }
    var maxSchStr by remember { mutableStateOf((initialPlan?.maxSchedules ?: 25L).toString()) }
    var maxBcastStr by remember { mutableStateOf((initialPlan?.maxBroadcastTargets ?: 50L).toString()) }
    var features by remember { mutableStateOf(initialPlan?.featuresCsv ?: "Mobile App + PC Web Panel|25 Recurring Schedules") }
    var webAccess by remember { mutableStateOf(initialPlan?.webAccessEnabled ?: true) }
    var mobileAccess by remember { mutableStateOf(initialPlan?.mobileAccessEnabled ?: true) }
    var active by remember { mutableStateOf(initialPlan?.active ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialPlan == null) "New INR Subscription Plan" else "Edit Plan") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Plan Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tagline, onValueChange = { tagline = it }, label = { Text("Tagline") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = priceStr,
                        onValueChange = { priceStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Price (₹ INR)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = daysStr,
                        onValueChange = { daysStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Days") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxSchStr,
                        onValueChange = { maxSchStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Max Schedules") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxBcastStr,
                        onValueChange = { maxBcastStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Max Broadcasts") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = features,
                    onValueChange = { features = it },
                    label = { Text("Features (pipe | separated)") },
                    modifier = Modifier.fillMaxWidth()
                )
                GatewaySwitchRow("Includes PC Web Panel", "Unlock desktop browser access", webAccess) { webAccess = it }
                GatewaySwitchRow("Includes Mobile App", "Unlock Android reminders", mobileAccess) { mobileAccess = it }
                GatewaySwitchRow("Visible to Subscribers", "Show on checkout screen", active) { active = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        SubscriptionPlan(
                            id = initialPlan?.id ?: "",
                            name = name.trim().ifBlank { "Custom Plan" },
                            tagline = tagline.trim(),
                            priceInr = priceStr.toLongOrNull()?.coerceIn(0L, 500_000L) ?: 299L,
                            durationDays = daysStr.toLongOrNull()?.coerceIn(1L, 3650L) ?: 30L,
                            webAccessEnabled = webAccess,
                            mobileAccessEnabled = mobileAccess,
                            maxSchedules = maxSchStr.toLongOrNull()?.coerceIn(1L, 5000L) ?: 25L,
                            maxBroadcastTargets = maxBcastStr.toLongOrNull()?.coerceIn(1L, 500L) ?: 50L,
                            featuresCsv = features.trim(),
                            active = active,
                            sortOrder = initialPlan?.sortOrder ?: 5L
                        )
                    )
                },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Save Plan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
