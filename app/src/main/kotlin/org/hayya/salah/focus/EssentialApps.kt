// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah.focus

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager

object EssentialApps {
    private const val CACHE_TTL_MS = 5 * 60_000L

    internal data class CachedPackages(
        val excluded: Set<String>,
        val homes: Set<String>,
        val transientSystem: Set<String>,
        val capturedAt: Long,
    )

    @Volatile private var cache: CachedPackages? = null

    fun invalidateCache() {
        cache = null
    }

    internal fun snapshot(context: Context): CachedPackages {
        val now = SystemClock.elapsedRealtime()
        val existing = cache
        if (existing != null && now - existing.capturedAt < CACHE_TTL_MS) return existing
        val homes = homePackages(context)
        val imes = inputMethodPackages(context)
        val transient = buildSet {
            add("android")
            add("com.android.systemui")
            add("com.samsung.android.systemui")
            add("com.samsung.android.app.cocktailbarservice")
            add("com.samsung.android.app.aodservice")
            addAll(imes)
        }
        val excluded = excluded(context, homes, imes)
        return CachedPackages(excluded, homes, transient, now).also { cache = it }
    }

    fun homePackages(context: Context): Set<String> = buildSet {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.let(::add)
        context.packageManager.queryIntentActivities(homeIntent, 0)
            .forEach { it.activityInfo?.packageName?.let(::add) }
    }

    fun inputMethodPackages(context: Context): Set<String> = buildSet {
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList
            ?.forEach { add(it.packageName) }
    }

    fun excluded(context: Context): Set<String> =
        excluded(context, homePackages(context), inputMethodPackages(context))

    private fun excluded(context: Context, homes: Set<String>, imes: Set<String>): Set<String> = buildSet {
        add(context.packageName)
        addAll(listOf(
            "android", "com.android.systemui", "com.samsung.android.systemui",
            "com.android.settings", "com.android.phone", "com.android.server.telecom",
            "com.android.incallui", "com.android.emergency",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.samsung.android.incallui", "com.samsung.android.app.telephonyui",
            "com.samsung.android.dialer", "com.samsung.android.app.cocktailbarservice",
            "com.samsung.android.app.aodservice",
        ))
        addAll(homes)
        addAll(imes)
        listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(android.provider.Settings.ACTION_SETTINGS),
            Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("sms", "", null)),
        ).forEach {
            context.packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.let(::add)
        }
    }

    fun selectable(context: Context): List<Pair<String, String>> {
        val excluded = excluded(context)
        return context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName !in excluded && it.activityInfo.applicationInfo.uid >= 10000 }
            .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase(java.util.Locale.ROOT) }
    }
}
