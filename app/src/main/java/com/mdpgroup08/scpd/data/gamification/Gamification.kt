package com.mdpgroup08.scpd.data.gamification

/** Centralised, deterministic gamification rules for credited points. */
data class GamificationResult(
    val level: Level,
    val progressToNext: Float,
    val pointsToNext: Int,
    val badges: List<Badge>
)

enum class Level(val title: String, val minimumPoints: Int) {
    STARTER("Starter", 0),
    CONTRIBUTOR("Contributor", 25),
    ACHIEVER("Achiever", 50),
    LEADER("Leader", 100),
    CHAMPION("Champion", 200)
}

data class Badge(val name: String, val description: String)

object Gamification {
    private val levels = Level.entries.sortedBy { it.minimumPoints }

    fun nextLevelTitle(level: Level): String =
        levels.firstOrNull { it.minimumPoints > level.minimumPoints }?.title ?: level.title

    fun calculate(totalPoints: Int, creditedEntries: Int, categoryTotals: Map<String, Int>): GamificationResult {
        val points = totalPoints.coerceAtLeast(0)
        val current = levels.lastOrNull { points >= it.minimumPoints } ?: Level.STARTER
        val next = levels.firstOrNull { it.minimumPoints > points }
        val progress = if (next == null) 1f else
            ((points - current.minimumPoints).toFloat() /
                (next.minimumPoints - current.minimumPoints)).coerceIn(0f, 1f)

        val badges = buildList {
            if (creditedEntries >= 1) add(Badge("First step", "Earned your first credited event."))
            if (creditedEntries >= 5) add(Badge("Regular attendee", "Earned credit from 5 events."))
            if (points >= 50) add(Badge("50-point milestone", "Reached 50 credited points."))
            if (categoryTotals.size >= 3) add(Badge("Well-rounded", "Earned points in 3 categories."))
        }

        return GamificationResult(
            level = current,
            progressToNext = progress,
            pointsToNext = next?.minimumPoints?.minus(points)?.coerceAtLeast(0) ?: 0,
            badges = badges
        )
    }
}
