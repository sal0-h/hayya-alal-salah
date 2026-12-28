// SPDX-License-Identifier: GPL-3.0-or-later
package org.hayya.salah.focus

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.*
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.hayya.core.Prayer
import org.hayya.salah.*
import org.hayya.salah.R
import org.hayya.salah.alerts.AlertNotifications
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Shared native overlay view with geometric identity, scrollable body, and pinned hold-to-bypass control. */
internal fun focusOverlayContent(
    base: Context,
    language: String,
    appearance: AppearancePreferences,
    prayer: Prayer,
    onRecord: () -> Unit,
    onBypass: () -> Unit,
    expiresAt: Instant? = null,
    zone: ZoneId? = null,
): View {
    val context = DeliveryLocale.context(base, language)
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    fun dpf(value: Float) = value * density
    val dark = appearance.theme == ThemePreference.DARK || (appearance.theme == ThemePreference.SYSTEM &&
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    val colors = paletteColors(appearance.palette, dark)
    val backgroundColor = colors.surface
    val foreground = colors.ink
    val secondary = colors.secondary
    val lineColor = colors.line
    val accent = colors.accent
    val onAccent = if (dark) 0xFF112019.toInt() else Color.WHITE
    val wash = ColorUtils.blendARGB(backgroundColor, accent, if (dark) 0.16f else 0.08f)
    val arabic = context.resources.configuration.locales[0].language == "ar"
    val regularFont = ResourcesCompat.getFont(context, if (arabic) R.font.plex_arabic_regular else R.font.plex_sans_regular)
    val mediumFont = ResourcesCompat.getFont(context, if (arabic) R.font.plex_arabic_medium else R.font.plex_sans_medium)

    val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(8), dp(20), dp(8), dp(24))
    }

    // Subtle contemporary 8-sided geometric mark matching Today's NextPrayerMarker.
    body.addView(GeometricFocusEmblem(context, accent, wash).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(72), dp(72)).apply {
        bottomMargin = dp(20)
    })

    fun addText(
        value: String,
        size: Float,
        color: Int,
        font: Typeface?,
        heading: Boolean = false,
        bottomSpace: Int = 8,
    ) = TextView(context).apply {
        text = value
        textSize = size
        typeface = font
        setTextColor(color)
        gravity = Gravity.CENTER_HORIZONTAL
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        setLineSpacing(dpf(2f), 1.05f)
        if (heading) ViewCompat.setAccessibilityHeading(this, true)
        body.addView(this, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(bottomSpace)
        })
    }

    addText(context.getString(R.string.prayer_focus).uppercase(context.resources.configuration.locales[0]),
        12f, accent, mediumFont, heading = false, bottomSpace = 6)
    addText(AlertNotifications.prayerName(context, prayer), 30f, foreground, mediumFont, heading = true, bottomSpace = 8)

    if (expiresAt != null && zone != null) {
        val locale = context.resources.configuration.locales[0]
        val use24 = when (appearance.time) {
            TimePreference.TWELVE -> false
            TimePreference.TWENTY_FOUR -> true
            TimePreference.SYSTEM -> android.text.format.DateFormat.is24HourFormat(context)
        }
        val skeleton = if (use24) "Hm" else "hm"
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
        val formatted = expiresAt.atZone(zone).toLocalTime().format(
            DateTimeFormatter.ofPattern(pattern, locale).withDecimalStyle(decimalStyle(locale, appearance.numerals))
        )
        val chip = TextView(context).apply {
            text = context.getString(R.string.focus_ends_at, formatted)
            textSize = 14f
            typeface = mediumFont
            setTextColor(accent)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                setColor(wash)
                cornerRadius = dpf(20f)
                setStroke(dp(1).coerceAtLeast(1), lineColor)
            }
        }
        body.addView(chip, LinearLayout.LayoutParams(-2, -2).apply {
            topMargin = dp(2)
            bottomMargin = dp(18)
        })
    }

    addText(context.getString(R.string.focus_block_explanation), 16f, secondary, regularFont, heading = false, bottomSpace = 24)

    val recordButton = Button(context).apply {
        text = context.getString(R.string.record_prayer)
        typeface = mediumFont
        textSize = 16f
        isAllCaps = false
        minHeight = dp(56)
        setTextColor(onAccent)
        setPadding(dp(20), dp(14), dp(20), dp(14))
        stateListAnimator = null
        background = GradientDrawable().apply {
            setColor(accent)
            cornerRadius = dpf(14f)
        }
        setOnClickListener { onRecord() }
    }
    body.addView(recordButton, LinearLayout.LayoutParams(-1, -2))

    val bypassHold = HoldToBypassView(
        context = context,
        title = context.getString(R.string.emergency_bypass),
        idleHint = context.getString(R.string.hold_to_bypass),
        holdingHint = context.getString(R.string.keep_holding),
        accent = accent,
        borderColor = lineColor,
        surfaceColor = backgroundColor,
        textColor = foreground,
        hintColor = secondary,
        fillColor = ColorUtils.blendARGB(backgroundColor, accent, if (dark) 0.34f else 0.22f),
        titleFont = mediumFont,
        hintFont = regularFont,
        reducedMotion = appearance.reducedMotion,
        onConfirmed = onBypass,
    )

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(backgroundColor)
        layoutDirection = context.resources.configuration.layoutDirection
        setPadding(dp(20), dp(20), dp(20), dp(20))
        isClickable = true
        isFocusable = false
    }
    val scrollContainer = ScrollView(context).apply {
        isFillViewport = true
        val wrapper = FrameLayout(context).apply {
            addView(body, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
        }
        addView(wrapper, FrameLayout.LayoutParams(-1, -1))
    }
    root.addView(scrollContainer, LinearLayout.LayoutParams(-1, 0, 1f))
    root.addView(bypassHold, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        view.setPadding(bars.left + dp(20), bars.top + dp(20), bars.right + dp(20), bars.bottom + dp(20))
        insets
    }
    ViewCompat.setAccessibilityPaneTitle(root, context.getString(R.string.prayer_focus))
    return root
}

@SuppressLint("ViewConstructor")
private class GeometricFocusEmblem(context: Context, accent: Int, fill: Int) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill; style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent; style = Paint.Style.STROKE; strokeWidth = 1.5f * density
    }
    private val diamondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.FILL }
    private val outerPath = Path()
    private val innerPath = Path()
    private val diamondPath = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = 6f * density
        val cut = minOf(w, h) * 0.28f
        outerPath.reset()
        outerPath.moveTo(cut, pad)
        outerPath.lineTo(w - cut, pad)
        outerPath.lineTo(w - pad, cut)
        outerPath.lineTo(w - pad, h - cut)
        outerPath.lineTo(w - cut, h - pad)
        outerPath.lineTo(cut, h - pad)
        outerPath.lineTo(pad, h - cut)
        outerPath.lineTo(pad, cut)
        outerPath.close()
        canvas.drawPath(outerPath, fillPaint)
        canvas.drawPath(outerPath, strokePaint)

        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.16f
        diamondPath.reset()
        diamondPath.moveTo(cx, cy - r)
        diamondPath.lineTo(cx + r, cy)
        diamondPath.lineTo(cx, cy + r)
        diamondPath.lineTo(cx - r, cy)
        diamondPath.close()
        canvas.drawPath(diamondPath, diamondPaint)

        val innerPad = pad + 7f * density
        val innerCut = cut + 3f * density
        if (w - innerCut > innerCut && h - innerCut > innerCut) {
            innerPath.reset()
            innerPath.moveTo(innerCut, innerPad)
            innerPath.lineTo(w - innerCut, innerPad)
            innerPath.lineTo(w - innerPad, innerCut)
            innerPath.lineTo(w - innerPad, h - innerCut)
            innerPath.lineTo(w - innerCut, h - innerPad)
            innerPath.lineTo(innerCut, h - innerPad)
            innerPath.lineTo(innerPad, h - innerCut)
            innerPath.lineTo(innerPad, innerCut)
            innerPath.close()
            strokePaint.alpha = 90
            canvas.drawPath(innerPath, strokePaint)
            strokePaint.alpha = 255
        }
    }
}

/** Deliberate press-and-hold fill button so emergency bypass cannot be triggered reflexively. */
@SuppressLint("ViewConstructor")
private class HoldToBypassView(
    context: Context,
    private val title: String,
    private val idleHint: String,
    private val holdingHint: String,
    accent: Int,
    borderColor: Int,
    surfaceColor: Int,
    textColor: Int,
    hintColor: Int,
    fillColor: Int,
    titleFont: Typeface?,
    hintFont: Typeface?,
    private val reducedMotion: Boolean,
    private val onConfirmed: () -> Unit,
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private val cornerRadius = 14f * density
    private val strokeWidth = (1.25f * density).coerceAtLeast(1f)
    private var progress = 0f
    private var holding = false
    private var confirmed = false
    private var animator: ValueAnimator? = null

    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceColor; style = Paint.Style.FILL }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor; style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColor; style = Paint.Style.STROKE; strokeWidth = this@HoldToBypassView.strokeWidth
    }
    private val clipPath = Path()
    private val boundsRect = RectF()
    private val hintView: TextView
    private val titleView: TextView
    private val resetHint = Runnable { if (!holding) hintView.text = idleHint }

    init {
        setWillNotDraw(false)
        minimumHeight = (60 * density).toInt()
        isClickable = true
        isLongClickable = true
        contentDescription = "$title. $idleHint"

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val hPad = (16 * density).toInt()
            val vPad = (10 * density).toInt()
            setPadding(hPad, vPad, hPad, vPad)
        }
        titleView = TextView(context).apply {
            text = title
            textSize = 15f
            typeface = titleFont
            setTextColor(textColor)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        hintView = TextView(context).apply {
            text = idleHint
            textSize = 12f
            typeface = hintFont
            setTextColor(hintColor)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        column.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        column.addView(hintView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (2 * density).toInt() })
        addView(column, LayoutParams(-1, -2, Gravity.CENTER))

        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                info.text = title
                info.contentDescription = "$title. $idleHint"
                info.isClickable = true
                info.isLongClickable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, idleHint))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) {
                    confirm()
                    return true
                }
                if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                    nudgeHint()
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
    }

    private fun startHold() {
        if (confirmed || holding) return
        removeCallbacks(resetHint)
        holding = true
        hintView.text = holdingHint
        animator?.cancel()
        val start = progress
        val duration = ((1f - start) * HOLD_DURATION_MS).toLong().coerceAtLeast(1L)
        animator = ValueAnimator.ofFloat(start, 1f).apply {
            this.duration = duration
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val raw = anim.animatedValue as Float
                progress = if (reducedMotion) (kotlin.math.floor(raw * 8f) / 8f).coerceIn(0f, 1f) else raw
                invalidate()
                if (raw >= 1f && holding && !confirmed) confirm()
            }
            start()
        }
    }

    private fun cancelHold(showKeepHolding: Boolean) {
        if (!holding) return
        holding = false
        animator?.cancel()
        if (showKeepHolding) nudgeHint() else hintView.text = idleHint
        if (reducedMotion || progress <= 0.01f) {
            progress = 0f
            invalidate()
        } else {
            animator = ValueAnimator.ofFloat(progress, 0f).apply {
                duration = 220L
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    private fun nudgeHint() {
        removeCallbacks(resetHint)
        hintView.text = holdingHint
        postDelayed(resetHint, 1200L)
    }

    private fun confirm() {
        if (confirmed) return
        confirmed = true
        holding = false
        progress = 1f
        animator?.cancel()
        removeCallbacks(resetHint)
        invalidate()
        val haptic = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
        performHapticFeedback(haptic)
        onConfirmed()
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (!confirmed) nudgeHint()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                startHold()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val inside = event.x in -24f * density..(width + 24f * density) &&
                    event.y in -24f * density..(height + 24f * density)
                if (!inside) cancelHold(showKeepHolding = false)
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!confirmed) {
                    cancelHold(showKeepHolding = true)
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelHold(showKeepHolding = false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val half = strokeWidth / 2f
        boundsRect.set(half, half, w - half, h - half)
        canvas.drawRoundRect(boundsRect, cornerRadius, cornerRadius, surfacePaint)
        if (progress > 0f) {
            clipPath.reset()
            clipPath.addRoundRect(boundsRect, cornerRadius, cornerRadius, Path.Direction.CW)
            canvas.withClip(clipPath) {
                val fillWidth = w * progress.coerceIn(0f, 1f)
                val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                val left = if (rtl) w - fillWidth else 0f
                val right = if (rtl) w else fillWidth
                drawRect(left, 0f, right, h, fillPaint)
                val edgeWidth = 2.5f * density
                val edgeX = if (rtl) left else (right - edgeWidth).coerceAtLeast(0f)
                drawRect(edgeX, 0f, edgeX + edgeWidth, h, edgePaint)
            }
        }
        canvas.drawRoundRect(boundsRect, cornerRadius, cornerRadius, borderPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        removeCallbacks(resetHint)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val HOLD_DURATION_MS = 2200L
    }
}
