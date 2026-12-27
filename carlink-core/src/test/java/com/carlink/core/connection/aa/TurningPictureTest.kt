package com.carlink.core.connection.aa

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurningPictureTest {
    @Test fun aBydUnitThatLooksLikeATabletDrawsAsACarDisplay() =
        assertFalse(AaEngineHooks.turningPicture(handheld = true, forcedHandheld = null, bydCarDisplay = true))

    @Test fun otherHandheldsStillTurn() =
        assertTrue(AaEngineHooks.turningPicture(handheld = true, forcedHandheld = null, bydCarDisplay = false))

    @Test fun theDriversScreenTypeWinsOverTheBydRule() {
        assertTrue(AaEngineHooks.turningPicture(handheld = false, forcedHandheld = true, bydCarDisplay = true))
        assertFalse(AaEngineHooks.turningPicture(handheld = true, forcedHandheld = false, bydCarDisplay = false))
    }

    @Test fun theTangIsRecognisedByModelOrFingerprint() {
        assertTrue(com.carlink.core.detect.HeadUnitDetector.bydBuild("BYD AUTO", "qti/x/y"))
        assertTrue(com.carlink.core.detect.HeadUnitDetector.bydBuild("DiLink", "BYD-AUTO/DiLink/x"))
        assertFalse(com.carlink.core.detect.HeadUnitDetector.bydBuild("Redmi Pad", "Xiaomi/x"))
        assertFalse(com.carlink.core.detect.HeadUnitDetector.bydBuild("BYD Seal 10.1 Android stereo", "alps/x/y"))
        assertFalse(com.carlink.core.detect.HeadUnitDetector.bydBuild(null, null))
    }
}
