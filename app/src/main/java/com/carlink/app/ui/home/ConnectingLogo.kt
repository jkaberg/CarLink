package com.carlink.app.ui.home

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.core.graphics.PathParser
import com.carlink.core.core.PhoneKind
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

// The logo on a phone's screen: a faint mark, or, while that phone connects, a glass that fills from the bottom.
// Plain canvas and no Compose: also for the Android Auto window (engine/ConnectingOverlay.kt).

/**
 * How full the glass is. Each step of the connection ([com.carlink.core.core.LinkState.step], 1-4) has its own part of
 * the glass: reaching it lifts the level there, waiting in it creeps on slowly and never leaves it, so the level does
 * not promise more than was reached. All times are on the uptime clock, the frame clock of both processes.
 * [since]: when [step] began; null: at the first frame.
 */
internal class FillLevel(private var step: Int, private var since: Long? = null) {
    private var last: Long? = null
    private var shown = 0f

    fun at(now: Long, step: Int, silent: Boolean = false): Float {
        if (step != this.step) { this.step = step; since = now }
        val began = since ?: now.also { since = it }
        val goal = target(step, now - began, silent)
        val before = last
        shown = if (before == null) goal else shown + (goal - shown) * (1f - exp(-(now - before).coerceAtLeast(0L) / GLIDE_MILLIS))
        last = now
        return shown
    }

    companion object {
        private const val GLIDE_MILLIS = 350f
        private const val CREEP_MILLIS = 9_000f

        /** [silent]: the phone is not answering; the level sinks back to the bottom. */
        fun target(step: Int, waited: Long, silent: Boolean = false): Float {
            val (from, to) = when {
                silent -> 0.12f to 0.12f
                step <= 1 -> 0.06f to 0.30f
                step == 2 -> 0.48f to 0.62f
                step == 3 -> 0.72f to 0.82f
                else -> 0.88f to 0.97f
            }
            return from + (to - from) * (1f - exp(-waited.coerceAtLeast(0L) / CREEP_MILLIS))
        }

        /** The wave's place at [now], 0-1; one period every 2.4 s. */
        fun wave(now: Long): Float = now % 2_400 / 2_400f
    }
}

/** The faint logo in the middle of a [w] x [h] phone screen. */
internal fun drawFaintLogo(canvas: Canvas, w: Float, h: Float, kind: PhoneKind) = onLogo(canvas, w, h, kind, 0.36f) { logo, _ ->
    canvas.drawPath(logo, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF })
}

/** The same logo as a glass, larger and white up to [level] (0-1). [wave]: [FillLevel.wave]; null: a flat surface. */
internal fun drawFillingLogo(canvas: Canvas, w: Float, h: Float, kind: PhoneKind, level: Float, wave: Float?, share: Float = 0.5f) =
    onLogo(canvas, w, h, kind, share) { logo, box ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47FFFFFF }
        canvas.drawPath(logo, paint)
        // White, with the air above the surface taken out again: clipping to the logo would leave jagged edges.
        val layer = canvas.saveLayer(box, null)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawPath(logo, paint)
        val swell = if (wave == null) 0f else box.height() * 0.035f
        val surface = box.bottom + swell - level.coerceIn(0f, 1f) * (box.height() + swell * 2)
        val air = Path().apply {
            moveTo(box.left, box.top - box.height())
            for (i in 0..WAVE_POINTS) {
                val x = i / WAVE_POINTS.toFloat()
                lineTo(box.left + box.width() * x, surface + swell * sin(2 * PI * (x * 1.5 + (wave ?: 0f))).toFloat())
            }
            lineTo(box.right, box.top - box.height())
            close()
        }
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        canvas.drawPath(air, paint)
        canvas.restoreToCount(layer)
    }

private const val WAVE_POINTS = 24

/** Draws in the logo's own units, centred in [w] x [h]; it takes [share] of the width. Nothing for a phone of unknown kind. */
private inline fun onLogo(canvas: Canvas, w: Float, h: Float, kind: PhoneKind, share: Float, draw: (Path, RectF) -> Unit) {
    val logo = when (kind) { PhoneKind.IPHONE -> appleMark; PhoneKind.ANDROID -> androidMark; PhoneKind.UNKNOWN -> return }
    val box = RectF().also { logo.computeBounds(it, true) }
    // The robot is wide and low; a little more width gives both logos the same weight.
    val scale = minOf(w * if (kind == PhoneKind.ANDROID) share * 1.15f else share, h * 0.55f) / maxOf(box.width(), box.height())
    val saved = canvas.save()
    canvas.translate(w / 2, h / 2)
    canvas.scale(scale, scale)
    canvas.translate(-box.centerX(), -box.centerY())
    draw(logo, box)
    canvas.restoreToCount(saved)
}

private val appleMark by lazy { PathParser.createPathFromPathData(
    "M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 " +
        "2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 " +
        "1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376" +
        "-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338" +
        "-1.273 3.714 1.338.104 2.715-.688 3.559-1.701z") }

/** The shape of drawable/carlink_ic_android (Material Symbols, Apache License 2.0). */
private val androidMark by lazy { PathParser.createPathFromPathData(
    "M40-240q10-105 64-191t139-140l-77-129q-9-14-4.5-30t18.5-24q14-9 30-5t24 18l80 133q38-16 79.5-24t86.5-8q45 0 86.5 8t79.5 24l80-133" +
        "q8-14 24-18t30 5q14 8 18 24t-4 30l-77 129q85 54 139 140t64 191H40Zm680.5-151.5Q722-409 711-426t-27-22q-16-5-29 4t-15 26q-2 17 9 34" +
        "t27.5 22.5Q693-356 706-365t14.5-26.5ZM284-362q16-5 27-22t9.5-34.5Q319-436 306-445t-29.5-3.5Q260-443 249-426t-9 34q2 17 15 26t29 4Z") }
