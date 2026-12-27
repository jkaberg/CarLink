package com.carlink.core.connection

import android.os.Build
import java.util.Locale

/**
 * Per-stereo quirk profiles: known-good overrides for chips where CarLink's own probes
 * ([DeviceCapabilities], the GPU class) can miss what a report showed. They only change Automatic
 * picture ([Connection.automaticPicture]): a driver who chose a Picture preset or Custom keeps it.
 *
 * Seed only with facts a report, a commit or a doc shows; cite it in [Profile.evidence].
 * Matching is a case-insensitive substring of Build.MANUFACTURER, BOARD, HARDWARE or SOC_MODEL.
 */
object StereoQuirks {

    /** Null leaves the Automatic picture's own value. */
    data class Profile(
        val id: String,
        /** Any one of these, in any Build field, selects the profile. */
        val tokens: List<String>,
        val evidence: String,
        /** False: H.264 for both engines (DiPlay `hevc_enabled` off, DiAuto `video-codec` H.264). */
        val hevc: Boolean? = null,
        /** DiPlay Direct video output (a SurfaceView, no GPU pass per frame). */
        val carPlayDirectVideo: Boolean? = null,
        /** DiAuto `view-mode` SurfaceView. */
        val aaSurfaceView: Boolean? = null,
    ) {
        fun apply(choice: PictureChoice): PictureChoice = choice.copy(
            carPlayHevc = hevc ?: choice.carPlayHevc,
            aaCodec = if (hevc == false) PicturePolicy.H264 else choice.aaCodec,
            carPlayDirectVideo = carPlayDirectVideo ?: choice.carPlayDirectVideo,
            aaSurfaceView = aaSurfaceView ?: choice.aaSurfaceView,
        )

        fun describe(): String = listOfNotNull(
            hevc?.let { "HEVC ${if (it) "on" else "off"}" },
            carPlayDirectVideo?.let { "CarPlay direct video ${if (it) "on" else "off"}" },
            aaSurfaceView?.let { "Android Auto SurfaceView ${if (it) "on" else "off"}" },
        ).joinToString(", ")
    }

    val PROFILES = listOf(
        // Snapdragon SM6125 ("trinket", Adreno 610; BYD DiLink 3 Tang, Android 10): with the TextureView
        // 12-13 fps of Android Auto reached the screen while the decoder rendered 26-42 fps; the
        // SurfaceView showed 20-31 fps under the same map panning (#117, 2026-12-01). The token
        // "trinket" matches any device with this chip, phones and tablets used as a car display
        // too (Redmi Note 8 class), so this is not a BYD-only profile; like every profile it only
        // applies under Automatic picture.
        Profile("qcom-sm6125", listOf("trinket"), "#117 and #120, 2026-12-01 (DiLink 3 Tang)",
            aaSurfaceView = true),
    )

    /** The first profile whose token appears in one of [fields] (Build values), or null. */
    fun match(fields: List<String?>): Profile? {
        val haystack = fields.filterNotNull().map { it.lowercase(Locale.ROOT) }
        return PROFILES.firstOrNull { p -> p.tokens.any { t -> haystack.any { it.contains(t) } } }
    }

    /** This device's profile. */
    fun current(): Profile? = match(listOf(Build.MANUFACTURER, Build.BOARD, Build.HARDWARE,
        if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else null))
}
