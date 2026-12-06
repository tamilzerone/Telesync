package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.cloud.PaymentGatewayType
import com.example.data.cloud.PaymentOrder
import com.example.data.cloud.PaymentOrderStatus
import com.example.data.cloud.SubscriptionPlan
import com.example.data.cloud.SubscriptionStatus
import com.example.ui.ActiveCheckoutSession
import com.example.ui.SubscriptionUiState
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.DeepOceanNavy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald
import com.example.webpanel.QrCodeMatrix
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionScreen(
    subState: SubscriptionUiState,
    onStartCheckout: (SubscriptionPlan, PaymentGatewayType) -> Unit,
    onSubmitPaymentReference: (orderId: String, gatewayRef: String, payerNote: String) -> Unit,
    onCheckRazorpayStatus: (PaymentOrder) -> Unit,
    onClearActiveCheckout: () -> Unit,
    onBuildPayuHtml: (endpoint: String, fields: Map<String, String>) -> String,
    onOpenAdminPanel: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var selectedPlanForGateway by remember { mutableStateOf<SubscriptionPlan?>(null) }
    var selectedGateway by remember { mutableStateOf(PaymentGatewayType.UPI_DIRECT) }
    var manualSubmitOrder by remember { mutableStateOf<PaymentOrder?>(null) }
    var payuWebViewHtml by remember { mutableStateOf<String?>(null) }

    fun copyText(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch { snackbarHostState.showSnackbar("Copied $label") }
    }

    fun openExternalUri(uriString: String, fallbackError: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString))
            context.startActivity(intent)
        } catch (_: Exception) {
            scope.launch { snackbarHostState.showSnackbar(fallbackError) }
        }
    }

    // PayU hosted checkout dialog (in-app WebView for POST auto-submit)
    if (payuWebViewHtml != null) {
        AlertDialog(
            onDismissRequest = { payuWebViewHtml = null },
            title = { Text("PayU India Secure Checkout") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = WebViewClient()
                                loadDataWithBaseURL("https://secure.payu.in", payuWebViewHtml!!, "text/html", "UTF-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { payuWebViewHtml = null }) {
                    Text("Done / Enter Txn ID")
                }
            }
        )
    }

    // Gateway picker dialog for a chosen plan
    val pendingPlan = selectedPlanForGateway
    if (pendingPlan != null) {
        val cfg = subState.billingConfig
        AlertDialog(
            onDismissRequest = { selectedPlanForGateway = null },
            title = { Text("Pay ₹${pendingPlan.priceInr} for ${pendingPlan.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose an Indian payment gateway (${pendingPlan.durationDays} days validity):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (cfg.upiEnabled) {
                        GatewayOptionCard(
                            selected = selectedGateway == PaymentGatewayType.UPI_DIRECT,
                            title = "Direct UPI (GPay / PhonePe / Paytm)",
                            subtitle = if (cfg.upiVpa.isNotBlank()) "0% Gateway Fee • UPI ID: ${cfg.upiVpa}" else "0% Fee • Admin must set Merchant UPI ID first",
                            onClick = { selectedGateway = PaymentGatewayType.UPI_DIRECT }
                        )
                    }
                    if (cfg.payuEnabled) {
                        GatewayOptionCard(
                            selected = selectedGateway == PaymentGatewayType.PAYU,
                            title = "PayU India Hosted Checkout",
                            subtitle = subState.payuModeLabel,
                            onClick = { selectedGateway = PaymentGatewayType.PAYU }
                        )
                    }
                    if (cfg.razorpayEnabled) {
                        GatewayOptionCard(
                            selected = selectedGateway == PaymentGatewayType.RAZORPAY,
                            title = "Razorpay (UPI, Cards, NetBanking)",
                            subtitle = subState.razorpayModeLabel,
                            onClick = { selectedGateway = PaymentGatewayType.RAZORPAY }
                        )
                    } else {
                        Text(
                            text = "Note: Razorpay is disabled for now and will be enabled in a future update.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val p = pendingPlan
                        selectedPlanForGateway = null
                        onStartCheckout(p, selectedGateway)
                    },
                    modifier = Modifier.testTag("confirm_gateway_checkout_button")
                ) {
                    Text("Proceed to Pay ₹${pendingPlan.priceInr}")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedPlanForGateway = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Active Checkout Modal (UPI QR + Intent, Razorpay Link, or PayU POST)
    val activeCheckout = subState.activeCheckout
    if (activeCheckout != null) {
        ActiveCheckoutDialog(
            session = activeCheckout,
            uploadedQrImageDataUrl = subState.billingConfig.upiQrImageDataUrl,
            onCopy = ::copyText,
            onOpenUpiApp = { uri ->
                openExternalUri(uri, "No UPI app installed on this device — scan the QR code from GPay/PhonePe/Paytm instead.")
            },
            onOpenRazorpayUrl = { url ->
                openExternalUri(url, "Could not open browser for Razorpay checkout.")
            },
            onLaunchPayuCheckout = { endpoint, fields ->
                payuWebViewHtml = onBuildPayuHtml(endpoint, fields)
            },
            onVerifyRazorpay = { onCheckRazorpayStatus(activeCheckout.order) },
            onSubmitRef = { ref, note ->
                onSubmitPaymentReference(activeCheckout.order.id, ref, note)
            },
            onDismiss = onClearActiveCheckout
        )
    }

    // Manual reference submission for an older PENDING order
    val submitOrder = manualSubmitOrder
    if (submitOrder != null) {
        var refText by remember(submitOrder.id) { mutableStateOf(submitOrder.gatewayRef) }
        var noteText by remember(submitOrder.id) { mutableStateOf(submitOrder.payerUpiOrNote) }
        AlertDialog(
            onDismissRequest = { manualSubmitOrder = null },
            title = { Text("Submit Payment Reference") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Order ${submitOrder.gatewayOrderId} • ₹${submitOrder.amountInr} (${submitOrder.planName})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = refText,
                        onValueChange = { refText = it },
                        label = { Text("12-digit UPI UTR / Razorpay / PayU Txn ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Payer UPI ID or Note (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSubmitPaymentReference(submitOrder.id, refText, noteText)
                        manualSubmitOrder = null
                    },
                    enabled = refText.trim().length >= 4
                ) {
                    Text("Submit for Verification")
                }
            },
            dismissButton = {
                TextButton(onClick = { manualSubmitOrder = null }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Plans & Subscription", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("subscription_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (subState.isAdmin) {
                        FilledTonalButton(
                            onClick = onOpenAdminPanel,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("subscription_open_admin_button")
                        ) {
                            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Admin")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "current_status_card") {
                    CurrentSubscriptionStatusCard(subState = subState)
                }

                val billingCfg = subState.billingConfig
                if (billingCfg.upiEnabled && (billingCfg.upiVpa.isNotBlank() || billingCfg.upiQrImageDataUrl.isNotBlank())) {
                    item(key = "merchant_upi_qr_card") {
                        MerchantUpiQrQuickCard(
                            merchantName = billingCfg.merchantName,
                            upiVpa = billingCfg.upiVpa,
                            uploadedQrDataUrl = billingCfg.upiQrImageDataUrl,
                            onCopyUpi = { copyText("UPI ID", billingCfg.upiVpa) }
                        )
                    }
                }

                if (subState.isProcessingCheckout) {
                    item(key = "checkout_loading") {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                Text("Initializing Indian payment gateway checkout...", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                item(key = "plans_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Choose Your TelePulse Plan (INR)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Pay via 0%-fee Direct UPI or PayU India (Razorpay ready for future activation). Subscriptions & Cloud TeleSchedules sync across Mobile App & PC Web Panel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(subState.activePlans, key = { it.id.ifBlank { it.name } }) { plan ->
                    val isCurrent = subState.subscription?.planId == plan.id &&
                        subState.subscription.effectiveStatus() in listOf(SubscriptionStatus.ACTIVE, SubscriptionStatus.TRIAL)
                    PlanCard(
                        plan = plan,
                        isCurrent = isCurrent,
                        onSelect = {
                            val cfg = subState.billingConfig
                            selectedGateway = when {
                                cfg.upiEnabled && cfg.upiVpa.isNotBlank() -> PaymentGatewayType.UPI_DIRECT
                                cfg.payuEnabled && subState.payuConfigured -> PaymentGatewayType.PAYU
                                cfg.razorpayEnabled && subState.razorpayConfigured -> PaymentGatewayType.RAZORPAY
                                cfg.upiEnabled -> PaymentGatewayType.UPI_DIRECT
                                cfg.payuEnabled -> PaymentGatewayType.PAYU
                                else -> PaymentGatewayType.UPI_DIRECT
                            }
                            selectedPlanForGateway = plan
                        }
                    )
                }

                item(key = "orders_header") {
                    Text(
                        text = "My Payment Orders & Invoices (${subState.myOrders.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (subState.myOrders.isEmpty()) {
                    item(key = "orders_empty") {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No payment orders yet. Select a paid plan above to pay via UPI, Razorpay, or PayU India.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(subState.myOrders, key = { it.id }) { order ->
                        UserPaymentOrderCard(
                            order = order,
                            onSubmitRef = { manualSubmitOrder = order },
                            onVerifyRazorpay = { onCheckRazorpayStatus(order) },
                            onOpenPaymentUrl = { url ->
                                openExternalUri(url, "Could not launch payment URL.")
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentSubscriptionStatusCard(subState: SubscriptionUiState) {
    val sub = subState.subscription
    val effStatus = if (subState.isAdmin) SubscriptionStatus.ACTIVE else (sub?.effectiveStatus() ?: SubscriptionStatus.TRIAL)
    val statusColor = when (effStatus) {
        SubscriptionStatus.ACTIVE -> PulseEmerald
        SubscriptionStatus.TRIAL -> ElectricCyan
        SubscriptionStatus.EXPIRED -> CautionAmber
        SubscriptionStatus.SUSPENDED -> MaterialTheme.colorScheme.error
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(DeepOceanNavy, Color(0xFF0E3960))))
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (subState.isAdmin) "Super Admin Unlimited" else (sub?.planName ?: "Starter Trial"),
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = subState.userEmail.ifBlank { subState.userDisplayName },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = statusColor.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, statusColor)
                    ) {
                        Text(
                            text = if (subState.isAdmin) "ADMIN" else effStatus.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EntitlementPill(
                        icon = Icons.Filled.PhoneAndroid,
                        label = "Mobile App",
                        enabled = subState.canUseMobileApp(),
                        modifier = Modifier.weight(1f)
                    )
                    EntitlementPill(
                        icon = Icons.Filled.Computer,
                        label = "PC Web Panel",
                        enabled = subState.canUseWebPanel(),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Group: ${sub?.userGroupName?.ifBlank { "Starter Clients" } ?: "Starter Clients"} • Quota: ${subState.maxAllowedSchedules()} max",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                    Text(
                        text = if (subState.isAdmin) {
                            "No expiry"
                        } else {
                            val days = sub?.remainingDays() ?: 0
                            "${sub?.formattedExpiry() ?: "—"} ($days d)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }
                Text(
                    text = "Options: Broadcast ${if (subState.canUseBroadcast()) "ON" else "OFF"} • Reports/Polls ${if (subState.canUseReportsPolls()) "ON" else "OFF"} • Cloud TeleSchedule ${if (subState.canUseCloudSync()) "ON (${subState.cloudSchedulesCount} synced)" else "OFF"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan.copy(alpha = 0.92f)
                )
            }
        }
    }
}

@Composable
private fun EntitlementPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) PulseEmerald.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, if (enabled) PulseEmerald.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.2f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(
                text = "$label: ${if (enabled) "ON" else "Locked"}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlanCard(
    plan: SubscriptionPlan,
    isCurrent: Boolean,
    onSelect: () -> Unit
) {
    val highlight = plan.webAccessEnabled && plan.priceInr > 0L
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isCurrent || highlight) 1.5.dp else 1.dp,
            color = if (isCurrent) PulseEmerald else if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("plan_card_${plan.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = plan.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (plan.tagline.isNotBlank()) {
                        Text(
                            text = plan.tagline,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (plan.priceInr == 0L) "FREE" else "₹${plan.priceInr}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${plan.durationDays} days",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = if (plan.webAccessEnabled) "Mobile + PC Web Panel" else "Mobile App Only",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "Up to ${plan.maxSchedules} schedules",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            plan.featureList().forEach { feat ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = PulseEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(text = feat, style = MaterialTheme.typography.bodySmall)
                }
            }

            if (plan.priceInr > 0L) {
                Button(
                    onClick = onSelect,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("subscribe_plan_${plan.id}")
                ) {
                    Icon(Icons.Filled.CurrencyRupee, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isCurrent) "Renew / Extend (₹${plan.priceInr})" else "Subscribe Now — ₹${plan.priceInr}",
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isCurrent) "Current Active Trial" else "Included Free Trial")
                }
            }
        }
    }
}

@Composable
private fun GatewayOptionCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MerchantUpiQrQuickCard(
    merchantName: String,
    upiVpa: String,
    uploadedQrDataUrl: String,
    onCopyUpi: () -> Unit
) {
    val uploadedBitmap = remember(uploadedQrDataUrl) { decodeQrDataUrlToImageBitmap(uploadedQrDataUrl) }
    val autoMatrix = remember(upiVpa, merchantName) {
        if (upiVpa.isNotBlank()) {
            val pn = Uri.encode(merchantName.ifBlank { "ZERONE Tech" })
            QrCodeMatrix.encode("upi://pay?pa=${Uri.encode(upiVpa.trim())}&pn=$pn&cu=INR")
        } else null
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Instant UPI QR Payment",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (upiVpa.isNotBlank()) "UPI ID: $upiVpa" else "Scan official merchant QR below",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (upiVpa.isNotBlank()) {
                    FilledTonalButton(onClick = onCopyUpi) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy UPI")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uploadedBitmap != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Image(
                                bitmap = uploadedBitmap,
                                contentDescription = "Merchant Uploaded UPI QR",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(150.dp)
                            )
                        }
                        Text(
                            text = "Official UPI QR",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (autoMatrix != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            QrMatrixCanvas(
                                matrix = autoMatrix,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(150.dp)
                            )
                        }
                        Text(
                            text = "Scan UPI ID",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveCheckoutDialog(
    session: ActiveCheckoutSession,
    uploadedQrImageDataUrl: String,
    onCopy: (String, String) -> Unit,
    onOpenUpiApp: (String) -> Unit,
    onOpenRazorpayUrl: (String) -> Unit,
    onLaunchPayuCheckout: (String, Map<String, String>) -> Unit,
    onVerifyRazorpay: () -> Unit,
    onSubmitRef: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val order = session.order
    val gw = order.gatewayEnum()
    var refInput by remember(order.id) { mutableStateOf("") }
    var noteInput by remember(order.id) { mutableStateOf("") }
    val upiQrMatrix = remember(session.gatewayResult.upiIntentUri) {
        if (session.gatewayResult.upiIntentUri.isNotBlank()) {
            QrCodeMatrix.encode(session.gatewayResult.upiIntentUri)
        } else null
    }
    val uploadedQrBitmap = remember(uploadedQrImageDataUrl) {
        decodeQrDataUrlToImageBitmap(uploadedQrImageDataUrl)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Complete ₹${order.amountInr} Payment",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${order.planName} (${order.durationDays} days) • ${gw.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ref: ${order.gatewayOrderId}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily
                        )
                        IconButton(onClick = { onCopy("Order Ref", order.gatewayOrderId) }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Ref", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                when (gw) {
                    PaymentGatewayType.UPI_DIRECT -> {
                        if (uploadedQrBitmap != null) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.White,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Image(
                                            bitmap = uploadedQrBitmap,
                                            contentDescription = "Merchant Uploaded UPI QR",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .padding(10.dp)
                                                .size(180.dp)
                                        )
                                    }
                                    Text(
                                        text = "Merchant Official UPI QR",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (upiQrMatrix != null) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.White,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        QrMatrixCanvas(
                                            matrix = upiQrMatrix,
                                            modifier = Modifier
                                                .padding(12.dp)
                                                .size(180.dp)
                                        )
                                    }
                                    Text(
                                        text = "Auto-filled ₹${order.amountInr} QR",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (session.gatewayResult.upiIntentUri.isNotBlank()) {
                            Button(
                                onClick = { onOpenUpiApp(session.gatewayResult.upiIntentUri) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pay ₹${order.amountInr} via GPay / PhonePe / Paytm")
                            }
                        }
                    }

                    PaymentGatewayType.RAZORPAY -> {
                        Button(
                            onClick = { onOpenRazorpayUrl(session.gatewayResult.paymentUrl) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Razorpay Checkout Link")
                        }
                        OutlinedButton(
                            onClick = onVerifyRazorpay,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Check Razorpay Payment Status")
                        }
                    }

                    PaymentGatewayType.PAYU -> {
                        Button(
                            onClick = {
                                onLaunchPayuCheckout(
                                    session.gatewayResult.paymentUrl,
                                    session.gatewayResult.payuFormFields
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.CreditCard, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Launch PayU India Payment Page")
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "After paying, enter your 12-digit UPI UTR or Gateway Payment ID below:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = refInput,
                    onValueChange = { refInput = it },
                    label = { Text("UPI UTR / Razorpay / PayU Payment ID") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("checkout_utr_input")
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("Payer UPI ID or Note (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitRef(refInput, noteInput) },
                enabled = refInput.trim().length >= 4,
                modifier = Modifier.testTag("submit_utr_button")
            ) {
                Text("Submit Reference")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun UserPaymentOrderCard(
    order: PaymentOrder,
    onSubmitRef: () -> Unit,
    onVerifyRazorpay: () -> Unit,
    onOpenPaymentUrl: (String) -> Unit
) {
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
                        text = "${order.planName} • ₹${order.amountInr}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${order.gatewayEnum().label} • ${order.formattedCreatedAt()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.6f))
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
                text = "Order: ${order.gatewayOrderId}" +
                    if (order.gatewayRef.isNotBlank()) "  •  Ref/UTR: ${order.gatewayRef}" else "",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (order.adminRemark.isNotBlank()) {
                Text(
                    text = "Admin note: ${order.adminRemark}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (st == PaymentOrderStatus.REJECTED) MaterialTheme.colorScheme.error else PulseEmerald
                )
            }

            if (st == PaymentOrderStatus.PENDING) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onSubmitRef) {
                        Text("Enter UTR / Ref")
                    }
                    if (order.gatewayEnum() == PaymentGatewayType.RAZORPAY && order.gatewayOrderId.startsWith("plink_")) {
                        OutlinedButton(onClick = onVerifyRazorpay) {
                            Text("Verify Razorpay")
                        }
                    } else if (order.paymentUrl.startsWith("http") || order.paymentUrl.startsWith("upi://")) {
                        OutlinedButton(onClick = { onOpenPaymentUrl(order.paymentUrl) }) {
                            Text("Pay Link")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QrMatrixCanvas(
    matrix: Array<BooleanArray>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = matrix.size
        if (count == 0) return@Canvas
        val quiet = 2
        val total = count + quiet * 2
        val cell = size.minDimension / total.toFloat()
        drawRect(color = Color.White, size = size)
        for (r in 0 until count) {
            for (c in 0 until count) {
                if (matrix[r][c]) {
                    drawRect(
                        color = Color(0xFF0B1320),
                        topLeft = Offset((c + quiet) * cell, (r + quiet) * cell),
                        size = Size(cell + 0.5f, cell + 0.5f)
                    )
                }
            }
        }
    }
}
