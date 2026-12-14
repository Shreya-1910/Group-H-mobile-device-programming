package com.mdpgroup08.scpd.data.repository

import com.mdpgroup08.scpd.data.model.PointsEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class PointsLedgerCalculatorTest {

    // Test 1: Credit and reversal balance
    @Test
    fun `credits and reversals produce the correct total`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    id = "credit-1",
                    eventId = "event-1",
                    points = 10,
                    status = "CREDITED"
                ),
                PointsEntry(
                    id = "reverse-1",
                    eventId = "event-1",
                    points = 10,
                    status = "REVERSED"
                )
            )
        )

        assertEquals(0, snapshot.totalPoints)
    }

    // Test 2: Category totals
    @Test
    fun `category totals include credits and subtract reversals`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "a",
                    category = "Service",
                    points = 8,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "b",
                    category = "Service",
                    points = 3,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "a",
                    category = "Service",
                    points = 8,
                    status = "REVERSED"
                ),
                PointsEntry(
                    eventId = "c",
                    category = "Leadership",
                    points = 5,
                    status = "CREDITED"
                )
            )
        )

        assertEquals(
            mapOf("Service" to 3, "Leadership" to 5),
            snapshot.categoryTotals
        )
    }

    // Test 3: Non-final transaction statuses
    @Test
    fun `pending and unknown statuses do not affect balance`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "pending",
                    points = 20,
                    status = "PENDING"
                ),
                PointsEntry(
                    eventId = "unknown",
                    points = 99,
                    status = "CANCELLED"
                )
            )
        )

        assertEquals(0, snapshot.totalPoints)
        assertTrue(snapshot.categoryTotals.isEmpty())
        assertTrue(snapshot.processedEventIds.isEmpty())
    }

    // Test 4: Processed event identification
    @Test
    fun `processed event ids include credits and reversals only`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "credited-event",
                    points = 5,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "reversed-event",
                    points = 4,
                    status = "REVERSED"
                ),
                PointsEntry(
                    eventId = "pending-event",
                    points = 3,
                    status = "PENDING"
                )
            )
        )

        assertEquals(
            setOf("credited-event", "reversed-event"),
            snapshot.processedEventIds
        )
    }

    // Test 5: Empty transaction history
    @Test
    fun `empty ledger returns zero balance`() {
        val snapshot = PointsLedgerCalculator.calculate(
            emptyList()
        )

        assertEquals(0, snapshot.totalPoints)
        assertTrue(snapshot.entries.isEmpty())
        assertTrue(snapshot.categoryTotals.isEmpty())
        assertTrue(snapshot.processedEventIds.isEmpty())
        assertFalse(snapshot.hasMore)
    }

    // Test 6: Single credited transaction
    @Test
    fun `single credit increases balance correctly`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    id = "credit-1",
                    eventId = "event-1",
                    category = "Academic",
                    points = 5,
                    status = "CREDITED"
                )
            )
        )

        assertEquals(5, snapshot.totalPoints)
        assertEquals(
            mapOf("Academic" to 5),
            snapshot.categoryTotals
        )
        assertEquals(
            setOf("event-1"),
            snapshot.processedEventIds
        )
    }

    // Test 7: Multiple credited transactions
    @Test
    fun `multiple credits accumulate correctly`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "event-1",
                    points = 5,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-2",
                    points = 8,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-3",
                    points = 10,
                    status = "CREDITED"
                )
            )
        )

        assertEquals(23, snapshot.totalPoints)
        assertEquals(3, snapshot.processedEventIds.size)
    }

    // Test 8: Partial reversal of total balance
    @Test
    fun `reversing one credit preserves other earned points`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "event-1",
                    points = 10,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-2",
                    points = 5,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-1",
                    points = 10,
                    status = "REVERSED"
                )
            )
        )

        assertEquals(5, snapshot.totalPoints)
    }

    // Test 9: Complete reversal
    @Test
    fun `reversing all credits returns balance to zero`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "event-1",
                    category = "Academic",
                    points = 5,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-2",
                    category = "Service",
                    points = 8,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-1",
                    category = "Academic",
                    points = 5,
                    status = "REVERSED"
                ),
                PointsEntry(
                    eventId = "event-2",
                    category = "Service",
                    points = 8,
                    status = "REVERSED"
                )
            )
        )

        assertEquals(0, snapshot.totalPoints)
        assertEquals(4, snapshot.entries.size)
        assertEquals(2, snapshot.processedEventIds.size)
    }

    // Test 10: Fully reversed category
    @Test
    fun `fully reversed category is removed from category totals`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "event-1",
                    category = "Academic",
                    points = 10,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-1",
                    category = "Academic",
                    points = 10,
                    status = "REVERSED"
                ),
                PointsEntry(
                    eventId = "event-2",
                    category = "Leadership",
                    points = 5,
                    status = "CREDITED"
                )
            )
        )

        assertEquals(5, snapshot.totalPoints)

        assertEquals(
            mapOf("Leadership" to 5),
            snapshot.categoryTotals
        )

        assertFalse(
            snapshot.categoryTotals.containsKey("Academic")
        )
    }

    // Test 11: Appeal-granted credit
    @Test
    fun `appeal credit restores previously reversed points`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    id = "credit-1",
                    eventId = "event-1",
                    category = "Service",
                    points = 8,
                    status = "CREDITED",
                    source = "ATTENDANCE"
                ),
                PointsEntry(
                    id = "reversal-1",
                    eventId = "event-1",
                    category = "Service",
                    points = 8,
                    status = "REVERSED",
                    source = "REVERSAL"
                ),
                PointsEntry(
                    id = "appeal-1",
                    eventId = "event-1",
                    category = "Service",
                    points = 8,
                    status = "CREDITED",
                    source = "APPEAL"
                )
            )
        )

        assertEquals(8, snapshot.totalPoints)

        assertEquals(
            mapOf("Service" to 8),
            snapshot.categoryTotals
        )

        assertEquals(3, snapshot.entries.size)
    }

    // Test 12: Unique processed event identifiers
    @Test
    fun `multiple transactions for one event produce one processed id`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    id = "credit-1",
                    eventId = "event-1",
                    points = 5,
                    status = "CREDITED"
                ),
                PointsEntry(
                    id = "reversal-1",
                    eventId = "event-1",
                    points = 5,
                    status = "REVERSED"
                ),
                PointsEntry(
                    id = "appeal-1",
                    eventId = "event-1",
                    points = 5,
                    status = "CREDITED"
                )
            )
        )

        assertEquals(
            setOf("event-1"),
            snapshot.processedEventIds
        )

        assertEquals(5, snapshot.totalPoints)
    }

    // Test 13: Transaction ordering independence
    @Test
    fun `transaction order does not change calculated balance`() {
        val entries = listOf(
            PointsEntry(
                eventId = "event-1",
                category = "Academic",
                points = 10,
                status = "CREDITED"
            ),
            PointsEntry(
                eventId = "event-2",
                category = "Service",
                points = 5,
                status = "CREDITED"
            ),
            PointsEntry(
                eventId = "event-1",
                category = "Academic",
                points = 10,
                status = "REVERSED"
            )
        )

        val original = PointsLedgerCalculator.calculate(
            entries
        )

        val reordered = PointsLedgerCalculator.calculate(
            entries.reversed()
        )

        assertEquals(
            original.totalPoints,
            reordered.totalPoints
        )

        assertEquals(
            original.categoryTotals,
            reordered.categoryTotals
        )

        assertEquals(
            original.processedEventIds,
            reordered.processedEventIds
        )
    }

    // Test 14: Mixed transaction statuses
    @Test
    fun `only credited and reversed transactions affect balance`() {
        val snapshot = PointsLedgerCalculator.calculate(
            listOf(
                PointsEntry(
                    eventId = "event-1",
                    category = "Academic",
                    points = 10,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-2",
                    category = "Service",
                    points = 8,
                    status = "CREDITED"
                ),
                PointsEntry(
                    eventId = "event-1",
                    category = "Academic",
                    points = 10,
                    status = "REVERSED"
                ),
                PointsEntry(
                    eventId = "event-3",
                    category = "Leadership",
                    points = 5,
                    status = "PENDING"
                ),
                PointsEntry(
                    eventId = "event-4",
                    category = "Leadership",
                    points = 7,
                    status = "CANCELLED"
                )
            )
        )

        assertEquals(8, snapshot.totalPoints)

        assertEquals(
            mapOf("Service" to 8),
            snapshot.categoryTotals
        )

        assertEquals(
            setOf("event-1", "event-2"),
            snapshot.processedEventIds
        )
    }

    // Test 15: Pagination boundary
    @Test
    fun `exactly twenty entries do not require another page`() {
        val entries = (1..20).map { index ->
            PointsEntry(
                id = "credit-$index",
                eventId = "event-$index",
                category = "Academic",
                points = 5,
                status = "CREDITED"
            )
        }

        val snapshot = PointsLedgerCalculator.calculate(
            entries
        )

        assertEquals(20, snapshot.entries.size)
        assertEquals(100, snapshot.totalPoints)
        assertFalse(snapshot.hasMore)
    }
}