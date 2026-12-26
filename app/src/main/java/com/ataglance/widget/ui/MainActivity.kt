package com.ataglance.widget.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.domain.DailyAnchorLogic
import com.ataglance.widget.domain.TaskSummaryCalculator
import com.ataglance.widget.domain.WidgetPriorityEngine
import com.ataglance.widget.model.NagStyle
import com.ataglance.widget.model.PlacementMode
import com.ataglance.widget.model.WeatherProviderType
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import com.ataglance.widget.ui.theme.AtAGlanceTheme
import com.ataglance.widget.util.GeminiLiveLauncher
import com.ataglance.widget.widget.AtAGlanceWidgetProvider
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import com.ataglance.widget.worker.WidgetRefreshScheduler
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = WidgetStateStore(applicationContext)

        // If launched as AppWidget configuration, mark OK so launcher keeps the widget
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

    val settings by store.settingsFlow.collectAsState(initial = WidgetSettings())
    val snapshot by store.snapshotFlow.collectAsState(initial = WidgetSnapshot())
    var permissionTick by remember { mutableIntStateOf(0) }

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
                            text = "Pixel-seamless ADHD & calendar widget",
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

            // 2. Preview / Demo Mode Toggle
            SectionCard(title = "Mode") {
                SettingToggleRow(
                    title = "Preview Demo Data",
                    subtitle = "Shows realistic weather, Outlook sync, Bluetooth buds, and overdue tasks until you turn it off for live data.",
                    checked = settings.demoModeEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            store.updateSettings { it.copy(demoModeEnabled = enabled) }
                            if (enabled) {
                                store.updateSnapshot { store.buildDemoSnapshot() }
                                AtAGlanceWidgetRenderer.updateAllWidgets(context)
                            } else {
                                WidgetRefreshScheduler.triggerImmediate(context)
                            }
                        }
                    }
                )
            }

            // 3. Pixel Launcher Placement & ADHD Nag Style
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

            // 4. Daily Anchor Pill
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
                    label = { Text("Anchor label (e.g. Meds, Hydrate)") },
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

            // 5. Permissions & Live Data Sources
            SectionCard(title = "Permissions & Device Access") {
                PermissionRow(
                    title = "Location (Weather)",
                    granted = hasLocation,
                    onRequest = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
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
                    title = "Bluetooth Earbuds Battery",
                    granted = hasBluetooth,
                    onRequest = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                    }
                )
                PermissionRow(
                    title = "Outlook Notification Mirror (MDM fallback)",
                    granted = hasNotificationMirror,
                    onRequest = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                )
            }

            // 6. Weather, Outlook & Google Tasks API Configuration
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

                var tasksTokenDraft by remember(settings.googleTasksBearerToken) {
                    mutableStateOf(settings.googleTasksBearerToken)
                }
                OutlinedTextField(
                    value = tasksTokenDraft,
                    onValueChange = {
                        tasksTokenDraft = it
                        mutateSettings { s -> s.copy(googleTasksBearerToken = it) }
                    },
                    label = { Text("Google Tasks OAuth Token (optional)") },
                    supportingText = {
                        Text("Leave empty to use fast on-device ADHD tasks; paste a Google Tasks Bearer token to sync with Google Tasks.")
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LiveWidgetPreviewCard(
    settings: WidgetSettings,
    snapshot: WidgetSnapshot,
    onPinWidget: () -> Unit,
    onTestQuickAdd: () -> Unit,
    onTestQuickClear: () -> Unit,
    onTestGemini: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }
    val cards = remember(snapshot, settings) {
        WidgetPriorityEngine.buildCards(snapshot, settings, System.currentTimeMillis())
    }
    val (activeCard, _) = WidgetPriorityEngine.selectActiveCard(cards, snapshot.activeCardIndex)
    val counts = remember(snapshot) { TaskSummaryCalculator.compute(snapshot.tasks, today) }
    val showAnchor = DailyAnchorLogic.shouldShow(settings, today, LocalTime.now())

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF476359),
                            Color(0xFF6B5E73),
                            Color(0xFF9C7E6A)
                        )
                    )
                )
                .padding(18.dp)
        ) {
            if (settings.placementMode == PlacementMode.BELOW_PIXEL_DATE) {
                Text(
                    text = today.format(dateFormatter),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val weather = snapshot.weather
                    val primaryText = when (settings.placementMode) {
                        PlacementMode.TOP_ROW -> {
                            val d = today.format(dateFormatter)
                            if (weather != null) "$d  ·  ${weather.iconEmoji} ${weather.displayTemp(settings.useFahrenheit)}" else d
                        }
                        PlacementMode.BELOW_PIXEL_DATE -> {
                            if (weather != null) {
                                "${weather.iconEmoji} ${weather.displayTemp(settings.useFahrenheit)}  ·  ${weather.conditionText}"
                            } else {
                                "AtAGlance Ready"
                            }
                        }
                    }

                    Text(
                        text = primaryText,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Normal
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${activeCard.badgeEmoji} ${activeCard.text}",
                            color = Color.White.copy(alpha = 0.94f),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        if (activeCard.actionLabel != null) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.24f)
                            ) {
                                Text(
                                    text = "${activeCard.actionLabel} ↗",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (counts.hasAlert) {
                            val parts = buildList {
                                if (counts.overdue > 0) add("${counts.overdue} overdue")
                                if (counts.dueToday > 0) add("${counts.dueToday} today")
                            }
                            val pillBrush = if (counts.overdue > 0) {
                                Brush.horizontalGradient(
                                    listOf(Color(0xE6F43F5E), Color(0xE6F97316), Color(0xE6F59E0B))
                                )
                            } else {
                                Brush.horizontalGradient(listOf(Color(0xCCD97706), Color(0xCCB45309)))
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(pillBrush)
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = parts.joinToString(" · "),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (showAnchor) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.22f)
                            ) {
                                Text(
                                    text = "○ ${settings.dailyAnchorLabel}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (settings.showQuickAddButton) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (settings.showGeminiLiveButton) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0x6660A5FA), Color(0x55C084FC))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onPinWidget,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Add Widget to Pixel Home Screen")
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onTestQuickAdd,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("+ Dump", color = Color.White)
                }
                OutlinedButton(
                    onClick = onTestQuickClear,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Tasks", color = Color.White)
                }
                OutlinedButton(
                    onClick = onTestGemini,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("✦ Live", color = Color.White)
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
