package com.ataglance.widget.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ataglance.widget.R
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.data.health.HealthConnectRepository
import com.ataglance.widget.data.tasks.GoogleTasksAuthDiagnostics
import com.ataglance.widget.data.tasks.GoogleTasksAuthManager
import com.ataglance.widget.data.tasks.GoogleTasksRepository
import com.ataglance.widget.data.tasks.GoogleTasksSignInAttempt
import com.ataglance.widget.domain.DailyAnchorLogic
import com.ataglance.widget.domain.SleepCardFormatter
import com.ataglance.widget.domain.StepFormatter
import com.ataglance.widget.domain.TaskSummaryCalculator
import com.ataglance.widget.domain.WidgetPriorityEngine
import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.ContextIconType
import com.ataglance.widget.model.NagStyle
import com.ataglance.widget.model.PlacementMode
import com.ataglance.widget.model.SleepQualitySummary
import com.ataglance.widget.model.WeatherProviderType
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import com.ataglance.widget.ui.theme.AtAGlanceTheme
import com.ataglance.widget.util.AppSigningInfo
import com.ataglance.widget.util.GeminiLiveAutoTapService
import com.ataglance.widget.util.GeminiLiveLauncher
import com.ataglance.widget.widget.AtAGlanceWidgetProvider
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import com.ataglance.widget.widget.LiveBillboardNotificationManager
import com.ataglance.widget.worker.WidgetRefreshScheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = WidgetStateStore(applicationContext)

        val appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        }

        setContent {
            AtAGlanceTheme {
                AtAGlanceSettingsScreen(store = store)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AtAGlanceSettingsScreen(store: WidgetStateStore) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val healthRepo = remember { HealthConnectRepository(context) }
    val googleAuthManager = remember { GoogleTasksAuthManager(context) }
    val googleTasksRepo = remember { GoogleTasksRepository(context) }

    val settings by store.settingsFlow.collectAsState(initial = WidgetSettings())
    val snapshot by store.snapshotFlow.collectAsState(initial = WidgetSnapshot())
    var permissionTick by remember { mutableIntStateOf(0) }
    var hasHealthConnect by remember { mutableStateOf(false) }
    var googleAuthBusy by remember { mutableStateOf(false) }
    var googleAuthMessage by remember { mutableStateOf<String?>(null) }
    var googleAuthIsError by remember { mutableStateOf(false) }
    val appSigningSha1 = remember(context) { AppSigningInfo.getSha1Fingerprint(context) }

    LaunchedEffect(permissionTick) {
        hasHealthConnect = healthRepo.hasAnyReadPermissions()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        store.ensureSeededDemoTasksIfEmpty()
        AtAGlanceWidgetRenderer.updateAllWidgets(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionTick++
        WidgetRefreshScheduler.triggerImmediate(context)
    }

    val healthPermissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) {
        permissionTick++
        WidgetRefreshScheduler.triggerImmediate(context)
    }

    suspend fun finishGoogleSignIn(accessToken: String) {
        val updated = store.updateSettings { it.copy(googleTasksSignedIn = true) }
        val remoteTasks = googleTasksRepo.fetchRemoteTasks(updated, tokenOverride = accessToken)
        googleAuthIsError = false
        if (remoteTasks != null) {
            store.updateSnapshot { snap ->
                val localKeep = snap.tasks.filter {
                    (!it.syncedWithGoogle || it.isInboxDump) && !it.id.startsWith("demo_")
                }
                snap.copy(
                    tasks = localKeep + remoteTasks,
                    lastUpdatedEpochMs = System.currentTimeMillis()
                )
            }
            googleAuthMessage = "Connected · synced ${remoteTasks.size} Google Tasks"
        } else {
            googleAuthMessage = "Connected to Google Tasks"
        }
        AtAGlanceWidgetRenderer.updateAllWidgets(context)
    }

    val googleAuthLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        scope.launch {
            googleAuthBusy = true
            try {
                googleAuthManager.extractAccessTokenFromResult(result.resultCode, result.data)
                    .onSuccess { token -> finishGoogleSignIn(token) }
                    .onFailure { err ->
                        googleAuthIsError = true
                        googleAuthMessage = err.message ?: GoogleTasksAuthDiagnostics.formatNullIntentResult(
                            resultCode = result.resultCode,
                            packageName = context.packageName,
                            sha1 = appSigningSha1
                        )
                    }
            } finally {
                googleAuthBusy = false
            }
        }
    }

    val hasLocation = remember(permissionTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }
    val hasCalendar = remember(permissionTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
    }
    val hasBluetooth = remember(permissionTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }
    val hasNotificationMirror = remember(permissionTick) {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        enabled.contains(context.packageName)
    }
    val hasGeminiLiveHelper = remember(permissionTick) {
        GeminiLiveAutoTapService.isEnabled(context)
    }

    fun mutateSettings(transform: (WidgetSettings) -> WidgetSettings) {
        scope.launch {
            store.updateSettings(transform)
            AtAGlanceWidgetRenderer.updateAllWidgets(context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AtAGlance", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Pixel-seamless ADHD, Watch & Sleep widget",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            WidgetRefreshScheduler.triggerImmediate(context)
                            Toast.makeText(context, "Refreshing widget...", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Refresh")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Live Pixel Wallpaper Widget Preview
            LiveWidgetPreviewCard(
                settings = settings,
                snapshot = snapshot,
                onStepCard = { delta, totalCards ->
                    scope.launch {
                        store.stepActiveCard(totalCards, delta)
                        AtAGlanceWidgetRenderer.updateAllWidgets(context)
                    }
                },
                onPinWidget = {
                    val manager = AppWidgetManager.getInstance(context)
                    val provider = ComponentName(context, AtAGlanceWidgetProvider::class.java)
                    if (manager.isRequestPinAppWidgetSupported) {
                        manager.requestPinAppWidget(provider, null, null)
                    } else {
                        Toast.makeText(
                            context,
                            "Long-press your Pixel home screen -> Widgets -> AtAGlance",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                onTestQuickAdd = {
                    context.startActivity(Intent(context, QuickBrainDumpActivity::class.java))
                },
                onTestQuickClear = {
                    context.startActivity(Intent(context, QuickTaskClearActivity::class.java))
                },
                onTestGemini = {
                    GeminiLiveLauncher.launch(context)
                }
            )

            // 2. Last Night's Sleep Quality (Sleep Apnea Awareness Card)
            snapshot.sleepSummary?.let { sleep ->
                SleepQualityDetailCard(sleep = sleep)
            }

            // 3. Preview / Demo Mode Toggle
            SectionCard(title = "Mode") {
                SettingToggleRow(
                    title = "Preview Demo Data",
                    subtitle = "Shows sample weather, Outlook sync, Pixel Watch + Buds battery, overnight sleep/SpO2, and overdue tasks until you flip this off for live data.",
                    checked = settings.demoModeEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            store.updateSettings { it.copy(demoModeEnabled = enabled) }
                            if (enabled) {
                                store.updateSnapshot { store.buildDemoSnapshot() }
                                AtAGlanceWidgetRenderer.updateAllWidgets(context)
                            } else {
                                store.updateSnapshot { current ->
                                    current.copy(
                                        weather = current.weather?.takeUnless { it.sourceLabel == "Demo" },
                                        nextEvent = current.nextEvent?.takeUnless { it.id.startsWith("demo_") },
                                        bluetoothDevices = emptyList(),
                                        watchAlert = null,
                                        sleepSummary = null,
                                        stepProgress = null,
                                        tasks = current.tasks.filter { !it.id.startsWith("demo_") },
                                        activeCardIndex = 0
                                    )
                                }
                                AtAGlanceWidgetRenderer.updateAllWidgets(context)
                                WidgetRefreshScheduler.triggerImmediate(context)
                            }
                        }
                    }
                )
            }

            // 3.5 Always-On Display & Lock Screen Live Updates
            SectionCard(title = "Always-On Display & Lock Screen") {
                val hasNotifPerm = remember(permissionTick) {
                    LiveBillboardNotificationManager.hasNotificationPermission(context)
                }
                val hasPromoted = remember(permissionTick) {
                    LiveBillboardNotificationManager.canPostPromotedNotifications(context)
                }

                SettingToggleRow(
                    title = "Live Billboard on AOD & Lock Screen",
                    subtitle = "Publishes a silent Android Live Update card for right-now context (meetings, YouTube Music, AirPods, rain, overdue tasks) to your Pixel Always-On Display, Lock Screen, and Status Bar.",
                    checked = settings.liveUpdatesEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                        mutateSettings { it.copy(liveUpdatesEnabled = enabled) }
                    }
                )

                if (settings.liveUpdatesEnabled) {
                    if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = {
                                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Allow Notifications for Live Billboard")
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (hasPromoted) {
                                    "Pixel Live Updates enabled ✓"
                                } else {
                                    "Enable Pixel Live Updates for AOD promotion"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasPromoted) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            TextButton(
                                onClick = {
                                    context.startActivity(
                                        LiveBillboardNotificationManager.buildLiveUpdatesSettingsIntent(context)
                                    )
                                }
                            ) {
                                Text("Configure")
                            }
                        }
                    }
                }

                Text(
                    text = "Tip: AtAGlance is also enabled for Lock Screen widgets (keyguard) and auto-rotates active context every 5 seconds on your home screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 4. Pixel Watch & Sleep Quality Settings
            SectionCard(title = "Pixel Watch, Sleep Quality & Steps") {
                SettingToggleRow(
                    title = "Morning Sleep & SpO2 Recap",
                    subtitle = "Shows overnight duration, awakenings, and SpO2 dips (< 90%) synced from Pixel Watch via Health Connect.",
                    checked = settings.showMorningSleepCard,
                    onCheckedChange = { v -> mutateSettings { it.copy(showMorningSleepCard = v) } }
                )

                SettingToggleRow(
                    title = "\"Left Watch Behind?\" Alert",
                    subtitle = "Briefly alerts on the widget if your Pixel Watch disconnects unexpectedly.",
                    checked = settings.showWatchDisconnectedAlert,
                    onCheckedChange = { v -> mutateSettings { it.copy(showWatchDisconnectedAlert = v) } }
                )

                Text(
                    text = "Watch Low-Battery Warning",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 25, 35).forEach { threshold ->
                        FilterChip(
                            selected = settings.watchLowBatteryThreshold == threshold,
                            onClick = { mutateSettings { it.copy(watchLowBatteryThreshold = threshold) } },
                            label = { Text("$threshold%") }
                        )
                    }
                }

                SettingToggleRow(
                    title = "Daily Steps & Afternoon Walk Nudge",
                    subtitle = "Shows step progress and nudges after 2 PM if below 50% of goal.",
                    checked = settings.showStepsCard,
                    onCheckedChange = { v -> mutateSettings { it.copy(showStepsCard = v) } }
                )

                if (settings.showStepsCard) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(6000 to "6k goal", 8000 to "8k goal", 10000 to "10k goal").forEach { (goal, label) ->
                            FilterChip(
                                selected = settings.dailyStepGoal == goal,
                                onClick = { mutateSettings { it.copy(dailyStepGoal = goal) } },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // 5. Pixel Launcher Placement & ADHD Nag Style
            SectionCard(title = "Pixel Fit & ADHD Nag") {
                Text(
                    text = "Launcher Placement",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = settings.placementMode == PlacementMode.BELOW_PIXEL_DATE,
                        onClick = { mutateSettings { it.copy(placementMode = PlacementMode.BELOW_PIXEL_DATE) } },
                        label = { Text("Below Pixel Date") }
                    )
                    FilterChip(
                        selected = settings.placementMode == PlacementMode.TOP_ROW,
                        onClick = { mutateSettings { it.copy(placementMode = PlacementMode.TOP_ROW) } },
                        label = { Text("Top Row (3rd-party)") }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Overdue Nag Visual Style",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = settings.nagStyle == NagStyle.LAVA_BLOBS,
                        onClick = { mutateSettings { it.copy(nagStyle = NagStyle.LAVA_BLOBS) } },
                        label = { Text("Lava Blobs") }
                    )
                    FilterChip(
                        selected = settings.nagStyle == NagStyle.BREATHING_GLOW,
                        onClick = { mutateSettings { it.copy(nagStyle = NagStyle.BREATHING_GLOW) } },
                        label = { Text("Breathing") }
                    )
                    FilterChip(
                        selected = settings.nagStyle == NagStyle.HIGH_CONTRAST,
                        onClick = { mutateSettings { it.copy(nagStyle = NagStyle.HIGH_CONTRAST) } },
                        label = { Text("Clean Pill") }
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                SettingToggleRow(
                    title = "Quick Brain-Dump (+) Button",
                    subtitle = "1-tap translucent task capture sheet",
                    checked = settings.showQuickAddButton,
                    onCheckedChange = { v -> mutateSettings { it.copy(showQuickAddButton = v) } }
                )
                SettingToggleRow(
                    title = "Gemini Live (✦) Button",
                    subtitle = "Quick voice chat launch from widget",
                    checked = settings.showGeminiLiveButton,
                    onCheckedChange = { v -> mutateSettings { it.copy(showGeminiLiveButton = v) } }
                )
                SettingToggleRow(
                    title = "Use Fahrenheit (°F)",
                    subtitle = "Turn off for Celsius (°C)",
                    checked = settings.useFahrenheit,
                    onCheckedChange = { v -> mutateSettings { it.copy(useFahrenheit = v) } }
                )
            }

            // 6. Daily Anchor Pill
            SectionCard(title = "Daily Anchor Pill") {
                SettingToggleRow(
                    title = "Show Daily Anchor",
                    subtitle = "Stays on widget until tapped once per day",
                    checked = settings.dailyAnchorEnabled,
                    onCheckedChange = { v -> mutateSettings { it.copy(dailyAnchorEnabled = v) } }
                )

                var anchorDraft by remember(settings.dailyAnchorLabel) {
                    mutableStateOf(settings.dailyAnchorLabel)
                }
                OutlinedTextField(
                    value = anchorDraft,
                    onValueChange = {
                        anchorDraft = it
                        mutateSettings { s -> s.copy(dailyAnchorLabel = it) }
                    },
                    label = { Text("Anchor label (e.g. Meds, CPAP clean, Hydrate)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val doneToday = settings.dailyAnchorCompletedDate == LocalDate.now().toString()
                    Text(
                        text = if (doneToday) "Checked off for today ✓" else "Active today",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            scope.launch {
                                store.resetDailyAnchor()
                                AtAGlanceWidgetRenderer.updateAllWidgets(context)
                            }
                        }
                    ) {
                        Text("Reset for today")
                    }
                }
            }

            // 7. Permissions & Live Data Sources
            SectionCard(title = "Permissions & Device Access") {
                PermissionRow(
                    title = "Health Connect (Sleep, SpO2 & Steps)",
                    granted = hasHealthConnect,
                    onRequest = {
                        if (healthRepo.isAvailable()) {
                            healthPermissionLauncher.launch(HealthConnectRepository.REQUIRED_PERMISSIONS)
                        } else {
                            Toast.makeText(
                                context,
                                "Health Connect is not available on this device",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )
                PermissionRow(
                    title = "Bluetooth (Pixel Watch & Buds Battery)",
                    granted = hasBluetooth,
                    onRequest = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                    }
                )
                PermissionRow(
                    title = "1-Tap Gemini Live Helper (Accessibility)",
                    granted = hasGeminiLiveHelper,
                    onRequest = {
                        Toast.makeText(
                            context,
                            "Enable \"AtAGlance 1-Tap Gemini Live\" in Accessibility",
                            Toast.LENGTH_LONG
                        ).show()
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                )
                PermissionRow(
                    title = "Notification Mirror (Outlook + Watch Charged)",
                    granted = hasNotificationMirror,
                    onRequest = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                )
                PermissionRow(
                    title = "Outlook Calendar (CalendarContract)",
                    granted = hasCalendar,
                    onRequest = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR))
                    }
                )
                PermissionRow(
                    title = "Location (Weather)",
                    granted = hasLocation,
                    onRequest = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                )
            }

            // 8. Weather, Outlook & Google Tasks API Configuration
            SectionCard(title = "Weather, Outlook & Google Tasks") {
                Text(
                    text = "Weather Source",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = settings.weatherProvider == WeatherProviderType.OPEN_METEO_FREE,
                        onClick = { mutateSettings { it.copy(weatherProvider = WeatherProviderType.OPEN_METEO_FREE) } },
                        label = { Text("Open-Meteo (Free)") }
                    )
                    FilterChip(
                        selected = settings.weatherProvider == WeatherProviderType.GOOGLE_WEATHER_API,
                        onClick = { mutateSettings { it.copy(weatherProvider = WeatherProviderType.GOOGLE_WEATHER_API) } },
                        label = { Text("Google Weather API") }
                    )
                }

                if (settings.weatherProvider == WeatherProviderType.GOOGLE_WEATHER_API) {
                    var apiKeyDraft by remember(settings.googleWeatherApiKey) {
                        mutableStateOf(settings.googleWeatherApiKey)
                    }
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = {
                            apiKeyDraft = it
                            mutateSettings { s -> s.copy(googleWeatherApiKey = it) }
                        },
                        label = { Text("Google Maps Weather API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }

                SettingToggleRow(
                    title = "Outlook Calendars Only",
                    subtitle = "Filter Android calendars to Outlook / Exchange accounts",
                    checked = settings.outlookOnlyCalendarFilter,
                    onCheckedChange = { v -> mutateSettings { it.copy(outlookOnlyCalendarFilter = v) } }
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Google Tasks Sync",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (settings.googleTasksSignedIn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = settings.googleTasksAccountEmail.ifBlank { "Signed in with Google" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    store.updateSettings {
                                        it.copy(
                                            googleTasksSignedIn = false,
                                            googleTasksAccountEmail = ""
                                        )
                                    }
                                    store.updateSnapshot { snap ->
                                        snap.copy(
                                            tasks = snap.tasks.filterNot { it.syncedWithGoogle },
                                            lastUpdatedEpochMs = System.currentTimeMillis()
                                        )
                                    }
                                    AtAGlanceWidgetRenderer.updateAllWidgets(context)
                                    googleAuthIsError = false
                                    googleAuthMessage = "Signed out of Google Tasks"
                                }
                            }
                        ) {
                            Text("Sign out")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            WidgetRefreshScheduler.triggerImmediate(context)
                            Toast.makeText(context, "Syncing Google Tasks...", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Sync Google Tasks Now")
                    }
                } else {
                    Button(
                        onClick = {
                            scope.launch {
                                googleAuthBusy = true
                                googleAuthMessage = null
                                googleAuthIsError = false
                                try {
                                    when (val attempt = googleAuthManager.beginInteractiveSignIn()) {
                                        is GoogleTasksSignInAttempt.Authorized -> {
                                            finishGoogleSignIn(attempt.accessToken)
                                        }
                                        is GoogleTasksSignInAttempt.NeedsUserConsent -> {
                                            googleAuthLauncher.launch(
                                                IntentSenderRequest.Builder(attempt.pendingIntent.intentSender)
                                                    .build()
                                            )
                                        }
                                        is GoogleTasksSignInAttempt.Failed -> {
                                            googleAuthIsError = true
                                            googleAuthMessage = attempt.message
                                            Toast.makeText(context, attempt.message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                } finally {
                                    googleAuthBusy = false
                                }
                            }
                        },
                        enabled = !googleAuthBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (googleAuthBusy) "Connecting to Google..." else "Sign in with Google Tasks")
                    }
                    Text(
                        text = "Auto-refreshes OAuth tokens via Google Play Services. Leave disconnected to use fast on-device tasks & inbox dumps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                googleAuthMessage?.let { statusMsg ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (googleAuthIsError) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (googleAuthIsError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OAuth App Fingerprint",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FilledTonalButton(
                                onClick = {
                                    val sha1 = appSigningSha1
                                    if (sha1 != null) {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(
                                            ClipData.newPlainText("AtAGlance APK SHA-1", sha1)
                                        )
                                        Toast.makeText(context, "Copied SHA-1 to clipboard", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Signing SHA-1 unavailable", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = appSigningSha1 != null,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy SHA-1",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Copy SHA-1")
                            }
                        }
                        Text(
                            text = "Package: ${context.packageName}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "SHA-1: ${appSigningSha1 ?: "Unavailable"}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Register this package + SHA-1 in Google Cloud Console → Clients → Android, enable Google Tasks API, and add your account under Audience → Test users.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                var showManualToken by remember(settings.googleTasksBearerToken) {
                    mutableStateOf(settings.googleTasksBearerToken.isNotBlank())
                }
                TextButton(
                    onClick = { showManualToken = !showManualToken }
                ) {
                    Text(if (showManualToken) "Hide manual OAuth token" else "Advanced: Manual OAuth Bearer token")
                }

                if (showManualToken) {
                    var tasksTokenDraft by remember(settings.googleTasksBearerToken) {
                        mutableStateOf(settings.googleTasksBearerToken)
                    }
                    OutlinedTextField(
                        value = tasksTokenDraft,
                        onValueChange = {
                            tasksTokenDraft = it
                            mutateSettings { s -> s.copy(googleTasksBearerToken = it) }
                        },
                        label = { Text("Google Tasks Bearer Token (optional)") },
                        supportingText = {
                            Text("Optional override for testing without Play Services OAuth.")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SleepQualityDetailCard(sleep: SleepQualitySummary) {
    val badgeColor = when {
        sleep.hasLowSpO2Dip -> Color(0xFFFF5E3A)
        sleep.isFragmentedOrShort -> Color(0xFFD97706)
        else -> Color(0xFF10B981)
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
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
                Text(
                    text = "Last Night's Sleep (Pixel Watch)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = sleep.qualityLabel,
                        color = badgeColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "Asleep",
                    value = sleep.formattedDuration(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "SpO2 Avg / Min",
                    value = when {
                        sleep.avgSpO2Pct != null && sleep.minSpO2Pct != null ->
                            "${sleep.avgSpO2Pct}% / ${sleep.minSpO2Pct}%"
                        sleep.avgSpO2Pct != null -> "${sleep.avgSpO2Pct}%"
                        else -> "—"
                    },
                    highlightWarning = sleep.hasLowSpO2Dip,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Awake",
                    value = "${sleep.awakeMinutes}m (${sleep.awakeCount}x)",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "Deep",
                    value = "${sleep.deepMinutes}m",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "REM",
                    value = "${sleep.remMinutes}m",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Breathing",
                    value = sleep.avgRespiratoryRate?.let { "$it br/m" } ?: "—",
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "Synced via Health Connect (make sure Fitbit → Health Connect sync is enabled). Wellness summary only, not a medical device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlightWarning: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (highlightWarning) {
            Color(0xFFFF5E3A).copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (highlightWarning) Color(0xFFFF5E3A) else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun LiveWidgetPreviewCard(
    settings: WidgetSettings,
    snapshot: WidgetSnapshot,
    onStepCard: (delta: Int, totalCards: Int) -> Unit,
    onPinWidget: () -> Unit,
    onTestQuickAdd: () -> Unit,
    onTestQuickClear: () -> Unit,
    onTestGemini: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }
    val nowMs = remember(snapshot) { System.currentTimeMillis() }
    val cards = remember(snapshot, settings) {
        WidgetPriorityEngine.buildRightNowBillboardCards(snapshot, settings, nowMs)
    }
    var previewIndex by remember(cards.size) { mutableIntStateOf(0) }
    LaunchedEffect(cards.size) {
        if (cards.size > 1) {
            while (true) {
                delay(5000L)
                previewIndex = (previewIndex + 1) % cards.size
            }
        } else {
            previewIndex = 0
        }
    }
    val (activeCard, activeIdx) = WidgetPriorityEngine.selectActiveCard(cards, previewIndex)
    val counts = remember(snapshot) { TaskSummaryCalculator.compute(snapshot.tasks, today) }
    val showAnchor = DailyAnchorLogic.shouldShow(settings, today, LocalTime.now())
    val validWatch = remember(snapshot) {
        snapshot.bluetoothDevices.firstOrNull {
            it.kind == BluetoothDeviceKind.WATCH && it.batteryPercent in 0..100
        }
    }
    val audioPercent = remember(snapshot) {
        snapshot.airPodsStatus?.displayPercent
            ?: snapshot.bluetoothDevices.firstOrNull {
                it.kind == BluetoothDeviceKind.AUDIO && it.batteryPercent in 0..100
            }?.batteryPercent
    }
    val sleep = if (settings.showMorningSleepCard) {
        snapshot.sleepSummary?.takeIf { SleepCardFormatter.isFreshForStatChip(it, nowMs) }
    } else {
        null
    }
    val steps = if (settings.showStepsCard) snapshot.stepProgress else null
    val weather = snapshot.weather

    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Realistic Pixel Wallpaper Showcase Frame (Frameless Wallpaper-Native Widget)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF2B3E52),
                                Color(0xFF3E455C),
                                Color(0xFF222836)
                            )
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Frameless 4x2 Pixel System UI Widget Preview (directly on wallpaper)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 172.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                        // Zone 1: Weather & Date Hero + Quick Actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val dateText = today.format(dateFormatter)
                                if (weather != null) {
                                    Image(
                                        painter = painterResource(AtAGlanceWidgetRenderer.resolveWeatherDrawable(weather)),
                                        contentDescription = null,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(
                                        text = weather.displayTemp(settings.useFahrenheit),
                                        color = colorResource(R.color.widget_text_primary),
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.Normal,
                                        letterSpacing = (-1.0).sp,
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.size(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        val subtitle = buildString {
                                            append(weather.conditionText)
                                            weather.displayCompactHighLow(settings.useFahrenheit)?.let {
                                                append(" · ")
                                                append(it)
                                            }
                                        }
                                        Text(
                                            text = dateText,
                                            color = colorResource(R.color.widget_text_primary),
                                            fontSize = 15.sp,
                                            lineHeight = 18.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitle,
                                            color = colorResource(R.color.widget_text_secondary),
                                            fontSize = 12.sp,
                                            lineHeight = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = dateText,
                                            color = colorResource(R.color.widget_text_primary),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Tap to configure",
                                            color = colorResource(R.color.widget_text_secondary),
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (settings.showQuickAddButton) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(colorResource(R.color.widget_action_bg))
                                            .clickable { onTestQuickAdd() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            painter = painterResource(R.drawable.ic_plus),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (settings.showGeminiLiveButton) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(
                                                        colorResource(R.color.widget_gemini_start),
                                                        colorResource(R.color.widget_gemini_center),
                                                        colorResource(R.color.widget_gemini_end)
                                                    )
                                                )
                                            )
                                            .clickable { onTestGemini() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            painter = painterResource(R.drawable.ic_gemini_live),
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Zone 2: Priority Context Tonal Card
                        val contextBg = if (activeCard.isUrgent) {
                            colorResource(R.color.widget_card_urgent_surface)
                        } else {
                            colorResource(R.color.widget_card_surface)
                        }
                        val badgeBg = if (activeCard.isUrgent) {
                            colorResource(R.color.widget_icon_badge_urgent_bg)
                        } else {
                            colorResource(R.color.widget_icon_badge_bg)
                        }
                        val contextTextColor = if (activeCard.isUrgent) {
                            colorResource(R.color.widget_text_urgent)
                        } else {
                            colorResource(R.color.widget_text_primary)
                        }
                        val contextSubColor = if (activeCard.isUrgent) {
                            colorResource(R.color.widget_text_urgent)
                        } else {
                            colorResource(R.color.widget_text_secondary)
                        }
                        val activeIconType = WidgetPriorityEngine.resolveIconType(activeCard)
                        val contextIconRes = AtAGlanceWidgetRenderer.resolveContextDrawable(
                            iconType = activeIconType,
                            weather = weather
                        )
                        val shouldForceSplit = activeIconType == ContextIconType.MUSIC || activeCard.id == "airpods_librepods"
                        val splitParts = if (shouldForceSplit || activeCard.text.length > 22) {
                            activeCard.text.split(" · ", limit = 2)
                        } else {
                            listOf(activeCard.text)
                        }

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = contextBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 42.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = if (activeCard.isUrgent) 10.dp else 2.dp,
                                        vertical = if (activeCard.isUrgent) 6.dp else 4.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(badgeBg)
                                        .clickable {
                                            if (cards.size > 1) previewIndex = (previewIndex + 1) % cards.size
                                            onStepCard(1, cards.size)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(contextIconRes),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.size(10.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            if (cards.size > 1) previewIndex = (previewIndex + 1) % cards.size
                                            onStepCard(1, cards.size)
                                        },
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = if (splitParts.size == 2) splitParts[0] else activeCard.text,
                                        color = contextTextColor,
                                        fontSize = 15.sp,
                                        lineHeight = 18.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (splitParts.size == 2 && splitParts[1].isNotBlank()) {
                                        Text(
                                            text = splitParts[1],
                                            color = contextSubColor,
                                            fontSize = 12.sp,
                                            lineHeight = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (activeCard.actionLabel != null) {
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = colorResource(R.color.widget_join_bg)
                                    ) {
                                        Text(
                                            text = activeCard.actionLabel,
                                            color = colorResource(R.color.widget_join_text),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                if (cards.size > 1) {
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = colorResource(R.color.widget_pager_bg)
                                    ) {
                                        Text(
                                            text = "${activeIdx + 1}/${cards.size}",
                                            color = colorResource(R.color.widget_text_secondary),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Zone 3: Full-Width Telemetry Bento Strip
                        if (validWatch != null || audioPercent != null || sleep != null || steps != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(30.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (validWatch != null) {
                                    val isLow = validWatch.batteryPercent <= settings.watchLowBatteryThreshold
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isLow) {
                                            colorResource(R.color.widget_chip_warn_surface)
                                        } else {
                                            colorResource(R.color.widget_chip_surface)
                                        },
                                        modifier = Modifier
                                            .weight(0.8f)
                                            .fillMaxHeight()
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(if (isLow) R.drawable.ic_battery_low else R.drawable.ic_watch),
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text(
                                                text = "${validWatch.batteryPercent}%",
                                                color = if (isLow) {
                                                    colorResource(R.color.widget_chip_warn_text)
                                                } else {
                                                    colorResource(R.color.widget_text_primary)
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                if (audioPercent != null) {
                                    val isLowAudio = audioPercent <= 20
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isLowAudio) {
                                            colorResource(R.color.widget_chip_warn_surface)
                                        } else {
                                            colorResource(R.color.widget_chip_surface)
                                        },
                                        modifier = Modifier
                                            .weight(0.8f)
                                            .fillMaxHeight()
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(if (isLowAudio) R.drawable.ic_battery_low else R.drawable.ic_earbuds),
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text(
                                                text = "$audioPercent%",
                                                color = if (isLowAudio) {
                                                    colorResource(R.color.widget_chip_warn_text)
                                                } else {
                                                    colorResource(R.color.widget_text_primary)
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                if (sleep != null) {
                                    val isDip = sleep.hasLowSpO2Dip
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (isDip) {
                                            colorResource(R.color.widget_chip_warn_surface)
                                        } else {
                                            colorResource(R.color.widget_chip_surface)
                                        },
                                        modifier = Modifier
                                            .weight(1.35f)
                                            .fillMaxHeight()
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(if (isDip) R.drawable.ic_alert_badge else R.drawable.ic_sleep_moon),
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.size(5.dp))
                                            Text(
                                                text = SleepCardFormatter.formatCompactChip(sleep),
                                                color = if (isDip) {
                                                    colorResource(R.color.widget_chip_warn_text)
                                                } else {
                                                    colorResource(R.color.widget_text_primary)
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (steps != null) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = colorResource(R.color.widget_chip_surface),
                                        modifier = Modifier
                                            .weight(0.85f)
                                            .fillMaxHeight()
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_steps),
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.size(5.dp))
                                            Text(
                                                text = StepFormatter.formatCompact(steps.stepsToday),
                                                color = colorResource(R.color.widget_text_primary),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Zone 4: Full-Width Bottom Action Dock (Tasks Nag + Daily Anchor)
                        if (counts.hasAlert || showAnchor) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (counts.hasAlert) {
                                    val pillBrush = if (counts.overdue > 0) {
                                        Brush.horizontalGradient(
                                            listOf(Color(0xFFD93025), Color(0xFFE65100), Color(0xFFF29900))
                                        )
                                    } else {
                                        Brush.horizontalGradient(listOf(Color(0xFFE37400), Color(0xFFEA8600)))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(pillBrush)
                                            .clickable { onTestQuickClear() }
                                            .padding(start = 11.dp, end = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Image(
                                            painter = painterResource(
                                                if (counts.inbox > 0 && counts.overdue == 0) {
                                                    R.drawable.ic_inbox_tray
                                                } else {
                                                    R.drawable.ic_tasks_dot
                                                }
                                            ),
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = TaskSummaryCalculator.formatCompactNagLabel(counts),
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Image(
                                            painter = painterResource(R.drawable.ic_chevron_right_white),
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }

                                if (showAnchor) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = colorResource(R.color.widget_anchor_surface),
                                        modifier = Modifier.fillMaxHeight()
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(start = 11.dp, end = 13.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_anchor_circle),
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.size(5.dp))
                                            Text(
                                                text = settings.dailyAnchorLabel,
                                                color = colorResource(R.color.widget_anchor_text),
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                }
            }

            Button(
                onClick = onPinWidget,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Add Widget to Pixel Home Screen")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onTestQuickAdd,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("+ Dump", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                    onClick = onTestQuickClear,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("Tasks", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                    onClick = onTestGemini,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("Gemini Live", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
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
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Granted",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            OutlinedButton(onClick = onRequest, shape = RoundedCornerShape(12.dp)) {
                Text("Grant")
            }
        }
    }
}
