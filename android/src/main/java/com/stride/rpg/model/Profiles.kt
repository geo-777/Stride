package com.stride.rpg.model

data class UserProfile(val id: String, val username: String, val xp: Int, val level: Int, val shareNearby: Boolean = false)
data class CharacterProfile(
    val type: String?,
    val level: Int,
    val xp: Int,
    val equipment: Map<String, String> = emptyMap(),
    val moves: Map<Int, String> = emptyMap(),
)
data class StarterType(val id: String, val characterClass: String)

data class InventoryEntry(val item: String, val quantity: Int, val level: Int, val type: String)
data class NearbySpawn(
    val id: String,
    val item: String,
    val latitude: Double,
    val longitude: Double,
    val minUserLevel: Int,
    val requiredDistanceM: Int,
    val remaining: Int,
    val locked: Boolean,
    val claimRadiusM: Int = 200,
    val rarity: String = "common",
    val personal: Boolean = false,
    val itemType: String = "",
    val available: Boolean? = null,
    val unavailableReason: String? = null,
    val distanceM: Double? = null,
    val preview: Boolean = false,
)
data class NearbyFinds(
    val items: List<NearbySpawn>,
    val nextMilestoneDistanceM: Int?,
    val remainingDistanceM: Int?,
)
data class FriendProfile(val id: String, val username: String, val level: Int)
data class NearbyPlayer(val id: String, val username: String, val level: Int, val latitude: Double, val longitude: Double, val distanceM: Int)
data class FriendDirectory(val friends: List<FriendProfile>, val pendingReceived: List<FriendProfile>, val pendingSent: List<FriendProfile> = emptyList())
data class LeaderboardRow(val id: String, val username: String, val level: Int, val rank: Int, val score: Int)
data class BattleState(
    val id: String,
    val playerOneId: String,
    val playerTwoId: String,
    val status: String,
    val turn: Int,
    val hp: Map<String, Int>,
    val energy: Map<String, Int>,
    val winnerId: String?,
    val snapshots: Map<String, BattleSnapshot> = emptyMap(),
    val turnDeadline: String? = null,
    val playerUsernames: Map<String, String> = emptyMap(),
    val endReason: String? = null,
)
data class BattleSnapshot(val maxHp: Int, val attack: Int, val defense: Int, val loadout: List<String>, val characterType: String? = null)
data class ActivitySummary(
    val id: String,
    val mode: String,
    val status: String,
    val verifiedDistanceM: Int,
    val durationSeconds: Int,
    val xpAwarded: Int,
    val startedAt: String,
    val nextSequence: Int,
)
data class ActivityPage(val items: List<ActivitySummary>, val nextCursor: String?)
data class WeeklyActivityStats(
    val activities: Int = 0,
    val verifiedDistanceM: Int = 0,
    val durationSeconds: Int = 0,
    val xpAwarded: Int = 0,
    val byMode: Map<String, Int> = emptyMap(),
)
data class BattlePage(val items: List<BattleState>, val nextCursor: String?)

fun itemDisplayName(code: String): String = when (code) {
    "trail-snack" -> "Berry bun"
    "iron-guard" -> "Fern guard"
    "quick-strike" -> "Pounce"
    else -> code.replace('-', ' ').replaceFirstChar { it.uppercase() }
}

fun starterDisplayName(type: String?): String = when (type) {
    "fox" -> "Moss"
    "bear" -> "Bramble"
    "wolf" -> "Pip"
    else -> "Trail pal"
}

fun CharacterProfile.displayName(): String = starterDisplayName(type)

fun CharacterProfile.xpProgress(): Float {
    val currentFloor = 100 * level * (level + 1)
    val nextFloor = 100 * (level + 1) * (level + 2)
    return ((xp - currentFloor).toFloat() / (nextFloor - currentFloor).coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class PublicProfile(val id: String, val username: String, val level: Int, val xp: Int, val characterType: String, val characterLevel: Int)
