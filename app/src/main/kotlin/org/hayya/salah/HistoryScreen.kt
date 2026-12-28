// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.hayya.core.*
import java.time.*

@Composable internal fun HistoryScreen(
    config: AppPreferences,
    history: HistorySnapshot?,
    selectedDate: LocalDate,
    onDate: (LocalDate) -> Unit,
    onRecord: (PrayerKey) -> Unit,
    clock: Clock = Clock.systemUTC(),
    timetable: TimetableCache,
) {
    val place = config.place ?: return
    val today = foregroundInstant(clock).atZone(place.zone).toLocalDate()
    SectionTitle(stringResource(R.string.history))
    if (history == null) {
        Text(stringResource(R.string.storage_error))
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    val recentFormat = remember(locale) {
        java.time.format.DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd"), locale)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            (0L..2L).forEach { offset ->
                val date = today.minusDays(offset)
                val selected = date == selectedDate
                val fullDate = dateLabel(date, java.time.format.FormatStyle.FULL)
                val chipLabel = when (offset) {
                    0L -> stringResource(R.string.today)
                    1L -> stringResource(R.string.yesterday)
                    else -> numeralLabel(recentFormat.format(date))
                }
                val shape = RoundedCornerShape(10.dp)
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                    shape = shape,
                    modifier = Modifier.weight(1f).clip(shape),
                ) {
                    Box(
                        Modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Tab) { onDate(date) }
                            .semantics { contentDescription = fullDate }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            chipLabel,
                            Modifier.clearAndSetSemantics { },
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }

    DateButton(stringResource(R.string.choose_date), selectedDate, modifier = Modifier.testTag("history-date"), max = today, onDate = onDate)

    val calculated by key(timetable, selectedDate) {
        produceState(timetable.peek(selectedDate)) { value = timetable.load(selectedDate) }
    }
    ReportDrawnWhen { calculated != null }
    val calculation = (calculated as? CalculationResult.Available)?.schedule
    if (calculated != null && calculation == null) Text(stringResource(R.string.calculation_unavailable))

    GroupCard {
        DailyPrayerRows(selectedDate, calculation, place.zone, history, onRecord, editable = selectedDate <= today)
    }

    val first = remember(config.trackingSince, today, history.records) {
        minOf(config.trackingSince ?: today, history.records.keys.minOfOrNull { it.date } ?: today)
    }
    val ending = today.minusDays(1)
    val currentStatuses = remember(today, history) {
        Prayer.entries.mapNotNull { p -> effectiveStatus(PrayerKey(today, p), history.records, history.pauses)?.let { p to it } }.toMap()
    }
    val streakEnding = if (dayResult(currentStatuses) == DayResult.UNCONFIRMED) ending else today
    val daily = remember(streakEnding, first, history) { verifiedStreak(streakEnding, first, history.records, history.pauses) }
    val insight = remember(ending, history) { insights(ending.minusDays(29), ending, history.records, history.pauses) }

    GroupLabel(stringResource(R.string.statistics))
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.on_time_streak),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    numberLabel(daily.count),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Medium,
                )
                if (daily.interruptedByUnknown) {
                    Text(
                        stringResource(R.string.streak_unknown),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.period_last_30), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.recorded_coverage, numberLabel(insight.covered), numberLabel(insight.eligible)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (insight.eligible > 0) {
                    ProgressBarTrack(insight.covered.toFloat() / insight.eligible)
                }
                if (insight.recorded == 0) {
                    Text(
                        stringResource(R.string.no_records),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        stringResource(R.string.on_time_recorded, numberLabel(insight.onTime), numberLabel(insight.recorded)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    stringResource(R.string.coverage_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    GroupCard {
        Prayer.entries.forEachIndexed { index, prayer ->
            val prayerEnding = if (currentStatuses[prayer] == null) ending else today
            val streak = remember(prayerEnding, first, history, prayer) {
                verifiedStreak(prayerEnding, first, history.records, history.pauses, prayer)
            }
            val stats = insight.perPrayer.getValue(prayer)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(prayerName(prayer), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            stringResource(R.string.streak_prayer, numberLabel(streak.count)),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (stats.eligibleTotal > 0) {
                    ProgressBarTrack(stats.eligibleRecorded.toFloat() / stats.eligibleTotal)
                }
                if (stats.eligibleRecorded > 0) {
                    Text(
                        stringResource(R.string.on_time_recorded, numberLabel(stats.onTime), numberLabel(stats.eligibleRecorded)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    stringResource(R.string.recorded_coverage, numberLabel(stats.eligibleRecorded), numberLabel(stats.eligibleTotal)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (index < Prayer.entries.lastIndex) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable private fun ProgressBarTrack(fraction: Float) {
    val foreground = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    Canvas(Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics { }) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(track, cornerRadius = radius)
        val width = size.width * fraction.coerceIn(0f, 1f)
        if (width > 0f) {
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
            drawRoundRect(foreground, Offset(left, 0f), Size(width, size.height), cornerRadius = radius)
        }
    }
}

@Composable internal fun PauseScreen(
    history: HistorySnapshot?,
    zone: ZoneId,
    onAdd: (PauseInterval) -> Unit,
    onRemove: (PauseInterval) -> Unit,
    onEnd: (PauseInterval, LocalDate) -> Unit,
    clock: Clock,
) {
    val today = foregroundInstant(clock).atZone(zone).toLocalDate()
    var startDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var endDay by rememberSaveable { mutableLongStateOf(startDay) }
    var invalid by remember { mutableStateOf(false) }
    Text(stringResource(R.string.pause_explanation), color = MaterialTheme.colorScheme.onSurfaceVariant)
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DateButton(stringResource(R.string.start_date), LocalDate.ofEpochDay(startDay)) {
                startDay = it.toEpochDay()
                if (endDay < startDay) endDay = startDay
                invalid = false
            }
            DateButton(stringResource(R.string.end_date), LocalDate.ofEpochDay(endDay)) {
                endDay = it.toEpochDay()
                invalid = false
            }
            if (invalid) Text(stringResource(R.string.pause_invalid_dates), color = MaterialTheme.colorScheme.error)
            Button(
                enabled = history != null,
                onClick = {
                    invalid = endDay < startDay
                    if (!invalid) onAdd(PauseInterval(LocalDate.ofEpochDay(startDay), LocalDate.ofEpochDay(endDay)))
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.add_pause)) }
        }
    }
    val pauses = history?.pauses.orEmpty()
    if (pauses.isNotEmpty()) {
        GroupCard {
            pauses.forEachIndexed { index, pause ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.pause_date_range, dateLabel(pause.start), dateLabel(pause.endInclusive)),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (today in pause) {
                        TextButton(onClick = { onEnd(pause, today) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.end_pause))
                        }
                    } else {
                        TextButton(onClick = { onRemove(pause) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.remove_pause))
                        }
                    }
                }
                if (index < pauses.lastIndex) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
        }
    }
}
