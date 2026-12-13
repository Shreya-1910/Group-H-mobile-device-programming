package com.mdpgroup08.scpd.data.repository

import com.mdpgroup08.scpd.data.model.PointsEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointsLedgerCalculatorTest {
    @Test
    fun `credits and reversals produce the correct total`() {
        val snapshot = PointsLedgerCalculator.calculate(listOf(
            PointsEntry(id = "credit-1", eventId = "event-1", points = 10, status = "CREDITED"),
            PointsEntry(id = "reverse-1", eventId = "event-1", points = 10, status = "REVERSED")
        ))

        assertEquals(0, snapshot.totalPoints)
    }

    @Test
    fun `category totals include credits and subtract reversals`() {
        val snapshot = PointsLedgerCalculator.calculate(listOf(
            PointsEntry(eventId = "a", category = "Service", points = 8, status = "CREDITED"),
            PointsEntry(eventId = "b", category = "Service", points = 3, status = "CREDITED"),
            PointsEntry(eventId = "a", category = "Service", points = 8, status = "REVERSED"),
            PointsEntry(eventId = "c", category = "Leadership", points = 5, status = "CREDITED")
        ))

        assertEquals(mapOf("Service" to 3, "Leadership" to 5), snapshot.categoryTotals)
    }

    @Test
    fun `pending and unknown statuses do not affect balance`() {
        val snapshot = PointsLedgerCalculator.calculate(listOf(
            PointsEntry(eventId = "pending", points = 20, status = "PENDING"),
            PointsEntry(eventId = "unknown", points = 99, status = "CANCELLED")
        ))

        assertEquals(0, snapshot.totalPoints)
        assertTrue(snapshot.categoryTotals.isEmpty())
        assertTrue(snapshot.processedEventIds.isEmpty())
    }

    @Test
    fun `processed event ids prevent duplicate processing`() {
        val snapshot = PointsLedgerCalculator.calculate(listOf(
            PointsEntry(eventId = "credited-event", points = 5, status = "CREDITED"),
            PointsEntry(eventId = "reversed-event", points = 4, status = "REVERSED"),
            PointsEntry(eventId = "pending-event", points = 3, status = "PENDING")
        ))

        assertEquals(setOf("credited-event", "reversed-event"), snapshot.processedEventIds)
    }
}
