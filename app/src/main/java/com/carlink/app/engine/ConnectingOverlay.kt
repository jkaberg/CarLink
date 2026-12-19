package com.carlink.app.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.carlink.app.R
import com.carlink.app.ui.UiPreferences
import com.carlink.app.ui.components.isolate
import com.carlink.app.ui.flow.flowColorsFor
import com.carlink.app.ui.flow.flowSizesFor
import com.carlink.app.ui.home.spinnerTurn
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfile
import com.carlink.app.ui.theme.UiProfileDetector
import com.carlink.app.ui.theme.carLinkDensity
import com.carlink.app.ui.theme.screenShortSidePx
import com.carlink.core.connection.aa.AaEngineHooks
import kotlin.math.roundToInt
import com.andrerinas.openheadunit.R as AaR

/**
 * Home's "Connecting to ..." screen (ui/home/HomeFlowUi.kt, Connecting) in Android Auto's window. That window has to open
 * before the phone sends a picture; looking exactly like Home, its opening is not seen as one more loading screen.
 *
 * Plain views: ":aa" loads no Compose, and a first composition would delay the picture on a head unit.
 * Keep it in step with Connecting in HomeFlowUi.kt.
 */
@SuppressLint("ViewConstructor")
internal class ConnectingOverlay(context: Context, look: Look, phone: String, onCancel: () -> Unit) : LinearLayout(context) {
    /** How Home is drawn now: its theme, size profile and density. */
    class Look(val dark: Boolean, val profile: UiProfile, val density: Density)

    init {
        val c = flowColorsFor(look.dark)
        val s = flowSizesFor(look.profile)
        val d = look.density
        fun px(dp: Float) = (dp * d.density).roundToInt()
        fun text(value: String, sp: Float, line: Float, font: Int) = TextView(context).apply {
            text = value
            val size = sp * d.density * d.fontScale
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            typeface = runCatching { ResourcesCompat.getFont(context, font) }.getOrNull() ?: Typeface.DEFAULT
            setTextColor(c.fg.toArgb())
            gravity = Gravity.CENTER
            includeFontPadding = false
            // Compose gives every line exactly this height.
            val height = size * line
            setLineSpacing(height - paint.fontMetrics.run { descent - ascent }, 1f)
            minimumHeight = height.roundToInt()
        }
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(c.bg.toArgb())
        setPadding(px(s.margin.value / 2), px(s.gap.value * 1.5f), px(s.margin.value / 2), px(s.gap.value * 1.5f))
        val spinner = px(s.button.value * 1.15f)
        addView(Spinner(context, c.line.toArgb(), c.accText.toArgb()), LayoutParams(spinner, spinner))
        addView(text(context.getString(R.string.carlink_home_connecting_to, isolate(phone)), s.title.value * 0.75f, 1.08f,
            R.font.carlink_geist_light).apply { letterSpacing = -0.02f },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(px(s.button.value * 0.6f), px(s.gap.value * 1.8f), px(s.button.value * 0.6f), px(s.gap.value * 1.8f))
            })
        addView(text(context.getString(R.string.carlink_home_cancel), s.body.value, 1.3f, R.font.carlink_geist_medium).apply {
            background = GradientDrawable().apply { cornerRadius = s.radius.value * d.density; setColor(c.hi.toArgb()) }
            minimumWidth = px(s.buttonMin.value)
            minimumHeight = px(s.button.value)
            setPadding(px(s.buttonPad.value), 0, px(s.buttonPad.value), 0)
            isFocusable = true
            setOnClickListener { onCancel() }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** Home keeps clear of the system bars; this window hides them. The content goes where Home had it. */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val bars = ViewCompat.getRootWindowInsets(this)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()) ?: return
        val at = IntArray(2).also(::getLocationInWindow)
        val left = (bars.left - at[0]).coerceAtLeast(0)
        val top = (bars.top - at[1]).coerceAtLeast(0)
        val right = (bars.right - (rootView.width - at[0] - width)).coerceAtLeast(0)
        val bottom = (bars.bottom - (rootView.height - at[1] - height)).coerceAtLeast(0)
        for (i in 0 until childCount) getChildAt(i).run { translationX = (left - right) / 2f; translationY = (top - bottom) / 2f }
    }

    private class Spinner(context: Context, ring: Int, arc: Int) : View(context) {
        private val still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = ring }
        private val arc = Paint(this.ring).apply { color = arc }

        override fun onDraw(canvas: Canvas) {
            val stroke = width * 0.055f
            val inset = stroke / 2
            ring.strokeWidth = stroke
            arc.strokeWidth = stroke
            // The same frame clock as Home's spinner, so it carries on at the same angle.
            if (!still) canvas.rotate(spinnerTurn(AnimationUtils.currentAnimationTimeMillis()), width / 2f, height / 2f)
            canvas.drawArc(inset, inset, width - inset, height - inset, 0f, 360f, false, ring)
            canvas.drawArc(inset, inset, width - inset, height - inset, -90f, 90f, false, arc)
            if (!still) postInvalidateOnAnimation()
        }
    }

    companion object {
        /**
         * Puts Home's screen in DiAuto's loading overlay [root] in place of its own [content] while a session starts.
         * False, with the engine's content back, while it reconnects or shows custom loading media.
         */
        fun show(root: ViewGroup, content: View, starting: Boolean): Boolean {
            val shown = (0 until root.childCount).map(root::getChildAt).filterIsInstance<ConnectingOverlay>().firstOrNull()
            if (!starting || (shown == null && content.visibility != VISIBLE)) {
                shown?.let(root::removeView)
                return false
            }
            content.visibility = GONE
            if (shown != null) return true
            val context = root.context
            root.addView(ConnectingOverlay(context, look(context),
                AaEngineHooks.phoneName ?: context.getString(R.string.carlink_engine_android_auto)) {
                // DiAuto's own button: it ends the session as the driver's choice, so nothing reconnects.
                root.findViewById<View>(AaR.id.disconnect_button)?.performClick()
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            return true
        }

        private fun look(context: Context): Look {
            val prefs = UiPreferences(context).reloaded()
            // The system's own day or night: DiAuto may set another one for its screens.
            val night = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val profile = UiProfileDetector.detect(context, prefs.uiProfileMode)
            val system = Density(context.resources.displayMetrics.density, context.resources.configuration.fontScale)
            return Look(when (prefs.themeMode) { ThemeMode.FOLLOW_SYSTEM -> night; ThemeMode.DARK -> true; ThemeMode.LIGHT -> false },
                profile, carLinkDensity(profile, prefs.interfaceScale, system, context.resources.configuration, screenShortSidePx(context)))
        }
    }
}
