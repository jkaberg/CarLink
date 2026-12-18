package com.carlink.core.learn

import com.carlink.core.connection.AaResolution
import com.carlink.core.connection.PicturePolicy
import com.carlink.core.core.Engine
import com.carlink.core.learn.SessionQuality.Kind
import com.carlink.core.learn.SessionQuality.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureLadderTest {
    private val aaCeiling = PicturePolicy.ENGINE_DEFAULTS.copy(aaFps = 60, aaResolved = AaResolution.P1080, aaResolutionId = 0)
    private val cpCeiling = PicturePolicy.ENGINE_DEFAULTS.copy(carPlayFps = 60, carPlayScalePercent = 100, carPlayHevc = true)
    private val bad = Verdict(Kind.BAD, "test")
    private val clean = Verdict(Kind.CLEAN, "test")

    @Test fun androidAutoRungsRunDownFromTheCeilingAndNeverAboveIt() {
        val rungs = PictureLadder.rungs(Engine.ANDROID_AUTO, aaCeiling)
        assertEquals(listOf("1080p 60 fps", "1080p 30 fps", "720p 30 fps", "480p 30 fps"), rungs.map { it.label })
        assertEquals(aaCeiling, rungs[0].choice)
        assertTrue(rungs.all { it.choice.aaFps <= 60 })
        assertEquals(AaResolution.P720.id, rungs[2].choice.aaResolutionId)
    }

    @Test fun aCeilingAt30fpsHasNoFpsRungAndAnUnknownDecoderHasOneRung() {
        assertEquals(listOf("720p 30 fps", "480p 30 fps"),
            PictureLadder.rungs(Engine.ANDROID_AUTO, aaCeiling.copy(aaFps = 30, aaResolved = AaResolution.P720)).map { it.label })
        assertEquals(1, PictureLadder.rungs(Engine.ANDROID_AUTO, PicturePolicy.ENGINE_DEFAULTS).size)
    }

    @Test fun carPlayRungsDropFpsThenHevcThenScale() {
        val rungs = PictureLadder.rungs(Engine.CARPLAY, cpCeiling)
        assertEquals(listOf("100 % 60 fps HEVC", "100 % 30 fps HEVC", "100 % 30 fps", "75 % 30 fps", "50 % 30 fps"), rungs.map { it.label })
        assertEquals(false, rungs[2].choice.carPlayHevc)
        assertEquals(75, rungs[3].choice.carPlayScalePercent)
    }

    @Test fun aBadSessionMovesOneRungDownAndNeverPastTheFloor() {
        val labels = PictureLadder.rungs(Engine.ANDROID_AUTO, aaCeiling).map { it.label }
        val memory = LadderMemory(MemoryLearnedStore())
        assertEquals(1, memory.record("k", 0, labels, bad).offset)
        assertEquals(1, memory.offset("k", labels.size))
        assertEquals(3, memory.record("k", 3, labels, bad).offset)
        assertTrue(memory.state("k").why.contains("Safe picture"))
    }

    @Test fun threeCleanSessionsMoveOneRungUpAndNeutralChangesNothing() {
        val labels = PictureLadder.rungs(Engine.ANDROID_AUTO, aaCeiling).map { it.label }
        val memory = LadderMemory(MemoryLearnedStore())
        memory.record("k", 0, labels, bad); memory.record("k", 1, labels, bad) // now at 2
        assertEquals(2, memory.offset("k", labels.size))
        memory.record("k", 2, labels, clean); memory.record("k", 2, labels, clean)
        assertEquals(2, memory.offset("k", labels.size))
        memory.record("k", 2, labels, Verdict(Kind.NEUTRAL, "short"))
        assertEquals(2, memory.state("k").offset)
        assertEquals(1, memory.record("k", 2, labels, clean).offset)
    }

    @Test fun aRungThatFailedTwiceStaysPinnedForThirtyDays() {
        var now = 1_000_000L
        val memory = LadderMemory(MemoryLearnedStore()) { now }
        val labels = PictureLadder.rungs(Engine.ANDROID_AUTO, aaCeiling).map { it.label }
        memory.record("k", 0, labels, bad); memory.record("k", 1, labels, clean) // rung 0 failed once
        memory.record("k", 0, labels, bad) // rung 0 failed twice, now at 1
        repeat(2) { memory.record("k", 1, labels, clean) }
        assertEquals(1, memory.record("k", 1, labels, clean).offset) // pinned: stays
        now += LadderMemory.PIN_MILLIS + 1
        repeat(3) { memory.record("k", 1, labels, clean) }
        assertEquals(0, memory.state("k").offset)
    }

    @Test fun theOffsetIsClampedWhenTheCeilingShrinks() {
        val store = MemoryLearnedStore()
        store.put("pic|k", "9;0;;why")
        assertEquals(3, LadderMemory(store).offset("k", 4))
    }

    @Test fun backupsOfAnOldOrBrokenValueDoNotCrash() {
        val store = MemoryLearnedStore()
        store.put("pic|k", "garbage")
        assertEquals(0, LadderMemory(store).offset("k", 4))
    }
}
