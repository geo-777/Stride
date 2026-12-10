package com.stride.rpg.model

data class UserProfile(val id: String, val username: String, val xp: Int, val level: Int)
data class CharacterProfile(
    val type: String?,
    val level: Int,
    val xp: Int,
    val equipment: Map<String, String> = emptyMap(),
    val moves: Map<Int, String> = emptyMap(),
)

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
)
data class FriendProfile(val id: String, val username: String, val level: Int)
data class FriendDirectory(val friends: List<FriendProfile>, val pendingReceived: List<FriendProfile>)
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
)
data class FriendProfile(val id: String, val username: String, val level: Int)
data class FriendDirectory(val friends: List<FriendProfile>, val pendingReceived: List<FriendProfile>)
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
)

fun itemDisplayName(code: String): String = when (code) {
    "trail-snack" -> "Berry bun"
    "iron-guard" -> "Fern guard"
    "quick-strike" -> "Pounce"
    else -> code.replace('-', ' ').replaceFirstChar { it.uppercase() }
}

fun CharacterProfile.displayName(): String = when (type) {
    "fox" -> "Moss"
    "bear" -> "Bramble"
    "wolf" -> "Pip"
    else -> "Trail pal"
}

fun CharacterProfile.xpProgress(): Float {
    val currentFloor = 100 * level * (level + 1)
    val nextFloor = 100 * (level + 1) * (level + 2)
    return ((xp - currentFloor).toFloat() / (nextFloor - currentFloor).coerceAtLeast(1)).coerceIn(0f, 1f)
}
