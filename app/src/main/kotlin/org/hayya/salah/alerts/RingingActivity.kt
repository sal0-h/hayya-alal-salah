// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah.alerts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.hayya.core.*
import org.hayya.salah.*
import org.hayya.salah.R

class RingingActivity : ComponentActivity() {
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        org.hayya.salah.focus.PrayerFocusService.onOwnWindowFocus(hasFocus, window.decorView)
    }

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(DeliveryLocale.context(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else @Suppress("DEPRECATION") {
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        enableEdgeToEdge()
        setContent {
            val active by AlarmPlayback.current.collectAsState()
            val appearance = remember { DeliveryLocale.appearance(this@RingingActivity) }
            HayyaTheme(appearance) {
                RingingContent(
                    active,
                    stop = { AlarmPlayback.stop(this@RingingActivity); finish() },
                    close = { finish() },
                )
            }
        }
    }
}

/** Shared with synthetic visual fixtures; actions are explicit and never record a prayer. */
@Composable internal fun RingingContent(active: AlarmEntry?, stop: () -> Unit, close: () -> Unit) {
    Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().testTag("alarm-content").clipToBounds()
                    .verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(stringResource(R.string.fajr_alarm), style = MaterialTheme.typography.headlineLarge)
                if (active?.isFajr != true) {
                    Text(stringResource(R.string.alarm_finished), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = { close() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text(stringResource(R.string.close)) }
                } else {
                    val entry = active
                    val questions = remember(entry.token) { arithmeticQuestions(entry.difficulty) }
                    var progress by rememberSaveable(entry.token) { mutableIntStateOf(0) }
                    var answer by rememberSaveable(entry.token) { mutableStateOf("") }
                    var incorrect by remember(entry.token) { mutableStateOf(false) }
                    if (progress < questions.size) {
                        val q = questions[progress]
                        fun submit() {
                            if (normalizeNumber(answer).toIntOrNull() == q.answer) {
                                progress++
                                answer = ""
                                incorrect = false
                                if (progress == questions.size) stop()
                            } else {
                                incorrect = true
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    stringResource(R.string.question_progress, numberLabel(progress + 1), numberLabel(questions.size)),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "${numberLabel(q.left)} ${if (q.multiply) "×" else "+"} ${numberLabel(q.right)} = ?",
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it; incorrect = false },
                            label = { Text(stringResource(R.string.answer)) },
                            supportingText = if (incorrect) ({ Text(stringResource(R.string.wrong_answer)) }) else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            isError = incorrect,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("alarm-answer"),
                        )
                        Button(
                            onClick = { submit() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(stringResource(R.string.check_answer)) }
                    } else {
                        Button(
                            onClick = { stop() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(stringResource(R.string.stop_alarm)) }
                    }
                }
            }
            if (active?.isFajr == true) {
                HoldToConfirmButton(
                    title = stringResource(R.string.emergency_stop),
                    idleHint = stringResource(R.string.hold_to_stop),
                    holdingHint = stringResource(R.string.keep_holding),
                    onConfirm = stop,
                    modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 56.dp).testTag("alarm-emergency-stop"),
                )
            }
        }
    }
}

/** Tactile hold-to-fill emergency button so sleepy taps never dismiss the alarm accidentally. */
@Composable internal fun HoldToConfirmButton(
    title: String,
    idleHint: String,
    holdingHint: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    holdMillis: Long = 2200L,
) {
    val reducedMotion = LocalAppearance.current.reducedMotion
    val layoutDirection = LocalLayoutDirection.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var holding by remember { mutableStateOf(false) }
    var showKeepHolding by remember { mutableStateOf(false) }
    val latestConfirm by rememberUpdatedState(onConfirm)

    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
    val edgeColor = MaterialTheme.colorScheme.primary
    val borderColor = if (holding) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(14.dp)

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.25.dp, borderColor),
        modifier = modifier
            .clip(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "$title. $idleHint"
                onLongClick(label = idleHint) {
                    latestConfirm()
                    true
                }
            }
            .pointerInput(holdMillis, reducedMotion) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    holding = true
                    showKeepHolding = true
                    var confirmed = false
                    val fillJob = scope.launch {
                        val startedAt = System.nanoTime()
                        while (holding) {
                            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                            val raw = (elapsedMs.toFloat() / holdMillis.toFloat()).coerceIn(0f, 1f)
                            progress = if (reducedMotion) (kotlin.math.floor(raw * 8f) / 8f).coerceIn(0f, 1f) else raw
                            if (raw >= 1f) {
                                confirmed = true
                                progress = 1f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                latestConfirm()
                                break
                            }
                            delay(16L)
                        }
                    }
                    val up = waitForUpOrCancellation()
                    holding = false
                    fillJob.cancel()
                    if (!confirmed) {
                        progress = 0f
                        if (up != null) {
                            scope.launch {
                                showKeepHolding = true
                                delay(1200L)
                                if (!holding) showKeepHolding = false
                            }
                        } else {
                            showKeepHolding = false
                        }
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (progress > 0f) {
                        val fillWidth = size.width * progress.coerceIn(0f, 1f)
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val left = if (rtl) size.width - fillWidth else 0f
                        drawRect(fillColor, topLeft = Offset(left, 0f), size = Size(fillWidth, size.height))
                        val edgeW = 2.5.dp.toPx()
                        val edgeX = if (rtl) left else (fillWidth - edgeW).coerceAtLeast(0f)
                        drawRect(edgeColor, topLeft = Offset(edgeX, 0f), size = Size(edgeW, size.height))
                    }
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Text(
                    if (holding || showKeepHolding) holdingHint else idleHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
