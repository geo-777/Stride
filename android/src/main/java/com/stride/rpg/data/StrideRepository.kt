package com.stride.rpg.data

import com.stride.rpg.BuildConfig
import com.stride.rpg.model.PublicProfile
import com.stride.rpg.model.CharacterProfile
import com.stride.rpg.model.InventoryEntry
import com.stride.rpg.model.NearbySpawn
import com.stride.rpg.model.NearbyFinds
import com.stride.rpg.model.BattleState
import com.stride.rpg.model.BattleSnapshot
import com.stride.rpg.model.FriendDirectory
import com.stride.rpg.model.FriendProfile
import com.stride.rpg.model.NearbyPlayer
import com.stride.rpg.model.LeaderboardRow
import com.stride.rpg.model.UserProfile
import com.stride.rpg.model.StarterType
import com.stride.rpg.model.ActivityPage
import com.stride.rpg.model.ActivitySummary
import com.stride.rpg.model.WeeklyActivityStats
import com.stride.rpg.model.BattlePage
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class Session(val token: String)
data class ActivityRecord(
    val id: String,
    val mode: String,
    val status: String,
    val verifiedDistanceM: Int,
    val durationSeconds: Int,
    val xpAwarded: Int,
    val nextSequence: Int,
)
data class ActivitySample(
    val sequence: Int,
    val timestamp: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Double,
    val motion: String? = null,
    val stepsDelta: Int? = null,
    val speedMps: Double? = null,
    val accelRms: Double? = null,
    val gyroRms: Double? = null,
    val excludedReason: String? = null,
)
data class ActivityExclusion(val sequence: Int, val reason: String)
data class ActivitySync(
    val nextSequence: Int,
    val verifiedDistanceM: Int,
    val excludedSamples: List<ActivityExclusion> = emptyList(),
)
data class ActivityFinish(val activity: ActivityRecord, val xpAwarded: Int, val user: UserProfile)

interface StrideRepository {
    suspend fun publicProfile(token: String, userId: String): PublicProfile
    suspend fun restoreToken(): String?
    suspend fun saveToken(token: String)
    suspend fun clearToken()
    suspend fun authenticate(username: String, password: String, register: Boolean): Session
    suspend fun currentUser(token: String): UserProfile
    suspend fun setNearbyVisibility(token: String, enabled: Boolean): Boolean
    suspend fun nearbyPlayers(token: String, latitude: Double, longitude: Double): List<NearbyPlayer>
    suspend fun currentCharacter(token: String): CharacterProfile
    suspend fun chooseStarter(token: String, type: String): CharacterProfile
    suspend fun starterTypes(token: String): List<StarterType>
    suspend fun startActivity(token: String, mode: String): ActivityRecord
    suspend fun uploadSamples(token: String, activityId: String, samples: List<ActivitySample>): ActivitySync
    suspend fun activities(token: String, limit: Int = 20, cursor: String? = null): ActivityPage
    suspend fun activityRoute(token: String, activityId: String, afterSequence: Int = -1, limit: Int = 1000): List<ActivitySample>
    suspend fun weeklyActivityStats(token: String): WeeklyActivityStats
    suspend fun pauseActivity(token: String, activityId: String)
    suspend fun resumeActivity(token: String, activityId: String)
    suspend fun finishActivity(token: String, activityId: String): ActivityFinish
    suspend fun inventory(token: String): List<InventoryEntry>
    suspend fun nearbyFinds(token: String, latitude: Double, longitude: Double): NearbyFinds
    suspend fun nearbySpawns(token: String, latitude: Double, longitude: Double): List<NearbySpawn> =
        nearbyFinds(token, latitude, longitude).items
    suspend fun claimSpawn(token: String, spawnId: String, activityId: String)
    suspend fun feed(token: String, item: String, idempotencyKey: String)
    suspend fun upgrade(token: String, item: String, idempotencyKey: String)
    suspend fun equip(token: String, item: String, slot: String)
    suspend fun equipMove(token: String, item: String, slot: Int)
    suspend fun searchUsers(token: String, query: String): List<FriendProfile>
    suspend fun friends(token: String): FriendDirectory
    suspend fun requestFriend(token: String, userId: String)
    suspend fun acceptFriend(token: String, userId: String)
    suspend fun rejectFriend(token: String, userId: String)
    suspend fun leaderboard(token: String, type: String, scope: String = "friends"): List<LeaderboardRow>
    suspend fun createBattle(token: String, opponentId: String): BattleState
    suspend fun acceptBattle(token: String, battleId: String): BattleState
    suspend fun battleAction(token: String, battleId: String, action: String, idempotencyKey: String): BattleState
    suspend fun getBattle(token: String, battleId: String): BattleState
    suspend fun surrenderBattle(token: String, battleId: String): BattleState
    suspend fun battleInbox(token: String, status: String? = null, limit: Int = 20, cursor: String? = null): BattlePage
}

class HttpStrideRepository(
    baseUrl: String,
    private val tokenStore: SecureTokenStore,
) : StrideRepository {
    private val baseUrl = baseUrl.trim().trimEnd('/')

    override suspend fun publicProfile(token: String, userId: String): PublicProfile {
        val json = request("GET", "/users/$userId", token = token)
        return PublicProfile(json.getString("id"), json.getString("username"), json.getInt("level"), json.getInt("xp"), json.getString("character_type"), json.getInt("character_level"))
    }

    override suspend fun restoreToken(): String? = tokenStore.read()
    override suspend fun saveToken(token: String) = tokenStore.write(token)
    override suspend fun clearToken() = tokenStore.clear()

    override suspend fun authenticate(username: String, password: String, register: Boolean): Session {
        val route = if (register) "/auth/register" else "/auth/login"
        val response = request("POST", route, JSONObject().put("username", username).put("password", password))
        return Session(response.getString("token"))
    }

    override suspend fun currentUser(token: String): UserProfile {
        val json = request("GET", "/users/me", token = token)
        return UserProfile(
            id = json.getString("id"),
            username = json.getString("username"),
            xp = json.optInt("xp", 0),
            level = json.optInt("level", 0),
            shareNearby = json.optBoolean("share_nearby"),
        )
    }

    override suspend fun setNearbyVisibility(token: String, enabled: Boolean): Boolean =
        request("POST", "/users/nearby-visibility", JSONObject().put("enabled", enabled), token).optBoolean("share_nearby")

    override suspend fun nearbyPlayers(token: String, latitude: Double, longitude: Double): List<NearbyPlayer> {
        val response = try {
            request("GET", "/players/nearby", token = token)
        } catch (error: ApiException) {
            // Keep discovery working on older servers that require query coordinates.
            if (error.statusCode != 400) throw error
            request("GET", "/players/nearby?latitude=$latitude&longitude=$longitude", token = token)
        }
        val rows = response.optJSONArray("players") ?: JSONArray()
        return buildList { for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            add(NearbyPlayer(row.getString("id"), row.getString("username"), row.optInt("level"), row.getDouble("latitude"), row.getDouble("longitude"), row.optInt("distance_m")))
        } }
    }

    override suspend fun currentCharacter(token: String): CharacterProfile {
        val json = request("GET", "/characters/me", token = token)
        return CharacterProfile(
            type = json.optString("type").takeUnless { it == "" || it == "unselected" },
            level = json.optInt("level", 0),
            xp = json.optInt("xp", 0),
            equipment = json.optJSONObject("equipment").toStringMap(),
            moves = json.optJSONObject("moves").toIntStringMap(),
        )
    }

    override suspend fun chooseStarter(token: String, type: String): CharacterProfile {
        val json = request("POST", "/characters/select", JSONObject().put("type", type), token)
        return CharacterProfile(
            type = json.getString("type"),
            level = json.optInt("level", 0),
            xp = json.optInt("xp", 0),
        )
    }

    override suspend fun starterTypes(token: String): List<StarterType> {
        val rows = request("GET", "/characters/types", token = token).optJSONArray("items") ?: JSONArray()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                add(StarterType(row.getString("id"), row.optString("class")))
            }
        }
    }

    override suspend fun inventory(token: String): List<InventoryEntry> {
        val items = request("GET", "/inventory", token = token).optJSONObject("items") ?: JSONObject()
        return buildList {
            val keys = items.keys()
            while (keys.hasNext()) {
                val item = keys.next()
                val values = items.optJSONObject(item) ?: continue
                add(InventoryEntry(item, values.optInt("quantity", 0), values.optInt("level", 0), values.optString("type")))
            }
        }.sortedBy { it.item }
    }

    override suspend fun nearbyFinds(token: String, latitude: Double, longitude: Double): NearbyFinds {
        val response = request("GET", "/spawns/nearby?latitude=$latitude&longitude=$longitude", token = token)
        val rows = response.optJSONArray("items") ?: JSONArray()
        val claimRadiusM = response.optInt("claim_radius_m", 200)
        val items = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                add(NearbySpawn(
                    id = row.getString("id"), item = row.getString("item"),
                    latitude = row.optDouble("latitude"), longitude = row.optDouble("longitude"),
                    minUserLevel = row.optInt("min_user_level"), requiredDistanceM = row.optInt("required_distance_m"),
                    remaining = row.optInt("remaining"), locked = row.optBoolean("locked"),
                    claimRadiusM = claimRadiusM,
                    rarity = row.optString("rarity", "common"),
                    personal = row.optBoolean("personal"),
                    itemType = row.optString("item_type"),
                    available = row.optBoolean("available").takeUnless { row.isNull("available") },
                    unavailableReason = row.optString("unavailable_reason").takeUnless { it.isBlank() || it == "null" },
                    distanceM = row.optDouble("distance_m").takeIf { it.isFinite() && it >= 0 },
                    preview = row.optBoolean("preview"),
                ))
            }
        }
        return NearbyFinds(
            items = items,
            nextMilestoneDistanceM = response.optInt("next_milestone_distance_m", -1).takeIf { it >= 0 },
            remainingDistanceM = response.optInt("distance_remaining_m", -1).takeIf { it >= 0 },
        )
    }

    override suspend fun claimSpawn(token: String, spawnId: String, activityId: String) {
        request("POST", "/spawns/$spawnId/claim", JSONObject().put("activity_id", activityId), token)
    }

    override suspend fun feed(token: String, item: String, idempotencyKey: String) {
        request("POST", "/characters/feed", JSONObject().put("item", item), token, mapOf("Idempotency-Key" to idempotencyKey))
    }

    override suspend fun upgrade(token: String, item: String, idempotencyKey: String) {
        request("POST", "/inventory/$item/upgrade", JSONObject(), token, mapOf("Idempotency-Key" to idempotencyKey))
    }

    override suspend fun equip(token: String, item: String, slot: String) {
        request("POST", "/characters/equip", JSONObject().put("item", item).put("slot", slot), token)
    }

    override suspend fun equipMove(token: String, item: String, slot: Int) {
        request("POST", "/characters/moves", JSONObject().put("item", item).put("slot", slot), token)
    }

    override suspend fun searchUsers(token: String, query: String): List<FriendProfile> {
        val encoded = java.net.URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val rows = request("GET", "/users/search?q=$encoded", token = token).optJSONArray("users") ?: JSONArray()
        return buildList { for (index in 0 until rows.length()) add(rows.getJSONObject(index).toFriend()) }
    }

    override suspend fun friends(token: String): FriendDirectory {
        val json = request("GET", "/friends", token = token)
        return FriendDirectory(
            friends = json.optJSONArray("friends").toFriendList(),
            pendingReceived = json.optJSONArray("pending_received").toFriendList(),
            pendingSent = json.optJSONArray("pending_sent").toFriendList(),
        )
    }

    override suspend fun requestFriend(token: String, userId: String) {
        request("POST", "/friends/request", JSONObject().put("receiver_id", userId), token)
    }

    override suspend fun acceptFriend(token: String, userId: String) {
        request("POST", "/friends/$userId/accept", JSONObject(), token)
    }

    override suspend fun rejectFriend(token: String, userId: String) {
        request("POST", "/friends/$userId/reject", JSONObject(), token)
    }

    override suspend fun leaderboard(token: String, type: String, scope: String): List<LeaderboardRow> {
        val rows = request("GET", "/leaderboards?type=$type&scope=$scope", token = token).optJSONArray("entries") ?: JSONArray()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                add(LeaderboardRow(row.getString("id"), row.getString("username"), row.optInt("level"), row.optInt("rank"), row.optInt("score")))
            }
        }
    }

    override suspend fun createBattle(token: String, opponentId: String): BattleState =
        request("POST", "/battles", JSONObject().put("opponent_id", opponentId), token).toBattle()

    override suspend fun acceptBattle(token: String, battleId: String): BattleState =
        request("POST", "/battles/$battleId/accept", JSONObject(), token).toBattle()

    override suspend fun battleAction(token: String, battleId: String, action: String, idempotencyKey: String): BattleState =
        request("POST", "/battles/$battleId/actions", JSONObject().put("action", action), token, mapOf("Idempotency-Key" to idempotencyKey)).toBattle()

    override suspend fun getBattle(token: String, battleId: String): BattleState =
        request("GET", "/battles/$battleId", token = token).toBattle()

    override suspend fun surrenderBattle(token: String, battleId: String): BattleState =
        request("POST", "/battles/$battleId/surrender", JSONObject(), token).toBattle()

    override suspend fun battleInbox(token: String, status: String?, limit: Int, cursor: String?): BattlePage {
        val query = buildList {
            status?.let { add("status=${java.net.URLEncoder.encode(it, StandardCharsets.UTF_8.name())}") }
            add("limit=${limit.coerceIn(1, 100)}")
            cursor?.let { add("cursor=${java.net.URLEncoder.encode(it, StandardCharsets.UTF_8.name())}") }
        }.joinToString("&")
        val json = request("GET", "/battles?$query", token = token)
        val rows = json.optJSONArray("items") ?: JSONArray()
        val items = buildList { for (index in 0 until rows.length()) add(rows.getJSONObject(index).toBattle()) }
        return BattlePage(items, json.optString("next_cursor").takeUnless { it.isBlank() || it == "null" })
    }

    override suspend fun startActivity(token: String, mode: String): ActivityRecord {
        val json = request("POST", "/activities/start", JSONObject().put("mode", mode), token)
        return json.toActivityRecord()
    }

    override suspend fun uploadSamples(token: String, activityId: String, samples: List<ActivitySample>): ActivitySync {
        val payload = JSONObject().put("samples", JSONArray().apply {
            samples.forEach { sample ->
                put(JSONObject()
                    .put("sequence", sample.sequence)
                    .put("timestamp", sample.timestamp)
                    .put("latitude", sample.latitude)
                    .put("longitude", sample.longitude)
                    .put("accuracy_m", sample.accuracyM)
                    .putNullable("motion", sample.motion)
                    .putNullable("steps_delta", sample.stepsDelta)
                    .putNullable("speed_mps", sample.speedMps)
                    .putNullable("accel_rms", sample.accelRms)
                    .putNullable("gyro_rms", sample.gyroRms))
            }
        })
        val json = request("POST", "/activities/$activityId/samples", payload, token)
        val exclusions = json.optJSONArray("excluded_samples") ?: JSONArray()
        val excluded = buildList {
            for (index in 0 until exclusions.length()) {
                val row = exclusions.getJSONObject(index)
                add(ActivityExclusion(row.optInt("sequence"), row.optString("reason", "excluded")))
            }
        }
        return ActivitySync(json.getInt("next_sequence"), json.getInt("verified_distance_m"), excluded)
    }

    override suspend fun activities(token: String, limit: Int, cursor: String?): ActivityPage {
        val query = buildList {
            add("limit=${limit.coerceIn(1, 100)}")
            cursor?.let { add("cursor=${java.net.URLEncoder.encode(it, StandardCharsets.UTF_8.name())}") }
        }.joinToString("&")
        val json = request("GET", "/activities?$query", token = token)
        val rows = json.optJSONArray("items") ?: JSONArray()
        val items = buildList { for (index in 0 until rows.length()) add(rows.getJSONObject(index).toActivitySummary()) }
        return ActivityPage(items, json.optString("next_cursor").takeUnless { it.isBlank() || it == "null" })
    }

    override suspend fun activityRoute(token: String, activityId: String, afterSequence: Int, limit: Int): List<ActivitySample> {
        val pageSize = limit.coerceIn(1, 1000)
        var cursor = afterSequence
        val allPoints = mutableListOf<ActivitySample>()
        while (allPoints.size < MAX_ACTIVITY_ROUTE_POINTS) {
            val json = request("GET", "/activities/$activityId/route?after_sequence=$cursor&limit=$pageSize", token = token)
            val rows = json.optJSONArray("points") ?: JSONArray()
            val page = buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    add(ActivitySample(
                        sequence = row.optInt("sequence"), timestamp = row.optString("timestamp"),
                        latitude = row.optDouble("latitude"), longitude = row.optDouble("longitude"), accuracyM = row.optDouble("accuracy_m"),
                        motion = row.optString("motion").takeUnless { it.isBlank() || it == "null" },
                        stepsDelta = row.takeIf { it.has("steps_delta") && !it.isNull("steps_delta") }?.optInt("steps_delta"),
                        speedMps = row.takeIf { it.has("speed_mps") && !it.isNull("speed_mps") }?.optDouble("speed_mps"),
                        accelRms = row.takeIf { it.has("accel_rms") && !it.isNull("accel_rms") }?.optDouble("accel_rms"),
                        gyroRms = row.takeIf { it.has("gyro_rms") && !it.isNull("gyro_rms") }?.optDouble("gyro_rms"),
                        excludedReason = row.optString("excluded_reason").takeUnless { it.isBlank() || it == "null" },
                    ))
                }
            }
            if (page.isEmpty()) break
            allPoints += page
            val nextCursor = json.optInt("next_after_sequence", page.last().sequence)
            if (nextCursor <= cursor || page.size < pageSize) break
            cursor = nextCursor
        }
        return allPoints
    }

    override suspend fun weeklyActivityStats(token: String): WeeklyActivityStats {
        val json = request("GET", "/activities/stats/weekly", token = token)
        val byModeJson = json.optJSONObject("by_mode") ?: JSONObject()
        val byMode = buildMap { val keys = byModeJson.keys(); while (keys.hasNext()) { val key = keys.next(); put(key, byModeJson.optInt(key)) } }
        return WeeklyActivityStats(
            activities = json.optInt("activities"), verifiedDistanceM = json.optInt("verified_distance_m"),
            durationSeconds = json.optInt("duration_seconds"), xpAwarded = json.optInt("xp_awarded"), byMode = byMode,
        )
    }

    override suspend fun pauseActivity(token: String, activityId: String) {
        request("POST", "/activities/$activityId/pause", JSONObject(), token)
    }

    override suspend fun resumeActivity(token: String, activityId: String) {
        request("POST", "/activities/$activityId/resume", JSONObject(), token)
    }

    override suspend fun finishActivity(token: String, activityId: String): ActivityFinish {
        val json = request("POST", "/activities/$activityId/finish", JSONObject(), token)
        val activity = json.getJSONObject("activity").toActivityRecord().copy(xpAwarded = json.optInt("xp_awarded", 0))
        val user = json.getJSONObject("user").let {
            UserProfile(it.getString("id"), it.getString("username"), it.optInt("xp", 0), it.optInt("level", 0), it.optBoolean("share_nearby"))
        }
        return ActivityFinish(activity, json.optInt("xp_awarded", 0), user)
    }

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject = JSONObject(requestText(method, path, body, token, headers))

    private suspend fun requestText(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        if (!allowedApiEndpoint(baseUrl, BuildConfig.DEBUG)) {
            throw ApiException("Configure the Stride API base URL with HTTPS before signing in.", 0)
        }
        val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            body?.let { payload ->
                connection.outputStream.use { output -> output.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.use { input -> BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText() }.orEmpty()
            if (status !in 200..299) {
                // keep the persisted session in step with the server so the next
                // launch cannot silently reuse an expired credential
                if (status == 401 && token != null) tokenStore.clear()
                val response = runCatching { JSONObject(responseText) }.getOrElse { JSONObject() }
                throw ApiException(response.optString("error").ifBlank { "Request failed ($status). Try again." }, status)
            }
            responseText
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.toActivityRecord() = ActivityRecord(
        id = getString("id"),
        mode = getString("mode"),
        status = getString("status"),
        verifiedDistanceM = optInt("verified_distance_m", 0),
        durationSeconds = optInt("duration_seconds", 0),
        xpAwarded = optInt("xp_awarded", 0),
        nextSequence = optInt("next_sequence", 0),
    )

    private fun JSONObject.toActivitySummary() = ActivitySummary(
        id = getString("id"), mode = optString("mode"), status = optString("status"),
        verifiedDistanceM = optInt("verified_distance_m"), durationSeconds = optInt("duration_seconds"),
        xpAwarded = optInt("xp_awarded"), startedAt = optString("started_at"), nextSequence = optInt("next_sequence"),
    )

    private fun JSONObject.putNullable(key: String, value: Any?): JSONObject = apply {
        if (value != null) put(key, value)
    }

    private fun JSONObject?.toStringMap(): Map<String, String> = this?.let { value ->
        buildMap { val keys = value.keys(); while (keys.hasNext()) { val key = keys.next(); put(key, value.optString(key)) } }
    }.orEmpty()

    private fun JSONObject?.toIntStringMap(): Map<Int, String> = this?.let { value ->
        buildMap { val keys = value.keys(); while (keys.hasNext()) { val key = keys.next(); key.toIntOrNull()?.let { put(it, value.optString(key)) } } }
    }.orEmpty()

    private fun JSONObject.toFriend() = FriendProfile(getString("id"), getString("username"), optInt("level"))
    private fun JSONArray?.toFriendList(): List<FriendProfile> = this?.let { rows ->
        buildList { for (index in 0 until rows.length()) add(rows.getJSONObject(index).toFriend()) }
    }.orEmpty()
    private fun JSONObject.toBattle(): BattleState {
        val hp = optJSONObject("hp").toIntMap()
        val energy = optJSONObject("energy").toIntMap()
        val snapshotsJson = optJSONObject("snapshots") ?: JSONObject()
        val snapshots = buildMap {
            val keys = snapshotsJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val snapshot = snapshotsJson.optJSONObject(key) ?: continue
                val loadoutJson = snapshot.optJSONArray("loadout") ?: JSONArray()
                val loadout = buildList { for (index in 0 until loadoutJson.length()) add(loadoutJson.getString(index)) }
                put(key, BattleSnapshot(
                    maxHp = snapshot.optInt("max_hp", 100),
                    attack = snapshot.optInt("attack", 0),
                    defense = snapshot.optInt("defense", 0),
                    loadout = loadout,
                    characterType = snapshot.optString("character_type").takeUnless { it.isBlank() || it == "null" },
                ))
            }
        }
        return BattleState(
            id = getString("id"), playerOneId = getString("player_one_id"), playerTwoId = getString("player_two_id"),
            status = getString("status"), turn = optInt("turn"), hp = hp, energy = energy,
            winnerId = optString("winner_id").takeUnless { it.isBlank() || it == "null" }, snapshots = snapshots,
            turnDeadline = optString("turn_deadline").takeUnless { it.isBlank() || it == "null" },
            playerUsernames = optJSONObject("player_usernames").toStringMap(),
            endReason = optString("end_reason").takeUnless { it.isBlank() || it == "null" },
        )
    }
    private fun JSONObject?.toIntMap(): Map<String, Int> = this?.let { value ->
        buildMap { val keys = value.keys(); while (keys.hasNext()) { val key = keys.next(); put(key, value.optInt(key)) } }
    }.orEmpty()
}

class ApiException(message: String, val statusCode: Int) : Exception(message)

private const val MAX_ACTIVITY_ROUTE_POINTS = 20_000
