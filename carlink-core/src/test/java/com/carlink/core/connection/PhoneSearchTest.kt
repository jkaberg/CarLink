package com.carlink.core.connection

import com.carlink.core.core.Engine
import com.carlink.core.core.PhoneKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSearchTest {
    private fun phone(address: String) = PhoneOption(address, address, PhoneKind.IPHONE, present = false)
    private val his = phone("AA:01")
    private val hers = phone("AA:02")

    /** The addresses called after [first], until the search stays with one. */
    private fun calls(search: PhoneSearch, first: String, usable: (PhoneOption) -> Boolean = { true }): List<String> {
        val called = mutableListOf(first)
        while (called.size < 20) called += search.next(called.last(), usable)?.address ?: break
        return called
    }

    @Test fun twoPhonesTakeTurnsAndTheLastUsedOneGetsTheLastWord() {
        assertEquals(listOf("AA:01", "AA:02", "AA:01", "AA:02", "AA:01"), calls(PhoneSearch(his, listOf(his, hers)), "AA:01"))
    }

    @Test fun onlyTheThreeMostRecentPhonesAreCalled() {
        val called = calls(PhoneSearch(his, listOf(hers, phone("AA:03"), phone("AA:04"), phone("AA:05"))), "AA:01")
        assertEquals(setOf("AA:01", "AA:02", "AA:03"), called.toSet())
        assertEquals("everyone once before anyone twice", listOf("AA:01", "AA:02", "AA:03"), called.take(3))
    }

    @Test fun aLonePhoneOrOneThatCannotStartChangesNothing() {
        assertNull(PhoneSearch(his, emptyList()).next("AA:01") { true })
        val s = PhoneSearch(his, listOf(hers))
        assertNull(s.next("AA:01") { false })
        assertTrue(s.last)
        assertEquals(emptySet<String>(), s.missed)
    }

    @Test fun missedNamesTheSilentPhonesButNotTheOneBeingCalled() {
        val s = PhoneSearch(his, listOf(hers))
        s.next("AA:01") { true }
        assertEquals(setOf("AA:01"), s.missed)
        s.next("AA:02") { true }
        assertEquals(setOf("AA:02"), s.missed)
    }

    @Test fun takeoversAreBounded() {
        val s = PhoneSearch(his, listOf(hers))
        repeat(PhoneSearch.MAX_TAKEOVERS) { assertTrue(s.takeOver("AA:02")) }
        assertFalse(s.takeOver("AA:02"))
    }

    @Test fun aSlowPhoneGetsALongerTurnWithinBounds() {
        assertEquals(7_000L, PhoneSearch.turnMillis(Engine.CARPLAY, null))
        assertEquals(7_000L, PhoneSearch.turnMillis(Engine.CARPLAY, 2_000))
        assertEquals(9_000L, PhoneSearch.turnMillis(Engine.CARPLAY, 6_000))
        assertEquals(12_000L, PhoneSearch.turnMillis(Engine.CARPLAY, 30_000))
        assertEquals(10_000L, PhoneSearch.turnMillis(Engine.ANDROID_AUTO, null))
    }

    @Test fun aCardSurvivesTheTripToTheAndroidAutoProcess() {
        val card = PhoneCard("AA:01", "Sara\u2019s\tiPhone", PhoneKind.IPHONE, active = true, cableOnly = true)
        assertEquals(card, PhoneCard.decode(card.encode()))
        assertNull(PhoneCard.decode("nonsense"))
    }
}
