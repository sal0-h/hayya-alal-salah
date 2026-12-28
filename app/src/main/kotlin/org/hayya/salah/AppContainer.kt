// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.hayya.core.Prayer
import org.hayya.core.PrayerKey
import org.hayya.core.PrayerStatus
import org.hayya.salah.alerts.*
import org.hayya.salah.data.PrayerDatabase
import java.io.IOException
import java.time.LocalDate

class SalahApplication : Application() {
    val container by lazy { AppContainer(this) }
    override fun onCreate() {
        super.onCreate()
        if (AlarmCoordinator.unlocked(this)) container.startIntegrations()
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (AlarmCoordinator.unlocked(this)) container.refreshIntegrations(force = true)
    }
}

private data class AlarmTriggerKey(
    val place: ManualSetup?,
    val alerts: Map<Prayer, PrayerAlert>,
    val fajr: FajrPreferences,
    val language: String,
    val appearance: AppearancePreferences,
    val relevantStatuses: Map<PrayerKey, PrayerStatus>,
    val pauses: List<org.hayya.core.PauseInterval>,
)

private data class WidgetTriggerKey(
    val place: ManualSetup?,
    val appearance: AppearancePreferences,
    val language: String,
)

class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SetupStore(context)
    val database: PrayerDatabase by lazy { Room.databaseBuilder(context, PrayerDatabase::class.java, "prayer-history.db").build() }
    val repository: PrayerRepository by lazy { PrayerRepository(database, scope) }
    private var alarmJob: Job? = null
    private var widgetJob: Job? = null
    @Volatile private var lastRefreshAt = 0L

    fun startIntegrations() {
        if (alarmJob?.isActive != true) {
            alarmJob = scope.launch {
                combine(settings.preferences, repository.changes) { prefs, history ->
                    val cutoff = LocalDate.now().minusDays(2)
                    val relevant = history.records.entries
                        .filter { it.key.date >= cutoff }
                        .associate { it.key to it.value.status }
                    AlarmTriggerKey(prefs.place, prefs.alerts, prefs.fajr, prefs.language, prefs.appearance, relevant, history.pauses)
                }.distinctUntilChanged().collect {
                    try {
                        AlarmCoordinator.reconcile(context)
                        lastRefreshAt = SystemClock.elapsedRealtime()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        /* Keep persisted events if private storage is unavailable. */
                    }
                }
            }
        }
        if (widgetJob?.isActive != true) {
            widgetJob = scope.launch {
                settings.preferences
                    .map { WidgetTriggerKey(it.place, it.appearance, it.language) }
                    .distinctUntilChanged()
                    .collect {
                        try {
                            org.hayya.salah.widgets.WidgetUpdater.update(context)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            /* Preserve existing widget state if private storage is unavailable. */
                        }
                    }
            }
        }
    }

    suspend fun removeImportedAudio(audio: org.hayya.salah.data.AudioEntity) {
        settings.update { prefs ->
            prefs.copy(
                alerts = prefs.alerts.mapValues { (_, alert) ->
                    if (alert.sound == audio.id) alert.copy(sound = "builtin_adhan") else alert
                },
                fajr = if (prefs.fajr.sound == audio.id) prefs.fajr.copy(sound = "builtin_fajr") else prefs.fajr,
            )
        }
        withContext(Dispatchers.IO) {
            val file = context.filesDir.resolve("audio").resolve(audio.fileName)
            if (file.exists() && !file.delete()) throw IOException("Private audio deletion incomplete")
        }
        repository.deleteAudio(audio.id)
    }

    /** Keep setup available for retry if deleting a private audio file fails. */
    suspend fun resetLocalData() {
        settings.update {
            it.copy(
                alerts = Prayer.entries.associateWith { PrayerAlert() },
                fajr = it.fajr.copy(enabled = false),
                focus = it.focus.copy(enabled = false, bypass = null),
            )
        }
        org.hayya.salah.focus.PrayerFocusService.releaseOverlay()
        AlarmCoordinator.cancelAll(context)
        repository.reset()
        withContext(Dispatchers.IO) {
            val audio = context.filesDir.resolve("audio")
            if (audio.exists() && !audio.deleteRecursively()) throw IOException("Private audio deletion incomplete")
        }
        settings.reset()
        // Wait for reconciliation that may still hold pre-reset preferences.
        AlarmCoordinator.cancelAll(context)
        DeliveryLocale.clear(context)
        context.getSharedPreferences("locale-bootstrap", 0).edit { clear() }
        org.hayya.salah.widgets.WidgetUpdater.update(context)
    }

    fun refreshIntegrations(force: Boolean = false) {
        val alreadyRunning = alarmJob?.isActive == true && widgetJob?.isActive == true
        startIntegrations()
        val now = SystemClock.elapsedRealtime()
        if (!force && (!alreadyRunning || now - lastRefreshAt < 10_000L)) return
        lastRefreshAt = now
        scope.launch {
            runCatching {
                AlarmCoordinator.reconcile(context)
                org.hayya.salah.widgets.WidgetUpdater.update(context)
            }
        }
    }
}

val Context.appContainer get() = (applicationContext as SalahApplication).container
