// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah.focus

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import org.hayya.core.*
import org.hayya.salah.*
import org.hayya.salah.alerts.AlarmCoordinator
import org.hayya.salah.alerts.AlarmSystemReceiver
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Observes package/window metadata only. Never retrieves nodes, text, gestures or keys. */
class PrayerFocusService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var foreground: String? = null
    private var config: AppPreferences? = null
    private var history: HistorySnapshot? = null
    private var refreshJob: Job? = null
    private var overlay: View? = null
    private var displayed: FocusWindow? = null
    private var displayedLanguage: String? = null
    private var displayedAppearance: AppearancePreferences? = null
    private var sessionBypass: FocusBypass? = null

    // Cached schedule + active window avoid astronomical and IPC work on every window event.
    private var cachedPlaceKey: ManualSetup? = null
    private var cachedScheduleDate: LocalDate? = null
    private var cachedSchedules: List<DailySchedule> = emptyList()
    private var activeWindow: FocusWindow? = null
    private var nextBoundaryAt: Instant? = null
    private var lastEventTypes: Int = -1
    private var pendingHomeTarget: String? = null
    private var receiverRegistered = false

    private val boundary = Runnable { recomputeState() }
    private val homeSafetyKick = Runnable {
        val target = pendingHomeTarget
        pendingHomeTarget = null
        if (target != null && foreground == target && overlay == null) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> recomputeState()
                Intent.ACTION_SCREEN_OFF -> handler.removeCallbacks(homeSafetyKick)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = java.lang.ref.WeakReference(this)
        EssentialApps.invalidateCache()
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(this, screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
        scope.launch {
            try {
                combine(appContainer.settings.preferences, appContainer.repository.changes) { prefs, records -> prefs to records }
                    .collect { (prefs, records) ->
                        if (sessionBypass != null && prefs.focus.bypass == sessionBypass) sessionBypass = null
                        config = prefs
                        history = records
                        updateEventSubscription(prefs)
                        connection.value = true
                        recomputeState()
                    }
            } catch (_: Exception) {
                hide()
                cancelBoundary()
            }
        }
    }

    private fun updateEventSubscription(prefs: AppPreferences) {
        val wanted = if (prefs.focus.enabled && prefs.focus.packages.isNotEmpty() && prefs.focus.prayers.isNotEmpty())
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        if (wanted == lastEventTypes) return
        val info = serviceInfo ?: return
        info.eventTypes = wanted
        serviceInfo = info
        lastEventTypes = wanted
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = event.packageName?.toString() ?: return
        // Own activity focus comes directly from its window callback. Delayed accessibility
        // events from that activity or our overlay must not replace a newer external app.
        if (name == packageName || event.eventTime < ownFocusedAt) return

        val prefs = config
        val packages = EssentialApps.snapshot(this)
        val isBlockedTarget = prefs != null && prefs.focus.enabled &&
            name in prefs.focus.packages && name !in packages.excluded
        val className = event.className?.toString().orEmpty()
        val isRecentsOverlay = name == "com.android.systemui" &&
            (className.contains("Recents", ignoreCase = true) || className.contains("Overview", ignoreCase = true))
        val isHomeOrRecents = name in packages.homes || isRecentsOverlay
        val isTransientSystem = !isBlockedTarget && !isHomeOrRecents &&
            (name in packages.transientSystem || !event.isFullScreen)

        if (isBlockedTarget) {
            cancelHomeKick()
            foreground = name
            onForegroundChanged()
            return
        }

        // Never let transient overlays (notification shade, volume bar, keyboard, Edge panel,
        // popups) dismiss an active blocking overlay or erase the underlying blocked app.
        if (isTransientSystem) return

        // If the user swipes up from a blocked app to Home/Recents while the overlay is showing,
        // hide the overlay and send Home so a partial swipe-up cannot drop back into the blocked app.
        if (overlay != null && isHomeOrRecents) {
            foreground = name
            hide()
            performGlobalAction(GLOBAL_ACTION_HOME)
            scheduleHomeKick(name)
            return
        }

        cancelHomeKick()
        foreground = name
        onForegroundChanged()
    }

    private fun scheduleHomeKick(homePackage: String) {
        handler.removeCallbacks(homeSafetyKick)
        pendingHomeTarget = homePackage
        handler.postDelayed(homeSafetyKick, 280L)
    }

    private fun cancelHomeKick() {
        pendingHomeTarget = null
        handler.removeCallbacks(homeSafetyKick)
    }

    private fun onForegroundChanged() {
        val now = Instant.now()
        val boundaryDue = nextBoundaryAt != null && !now.isBefore(nextBoundaryAt)
        if (boundaryDue || (activeWindow == null && cachedSchedules.isEmpty())) {
            recomputeState()
        } else {
            applyOverlay(activeWindow)
        }
    }

    private fun recomputeState() {
        refreshJob?.cancel()
        cancelBoundary()
        val prefs = config ?: return clearState()
        val records = history ?: return clearState()
        val place = prefs.place ?: return clearState()
        if (!prefs.focus.enabled || prefs.focus.packages.isEmpty() || prefs.focus.prayers.isEmpty()) {
            return clearState()
        }
        refreshJob = scope.launch {
            val now = Instant.now()
            val localDate = now.atZone(place.zone).toLocalDate()
            val schedules = if (cachedPlaceKey == place && cachedScheduleDate == localDate && cachedSchedules.isNotEmpty()) {
                cachedSchedules
            } else {
                withContext(Dispatchers.Default) {
                    val calculator = LocalPrayerCalculator()
                    (-1L..2L).mapNotNull { day ->
                        (calculator.calculate(localDate.plusDays(day), place.point, place.zone, place.calculation) as? CalculationResult.Available)?.schedule
                    }
                }.also {
                    cachedPlaceKey = place
                    cachedScheduleDate = localDate
                    cachedSchedules = it
                }
            }
            val bypass = sessionBypass?.takeIf { it.expiresAt > now } ?: prefs.focus.bypass
            val window = focusWindow(schedules, prefs.focus.prayers, records.records, records.pauses, now, bypass)
            activeWindow = window
            val next = nextFocusBoundary(schedules, records.pauses, now, place.zone, window)
            nextBoundaryAt = next
            scheduleBoundary(now, next)
            applyOverlay(window)
        }
    }

    private fun applyOverlay(window: FocusWindow?) {
        val prefs = config ?: return hide()
        val packages = EssentialApps.snapshot(this)
        val fg = foreground
        if (window == null || ownWindowFocused || !prefs.focus.enabled || fg == null ||
            fg !in prefs.focus.packages || fg in packages.excluded) {
            hide()
        } else {
            show(window)
        }
    }

    private fun clearState() {
        activeWindow = null
        nextBoundaryAt = null
        hide()
    }

    private fun boundaryPending(): PendingIntent = PendingIntent.getBroadcast(
        this, 0,
        Intent(this, AlarmSystemReceiver::class.java).setAction(ACTION_FOCUS_BOUNDARY),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleBoundary(now: Instant, at: Instant?) {
        handler.removeCallbacks(boundary)
        val alarm = getSystemService(AlarmManager::class.java)
        val pending = boundaryPending()
        if (at == null) {
            alarm.cancel(pending)
            return
        }
        val delayMs = Duration.between(now, at).toMillis().coerceAtLeast(1L)
        handler.postDelayed(boundary, delayMs)
        // Non-wakeup RTC alarm avoids waking the CPU during Doze while still updating promptly when awake.
        if (AlarmCoordinator.exactAccess(this)) {
            try { alarm.setExact(AlarmManager.RTC, at.toEpochMilli(), pending) }
            catch (_: SecurityException) { alarm.set(AlarmManager.RTC, at.toEpochMilli(), pending) }
        } else {
            alarm.set(AlarmManager.RTC, at.toEpochMilli(), pending)
        }
    }

    private fun cancelBoundary() {
        handler.removeCallbacks(boundary)
        runCatching { getSystemService(AlarmManager::class.java).cancel(boundaryPending()) }
    }

    private fun show(window: FocusWindow) {
        if (displayed == window && overlay != null && displayedLanguage == config?.language && displayedAppearance == config?.appearance) return
        hide()
        val place = config?.place
        val root = focusOverlayContent(
            base = this,
            language = config?.language ?: "system",
            appearance = config?.appearance ?: AppearancePreferences(),
            prayer = window.target.prayer,
            onRecord = {
                foreground = packageName
                hide()
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("serviceDate", window.target.date.toString())
                    .putExtra("prayer", window.target.prayer.name))
            },
            onBypass = {
                val bypass = FocusBypass(window.target, window.expiresAt)
                sessionBypass = bypass
                activeWindow = null
                hide() // Emergency control works immediately, including if persistent storage fails.
                scope.launch {
                    try {
                        appContainer.settings.update { it.copy(focus = it.focus.copy(bypass = bypass)) }
                        if (sessionBypass == bypass) {
                            sessionBypass = null
                            recomputeState()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        /* Keep the immediate escape until its normal expiry. */
                    }
                }
            },
            expiresAt = window.expiresAt,
            zone = place?.zone,
        )
        try {
            getSystemService(WindowManager::class.java).addView(
                root,
                WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    android.graphics.PixelFormat.OPAQUE,
                ),
            )
            overlay = root
            displayed = window
            displayedLanguage = config?.language
            displayedAppearance = config?.appearance
        } catch (_: Exception) {
            hide()
        }
    }

    private fun hide() {
        overlay?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        overlay = null
        displayed = null
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        hide()
        applyOverlay(activeWindow)
    }

    override fun onInterrupt() {
        hide()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        connection.value = false
        hide()
        cancelBoundary()
        cancelHomeKick()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connection.value = false
        hide()
        cancelBoundary()
        cancelHomeKick()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
        if (instance?.get() === this) instance = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_FOCUS_BOUNDARY = "org.hayya.salah.FOCUS_BOUNDARY"
        private val connection = kotlinx.coroutines.flow.MutableStateFlow(false)
        val connected: kotlinx.coroutines.flow.StateFlow<Boolean> = connection
        private var instance: java.lang.ref.WeakReference<PrayerFocusService>? = null
        private var ownWindow: java.lang.ref.WeakReference<View>? = null
        private var ownFocusedAt = 0L
        private val ownWindowFocused get() = ownWindow?.get()?.hasWindowFocus() == true

        fun onOwnWindowFocus(focused: Boolean, view: View) {
            if (focused) {
                ownWindow = java.lang.ref.WeakReference(view)
                ownFocusedAt = SystemClock.uptimeMillis()
                instance?.get()?.let {
                    it.cancelHomeKick()
                    it.foreground = it.packageName
                    it.applyOverlay(it.activeWindow)
                }
            } else if (ownWindow?.get() === view) {
                ownWindow = null
                instance?.get()?.onForegroundChanged()
            }
        }

        fun onTimeChanged() {
            EssentialApps.invalidateCache()
            instance?.get()?.let {
                it.cachedScheduleDate = null
                it.recomputeState()
            }
        }

        fun onFocusBoundary() {
            instance?.get()?.recomputeState()
        }

        fun releaseOverlay() {
            instance?.get()?.let {
                it.cancelHomeKick()
                it.cancelBoundary()
                it.hide()
                it.disableSelf()
            }
        }
    }
}
