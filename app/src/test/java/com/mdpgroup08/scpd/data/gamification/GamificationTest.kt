package com.mdpgroup08.scpd.data.gamification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class GamificationTest {

    // Test 1: Achievement level thresholds
    @Test
    fun `level follows credited point thresholds`() {
        assertEquals(
            Level.STARTER,
            Gamification.calculate(0, 0, emptyMap()).level
        )

        assertEquals(
            Level.CONTRIBUTOR,
            Gamification.calculate(25, 1, emptyMap()).level
        )

        assertEquals(
            Level.ACHIEVER,
            Gamification.calculate(50, 2, emptyMap()).level
        )

        assertEquals(
            Level.LEADER,
            Gamification.calculate(100, 5, emptyMap()).level
        )

        assertEquals(
            Level.CHAMPION,
            Gamification.calculate(200, 10, emptyMap()).level
        )
    }

    // Test 2: Progress towards the next level
    @Test
    fun `progress reports points remaining to next level`() {
        val result = Gamification.calculate(
            40, 2, emptyMap()
        )

        assertEquals(Level.CONTRIBUTOR, result.level)
        assertEquals(10, result.pointsToNext)
        assertEquals(0.6f, result.progressToNext, 0.001f)
    }

    // Test 3: Badge unlocking
    @Test
    fun `badges unlock from milestones and categories`() {
        val result = Gamification.calculate(
            totalPoints = 50,
            creditedEntries = 5,
            categoryTotals = mapOf(
                "Leadership" to 20,
                "Service" to 15,
                "Academic" to 15
            )
        )

        val names = result.badges.map { it.name }

        assertTrue("First step" in names)
        assertTrue("Regular attendee" in names)
        assertTrue("50-point milestone" in names)
        assertTrue("Well-rounded" in names)
    }

    // Test 4: Recalculation following a points reversal
    @Test
    fun `reversal recalculates level and removes no longer eligible badges`() {
        val before = Gamification.calculate(
            50, 5, mapOf("Academic" to 50)
        )

        val after = Gamification.calculate(
            20, 2, mapOf("Academic" to 20)
        )

        assertEquals(Level.ACHIEVER, before.level)
        assertEquals(Level.STARTER, after.level)

        assertTrue(
            before.badges.any {
                it.name == "50-point milestone"
            }
        )

        assertFalse(
            after.badges.any {
                it.name == "50-point milestone"
            }
        )

        assertTrue(
            before.badges.any {
                it.name == "Regular attendee"
            }
        )

        assertFalse(
            after.badges.any {
                it.name == "Regular attendee"
            }
        )

        assertTrue(
            after.badges.any {
                it.name == "First step"
            }
        )
    }

    // Test 5: Boundary values below level thresholds
    @Test
    fun `levels do not unlock before required thresholds`() {
        assertEquals(
            Level.STARTER,
            Gamification.calculate(24, 1, emptyMap()).level
        )

        assertEquals(
            Level.CONTRIBUTOR,
            Gamification.calculate(49, 2, emptyMap()).level
        )

        assertEquals(
            Level.ACHIEVER,
            Gamification.calculate(99, 4, emptyMap()).level
        )

        assertEquals(
            Level.LEADER,
            Gamification.calculate(199, 9, emptyMap()).level
        )
    }

    // Test 6: Initial state for a new student
    @Test
    fun `new student has no badges and zero progress`() {
        val result = Gamification.calculate(
            totalPoints = 0,
            creditedEntries = 0,
            categoryTotals = emptyMap()
        )

        assertEquals(Level.STARTER, result.level)
        assertEquals(25, result.pointsToNext)
        assertEquals(0f, result.progressToNext, 0.001f)
        assertTrue(result.badges.isEmpty())
    }

    // Test 7: Maximum achievement level
    @Test
    fun `points beyond champion threshold retain maximum level`() {
        val result = Gamification.calculate(
            totalPoints = 250,
            creditedEntries = 25,
            categoryTotals = mapOf("Academic" to 250)
        )

        assertEquals(Level.CHAMPION, result.level)
        assertEquals(0, result.pointsToNext)
        assertEquals(1f, result.progressToNext, 0.001f)
    }

    // Test 8: Prevent premature badge unlocking
    @Test
    fun `badges remain locked below required milestones`() {
        val result = Gamification.calculate(
            totalPoints = 49,
            creditedEntries = 4,
            categoryTotals = mapOf(
                "Academic" to 25,
                "Service" to 24
            )
        )

        val names = result.badges.map { it.name }

        assertTrue("First step" in names)
        assertFalse("Regular attendee" in names)
        assertFalse("50-point milestone" in names)
        assertFalse("Well-rounded" in names)
    }
}

