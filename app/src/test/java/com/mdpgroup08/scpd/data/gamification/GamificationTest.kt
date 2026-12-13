package com.mdpgroup08.scpd.data.gamification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GamificationTest {

    @Test
    fun `level follows credited point thresholds`() {
        assertEquals(Level.STARTER, Gamification.calculate(0, 0, emptyMap()).level)
        assertEquals(Level.CONTRIBUTOR, Gamification.calculate(25, 1, emptyMap()).level)
        assertEquals(Level.ACHIEVER, Gamification.calculate(50, 2, emptyMap()).level)
        assertEquals(Level.LEADER, Gamification.calculate(100, 5, emptyMap()).level)
        assertEquals(Level.CHAMPION, Gamification.calculate(200, 10, emptyMap()).level)
    }

    @Test
    fun `progress reports points remaining to next level`() {
        val result = Gamification.calculate(40, 2, emptyMap())

        assertEquals(Level.CONTRIBUTOR, result.level)
        assertEquals(10, result.pointsToNext)
        assertEquals(0.6f, result.progressToNext, 0.001f)
    }

    @Test
    fun `badges unlock from milestones and categories`() {
        val result = Gamification.calculate(
            totalPoints = 50,
            creditedEntries = 5,
            categoryTotals = mapOf("Leadership" to 20, "Service" to 15, "Academic" to 15)
        )

        val names = result.badges.map { it.name }
        assertTrue("First step" in names)
        assertTrue("Regular attendee" in names)
        assertTrue("50-point milestone" in names)
        assertTrue("Well-rounded" in names)
    }

    @Test
    fun `reversal recalculates level and removes no longer eligible badges`() {
        val before = Gamification.calculate(50, 5, mapOf("Academic" to 50))
        val after = Gamification.calculate(20, 2, mapOf("Academic" to 20))

        assertEquals(Level.ACHIEVER, before.level)
        assertEquals(Level.STARTER, after.level)
        assertTrue(before.badges.any { it.name == "50-point milestone" })
        assertTrue(after.badges.none { it.name == "50-point milestone" })
    }
}
