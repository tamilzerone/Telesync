package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DetectedTelegramChat
import com.example.data.model.ScheduleUtils
import com.example.ui.SubscriptionUiState
import com.example.ui.TelePulseUiState
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald

@Composable
fun BotSetupScreen(
    uiState: TelePulseUiState,
    subState: SubscriptionUiState,
    onSaveCredentials: (String, String) -> Unit,
    onVerifyBot: (String, String) -> Unit,
    onTestConnection: (String, String) -> Unit,
    onDetectChats: (String) -> Unit,
    onSaveDetectedToDirectory: (DetectedTelegramChat) -> Unit,
    onToggleNotify: (Boolean) -> Unit,
    onExportBackupJson: (Uri) -> Unit,
    onImportBackupJson: (Uri) -> Unit,
    onExportLogsCsv: (Uri) -> Unit,
    onExportUserManualPdf: (Uri) -> Unit,
    onClearCredentials: () -> Unit,
    onOpenWebPanel: () -> Unit,
    onOpenSubscription: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    var tokenInput by rememberSaveable { mutableStateOf(uiState.botConfig.botToken) }
    var chatIdInput by rememberSaveable { mutableStateOf(uiState.botConfig.defaultChatId) }
    var initializedFromStore by rememberSaveable { mutableStateOf(false) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var guideExpanded by rememberSaveable { mutableStateOf(false) }
    var showClearCredentialsDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.botConfig.botToken, uiState.botConfig.defaultChatId) {
        if (!initializedFromStore && (uiState.botConfig.botToken.isNotBlank() || uiState.botConfig.defaultChatId.isNotBlank())) {
            tokenInput = uiState.botConfig.botToken
            chatIdInput = uiState.botConfig.defaultChatId
            initializedFromStore = true
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onToggleNotify(granted)
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(onExportBackupJson) }

    val exportManualPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri -> uri?.let(onExportUserManualPdf) }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(onImportBackupJson) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let(onExportLogsCsv) }

    val tokenValid = tokenInput.isBlank() || ScheduleUtils.isValidBotTokenFormat(tokenInput)
    val chatIdValid = chatIdInput.isBlank() || ScheduleUtils.isValidChatIdFormat(chatIdInput)
    val botAction = uiState.botAction

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.bot_setup_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.bot_setup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "account_subscription_card") {
            val sub = subState.subscription
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_account_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WorkspacePremium,
                            contentDescription = "Account and subscription",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = subState.userDisplayName.ifBlank { "Google Account" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${subState.userEmail} • ${sub?.planName ?: if (subState.isAdmin) "Admin Unlimited" else "Starter Trial"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenSubscription,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("setup_subscription_button")
                        ) {
                            Text("Plans & Billing")
                        }
                        if (subState.isAdmin) {
                            FilledTonalButton(
                                onClick = onOpenAdminPanel,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("setup_admin_panel_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = CautionAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Admin")
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("setup_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.sign_out_label))
                    }
                }
            }
        }

        item(key = "pc_web_panel_card") {
            val webPanel = uiState.webPanel
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    1.dp,
                    if (webPanel.isRunning) PulseEmerald.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenWebPanel)
                    .testTag("setup_open_web_panel_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Computer,
                        contentDescription = stringResource(R.string.web_panel_title),
                        tint = if (webPanel.isRunning) PulseEmerald else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (webPanel.isRunning) "PC Web Panel • ONLINE" else "Manage From PC Browser",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (webPanel.isRunning) {
                                "${webPanel.url}  •  PIN ${webPanel.accessPin}"
                            } else {
                                "Open a PIN-protected web console on your PC to configure schedules & bot settings easily."
                            },
                            style = if (webPanel.isRunning) {
                                MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily)
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onOpenWebPanel,
                        modifier = Modifier.testTag("setup_open_web_panel_button")
                    ) {
                        Text(if (webPanel.isRunning) "Manage" else "Open")
                    }
                }
            }
        }

        if (uiState.botConfig.botUsername.isNotBlank()) {
            item(key = "verified_bot_badge") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(1.dp, PulseEmerald.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Verified bot",
                            tint = PulseEmerald,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = uiState.botConfig.botDisplayName.ifBlank { "Telegram Bot Connected" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "@${uiState.botConfig.botUsername} • Official Telegram Bot API",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        if (!botAction.statusBanner.isNullOrBlank()) {
            item(key = "status_banner") {
                val containerColor = if (botAction.isStatusError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
                val contentColor = if (botAction.isStatusError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = containerColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bot_status_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (botAction.isStatusError) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = botAction.statusBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor
                        )
                    }
                }
            }
        }

        // Credentials & Test Connection Card
        item(key = "credentials_form") {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text(stringResource(R.string.bot_token_label)) },
                        placeholder = {
                            Text(text = stringResource(R.string.bot_token_hint), fontFamily = MonoFontFamily)
                        },
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = { showToken = !showToken },
                                modifier = Modifier.testTag("toggle_token_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showToken) "Hide bot token" else "Show bot token"
                                )
                            }
                        },
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        isError = !tokenValid,
                        supportingText = {
                            Text(
                                text = if (!tokenValid) {
                                    "Format expected: 123456789:ABCdef... from @BotFather"
                                } else {
                                    "Stored privately on this device. Excluded from JSON backups."
                                }
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bot_token_input")
                    )

                    OutlinedTextField(
                        value = chatIdInput,
                        onValueChange = { chatIdInput = it },
                        label = { Text(stringResource(R.string.chat_id_label)) },
                        placeholder = {
                            Text(text = stringResource(R.string.chat_id_hint), fontFamily = MonoFontFamily)
                        },
                        leadingIcon = {
                            val isIndiv = chatIdInput.trim().isNotEmpty() && chatIdInput.trim().all { it.isDigit() }
                            Icon(
                                imageVector = if (isIndiv) Icons.Filled.Person else Icons.Filled.Forum,
                                contentDescription = null
                            )
                        },
                        singleLine = true,
                        isError = !chatIdValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        supportingText = {
                            Text(
                                text = if (!chatIdValid) {
                                    "Use a Group ID (-100...), Individual User ID (digits), or @username"
                                } else {
                                    "Groups start with -100... • Individual Telegram User IDs are positive digits (e.g. 548291034)."
                                }
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_id_input")
                    )

                    OutlinedButton(
                        onClick = { onDetectChats(tokenInput) },
                        enabled = tokenInput.isNotBlank() && !botAction.isDetectingGroups,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detect_groups_button")
                    ) {
                        if (botAction.isDetectingGroups) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.detect_groups))
                    }

                    if (botAction.detectedChats.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Detected Groups & Individual Users",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            botAction.detectedChats.forEach { chat ->
                                val isPrivate = chat.type.equals("private", ignoreCase = true)
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { chatIdInput = chat.chatId }
                                        .testTag("detected_chat_${chat.chatId}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isPrivate) Icons.Filled.Person else Icons.Filled.Forum,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = chat.title,
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                                Text(
                                                    text = "${if (isPrivate) "Individual" else chat.type} • ${chat.chatId}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { onSaveDetectedToDirectory(chat) },
                                                modifier = Modifier.testTag("save_detected_${chat.chatId}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.BookmarkAdd,
                                                    contentDescription = "Save to Recipients Directory",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            TextButton(onClick = { chatIdInput = chat.chatId }) {
                                                Text("Use")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Prominent Primary Test Connection Button
                    Button(
                        onClick = { onTestConnection(tokenInput, chatIdInput) },
                        enabled = tokenInput.isNotBlank() && chatIdInput.isNotBlank() && !botAction.isTestingConnection,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("test_connection_button")
                    ) {
                        if (botAction.isTestingConnection) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.test_connection))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onVerifyBot(tokenInput, chatIdInput) },
                            enabled = tokenInput.isNotBlank() && !botAction.isVerifying,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("verify_bot_button")
                        ) {
                            if (botAction.isVerifying) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.verify_bot))
                        }

                        OutlinedButton(
                            onClick = { onSaveCredentials(tokenInput, chatIdInput) },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("save_credentials_button")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Only")
                        }
                    }
                }
            }
        }

        // Schedule Backup & Export Card (JSON / CSV via zero-permission SAF)
        item(key = "backup_export_card") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Schedule Backup & Export (JSON / CSV)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Export office schedules, recipient directories, templates, and holidays as JSON to share with teammates (Bot Token is excluded), or export delivery logs as CSV.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { exportJsonLauncher.launch("telepulse_backup.json") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_backup_json_button")
                        ) {
                            Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export JSON")
                        }

                        OutlinedButton(
                            onClick = { importJsonLauncher.launch(arrayOf("application/json", "text/plain")) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("import_backup_json_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import JSON")
                        }
                    }

                    OutlinedButton(
                        onClick = { exportCsvLauncher.launch("telepulse_delivery_logs.csv") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_logs_csv_setup_button")
                    ) {
                        Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export Delivery Logs (CSV)")
                    }
                }
            }
        }

        // Delivery Notification Preferences
        item(key = "notification_prefs") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.notify_on_dispatch_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.notify_on_dispatch_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.botConfig.notifyOnSend,
                        onCheckedChange = { wantEnable ->
                            if (wantEnable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onToggleNotify(wantEnable)
                            }
                        },
                        modifier = Modifier.testTag("notify_on_send_switch")
                    )
                }
            }
        }

        // Illustrated User Manual (PDF) Card
        item(key = "user_manual_pdf_card") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "Complete User Manual (PDF)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "9-page illustrated guide with diagrams for every option • Created by Thamizh Maran, ZERONE Tech",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Image(
                        painter = painterResource(id = R.drawable.img_manual_bot_setup),
                        contentDescription = "TelePulse illustrated bot setup and automation guide preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )

                    Text(
                        text = "Covers all options with visual diagrams: @BotFather setup, Chat/Topic/User IDs, Recurring Schedules & Holidays, Interactive Acknowledge/Done Buttons, Multi-Group & Multi-User Broadcasts, Report Collector & Nudges, Check-In Polls, PC Web Panel & QR Connect, Library/Backups, Widget, and Troubleshooting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = { exportManualPdfLauncher.launch("TelePulse_User_Manual_ZERONE_Tech.pdf") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("export_user_manual_pdf_button")
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save Illustrated Manual (PDF)")
                    }
                }
            }
        }

        // Expandable Setup Guide
        item(key = "setup_guide") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { guideExpanded = !guideExpanded }
                            .padding(16.dp)
                            .testTag("setup_guide_header"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.setup_guide_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Icon(
                            imageVector = if (guideExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (guideExpanded) "Collapse guide" else "Expand guide"
                        )
                    }

                    AnimatedVisibility(visible = guideExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            GuideStep("1", "Open @BotFather in Telegram, send /newbot, and copy your HTTP API Bot Token.")
                            GuideStep("2", "For Groups: Add your bot to the office group (as admin if using Auto-Pin/Auto-Delete) and send a message. For Individual Telegram IDs: ask the person to open your bot and tap /start once.")
                            GuideStep("3", "Tap \"Detect Recent Chats\" to capture both Group IDs (-100...) and Individual User IDs, then tap \"Test Connection\" to verify delivery immediately.")
                        }
                    }
                }
            }
        }

        // Privacy, Security & Data Safety Card (Google Play transparency)
        item(key = "privacy_data_safety_card") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = PulseEmerald
                        )
                        Text(
                            text = "Privacy & On-Device Security",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "• Your Telegram Bot Token is encrypted on-device with Android Keystore (AES-256-GCM) and excluded from cloud backups and JSON exports.\n" +
                            "• All messages travel directly over HTTPS (TLS 1.2+) to the official Telegram Bot API (api.telegram.org) with no intermediate servers or analytics trackers.\n" +
                            "• File exports use Android's zero-permission system file picker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (uiState.botConfig.hasToken || uiState.botConfig.hasDefaultChat) {
                        OutlinedButton(
                            onClick = { showClearCredentialsDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clear_credentials_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteForever,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Clear Stored Bot Credentials",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearCredentialsDialog) {
        AlertDialog(
            onDismissRequest = { showClearCredentialsDialog = false },
            title = { Text("Clear Stored Credentials?") },
            text = {
                Text("This permanently wipes your encrypted Bot Token and Default Chat ID from this device. Your saved schedules and templates remain intact.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        tokenInput = ""
                        chatIdInput = ""
                        onClearCredentials()
                        showClearCredentialsDialog = false
                    },
                    modifier = Modifier.testTag("confirm_clear_credentials_button")
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCredentialsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun GuideStep(number: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
