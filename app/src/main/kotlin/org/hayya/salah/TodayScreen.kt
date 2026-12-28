// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.hayya.core.*
import java.time.*
import java.time.format.FormatStyle

private val firstTimetableDay = LocalDate.of(1900, 1, 1).toEpochDay()
private val lastTimetablePage = (LocalDate.of(2100, 12, 31).toEpochDay() - firstTimetableDay).toInt()
private fun timetablePage(day: Long) = (day - firstTimetableDay).coerceIn(0L, lastTimetablePage.toLong()).toInt()
private fun timetableDay(page: Int) = LocalDate.ofEpochDay(firstTimetableDay + page)

@Composable internal fun TodayScreen(
    config: AppPreferences,
    history: HistorySnapshot?,
    onRecord: (PrayerKey) -> Unit,
    update: PreferencesUpdate,
    onQibla: () -> Unit,
    onLocation: () -> Unit,
    onPause: () -> Unit,
    clock: Clock = Clock.systemUTC(),
    timetable: TimetableCache,
    scrollState: ScrollState? = null,
    returnTodayNonce: Int = 0,
) {
    val place = config.place ?: return
    val now = foregroundInstant(clock)
    val today = now.atZone(place.zone).toLocalDate()
    val todayPage = timetablePage(today.toEpochDay())
    val pager = rememberPagerState(initialPage = todayPage) { lastTimetablePage + 1 }
    var lastTodayPage by rememberSaveable { mutableIntStateOf(todayPage) }
    LaunchedEffect(todayPage) {
        val followedToday = pager.settledPage == lastTodayPage && !pager.isScrollInProgress
        if (followedToday && lastTodayPage != todayPage) pager.scrollToPage(todayPage)
        lastTodayPage = todayPage
    }

    val scope = rememberCoroutineScope()
    val reducedMotion = config.appearance.reducedMotion
    fun selectPage(page: Int) {
        if (page !in 0..lastTimetablePage) return
        scope.launch {
            if (reducedMotion || kotlin.math.abs(page - pager.currentPage) > 1) pager.scrollToPage(page)
            else pager.animateScrollToPage(page, animationSpec = tween(240))
        }
    }
    LaunchedEffect(returnTodayNonce) {
        if (returnTodayNonce > 0 && pager.settledPage != todayPage) selectPage(todayPage)
    }

    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    // Prefetch adjacent calculations ahead of swipes so left/right paging stays instant.
    LaunchedEffect(timetable, pager.currentPage) {
        val date = timetableDay(pager.currentPage)
        for (offset in listOf(0L, -1L, 1L, -2L, 2L)) timetable.load(date.plusDays(offset))
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Top header: place name + Qibla pill + compact legend info icon.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).heightIn(min = 48.dp)
                    .testTag("today-location").clickable(onClick = onLocation)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    place.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            val qiblaShape = RoundedCornerShape(999.dp)
            Surface(
                shape = qiblaShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.clip(qiblaShape).clickable(onClick = onQibla),
            ) {
                Row(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_qibla),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        stringResource(R.string.qibla),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            val help = stringResource(R.string.status_legend)
            IconButton(
                onClick = { showLegend = true },
                modifier = Modifier.size(48.dp).testTag("status-legend").semantics { contentDescription = help },
            ) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        val currentPage = pager.currentPage
        val selectedDate = if (currentPage == todayPage && today.year !in 1900..2100) today else timetableDay(currentPage)
        val previousLabel = stringResource(R.string.previous_day)
        val nextLabel = stringResource(R.string.next_day)
        val hijri = remember(selectedDate, config.hijriAdjustment) {
            runCatching { ummAlQuraDisplay(selectedDate, config.hijriAdjustment) }.getOrNull()
        }

        // Date navigation bar.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { selectPage(currentPage - 1) },
                enabled = currentPage > 0,
                modifier = Modifier.size(48.dp).testTag("today-previous"),
            ) {
                Icon(painterResource(R.drawable.ic_chevron_previous), previousLabel)
            }
            TextButton(
                onClick = { showDatePicker = true },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("today-date").semantics {
                    customActions = buildList {
                        if (currentPage > 0) add(CustomAccessibilityAction(previousLabel) { selectPage(currentPage - 1); true })
                        if (currentPage < lastTimetablePage) add(CustomAccessibilityAction(nextLabel) { selectPage(currentPage + 1); true })
                    }
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        dateLabel(selectedDate, FormatStyle.LONG),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    if (hijri != null) Text(
                        hijriLabel(hijri),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = { selectPage(currentPage + 1) },
                enabled = currentPage < lastTimetablePage,
                modifier = Modifier.size(48.dp).testTag("today-next"),
            ) {
                Icon(painterResource(R.drawable.ic_chevron_next), nextLabel)
            }
        }

        HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("today-pager"),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            flingBehavior = if (reducedMotion) PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap(), snapPositionalThreshold = .25f)
            else PagerDefaults.flingBehavior(
                pager,
                snapAnimationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                snapPositionalThreshold = .25f,
            ),
        ) { page ->
            val date = if (page == todayPage && (today.year !in 1900..2100)) today else timetableDay(page)
            val active = page == pager.currentPage
            val accessibility = if (active) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() }
            val dayScroll = if (active && scrollState != null) scrollState else rememberScrollState()
            Column(
                Modifier.fillMaxSize().then(accessibility).verticalScroll(dayScroll).testTag("today-page-scroll"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TodayPage(
                    config, place, date, today, now, history, onRecord, update, onPause, timetable,
                    reportDrawn = active,
                    onToday = { selectPage(todayPage) },
                )
            }
        }
    }
    if (showDatePicker) PrayerDatePicker(timetableDay(pager.currentPage), onDismiss = { showDatePicker = false }) { picked ->
        selectPage(timetablePage(picked.toEpochDay()))
        showDatePicker = false
    }
    if (showLegend) StatusLegend { showLegend = false }
}

@Composable private fun TodayPage(
    config: AppPreferences,
    place: ManualSetup,
    date: LocalDate,
    today: LocalDate,
    now: Instant,
    history: HistorySnapshot?,
    onRecord: (PrayerKey) -> Unit,
    update: PreferencesUpdate,
    onPause: () -> Unit,
    cache: TimetableCache,
    reportDrawn: Boolean,
    onToday: () -> Unit,
) {
    val live = date == today
    val showNight = config.appearance.showMidnight || config.appearance.showLastThird
    val results by key(cache, date, live, showNight) {
        val offsets = if (live) -1L..1L else if (showNight) 0L..1L else 0L..0L
        val days = offsets.map(date::plusDays)
        val cached = days.mapNotNull { day -> cache.peek(day)?.let { day to it } }.toMap()
            .takeIf { it.size == days.size }.orEmpty()
        produceState(cached) {
            if (cached.size == days.size) return@produceState
            // Publish a complete service-date window: yesterday's Isha can follow midnight.
            value = days.associateWith { day -> cache.load(day) }
        }
    }
    val result = results[date]
    if (reportDrawn) ReportDrawnWhen { result != null }
    val schedule = (result as? CalculationResult.Available)?.schedule
    val availableSchedules = remember(results) {
        results.values.mapNotNull { (it as? CalculationResult.Available)?.schedule }
    }
    val next = if (live) nextPrayer(availableSchedules, now) else null
    val activeNow = if (live && schedule != null) {
        // Highlight the currently active prayer period (Fajr ends at sunrise; others end at next prayer).
        val currentOcc = availableSchedules
            .flatMap { s -> s.prayers.map { (p, at) -> PrayerOccurrence(PrayerKey(s.date, p), at) } }
            .filter { it.at <= now }
            .maxByOrNull { it.at }
        if (currentOcc != null && currentOcc.key.date == date) {
            val expired = currentOcc.key.prayer == Prayer.FAJR && !now.isBefore(schedule.sunrise)
            if (expired) null else currentOcc.key.prayer
        } else null
    } else null

    if (!live) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            OutlinedButton(
                onClick = onToday,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.testTag("today-return"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(stringResource(R.string.return_today))
            }
        }
    }
    if (result == null) Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall)
    if (result is CalculationResult.NeedsPolarConfirmation) {
        GroupCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.polar_consent, "%.2f".format(java.util.Locale.ROOT, result.referenceLatitude)))
                Button(
                    onClick = { update { it.copy(place = place.copy(calculation = place.calculation.copy(polar = PolarMode.NEAREST))) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.use_estimate)) }
                OutlinedButton(
                    onClick = { update { it.copy(place = place.copy(calculation = place.calculation.copy(polar = PolarMode.DISABLED))) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.polar_disabled)) }
            }
        }
    } else if (result is CalculationResult.Unavailable) {
        Text(stringResource(R.string.calculation_unavailable))
    }

    if (next != null) {
        val minutes = (Duration.between(now, next.at).seconds.coerceAtLeast(0) + 59) / 60
        NextPrayerMarker(
            prayerName(next.key.prayer),
            timeLabel(next.at, place.zone),
            stringResource(R.string.remaining, numberLabel(minutes / 60), numberLabel(minutes % 60)),
        )
    }

    if (schedule?.provenance?.quality == CalculationQuality.ESTIMATED_REFERENCE) {
        Text(
            stringResource(R.string.estimated_boundaries, "%.2f".format(java.util.Locale.ROOT, schedule.provenance.effective.latitude)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    if (history?.pauses?.any { date in it } == true) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onPause),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Ⅱ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.paused_today), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Icon(
                    painterResource(R.drawable.ic_chevron_end),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }

    if (history == null) Text(stringResource(R.string.storage_error), color = MaterialTheme.colorScheme.error)

    // Timetable section card (no redundant "Today" row on live day so all 6 rows fit without scroll).
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!live) {
            Text(
                dateLabel(date, FormatStyle.FULL),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
            )
        }

        GroupCard {
            DailyPrayerRows(
                date = date,
                schedule = schedule,
                zone = place.zone,
                history = history,
                onRecord = onRecord,
                nextAt = next?.at,
                currentPrayer = activeNow,
                editable = date <= today,
            )
            if (showNight && result != null && date.plusDays(1) in results) {
                val morning = (results[date.plusDays(1)] as? CalculationResult.Available)?.schedule
                val estimated = schedule?.provenance?.quality == CalculationQuality.ESTIMATED_REFERENCE
                fun at(event: NightTime) = if (schedule != null && morning != null) nightTime(schedule, morning, event) else null
                if (config.appearance.showMidnight) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    NightTimeRow(
                        R.string.night_midpoint, at(NightTime.MIDPOINT), date, place.zone,
                        estimated, Modifier.testTag("today-night-midnight"),
                    )
                }
                if (config.appearance.showLastThird) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    NightTimeRow(
                        R.string.last_third, at(NightTime.LAST_THIRD), date, place.zone,
                        estimated, Modifier.testTag("today-night-last-third"),
                    )
                }
            }
        }
    }
}

@Composable private fun NightTimeRow(
    label: Int,
    at: Instant?,
    evening: LocalDate,
    zone: ZoneId,
    estimated: Boolean,
    modifier: Modifier,
) {
    val rounded = at?.plusSeconds(30)
    val time = rounded?.let { timeLabel(it, zone) }
    val localDate = rounded?.atZone(zone)?.toLocalDate()?.takeUnless { it == evening }
    TimetableRow(
        time = if (time != null && estimated) "≈ $time" else time ?: "—",
        next = false,
        active = false,
        modifier = modifier,
        timeDate = localDate,
        timeDescription = when {
            time == null -> stringResource(R.string.not_available)
            estimated -> stringResource(R.string.estimated_clock_time, time)
            else -> null
        },
        showDivider = false,
    ) { textModifier ->
        Text(
            stringResource(label),
            textModifier.padding(start = 16.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val prayerRows = listOf(Prayer.FAJR, null, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

@Composable internal fun DailyPrayerRows(
    date: LocalDate,
    schedule: DailySchedule?,
    zone: ZoneId,
    history: HistorySnapshot?,
    onRecord: (PrayerKey) -> Unit,
    nextAt: Instant? = null,
    currentPrayer: Prayer? = null,
    editable: Boolean = true,
) = Column {
    prayerRows.forEachIndexed { index, prayer ->
        val key = prayer?.let { PrayerKey(date, it) }
        val label = prayer?.let { prayerName(it) } ?: stringResource(R.string.sunrise)
        val at = if (prayer == null) schedule?.sunrise else schedule?.prayers?.get(prayer)
        val explicit = key?.let { history?.records?.get(it)?.status }
        val paused = key != null && explicit == null && history?.pauses?.any { date in it } == true
        val state = when {
            history == null -> stringResource(R.string.not_available)
            paused -> stringResource(R.string.paused_today)
            else -> statusName(explicit)
        }
        val isNext = at != null && at == nextAt
        val isCurrent = prayer != null && prayer == currentPrayer
        val isSunrise = prayer == null
        TimetableRow(
            time = at?.let { timeLabel(it, zone) } ?: "—",
            next = isNext,
            active = isCurrent,
            muted = isSunrise,
            showDivider = index < prayerRows.lastIndex,
            status = {
                if (key != null && editable) {
                    val action = stringResource(R.string.edit_prayer_status, label)
                    val badgeBg = when {
                        paused -> MaterialTheme.colorScheme.primaryContainer
                        explicit == PrayerStatus.ON_TIME -> MaterialTheme.colorScheme.primary
                        explicit == PrayerStatus.MADE_UP -> MaterialTheme.colorScheme.primaryContainer
                        explicit == PrayerStatus.MISSED -> MaterialTheme.colorScheme.errorContainer
                        explicit == PrayerStatus.EXCUSED -> MaterialTheme.colorScheme.surface
                        else -> MaterialTheme.colorScheme.surface
                    }
                    val badgeFg = when {
                        paused -> MaterialTheme.colorScheme.primary
                        explicit == PrayerStatus.ON_TIME -> MaterialTheme.colorScheme.onPrimary
                        explicit == PrayerStatus.MADE_UP -> MaterialTheme.colorScheme.primary
                        explicit == PrayerStatus.MISSED -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val badgeBorder = if (explicit == PrayerStatus.ON_TIME || explicit == PrayerStatus.MISSED) null
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    Box(
                        Modifier.padding(end = 6.dp).size(48.dp)
                            .testTag("record-status-${key.prayer.name.lowercase()}")
                            .clip(CircleShape)
                            .clickable(enabled = history != null) { onRecord(key) }
                            .semantics {
                                role = Role.Button
                                contentDescription = label
                                stateDescription = state
                                onClick(label = action, action = null)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            color = badgeBg,
                            shape = CircleShape,
                            border = badgeBorder,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    if (paused) "Ⅱ" else statusSymbol(explicit),
                                    Modifier.clearAndSetSemantics { },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = badgeFg,
                                )
                            }
                        }
                    }
                } else {
                    EmptyTimetableStatus()
                }
            },
        ) { textModifier ->
            if (key == null || !editable) {
                Row(
                    textModifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isSunrise) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            } else {
                val edit = stringResource(R.string.edit_prayer_status, label)
                Row(
                    textModifier.heightIn(min = 48.dp)
                        .testTag("record-open-${key.prayer.name.lowercase()}")
                        .clickable(enabled = history != null) { onRecord(key) }
                        .semantics {
                            role = Role.Button
                            contentDescription = "$label, $state"
                            onClick(label = edit, action = null)
                        }
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        label,
                        Modifier.clearAndSetSemantics { },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isCurrent || isNext) FontWeight.Medium else FontWeight.Normal,
                        color = if (isNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    if (isCurrent) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                stringResource(R.string.current_prayer),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun TimetableRow(
    time: String,
    next: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    timeDate: LocalDate? = null,
    timeDescription: String? = null,
    showDivider: Boolean = true,
    status: @Composable () -> Unit = { EmptyTimetableStatus() },
    label: @Composable (Modifier) -> Unit,
) {
    val rowBg = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    else androidx.compose.ui.graphics.Color.Transparent
    Row(
        modifier.fillMaxWidth().background(rowBg).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        label(Modifier.weight(1f))
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.padding(end = 4.dp),
        ) {
            Text(
                time,
                modifier = if (timeDescription == null) Modifier else Modifier.clearAndSetSemantics {
                    contentDescription = timeDescription
                },
                style = MaterialTheme.typography.bodyLarge.copy(
                    textDirection = TextDirection.Ltr,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = if (next || active) FontWeight.Medium else FontWeight.Normal,
                color = when {
                    next -> MaterialTheme.colorScheme.primary
                    muted -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (timeDate != null) Text(
                dateLabel(timeDate, FormatStyle.SHORT),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        status()
    }
    if (showDivider) {
        HorizontalDivider(
            Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        )
    }
}

@Composable private fun EmptyTimetableStatus() {
    // Optional night rows and Sunrise keep alignment at normal sizes and free width at 200% text.
    if (LocalConfiguration.current.fontScale < 1.5f) Spacer(Modifier.width(48.dp))
    else Spacer(Modifier.width(12.dp))
}

@Composable private fun StatusLegend(close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(R.string.status_legend)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                (listOf(null) + PrayerStatus.entries).forEach { status ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            color = if (status == PrayerStatus.ON_TIME) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = CircleShape,
                            border = if (status == PrayerStatus.ON_TIME) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.size(28.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    statusSymbol(status),
                                    color = if (status == PrayerStatus.ON_TIME) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        Text(statusName(status), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    stringResource(R.string.status_legend_instructions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = close, modifier = Modifier.testTag("status-legend-close")) { Text(stringResource(R.string.close)) }
        },
    )
}

/** Same content for public synthetic screenshots, without reading private storage. */
@Composable internal fun Today(setup: ManualSetup, clock: Clock = Clock.systemUTC()) = TodayScreen(
    AppPreferences(place = setup), HistorySnapshot(emptyMap(), emptyList(), emptyList()), {}, {}, {}, {}, {}, clock, rememberTimetableCache(setup),
)
