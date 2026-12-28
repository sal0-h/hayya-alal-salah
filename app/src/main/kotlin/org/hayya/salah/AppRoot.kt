// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah

import android.app.Activity
import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.hayya.core.*
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@Composable internal fun AppRoot(app: AppContainer, requested: PrayerKey?, consumeRequest: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val prefFlow = remember(app, retry) { app.settings.preferences.map { Result.success(it) }.catch { emit(Result.failure(it)) } }
    val historyFlow = remember(app, retry) { app.repository.changes.map { Result.success(it) }.catch { emit(Result.failure(it)) } }
    val prefsResult by prefFlow.collectAsStateWithLifecycle(initialValue = null)
    val historyResult by historyFlow.collectAsStateWithLifecycle(initialValue = null)
    val config = prefsResult?.getOrNull()
    val history = historyResult?.getOrNull()
    ReportDrawnWhen { prefsResult != null && (config?.place == null || historyResult != null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val errorMessage = stringResource(R.string.save_error)
    val resetError = stringResource(R.string.reset_error)
    val context = LocalContext.current
    var recordTarget by remember { mutableStateOf<Pair<PrayerKey, ZoneId>?>(null) }
    var recordBusy by remember { mutableStateOf(false) }
    fun perform(message: String = errorMessage, action: suspend () -> Unit) {
        scope.launch {
            try { action() } catch (e: CancellationException) { throw e } catch (_: Exception) { snackbar.showSnackbar(message) }
        }
    }
    val update: PreferencesUpdate = { transform -> perform { app.settings.update(transform) } }
    HayyaTheme(config?.appearance ?: remember { DeliveryLocale.appearance(context) }) {
        when {
            (prefsResult == null || config?.place != null && historyResult == null) -> Surface(Modifier.fillMaxSize()) {
                Box(contentAlignment = Alignment.Center) { LoadingIndicator() }
            }
            config == null -> Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.storage_error))
                    Button(onClick = { retry++ }) { Text(stringResource(R.string.retry)) }
                }
            }
            else -> AppShell(
                config, history, requested, consumeRequest, snackbar,
                retryHistory = { retry++ },
                onRecord = { key -> recordTarget = key to (config.place?.zone ?: ZoneId.systemDefault()) },
                update = update,
                savePlace = { place -> perform { app.settings.save(place) } },
                addPause = { perform { app.repository.addPause(it) } },
                removePause = { perform { app.repository.deletePause(it) } },
                endPause = { pause, day -> perform { app.repository.endPause(pause, day) } },
                deleteRecords = { perform { app.repository.deleteRecords() } },
                reset = {
                    perform(resetError) {
                        app.resetLocalData()
                        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
                        else (context as? Activity)?.recreate()
                    }
                },
                onLanguage = { language ->
                    perform {
                        app.settings.update { it.copy(language = language) }
                        DeliveryLocale.save(context, language)
                        context.getSharedPreferences("locale-bootstrap", 0).edit { putString("language", language) }
                        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales =
                            if (language == "system") LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language)
                        else (context as? Activity)?.recreate()
                    }
                },
            )
        }
        if (config != null) AutomaticLocationRefresh(config) { place -> perform { app.settings.save(place) } }
        recordTarget?.let { (key, zone) ->
            RecordDialog(
                key = key,
                busy = recordBusy,
                current = history?.records?.get(key)?.status,
                onSave = { status ->
                    recordBusy = true
                    perform { try { app.repository.record(key, status, zone); recordTarget = null } finally { recordBusy = false } }
                },
                onDismiss = { recordTarget = null },
            )
        }
    }
}

@Composable internal fun AppShell(
    config: AppPreferences,
    history: HistorySnapshot?,
    requested: PrayerKey? = null,
    consumeRequest: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    onRecord: (PrayerKey) -> Unit,
    update: PreferencesUpdate,
    savePlace: (ManualSetup) -> Unit,
    addPause: (PauseInterval) -> Unit,
    removePause: (PauseInterval) -> Unit,
    deleteRecords: () -> Unit,
    reset: () -> Unit,
    onLanguage: (String) -> Unit,
    retryHistory: () -> Unit = {},
    endPause: (PauseInterval, LocalDate) -> Unit = { _, _ -> },
    initialRoute: String = "today",
    clock: Clock = Clock.systemUTC(),
    scrollState: androidx.compose.foundation.ScrollState? = null,
) {
    // Reset must forget retained tab state as well as persisted data.
    val screens = key(config.place != null) { rememberSaveableStateHolder() }
    val timetable = config.place?.let { rememberTimetableCache(it) }
    var route by rememberSaveable { mutableStateOf(initialRoute) }
    var todayJumpNonce by rememberSaveable { mutableIntStateOf(0) }
    var locationParent by rememberSaveable { mutableStateOf("settings") }
    var pauseParent by rememberSaveable { mutableStateOf("settings") }
    var historyDay by rememberSaveable { mutableLongStateOf(clock.instant().atZone(config.place?.zone ?: ZoneId.systemDefault()).toLocalDate().toEpochDay()) }
    var setupDraft by rememberSaveable(
        stateSaver = androidx.compose.runtime.saveable.Saver(
            save = { PreferencesCodec.encode(AppPreferences(place = it)) },
            restore = { PreferencesCodec.decode(it).place },
        )
    ) { mutableStateOf<ManualSetup?>(null) }
    var choosingMethod by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(config.place) {
        if (config.place != null) {
            setupDraft = null
            choosingMethod = false
        }
    }
    val roots = listOf("today", "history", "settings")
    val labels = listOf(R.string.today, R.string.history, R.string.settings)
    val navIcons = listOf(R.drawable.ic_tab_today, R.drawable.ic_tab_history, R.drawable.ic_tab_settings)
    LaunchedEffect(requested, config.place) {
        val place = config.place
        if (requested != null && place != null) {
            val today = clock.instant().atZone(place.zone).toLocalDate()
            if (requested.date == today) {
                route = "today"
                todayJumpNonce++
            } else {
                route = "history"
                historyDay = requested.date.toEpochDay()
            }
            onRecord(requested)
            consumeRequest()
        }
    }
    fun goBack() {
        if (choosingMethod) choosingMethod = false
        else route = when {
            route == "location" -> locationParent
            route == "pause" -> pauseParent
            route in roots || route == "qibla" -> "today"
            else -> "settings"
        }
    }
    val subScreenTitle = when (route) {
        "location" -> R.string.location
        "calculation" -> R.string.calculation
        "alerts" -> R.string.prayer_alerts
        "fajr" -> R.string.fajr_alarm
        "focus" -> R.string.prayer_focus
        "pause" -> R.string.pause
        "appearance" -> R.string.appearance
        "privacy" -> R.string.privacy_data
        "credits" -> R.string.credits
        "qibla" -> R.string.qibla
        else -> null
    }
    BackHandler(route != "today" || choosingMethod, onBack = ::goBack)
    Scaffold(
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (config.place != null && route !in roots && subScreenTitle != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().statusBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 4.dp).heightIn(min = 52.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(
                                onClick = ::goBack,
                                modifier = Modifier.size(48.dp).testTag("screen-back"),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_back),
                                    contentDescription = stringResource(R.string.back),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Text(
                                stringResource(subScreenTitle),
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 12.dp).semantics { heading() },
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        },
        bottomBar = {
            if (config.place != null && route in roots) Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        roots.forEachIndexed { index, target ->
                            val selected = route == target
                            val accent = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            Column(
                                Modifier.weight(1f).testTag("nav-$target")
                                    .clip(RoundedCornerShape(12.dp))
                                    .selectable(selected, role = Role.Tab) {
                                        if (target == "today" && route == "today") todayJumpNonce++
                                        else route = target
                                    }
                                    .heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Surface(
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Icon(
                                        painterResource(navIcons[index]),
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp).size(20.dp),
                                    )
                                }
                                Text(
                                    stringResource(labels[index]),
                                    color = accent,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        val destination: @Composable () -> Unit = {
            val destinationScroll = scrollState ?: rememberScrollState()
            LaunchedEffect(choosingMethod) { if (choosingMethod) destinationScroll.scrollTo(0) }
            val scrolling = if (route == "today" && config.place != null) Modifier else Modifier.verticalScroll(destinationScroll)
            Column(
                Modifier.padding(padding).fillMaxSize().testTag("screen-$route")
                    .semantics { testTagsAsResourceId = true }
                    .then(scrolling)
                    .padding(horizontal = 20.dp, vertical = if (route == "today") 4.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (route == "today") 6.dp else 12.dp),
            ) {
                if (config.place != null && history == null) {
                    OutlinedButton(onClick = retryHistory) { Text(stringResource(R.string.retry)) }
                }
                val place = config.place
                if (place == null) {
                    SectionTitle(stringResource(R.string.app_name))
                    val draft = setupDraft
                    if (!choosingMethod || draft == null) {
                        SelectionField(stringResource(R.string.language), config.language, listOf("system", "en", "ru", "az", "ar"), { languageName(it) }, onLanguage)
                        SectionTitle(stringResource(R.string.choose_location))
                        ManualLocationScreen(draft, firstRun = true) {
                            setupDraft = it
                            choosingMethod = true
                            route = "today"
                        }
                    } else {
                        TextButton(onClick = { choosingMethod = false }, modifier = Modifier.testTag("setup-back")) { Text(stringResource(R.string.back)) }
                        MethodPicker(draft.zone, draft.profile) { setupDraft = draft.copy(calculation = CalculationSettings(it)) }
                        Button(onClick = { savePlace(draft) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("finish-setup")) {
                            Text(stringResource(R.string.confirm_setup))
                        }
                    }
                } else when (route) {
                    "today" -> TodayScreen(
                        config, history, onRecord, update,
                        onQibla = { route = "qibla" },
                        onLocation = { locationParent = "today"; route = "location" },
                        onPause = { pauseParent = "today"; route = "pause" },
                        clock = clock,
                        timetable = checkNotNull(timetable),
                        scrollState = scrollState,
                        returnTodayNonce = todayJumpNonce,
                    )
                    "history" -> HistoryScreen(config, history, LocalDate.ofEpochDay(historyDay), { historyDay = it.toEpochDay() }, onRecord, clock, checkNotNull(timetable))
                    "settings" -> SettingsHomeScreen(config, history, clock) { target ->
                        if (target == "location") locationParent = "settings"
                        if (target == "pause") pauseParent = "settings"
                        route = target
                    }
                    "location" -> ManualLocationScreen(place, save = savePlace)
                    "calculation" -> CalculationScreen(place, update)
                    "alerts" -> AlertsScreen(config, history, update)
                    "fajr" -> FajrScreen(config, history, update, clock)
                    "focus" -> FocusScreen(config, update)
                    "pause" -> PauseScreen(history, place.zone, addPause, removePause, endPause, clock)
                    "appearance" -> AppearanceScreen(config, update, onLanguage)
                    "privacy" -> PrivacyScreen(deleteRecords, reset)
                    "credits" -> CreditsScreen()
                    "qibla" -> QiblaScreen(place)
                }
            }
        }
        // Forms read current preferences on entry; only the three tabs retain UI state.
        if (config.place != null && route in roots) screens.SaveableStateProvider(route, destination)
        else key(route) { destination() }
    }
}

@Composable private fun SettingsHomeScreen(
    config: AppPreferences,
    history: HistorySnapshot?,
    clock: Clock,
    onNavigate: (String) -> Unit,
) {
    val place = config.place
    val activeAlerts = config.alerts.values.count { it.mode != AlertMode.OFF }
    val alertsSummary = if (activeAlerts == 0) stringResource(R.string.alert_off)
    else stringResource(R.string.alerts_active_count, numberLabel(activeAlerts))

    val fajrSummary = if (!config.fajr.enabled) {
        stringResource(R.string.alert_off)
    } else if (config.fajr.mode == FajrMode.FIXED) {
        wallTimeLabel(config.fajr.fixedTime)
    } else {
        val m = config.fajr.offsetMinutes
        if (m == 0) stringResource(R.string.at_fajr)
        else stringResource(if (m < 0) R.string.minutes_before else R.string.minutes_after, numberLabel(kotlin.math.abs(m)))
    }

    val focusSummary = if (config.focus.enabled) {
        stringResource(R.string.focus_active_status, numberLabel(config.focus.packages.size))
    } else {
        stringResource(R.string.alert_off)
    }

    val today = place?.let { clock.instant().atZone(it.zone).toLocalDate() }
    val pauses = history?.pauses.orEmpty()
    val pausedNow = today != null && pauses.any { today in it }
    val pauseSummary = when {
        pausedNow -> stringResource(R.string.paused_today)
        pauses.isNotEmpty() -> numberLabel(pauses.size)
        else -> stringResource(R.string.alert_off)
    }

    val paletteLabel = stringResource(
        when (config.appearance.palette) {
            Palette.TEAL -> R.string.teal
            Palette.INK -> R.string.ink
            Palette.PLUM -> R.string.plum
        }
    )
    val themeLabel = stringResource(
        when (config.appearance.theme) {
            ThemePreference.SYSTEM -> R.string.follow_system
            ThemePreference.LIGHT -> R.string.light
            ThemePreference.DARK -> R.string.dark
        }
    )

    SectionTitle(stringResource(R.string.settings))

    GroupLabel(stringResource(R.string.settings_group_times))
    GroupCard {
        SettingsRow(
            title = stringResource(R.string.location),
            summary = place?.name,
            tag = "settings-location",
            onClick = { onNavigate("location") },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        SettingsRow(
            title = stringResource(R.string.calculation),
            summary = place?.profile?.let { profileName(it) },
            tag = "settings-calculation",
            onClick = { onNavigate("calculation") },
        )
    }

    GroupLabel(stringResource(R.string.settings_group_reminders))
    GroupCard {
        SettingsRow(
            title = stringResource(R.string.prayer_alerts),
            summary = alertsSummary,
            tag = "settings-alerts",
            onClick = { onNavigate("alerts") },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        SettingsRow(
            title = stringResource(R.string.fajr_alarm),
            summary = fajrSummary,
            tag = "settings-fajr",
            onClick = { onNavigate("fajr") },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        SettingsRow(
            title = stringResource(R.string.prayer_focus),
            summary = focusSummary,
            tag = "settings-focus",
            onClick = { onNavigate("focus") },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        SettingsRow(
            title = stringResource(R.string.pause),
            summary = pauseSummary,
            tag = "settings-pause",
            onClick = { onNavigate("pause") },
        )
    }

    GroupLabel(stringResource(R.string.settings_group_app))
    GroupCard {
        SettingsRow(
            title = stringResource(R.string.appearance),
            summary = "$paletteLabel · $themeLabel",
            tag = "settings-appearance",
            onClick = { onNavigate("appearance") },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        SettingsRow(
            title = stringResource(R.string.privacy_data),
            summary = null,
            tag = "settings-privacy",
            onClick = { onNavigate("privacy") },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        SettingsRow(
            title = stringResource(R.string.credits),
            summary = null,
            tag = "settings-credits",
            onClick = { onNavigate("credits") },
        )
    }
    Spacer(Modifier.height(8.dp))
}

@Composable private fun SettingsRow(
    title: String,
    summary: String?,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_end),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
