package com.example.presentation.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.example.BuildConfig
import com.example.data.remote.signOutUser
import com.example.domain.model.IntegrationState
import com.example.domain.model.IntegrationStatusItem
import com.example.domain.model.ThemePreference
import com.example.presentation.LifePathViewModel
import com.example.ui.components.LifePathCard
import com.example.ui.theme.LocalLifePathColors
import com.example.utils.DateFormatUtils
import com.example.workers.DailyReminderWorker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val themePref by viewModel.themePreference.collectAsStateWithLifecycle()
    val dailyReminder by viewModel.dailyReminderEnabled.collectAsStateWithLifecycle()
    val weeklyReview by viewModel.weeklyReviewEnabled.collectAsStateWithLifecycle()
    val focusReminder by viewModel.focusReminderEnabled.collectAsStateWithLifecycle()
    val lastSyncMillis by viewModel.lastSyncMillis.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val savedGeminiKeyHint by viewModel.geminiKeyHint.collectAsStateWithLifecycle()
    val savedBackendUrl by viewModel.aiBackendUrl.collectAsStateWithLifecycle()
    val savedOpenAiKeyHint by viewModel.openAiCompatibleKeyHint.collectAsStateWithLifecycle()
    val hasBuiltInKey = viewModel.hasBuiltInGeminiKey
    val builtInKeyMask = viewModel.builtInGeminiKeyMask

    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf("") }
    var backendUrlInput by remember(savedBackendUrl) { mutableStateOf(savedBackendUrl) }
    var isKeyVisible by remember { mutableStateOf(false) }
    var isTestingBackend by remember { mutableStateOf(false) }
    var testBackendResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var isTestingKey by remember { mutableStateOf(false) }
    var testKeyResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setDailyReminder(true)
            DailyReminderWorker.schedule(context, true)
            viewModel.showMessage("Daily reminders enabled")
        } else {
            viewModel.setDailyReminder(false)
            DailyReminderWorker.schedule(context, false)
            viewModel.showMessage("Notification permission denied — enable in Android Settings")
        }
    }

    val isMapsConfigured = remember {
        val k = BuildConfig.MAPS_API_KEY
        k.isNotBlank() && k != "YOUR_GOOGLE_MAPS_API_KEY"
    }

    val hasGeminiKey = savedGeminiKeyHint.isNotBlank() || hasBuiltInKey
    val activeKeyHint = savedOpenAiKeyHint.ifBlank { savedGeminiKeyHint }
    val hasDirectAiKey = hasGeminiKey || savedOpenAiKeyHint.isNotBlank()
    val hasBackendUrl = savedBackendUrl.isNotBlank()
    val isAiConfigured = hasBackendUrl || hasDirectAiKey

    val integrations = remember(
        isMapsConfigured,
        hasGeminiKey,
        activeKeyHint,
        hasBuiltInKey,
        hasBackendUrl,
        savedBackendUrl
    ) {
        listOf(
            IntegrationStatusItem(
                name = "Account & Sign-In",
                description = "Google Sign-In and Firebase Authentication",
                status = IntegrationState.ACTIVE
            ),
            IntegrationStatusItem(
                name = "Cloud Sync",
                description = "Automatic backup and sync across devices",
                status = IntegrationState.ACTIVE
            ),
            IntegrationStatusItem(
                name = "AI Coach & Planning",
                description = when {
                    hasBackendUrl -> "Connected to your AI backend"
                    activeKeyHint.isNotBlank() -> "Encrypted API key active ($activeKeyHint)"
                    hasBuiltInKey -> "Built-in test key active ($builtInKeyMask)"
                    else -> "Setup required — add a backend URL or API key above"
                },
                status = if (isAiConfigured) IntegrationState.ACTIVE else IntegrationState.NOT_CONFIGURED
            ),
            IntegrationStatusItem(
                name = "Voice Dictation",
                description = "Speech-to-text audio transcription in AI Coach",
                status = if (hasGeminiKey) IntegrationState.ACTIVE else IntegrationState.NOT_CONFIGURED
            ),
            IntegrationStatusItem(
                name = "Outdoor GPS Tracking",
                description = "Live route tracking and extracurricular activity log",
                status = IntegrationState.ACTIVE
            ),
            IntegrationStatusItem(
                name = "Maps & Nearby Places",
                description = if (isMapsConfigured) "Interactive map tiles and nearby place discovery active"
                else "Using built-in route view and Google Maps links",
                status = if (isMapsConfigured) IntegrationState.ACTIVE else IntegrationState.NOT_CONFIGURED
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Profile Quick Link
            LifePathCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Personal Profile & Coaching Preferences", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Ambition, available hours, learning style, and coaching tone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onOpenProfile, modifier = Modifier.testTag("settings_edit_profile")) {
                        Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit")
                    }
                }
            }

            // AI Intelligence Configuration Card (Simplified: Backend URL + API Key)
            LifePathCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI Intelligence", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when {
                                savedBackendUrl.isNotBlank() -> "Connected to backend service"
                                activeKeyHint.isNotBlank() -> "Encrypted API key active ($activeKeyHint)"
                                hasBuiltInKey -> "Test build key active ($builtInKeyMask)"
                                else -> "Add a backend URL or API key to enable live AI"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val ext = LocalLifePathColors.current
                    Surface(
                        color = if (isAiConfigured) ext.successContainer else MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = when {
                                savedBackendUrl.isNotBlank() -> "Backend Ready"
                                hasDirectAiKey -> "API Key Ready"
                                else -> "Setup Required"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isAiConfigured) ext.success else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = backendUrlInput,
                    onValueChange = {
                        backendUrlInput = it
                        testBackendResult = null
                    },
                    label = { Text("Backend Endpoint URL") },
                    placeholder = { Text("https://us-central1-lifepath-ai-d1f72.cloudfunctions.net/coachChat") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_ai_backend_url_input"),
                    singleLine = true
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.setAiBackendUrl(backendUrlInput.trim())
                            testBackendResult = null
                        },
                        enabled = backendUrlInput.trim().trimEnd('/') != savedBackendUrl,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_save_ai_backend_url")
                    ) {
                        Text("Save URL")
                    }

                    if (savedBackendUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                backendUrlInput = ""
                                viewModel.setAiBackendUrl("")
                                testBackendResult = null
                            },
                            modifier = Modifier.testTag("settings_clear_ai_backend_url")
                        ) {
                            Text("Clear URL")
                        }
                    }

                    if (savedBackendUrl.isNotBlank() || backendUrlInput.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val urlToTest = backendUrlInput.ifBlank { savedBackendUrl }
                                isTestingBackend = true
                                testBackendResult = null
                                viewModel.testBackendEndpoint(urlToTest) { success, msg ->
                                    isTestingBackend = false
                                    testBackendResult = success to msg
                                }
                            },
                            enabled = !isTestingBackend && (backendUrlInput.isNotBlank() || savedBackendUrl.isNotBlank()),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_test_ai_backend_url")
                        ) {
                            if (isTestingBackend) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Testing...")
                            } else {
                                Text("Test Backend")
                            }
                        }
                    }
                }

                ConnectionTestBanner(testBackendResult)

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = {
                        apiKeyInput = it
                        testKeyResult = null
                    },
                    label = { Text("API Key (Optional, Encrypted)") },
                    placeholder = {
                        Text(
                            if (activeKeyHint.isNotBlank()) {
                                "Stored ($activeKeyHint) — paste new key to replace"
                            } else {
                                "Enter your Gemini or Z.AI API key"
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_gemini_key_input"),
                    visualTransformation = if (isKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isKeyVisible = !isKeyVisible }) {
                            Icon(
                                imageVector = if (isKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (isKeyVisible) "Hide key" else "Show key"
                            )
                        }
                    },
                    singleLine = true
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val trimmed = apiKeyInput.trim()
                            viewModel.setGeminiApiKey(trimmed)
                            apiKeyInput = ""
                            testKeyResult = null
                        },
                        enabled = apiKeyInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_save_gemini_key")
                    ) {
                        Text("Save Key")
                    }

                    if (activeKeyHint.isNotBlank()) {
                        TextButton(
                            onClick = {
                                apiKeyInput = ""
                                viewModel.clearGeminiApiKey()
                                testKeyResult = null
                            },
                            modifier = Modifier.testTag("settings_clear_gemini_key")
                        ) {
                            Text("Clear Key")
                        }
                    }

                    if (hasDirectAiKey || apiKeyInput.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val keyToTest = apiKeyInput.trim()
                                isTestingKey = true
                                testKeyResult = null
                                viewModel.testGeminiKey(keyToTest) { success, msg ->
                                    isTestingKey = false
                                    testKeyResult = success to msg
                                }
                            },
                            enabled = !isTestingKey && (apiKeyInput.isNotBlank() || hasDirectAiKey),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_test_gemini_key")
                        ) {
                            if (isTestingKey) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Testing...")
                            } else {
                                Text("Test Connection")
                            }
                        }
                    }
                }

                ConnectionTestBanner(testKeyResult)
            }

            // Appearance
            LifePathCard {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { pref ->
                        FilterChip(
                            selected = themePref == pref,
                            onClick = { viewModel.setTheme(pref) },
                            label = { Text(pref.label) },
                            modifier = Modifier.testTag("settings_theme_${pref.name.lowercase()}")
                        )
                    }
                }
            }

            // Notifications & Reminders
            LifePathCard {
                Text("Notifications & Reminders", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Daily Planning Reminder",
                    subtitle = "Scheduled local WorkManager check-in",
                    checked = dailyReminder,
                    onCheckedChange = { wantEnable ->
                        if (wantEnable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                viewModel.setDailyReminder(true)
                                DailyReminderWorker.schedule(context, true)
                            } else {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            viewModel.setDailyReminder(wantEnable)
                            DailyReminderWorker.schedule(context, wantEnable)
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingToggleRow(
                    title = "Weekly Review Prompt",
                    subtitle = "Remind me to generate a 7-day AI progress report",
                    checked = weeklyReview,
                    onCheckedChange = { viewModel.setWeeklyReview(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingToggleRow(
                    title = "Focus Session Cues",
                    subtitle = "Show subtle focus prompts on Home dashboard",
                    checked = focusReminder,
                    onCheckedChange = { viewModel.setFocusReminder(it) }
                )
            }

            // Sync Status Card
            LifePathCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cloud Sync", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (lastSyncMillis > 0L) {
                                "Last synced: ${DateFormatUtils.formatMillis(lastSyncMillis)}"
                            } else {
                                "Pending initial cloud sync"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.syncNow() },
                        enabled = isOnline && !isSyncing,
                        modifier = Modifier.testTag("settings_sync_now_button")
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSyncing) "Syncing..." else "Sync Now")
                    }
                }
            }

            // Integration Status Panel
            LifePathCard {
                Text("Integration Status", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                integrations.forEachIndexed { idx, item ->
                    val ext = LocalLifePathColors.current
                    val (bg, fg) = when (item.status) {
                        IntegrationState.ACTIVE -> ext.successContainer to ext.success
                        IntegrationState.CONFIGURED -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
                        IntegrationState.NOT_CONFIGURED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
                            Text(
                                text = item.status.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = fg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (idx < integrations.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }

            // Permissions Management
            LifePathCard {
                val hasLocation = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasNotifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                val hasMicrophone = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED

                Text("Permissions Management", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "LifePath AI only requests permissions when you activate a feature. Location is never tracked in the background when idle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                PermissionStatusRow("Location (Outdoor GPS & Discovery)", hasLocation)
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                PermissionStatusRow("Notifications (Reminders & Tracking)", hasNotifications)
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                PermissionStatusRow("Microphone (Voice Coach & Dictation)", hasMicrophone)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("settings_open_android_permissions")
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Manage in Android System Settings")
                }
            }

            // Data Privacy & Export
            LifePathCard {
                Text("Data & Privacy", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Your data belongs to you. You can export an offline JSON snapshot of your data at any time or permanently delete your account data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        viewModel.exportDataJson { json ->
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_SUBJECT, "LifePath AI Data Export")
                                putExtra(Intent.EXTRA_TEXT, json)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Export LifePath AI Data"))
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("settings_export_data")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export My Data (JSON)")
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showDeleteAllDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("settings_delete_all_data")
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete All Data & Reset")
                }
            }

            // Sign Out
            OutlinedButton(
                onClick = {
                    signOutUser(context = context, credentialManager = credentialManager, scope = scope, onSignOutComplete = onSignedOut)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("settings_sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Sign Out")
            }

            // About
            LifePathCard {
                Text("About LifePath AI", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "LifePath AI – Your Personal AI Development Coach • Version 1.0.0",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text("Delete All Personal Data?") },
            text = { Text("This permanently deletes all your goals, milestones, tasks, logs, outdoor GPS routes, extracurricular activities, wellness entries, focus sessions, AI reports, and coach messages from both this device and Cloud Firestore.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAllDialog = false
                        viewModel.deleteAllData {}
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete Everything") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ConnectionTestBanner(result: Pair<Boolean, String>?) {
    if (result == null) return
    val (success, message) = result
    Spacer(Modifier.height(8.dp))
    Surface(
        color = if (success) LocalLifePathColors.current.successContainer else MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (success) LocalLifePathColors.current.success else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (success) LocalLifePathColors.current.success else MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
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
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PermissionStatusRow(name: String, granted: Boolean) {
    val ext = LocalLifePathColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Surface(
            color = if (granted) ext.successContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = if (granted) "Granted" else "Not Requested / Denied",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) ext.success else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
