package com.carlink.app.engine

import android.graphics.Color
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.andrerinas.openheadunit.R as AaR

/**
 * Android Auto's window has no loading screen of its own while a session starts. It opens before the
 * phone's picture, so its video has a surface in time, but holds its first draw until the first frame
 * is on that surface. Android shows a window only once it has drawn (the theme turns its placeholder
 * off), so CarLink's connecting screen stays in front until the window appears with the picture in it.
 *
 * Only with a SurfaceView picture (DiAuto's Surface and GLES modes, e.g. the SM6125 profile): a
 * TextureView gets its surface from the window's own drawing. A TextureView, or a phone slower than
 * [MAX_MILLIS] (Android stops waiting for a window after about 5 s), shows plain black until the picture.
 * DiAuto's reconnect screen and the driver's custom loading media are left alone.
 */
internal object FirstPictureHold {
    private const val MAX_MILLIS = 4_000L
    private val KEY = AaR.id.loading_default_content

    /** True when DiAuto's loading [content] is hidden for this start; false leaves the engine's screen. */
    fun show(root: ViewGroup, content: View, starting: Boolean): Boolean {
        if (!starting) { root.setTag(KEY, null); return false }
        val held = root.getTag(KEY)
        if (held == null) {
            if (root.visibility != View.VISIBLE || content.visibility != View.VISIBLE) return false
            val hold = !root.isAttachedToWindow && surfaceView(root)
            root.setTag(KEY, hold)
            if (hold) holdUntilPicture(root)
        }
        content.visibility = View.GONE
        // Held: nothing over the picture when the window first draws. Else black until it comes.
        root.setBackgroundColor(if (root.getTag(KEY) == true) Color.TRANSPARENT else Color.BLACK)
        return true
    }

    private fun surfaceView(root: View): Boolean {
        val container = root.rootView.findViewById<ViewGroup>(AaR.id.container) ?: return false
        return (0 until container.childCount).none { container.getChildAt(it) is TextureView }
    }

    private fun holdUntilPicture(root: View) {
        val since = SystemClock.uptimeMillis()
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                // The first frame: DiAuto fades its loading view out, or hides it at once.
                val picture = root.visibility != View.VISIBLE || root.alpha < 1f
                if (!picture && SystemClock.uptimeMillis() - since < MAX_MILLIS) return false
                root.viewTreeObserver.removeOnPreDrawListener(this)
                if (root.getTag(KEY) == true) root.setTag(KEY, false)
                if (!picture) root.setBackgroundColor(Color.BLACK)
                return true
            }
        })
    }
}
