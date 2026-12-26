package com.carlink.app.ui.theme

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.carlink.core.connection.DeviceCapabilities
import com.carlink.core.connection.DeviceSignals

/** The driver's choice in Settings › General › Visual effects. */
enum class RenderingMode { AUTO, FULL, LITE }

/**
 * Lite rendering (docs/LOW_END_PERFORMANCE.md): the same layout and colours drawn with solid
 * fills: solid hairlines instead of gradient ones, no shadow under the switcher and no
 * cross-fade between screens. Nothing moves or changes size.
 */
val LocalLiteRendering = staticCompositionLocalOf { false }

object RenderingPolicy {
    /**
     * Automatic picks lite on low-end hardware ([DeviceSignals.liteRendering]: a low-RAM build, 3 GB
     * of RAM or less, a 32-bit-only processor, four cores or fewer, a weak GPU by its GL renderer
     * name, or no core above 1.7 GHz), the cheap head units whose GPUs are the weakest part. Panel
     * size is not a signal: a small panel is cheap to fill.
     */
    fun lite(mode: RenderingMode, signals: DeviceSignals): Boolean = when (mode) {
        RenderingMode.FULL -> false
        RenderingMode.LITE -> true
        RenderingMode.AUTO -> signals.liteRendering
    }

    /** What Automatic resolves to on this device. */
    fun autoIsLite(context: Context): Boolean = DeviceCapabilities.signals(context).liteRendering

    fun lite(context: Context, mode: RenderingMode): Boolean = lite(mode, DeviceCapabilities.signals(context))
}
