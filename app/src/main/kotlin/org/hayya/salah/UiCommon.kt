// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.hayya.core.*
import java.time.*
import java.time.format.*

internal typealias PreferencesUpdate = ((AppPreferences) -> AppPreferences) -> Unit

@Composable internal fun dateLabel(date: LocalDate, style: FormatStyle = FormatStyle.MEDIUM): String {
    val locale = LocalConfiguration.current.locales[0]
    val numerals = LocalAppearance.current.numerals
    val formatter = remember(locale, style, numerals) {
        DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).withDecimalStyle(decimalStyle(locale, numerals))
    }
    return date.format(formatter)
}

@Composable internal fun hijriLabel(date: HijriDate): String {
    val month = androidx.compose.ui.res.stringArrayResource(R.array.hijri_months)[date.month - 1]
    return stringResource(R.string.hijri_date, numberLabel(date.day), month, numberLabel(date.year))
}

@Composable internal fun statusName(status: PrayerStatus?) = stringResource(
    when (status) {
        PrayerStatus.ON_TIME -> R.string.status_on_time
        PrayerStatus.MADE_UP -> R.string.status_made_up
        PrayerStatus.MISSED -> R.string.status_missed
        PrayerStatus.EXCUSED -> R.string.status_excused
        null -> R.string.status_unrecorded
    }
)

internal fun statusSymbol(status: PrayerStatus?) = when (status) {
    PrayerStatus.ON_TIME -> "✓"
    PrayerStatus.MADE_UP -> "↺"
    PrayerStatus.MISSED -> "×"
    PrayerStatus.EXCUSED -> "○"
    null -> "—"
}

@Composable internal fun <T> SelectionField(
    label: String,
    value: T,
    options: List<T>,
    text: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            val selectedLabel = text(value)
            val shape = RoundedCornerShape(12.dp)
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().clip(shape)
                    .clickable { expanded = true }
                    .semantics(mergeDescendants = true) {
                        role = Role.DropdownList
                        contentDescription = "$label: $selectedLabel"
                    },
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        selectedLabel,
                        modifier = Modifier.weight(1f).clearAndSetSemantics { },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        painterResource(R.drawable.ic_expand_more),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { item ->
                    val isCurrent = item == value
                    DropdownMenuItem(
                        text = {
                            Text(
                                text(item),
                                fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        trailingIcon = if (isCurrent) ({
                            Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                        }) else null,
                        onClick = { expanded = false; onSelect(item) },
                    )
                }
            }
        }
    }
}

@Composable internal fun DateButton(
    label: String,
    date: LocalDate,
    modifier: Modifier = Modifier,
    max: LocalDate? = null,
    onDate: (LocalDate) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().clip(shape).clickable { show = true },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("$label: ${dateLabel(date)}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(
                painterResource(R.drawable.ic_chevron_end),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    if (show) PrayerDatePicker(date, max, onDismiss = { show = false }) {
        onDate(it)
        show = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PrayerDatePicker(
    date: LocalDate,
    max: LocalDate? = null,
    onDismiss: () -> Unit,
    onDate: (LocalDate) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val size = LocalWindowInfo.current.containerSize
    val width = with(LocalDensity.current) { size.width.toDp() }
    val compact = width < 360.dp
    val sideMargin = if (compact) 16.dp else ((width - 360.dp) / 2).coerceAtMost(16.dp)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.toEpochDay() * 86_400_000L,
        initialDisplayMode = if (compact || configuration.fontScale > 1.3f) DisplayMode.Input else DisplayMode.Picker,
        yearRange = 1900..2100,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                max == null || LocalDate.ofEpochDay(Math.floorDiv(utcTimeMillis, 86_400_000L)) <= max
        },
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = sideMargin, vertical = 8.dp)
                .widthIn(max = 392.dp).fillMaxWidth()
                .testTag("prayer-date-picker").semantics { testTagsAsResourceId = true },
            shape = MaterialTheme.shapes.extraLarge,
            color = DatePickerDefaults.colors().containerColor,
        ) {
            Column {
                DatePicker(
                    state,
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    showModeToggle = !compact,
                )
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        onClick = { state.selectedDateMillis?.let { onDate(LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L))) } },
                        enabled = state.selectedDateMillis != null,
                        modifier = Modifier.testTag("apply-prayer-date"),
                    ) { Text(stringResource(R.string.apply)) }
                }
            }
        }
    }
}

@Composable internal fun RecordDialog(
    key: PrayerKey,
    busy: Boolean,
    onSave: (PrayerStatus?) -> Unit,
    onDismiss: () -> Unit,
    current: PrayerStatus? = null,
) {
    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 320.dp)
                .testTag("record-dialog").semantics { testTagsAsResourceId = true },
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(prayerName(key.prayer), style = MaterialTheme.typography.titleLarge)
                    Text(
                        dateLabel(key.date, FormatStyle.LONG),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(2.dp))
                PrayerStatus.entries.forEach { status ->
                    val selected = current == status
                    val shape = RoundedCornerShape(12.dp)
                    val badgeBg = when (status) {
                        PrayerStatus.ON_TIME -> MaterialTheme.colorScheme.primary
                        PrayerStatus.MADE_UP -> MaterialTheme.colorScheme.primaryContainer
                        PrayerStatus.MISSED -> MaterialTheme.colorScheme.errorContainer
                        PrayerStatus.EXCUSED -> MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    val badgeFg = when (status) {
                        PrayerStatus.ON_TIME -> MaterialTheme.colorScheme.onPrimary
                        PrayerStatus.MADE_UP -> MaterialTheme.colorScheme.primary
                        PrayerStatus.MISSED -> MaterialTheme.colorScheme.onErrorContainer
                        PrayerStatus.EXCUSED -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = shape,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier.fillMaxWidth().clip(shape)
                            .testTag("record-${status.name.lowercase()}")
                            .clickable(enabled = !busy) { onSave(status) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(color = badgeBg, shape = CircleShape, modifier = Modifier.size(28.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(statusSymbol(status), color = badgeFg, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Text(
                                statusName(status),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !busy,
                        onClick = { onSave(null) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("record-clear"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(stringResource(R.string.clear_record), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}

@Composable internal fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChecked)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (LocalAppearance.current.reducedMotion) {
            val track = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            val thumb = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            androidx.compose.foundation.Canvas(Modifier.size(52.dp, 32.dp).clearAndSetSemantics { }) {
                drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                drawCircle(
                    thumb, 10.dp.toPx(),
                    androidx.compose.ui.geometry.Offset(if (checked) size.width - 16.dp.toPx() else 16.dp.toPx(), size.height / 2),
                )
            }
        } else Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable internal fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable internal fun GroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
    )
}

@Composable internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable internal fun numberLabel(value: Number): String = numeralLabel(value.toString())

@Composable internal fun numeralLabel(value: String): String {
    val zero = decimalStyle(LocalConfiguration.current.locales[0], LocalAppearance.current.numerals).zeroDigit
    return value.map { character -> val digit = Character.digit(character, 10); if (digit in 0..9) zero + digit else character }.joinToString("")
}

@Composable internal fun LoadingIndicator() {
    Text(stringResource(R.string.loading), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
