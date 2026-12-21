package com.carlink.app.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.carlink.app.R
import com.carlink.app.entry.BluetoothPairing
import com.carlink.app.ui.HomeActivity
import com.carlink.app.ui.UiPreferences
import com.carlink.app.ui.components.isolate
import com.carlink.app.ui.flow.flowColorsFor
import com.carlink.app.ui.flow.flowSizesFor
import com.carlink.app.ui.home.CROSS_DROP
import com.carlink.app.ui.home.CardLayout
import com.carlink.app.ui.home.CardState
import com.carlink.app.ui.home.CarPlayWaitingContent
import com.carlink.app.ui.home.DIMMED
import com.carlink.app.ui.home.FillLevel
import com.carlink.app.ui.home.ROWS_TITLE
import com.carlink.app.ui.home.cardLayout
import com.carlink.app.ui.home.drawFillingLogo
import com.carlink.app.ui.home.drawPhoneArt
import com.carlink.app.ui.home.stateColor
import com.carlink.app.ui.home.stateLine
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfile
import com.carlink.app.ui.theme.UiProfileDetector
import com.carlink.app.ui.theme.carLinkDensity
import com.carlink.app.ui.theme.screenShortSidePx
import com.carlink.core.connection.DeviceEnvironment
import com.carlink.core.connection.PhoneCard
import com.carlink.core.connection.aa.AaEngineHooks
import com.carlink.core.core.PhoneKind
import kotlin.math.roundToInt
import com.andrerinas.openheadunit.R as AaR

/**
 * Home's connecting screen (ui/home/HomeFlowUi.kt, ChoosePhone) in Android Auto's window. That window has to open
 * before the phone sends a picture; looking exactly like Home, its opening is not seen as one more loading screen.
 *
 * Plain views: ":aa" loads no Compose, and a first composition would delay the picture on a head unit.
 * The places, colours and drawings are Home's own ([cardLayout], [stateColor], [drawPhoneArt]); keep the rest in step.
 */
@SuppressLint("ViewConstructor")
internal class ConnectingOverlay(context: Context, private val look: Look, private val phones: List<PhoneCard>,
                                 private val onCancel: () -> Unit) : FrameLayout(context) {
    /** How Home is drawn now: its theme, size profile and density. */
    class Look(val dark: Boolean, val profile: UiProfile, val density: Density)

    private val c = flowColorsFor(look.dark)
    private val s = flowSizesFor(look.profile)
    private var builtFor = 0L

    init { setBackgroundColor(c.bg.toArgb()) }

    private fun px(dp: Dp) = (dp.value * look.density.density).roundToInt()

    private fun text(value: String, sp: Float, line: Float, font: Int, color: Color) = TextView(context).apply {
        text = value
        val size = sp * look.density.density * look.density.fontScale
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        typeface = runCatching { ResourcesCompat.getFont(context, font) }.getOrNull() ?: Typeface.DEFAULT
        setTextColor(color.toArgb())
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        // Compose gives every line exactly this height.
        minimumHeight = (size * line).roundToInt()
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Built once the size is known: the cards' places depend on it. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = (w.toLong() shl 32) or h.toLong()
        if (size != builtFor && w > 0 && h > 0) {
            builtFor = size
            build(w, h)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun build(w: Int, h: Int) {
        removeAllViews()
        // Home keeps clear of the system bars; this window hides them. The content goes where Home had it.
        ViewCompat.getRootWindowInsets(this)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            ?.let { setPadding(it.left, it.top, it.right, it.bottom) }
        fun dp(px: Int) = (px / look.density.density).dp
        val width = dp(w - paddingLeft - paddingRight)
        val layout = cardLayout(width, dp(h - paddingTop - paddingBottom), s, look.profile == UiProfile.CAR, phones.size)
        val title = text(context.getString(R.string.carlink_home_eyebrow_connecting), if (layout != null) s.title.value else s.title.value * ROWS_TITLE,
            1.08f, R.font.carlink_geist_light, c.fg).apply { letterSpacing = -0.02f }
        if (layout != null) addCards(title, layout, width) else addRows(title)
        addView(LinearLayout(context).apply {
            addView(corner(R.drawable.carlink_ic_bluetooth_searching, R.string.carlink_settings_bluetooth) { BluetoothPairing.open(context) })
            addView(corner(R.drawable.carlink_ic_settings, R.string.carlink_home_settings) { context.startActivity(HomeActivity.carSettingsIntent(context)) })
        }, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(px(s.gap), px(s.gap), px(s.gap), px(s.gap)) })
    }

    private fun corner(icon: Int, label: Int, onClick: () -> Unit) = ImageView(context).apply {
        val inset = px((s.button * 0.8f - s.icon * 1.3f) / 2)
        setImageDrawable(AppCompatResources.getDrawable(context, icon))
        imageTintList = ColorStateList.valueOf(c.dim.toArgb())
        setPadding(inset, inset, inset, inset)
        contentDescription = context.getString(label)
        layoutParams = LinearLayout.LayoutParams(px(s.button * 0.8f), px(s.button * 0.8f))
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun addCards(title: TextView, layout: CardLayout, width: Dp) {
        val ring = s.focusGap + 8.dp // the room Home leaves for a focus ring
        val row = LinearLayout(context).apply { setPadding(px(layout.start), px(ring), px(layout.start), px(ring)) }
        phones.forEachIndexed { i, phone ->
            row.addView(card(phone, layout), LinearLayout.LayoutParams(px(layout.width), px(layout.height)).apply { if (i > 0) marginStart = px(layout.gap) })
        }
        val cards = if (layout.fits) row else HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            // As far as Home scrolled: just enough to show the connecting phone.
            post { scrollTo(px(layout.scrollFor(phones.indexOfFirst { it.active }.coerceAtLeast(0), width).start), 0) }
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = px(layout.start) })
            addView(cards, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(layout.gap); bottomMargin = px(layout.gap) })
            addView(View(context), LinearLayout.LayoutParams(1, px(s.button * 0.8f))) // Home's line under the cards
        }, LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
    }

    private fun card(phone: PhoneCard, layout: CardLayout) = FrameLayout(context).apply {
        button(this, phone, s.panelRadius * 1.4f, if (phone.active) c.hi else c.panel, outlined = true)
        fun place() = LayoutParams(px(layout.artWidth), px(layout.artHeight), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        addView(Art(context, phone, look.dark, cropped = true), place())
        if (phone.active) {
            addView(Glass(context, phone.kind, 0.5f), place())
            addView(cross(), LayoutParams(px(s.icon), px(s.icon), Gravity.TOP or Gravity.END).apply { setMargins(0, px(s.gap * 1.3f + CROSS_DROP), px(layout.pad), 0) })
        }
        addView(words(phone, s.heading.value, 4.dp), LayoutParams(MATCH, WRAP).apply {
            setMargins(px(layout.pad), px(s.gap * 1.3f), px(if (phone.active) layout.pad + s.icon else layout.pad), 0)
        })
    }

    /** Upright or split screen: the same phones as rows, as on Home. */
    private fun addRows(title: TextView) = addView(ScrollView(context).apply {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(s.margin / 2), px(s.gap * 1.6f), px(s.margin / 2), px(s.gap * 1.6f))
            addView(title, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = px(s.gap * 1.2f) })
            phones.forEach { phone ->
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = px(s.row * 1.15f)
                    setPadding(px(s.gap), px(s.gap * 0.6f), px(s.gap), px(s.gap * 0.6f))
                    button(this, phone, s.panelRadius, c.hi, outlined = false)
                    addView(FrameLayout(context).apply {
                        addView(Art(context, phone, look.dark, cropped = false))
                        if (phone.active) addView(Glass(context, phone.kind, 0.7f))
                    }, LinearLayout.LayoutParams(px(s.row * 0.38f), px(s.row * 0.7f)).apply {
                        marginStart = px(s.row * 0.02f)
                        marginEnd = px(s.gap + s.row * 0.02f)
                    })
                    addView(words(phone, s.body.value, 2.dp), LinearLayout.LayoutParams(0, WRAP, 1f))
                    if (phone.active) addView(cross(), LinearLayout.LayoutParams(px(s.icon), px(s.icon)))
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(s.gap * 0.8f) })
            }
        })
    }, LayoutParams(MATCH, MATCH))

    /** Says that a tap on the connecting phone cancels. */
    private fun cross() = ImageView(context).apply {
        setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.carlink_ic_close))
        imageTintList = ColorStateList.valueOf(c.dim.toArgb())
    }

    /** The phone itself is the button: the one connecting cancels, another connects instead. */
    private fun button(view: View, phone: PhoneCard, radius: Dp, fill: Color, outlined: Boolean) = view.run {
        background = GradientDrawable().apply {
            cornerRadius = radius.value * look.density.density
            setColor(fill.toArgb())
            if (outlined && !look.dark) setStroke(px(1.dp), c.line.toArgb())
        }
        clipToOutline = true
        isFocusable = true
        contentDescription = listOf(phone.name, line(phone)).joinToString(", ")
        setOnClickListener {
            val engine = phone.kind.engine
            when {
                phone.active -> onCancel()
                phone.cableOnly && engine != null && !DeviceEnvironment.usbPhonePresent(context, engine) ->
                    CarPlayWaitingContent.cableHint(context, phone.name)
                // Its type is asked for on Home.
                engine == null -> context.startActivity(CarPlayWaitingContent.homeIntent(context))
                else -> AaEngineHooks.choosePhone(context, phone.address)
            }
        }
    }

    private fun state(phone: PhoneCard) = if (phone.active) CardState.CONNECTING else if (phone.missed) CardState.MISSED else CardState.IDLE

    private fun line(phone: PhoneCard): String = context.getString(stateLine(state(phone)) ?: when {
        phone.cableOnly -> R.string.carlink_home_cable_phone
        phone.kind == PhoneKind.IPHONE -> R.string.carlink_engine_carplay
        phone.kind == PhoneKind.ANDROID -> R.string.carlink_engine_android_auto
        else -> R.string.carlink_home_kind_title
    })

    private fun words(phone: PhoneCard, nameSp: Float, between: Dp) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(isolate(phone.name), nameSp, 1.3f, R.font.carlink_geist_medium, c.fg))
        addView(text(line(phone), s.label.value, 1.3f, R.font.carlink_geist_regular, stateColor(state(phone), c)),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(between) })
    }

    private class Art(context: Context, private val phone: PhoneCard, private val dark: Boolean, private val cropped: Boolean) : View(context) {
        init { if (cropped && !phone.active) alpha = DIMMED }

        override fun onDraw(canvas: Canvas) =
            drawPhoneArt(canvas, width.toFloat(), height.toFloat(), phone.kind, dark, cropped, mark = !phone.active)
    }

    /** The connecting phone's logo, filling up: it carries on from Home's level and wave. */
    private class Glass(context: Context, private val kind: PhoneKind, private val share: Float) : View(context) {
        private val still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        private val fill = FillLevel(AaEngineHooks.step, AaEngineHooks.stepAt)

        override fun onDraw(canvas: Canvas) {
            val now = AnimationUtils.currentAnimationTimeMillis()
            val step = AaEngineHooks.step
            drawFillingLogo(canvas, width.toFloat(), height.toFloat(), kind, if (still) FillLevel.target(step, 0) else fill.at(now, step),
                if (still) null else FillLevel.wave(now), share)
            if (still) postInvalidateDelayed(500) else postInvalidateOnAnimation()
        }
    }

    companion object {
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

        /** Home's order; a list without the connecting phone (or none at all) still shows it. */
        internal fun cards(context: Context, phones: List<PhoneCard>, name: String?): List<PhoneCard> {
            val sorted = phones.sortedBy { it.name.lowercase() }
            if (sorted.any { it.active }) return sorted
            return listOf(PhoneCard("", name ?: context.getString(R.string.carlink_engine_android_auto), PhoneKind.ANDROID, active = true)) + sorted
        }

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
            root.addView(ConnectingOverlay(context, look(context), cards(context, AaEngineHooks.phones, AaEngineHooks.phoneName)) {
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
