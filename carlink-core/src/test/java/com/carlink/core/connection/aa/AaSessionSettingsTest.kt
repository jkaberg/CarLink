package com.carlink.core.connection.aa

import com.carlink.core.core.Transport
import com.carlink.core.settings.InterfaceSize
import com.carlink.core.settings.Picture
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.VehicleProfile
import com.carlink.core.settings.WifiDetails
import com.carlink.core.settings.WifiEnvironment
import com.carlink.core.settings.WirelessPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AaSessionSettingsTest {
    private val base = UnifiedSettings()
    private val joined = WifiEnvironment(joinedNetworks = 1, joinedSsid = "Home", carHotspotOn = false,
        joinedBssid = "AA:BB:CC:DD:EE:FF", joinedInterface = "wlan0")

    private fun values(settings: UnifiedSettings = base, transport: Transport = Transport.WIRELESS,
                       path: WirelessPath? = WirelessPath.WIFI_DIRECT, profile: VehicleProfile = VehicleProfile.GENERIC,
                       wifi: WifiEnvironment? = null, bydHeadUnit: Boolean = profile == VehicleProfile.BYD_DILINK,
                       bydDiLink5: Boolean = false) =
        AaSessionSettings.values(settings, transport, path, profile, "My Car", 320, wifi, bydHeadUnit = bydHeadUnit,
            bydDiLink5 = bydDiLink5)

    @Test fun everySessionWritesTheHostOwnedKeys() {
        for (path in listOf(WirelessPath.WIFI_DIRECT, WirelessPath.CAR_HOTSPOT)) {
            val v = values(path = path).values
            assertEquals(3, v["wifi-connection-mode"])
            for (key in listOf("auto-start-on-boot", "auto-start-on-screen-on", "auto-start-on-usb",
                    "auto-start-on-wifi", "auto-start-self-mode", "auto-connect-last-session", "kill-on-disconnect")) {
                assertEquals("$path $key", false, v[key])
            }
            assertEquals("0", v["static-bssid"])
            assertEquals("My Car", v["vehicle-display-name"])
            assertEquals(true, v["wifi-direct-stable-identity"])
            assertEquals(setOf("usb", "wifi"), v["connection-modes"])
            assertEquals(false, v["cluster-map-enabled"])
            assertEquals("the picture follows the screen (#31)", 0, v["screen-orientation"])
        }
        assertEquals(false, values(transport = Transport.USB, path = null).values["auto-connect-last-session"])
    }

    @Test fun theSessionsExperimentsReachTheEngineAndNeverLinger() {
        val none = values().values
        assertEquals(emptySet<String>(), none[AaSessionSettings.PERF_ON_KEY])
        assertEquals("session=0 exp=none", none[AaSessionSettings.PERF_TOKEN_KEY])
        val session = com.carlink.core.perf.PerfSession(7, listOf(
            com.carlink.core.perf.PerfDecision("aa-ack-after-decode", com.carlink.core.perf.PerfVariant.TREATMENT, "ab"),
            com.carlink.core.perf.PerfDecision("aa-wifi-low-latency", com.carlink.core.perf.PerfVariant.CONTROL, "gated: API 28 < 29")))
        val v = AaSessionSettings.values(base, Transport.USB, null, VehicleProfile.GENERIC, "My Car", 320, perf = session).values
        assertEquals(setOf("aa-ack-after-decode"), v[AaSessionSettings.PERF_ON_KEY])
        assertEquals("session=7 exp=aa-ack-after-decode=on(ab),aa-wifi-low-latency=off(gated: API 28 < 29)", v[AaSessionSettings.PERF_TOKEN_KEY])
    }

    @Test fun automaticDayNightFollowsTheStereoLightsWhereItReportsThem() {
        fun night(dayNight: com.carlink.core.settings.DayNight, lights: Boolean) = AaSessionSettings.values(
            base.copy(dayNight = dayNight), Transport.USB, null, VehicleProfile.GENERIC, "My Car", 320, stereoLights = lights,
        ).values["night-mode"]
        assertEquals("sunrise/sunset", 0, night(com.carlink.core.settings.DayNight.AUTOMATIC, lights = false))
        assertEquals("DiAuto's CAR_SIGNAL", 6, night(com.carlink.core.settings.DayNight.AUTOMATIC, lights = true))
        assertEquals("a fixed choice wins", 1, night(com.carlink.core.settings.DayNight.DAY, lights = true))
        assertEquals(3, night(com.carlink.core.settings.DayNight.SCHEDULE, lights = true))
        assertEquals(com.andrerinas.openheadunit.utils.Settings.NightMode.CAR_SIGNAL.value, 6)
    }

    @Test fun theModuleRouteReachesTheEngineOnlyForWirelessSessions() {
        val key = com.andrerinas.openheadunit.connection.ExternalBtTransportPolicy.HOST_ROUTE_KEY
        val blink = com.andrerinas.openheadunit.connection.ExternalBtTransportPolicy.Route.BLINK
        assertEquals("NORMAL", values().values[key])
        assertEquals("", values(transport = Transport.USB, path = null).values[key])
        assertEquals("BLINK", AaSessionSettings.values(base, Transport.WIRELESS, WirelessPath.WIFI_DIRECT, VehicleProfile.GENERIC,
            "My Car", 320, moduleRoute = blink).values[key])
        assertEquals("", AaSessionSettings.values(base, Transport.USB, null, VehicleProfile.GENERIC,
            "My Car", 320, moduleRoute = blink).values[key])
    }

    @Test fun wifiDirectClearsEveryAccessPointValue() {
        val v = values(settings = base.copy(carHotspot = WifiDetails("CarAP", "password1"))).values
        assertEquals(0, v["native-ap-transport"])
        assertEquals("", v["hotspot-interface"])
        assertEquals("", v["hotspot-ssid"])
        assertEquals("", v["hotspot-password"])
    }

    @Test fun carHotspotUsesSavedDetailsOrTheSystemsOwn() {
        val saved = values(settings = base.copy(carHotspot = WifiDetails("CarAP", "password1")), path = WirelessPath.CAR_HOTSPOT).values
        assertEquals(1, saved["native-ap-transport"])
        assertEquals("CarAP", saved["hotspot-ssid"])
        assertEquals("password1", saved["hotspot-password"])
        assertEquals(false, saved["auto-enable-hotspot"])
        val unsaved = values(path = WirelessPath.CAR_HOTSPOT).values
        assertEquals("", unsaved["hotspot-ssid"])
    }

    @Test fun sameWifiNamesTheRouterAndItsExactBssid() {
        val r = values(settings = base.copy(homeWifi = WifiDetails("Home", "secret123")), path = WirelessPath.SAME_WIFI, wifi = joined)
        assertNull(r.problem)
        assertEquals(1, r.values["native-ap-transport"])
        assertEquals("wlan0", r.values["hotspot-interface"])
        assertEquals("Home", r.values["hotspot-ssid"])
        assertEquals("secret123", r.values["hotspot-password"])
        assertEquals("AA:BB:CC:DD:EE:FF", r.values["static-bssid"])
    }

    @Test fun sameWifiWithoutItsDetailsIsAProblemNotAStaleRoute() {
        val r = values(settings = base.copy(homeWifi = WifiDetails("Home", "secret123")), path = WirelessPath.SAME_WIFI,
            wifi = joined.copy(joinedBssid = null))
        assertNotNull(r.problem)
        assertFalse(r.values.containsKey("static-bssid"))
        assertFalse(r.values.containsKey("native-ap-transport"))
    }

    @Test fun usbWritesTheWifiDirectRouteForTheBackgroundEngine() {
        val v = values(transport = Transport.USB, path = WirelessPath.SAME_WIFI, wifi = joined).values
        assertEquals(0, v["native-ap-transport"])
        assertEquals("0", v["static-bssid"])
    }

    @Test fun musicAndNavigationFollowTheProfile() {
        val generic = values(settings = base.copy(bydDirections = true)).values
        assertEquals(false, generic["music-via-bluetooth"])
        assertEquals(false, generic["byd-navigation-enabled"])
        assertEquals(true, values(settings = base.copy(soundThroughCarBluetooth = true)).values["music-via-bluetooth"])

        val byd = values(settings = base.copy(bydDirections = true), profile = VehicleProfile.BYD_DILINK).values
        assertEquals(false, byd["music-via-bluetooth"])
        assertEquals("directions on the car's navigation slider", true, byd["car-volume-groups"])
        assertEquals("another stereo keeps the engine's own value", false, generic.containsKey("car-volume-groups"))
        assertEquals(true, byd["byd-navigation-enabled"])
        assertEquals("a BYD's decoder shows each frame at once", true, byd["debug-video-low-latency"])
        assertEquals(false, generic["debug-video-low-latency"])
        assertEquals(false, values(settings = base.copy(bydDirections = false), profile = VehicleProfile.BYD_DILINK).values["byd-navigation-enabled"])
    }

    @Test fun pictureAndSizeKeepV1sTranslations() {
        val v = values(settings = base.copy(picture = Picture.BALANCED)).values
        assertEquals(2, v["resolutionId"])
        assertEquals(30, v["fps-limit"])
        assertEquals(0, v["dpi-pixel-density"])
        for ((size, percent) in listOf(InterfaceSize.SMALL to 100, InterfaceSize.MEDIUM to 135, InterfaceSize.LARGE to 165, InterfaceSize.EXTRA_LARGE to 200)) {
            val sized = values(settings = base.copy(interfaceSize = size)).values
            assertEquals(0, sized["dpi-pixel-density"])
            assertEquals(percent, sized[AaSessionSettings.SIZE_PERCENT_KEY])
        }
        val custom = values(settings = base.copy(picture = Picture.CUSTOM)).values
        assertFalse(custom.containsKey("resolutionId"))
    }

    /**
     * Automatic DPI keeps Android Auto's 748x450 dp minimum (open-headunit #1108). The visible
     * area is what DiAuto's HeadUnitScreenConfig gives each panel with Automatic resolution:
     * codec size less margins (2560x1600: 1080p scaled to the panel height, 192 px width margin).
     */
    @Test fun automaticDensityKeepsAndroidAutosMinimumCanvas() {
        data class Case(val panel: String, val w: Int, val h: Int, val deviceDpi: Int, val expected: Int)
        for (c in listOf(
            Case("1024x600", 1024, 600, 160, 160), Case("1024x600 high", 1024, 600, 240, 213),
            Case("1280x720", 1280, 720, 213, 213), Case("1280x720 high", 1280, 720, 320, 256),
            Case("1920x720 ultrawide", 1920, 720, 240, 240), Case("1920x720 ultrawide high", 1920, 720, 320, 256),
            Case("800x480", 800, 480, 160, 160), Case("800x480 high", 800, 480, 240, 170),
            Case("2560x1600", 1728, 1080, 320, 320), Case("2560x1600 high", 1728, 1080, 400, 369),
        )) {
            val dpi = AaSessionSettings.automaticDensityDpi(c.deviceDpi, c.w, c.h)
            assertEquals(c.panel, c.expected, dpi)
            assertTrue("${c.panel} height", c.h * 160 / dpi >= 450)
            assertTrue("${c.panel} width", c.w * 160 / dpi >= 748)
        }
        // Portrait and an unknown picture keep the device's density.
        assertEquals(320, AaSessionSettings.automaticDensityDpi(320, 720, 1280))
        assertEquals(320, AaSessionSettings.automaticDensityDpi(320, 0, 0))
        // A phone or tablet as the screen: CarPlay's rule, measured (long side = 250 mm at Medium), in both orientations.
        assertEquals(158, AaSessionSettings.automaticDensityDpi(300, 720, 1560, handheld = true))
        assertEquals(158, AaSessionSettings.automaticDensityDpi(300, 1560, 720, handheld = true))
        assertEquals(120, AaSessionSettings.automaticDensityDpi(120, 1560, 720, handheld = true))
        assertEquals(260, AaSessionSettings.automaticDensityDpi(320, 2560, 1600, handheld = true))
        // Small and Large scale the Automatic density, not the panel's own (Large was 384 dpi on a 320 dpi tablet).
        assertEquals(351, AaSessionSettings.automaticDensityDpi(320, 2560, 1600, handheld = true, sizePercent = 135))
        assertEquals(208, AaSessionSettings.automaticDensityDpi(320, 2560, 1600, handheld = true, sizePercent = 80))
        // The 748x450 dp floor still caps Large: 800x480 at 160 dpi allows 170.
        assertEquals(170, AaSessionSettings.automaticDensityDpi(160, 800, 480, sizePercent = 135))
    }

    @Test fun soundLevelsBecomeDiAutosOffsetsAndTheMicrophoneHook() {
        val v = values(UnifiedSettings(mediaLevelDb = -6, navigationLevelDb = 6, callLevelDb = 3, micGainDb = 9,
            resumeMusic = true)).values
        assertEquals(-50, v["media-volume-offset"])
        // Android Auto's speech channel carries the directions (and the Assistant); its system channel the chimes.
        // Boosts go through CarLink's soft-clipping hook, not DiAuto's flat clip.
        assertEquals(0, v["assistant-volume-offset"])
        assertEquals(0, v["navigation-volume-offset"])
        assertEquals(6, v[AaSessionSettings.NAVIGATION_BOOST_KEY])
        assertEquals(0, v[AaSessionSettings.MEDIA_BOOST_KEY])
        assertEquals(12, values(UnifiedSettings(navigationLevelDb = 12)).values[AaSessionSettings.NAVIGATION_BOOST_KEY])
        assertEquals(9, v[AaSessionSettings.MIC_GAIN_KEY])
        assertEquals(true, v[AaSessionSettings.RESUME_MUSIC_KEY])
        val normal = values().values
        for (key in listOf("media-volume-offset", "assistant-volume-offset", "navigation-volume-offset", AaSessionSettings.MIC_GAIN_KEY,
            AaSessionSettings.MEDIA_BOOST_KEY, AaSessionSettings.NAVIGATION_BOOST_KEY)) {
            assertEquals("every session writes $key", 0, normal[key])
        }
        assertEquals(false, normal[AaSessionSettings.RESUME_MUSIC_KEY])
    }

    /** The switcher's Custom size (#83): Android Auto's own percent, and the same size for both engines. */
    @Test fun customSizeUsesItsPercentAndMatchesCarPlaysWidth() {
        val v = values(UnifiedSettings(interfaceSize = InterfaceSize.CUSTOM, customSizePercent = 150)).values
        assertEquals(150, v[AaSessionSettings.SIZE_PERCENT_KEY])
        assertEquals(false, v.containsKey("dpi-pixel-density")) // an Advanced DPI still wins
        // The presets map onto each other exactly; between them it is linear.
        assertEquals(135, AaSessionSettings.percentForCarPlayWidth(180))
        assertEquals(150, AaSessionSettings.percentForCarPlayWidth(165))
        assertEquals(165, AaSessionSettings.carPlayWidthForPercent(150))
        assertEquals(120, AaSessionSettings.carPlayWidthForPercent(200))
        assertEquals(245, AaSessionSettings.carPlayWidthForPercent(80)) // beyond Small, along the end segment
        assertTrue(AaSessionSettings.percentForCarPlayWidth(100) in AaSessionSettings.CUSTOM_PERCENT_RANGE) // the narrowest CarPlay width still fits
    }

    @Test fun joyingStreamsUseDiAutosCarVolumeGroups() {
        val v = AaSessionSettings.values(base, Transport.USB, null, VehicleProfile.GENERIC, "My Car", 320,
            audioStreams = mapOf("NAVIGATION" to 4, "ASSISTANT" to 7, "PHONE" to 2)).values
        assertEquals(true, v["car-volume-groups"])
        assertEquals(4, v["car-navi-stream"])
        assertEquals(7, v["car-voice-stream"])
        // Other stereos: DiAuto's own values stay.
        assertEquals(false, values().values.containsKey("car-volume-groups"))
    }

    @Test fun headUnitServerUsesTheEnginesDiscoveryMode() { // #70
        val v = values(path = WirelessPath.HEADUNIT_SERVER).values
        assertEquals(1, v["wifi-connection-mode"])
        assertEquals(0, v["native-ap-transport"])
        assertEquals("", v["hotspot-ssid"])
        // USB sessions keep native Android Auto.
        assertEquals(3, values(transport = Transport.USB, path = null).values["wifi-connection-mode"])
    }

    /** Upright on the 2560x1600 tablet (320 dpi), Android Auto stops near Medium; sideways every size grows (2026-11-18). */
    @Test fun aTurningScreenUprightStopsGrowingAtMedium() {
        val upright = AaSessionSettings.turningMaxPercent(320, 1600, 2560)
        assertTrue("$upright", upright in 120..134)
        assertEquals(listOf(InterfaceSize.SMALL, InterfaceSize.MEDIUM), AaSessionSettings.sizesThatGrow(upright))
        val sideways = AaSessionSettings.turningMaxPercent(320, 2560, 1600)
        assertEquals(InterfaceSize.entries.filter { it != InterfaceSize.CUSTOM }, AaSessionSettings.sizesThatGrow(sideways))
    }

    /**
     * A phone or tablet set to BYD keeps Android Auto's music, and so does a DiLink 3 head unit (as BYD's own
     * receiver does) unless the driver picks Bluetooth; only a DiLink 5.1 head unit sends it over the car's Bluetooth.
     */
    /** The phone's A2DP link to a BYD head unit is dropped exactly when Android Auto's music plays on the head unit. */
    @Test fun bydCarMusicLinkDropsOnlyWhenMusicPlaysOnTheHeadUnit() {
        val byd = VehicleProfile.BYD_DILINK
        assertEquals(true, AaSessionSettings.dropsCarMusicLink(base, byd, bydHeadUnit = true, bydDiLink5 = false))
        assertEquals(false, AaSessionSettings.dropsCarMusicLink(base.copy(soundThroughCarBluetooth = true), byd,
            bydHeadUnit = true, bydDiLink5 = false))
        assertEquals(false, AaSessionSettings.dropsCarMusicLink(base, byd, bydHeadUnit = true, bydDiLink5 = true))
        assertEquals(false, AaSessionSettings.dropsCarMusicLink(base, byd, bydHeadUnit = false, bydDiLink5 = false))
        assertEquals(false, AaSessionSettings.dropsCarMusicLink(base, VehicleProfile.GENERIC, bydHeadUnit = false, bydDiLink5 = false))
    }

    @Test fun bydBluetoothMusicOnlyOnADiLink5() {
        val tablet = values(profile = VehicleProfile.BYD_DILINK, bydHeadUnit = false, bydDiLink5 = true).values
        assertEquals(false, tablet["music-via-bluetooth"])
        val dilink3 = values(profile = VehicleProfile.BYD_DILINK, bydHeadUnit = true).values
        assertEquals(false, dilink3["music-via-bluetooth"])
        val dilink3Bluetooth = values(settings = base.copy(soundThroughCarBluetooth = true),
            profile = VehicleProfile.BYD_DILINK, bydHeadUnit = true).values
        assertEquals(true, dilink3Bluetooth["music-via-bluetooth"])
        val dilink5 = values(profile = VehicleProfile.BYD_DILINK, bydHeadUnit = true, bydDiLink5 = true).values
        assertEquals(true, dilink5["music-via-bluetooth"])
    }

    @Test fun safePictureWritesThePlainestStreamAndOffClearsOldChoices() {
        val off = values().values
        assertEquals("Auto", off["video-codec"]); assertEquals(false, off["force-software-decoding"])
        val safe = values(base.copy(safePicture = com.carlink.core.settings.SafePicture.SAFE)).values
        assertEquals("H.264", safe["video-codec"]); assertEquals(30, safe["fps-limit"]); assertEquals(2, safe["resolutionId"])
        assertEquals(0, safe["view-mode"]); assertEquals(false, safe["force-software-decoding"])
        assertEquals(true, values(base.copy(safePicture = com.carlink.core.settings.SafePicture.SOFTWARE)).values["force-software-decoding"])
    }

    @Test fun mergedSettingsReachTheEngineEverySession() {
        val v = values(base.copy(voiceProcessing = true, audioFocus = com.carlink.core.settings.AudioFocusMode.PHONE,
            audioDelay = com.carlink.core.settings.AudioDelay.LOW, wifiDirectBand = com.carlink.core.settings.WifiDirectBand.GHZ_2_4,
            soundOnPhone = true)).values
        assertEquals(true, v["mic-echo-canceler"]); assertEquals(true, v["static-audio-focus"]); assertEquals(1, v["playback-focus-mode"])
        assertEquals(2, v["audio-latency-multiplier"]); assertEquals(10, v["audio-queue-capacity"])
        assertEquals(true, v["debug-force-p2p-band-24"]); assertEquals(false, v["enable-audio-sink"])
        val d = values().values
        assertEquals(false, d["mic-noise-suppressor"]); assertEquals(8, d["audio-latency-multiplier"]); assertEquals(50, d["audio-queue-capacity"])
        assertEquals(true, d["enable-audio-sink"]); assertEquals(false, d["use-aac-audio"])
    }
}
