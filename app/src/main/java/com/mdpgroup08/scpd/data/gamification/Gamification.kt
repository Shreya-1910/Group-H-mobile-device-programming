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

    val badgeGuide = listOf(
        Badge("First step", "Earn credit from your first verified event."),
        Badge("Regular attendee", "Earn credit from five verified events."),
        Badge("50-point milestone", "Reach 50 credited points."),
        Badge("Well-rounded", "Earn points in at least three categories.")
    )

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
            if (creditedEntries >= 1) add(badgeGuide[0])
            if (creditedEntries >= 5) add(badgeGuide[1])
            if (points >= 50) add(badgeGuide[2])
            if (categoryTotals.size >= 3) add(badgeGuide[3])
        }

        return GamificationResult(
            level = current,
            progressToNext = progress,
            pointsToNext = next?.minimumPoints?.minus(points)?.coerceAtLeast(0) ?: 0,
            badges = badges
        )
    }
}
