package com.stride.rpg

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stride.rpg.data.ActivityStore
import com.stride.rpg.data.ApiException
import com.stride.rpg.data.ActivitySample
import com.stride.rpg.data.StrideRepository
import com.stride.rpg.model.ActivitySummary
import com.stride.rpg.model.WeeklyActivityStats
import com.stride.rpg.model.InventoryEntry
import com.stride.rpg.model.NearbySpawn
import com.stride.rpg.model.BattleState
import com.stride.rpg.model.FriendDirectory
import com.stride.rpg.model.FriendProfile
import com.stride.rpg.model.LeaderboardRow
import com.stride.rpg.model.StarterType
import com.stride.rpg.model.CharacterProfile
import com.stride.rpg.model.UserProfile
import com.stride.rpg.model.displayName
import com.stride.rpg.tracking.ActivityTrackingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Destination { HOME, EXPLORE, COMPANION, BATTLE, SOCIAL }
enum class ActivityMode(val apiValue: String) {
    WALK("walking"), RUN("running"), CYCLE("cycling");
    companion object {
        fun fromApi(mode: String): ActivityMode = when (mode) {
            "running" -> RUN
            "cycling" -> CYCLE
            else -> WALK
        }
    }
}
enum class AuthMode { LOGIN, REGISTER }

data class StrideUiState(
    val isLoading: Boolean = true,
    val isAuthenticated: Boolean = false,
    val authMode: AuthMode = AuthMode.LOGIN,
    val usernameInput: String = "",
    val passwordInput: String = "",
    val errorMessage: String? = null,
    val user: UserProfile? = null,
    val character: CharacterProfile? = null,
    val hasChosenStarter: Boolean = false,
    val starterTypes: List<StarterType> = emptyList(),
    val starterTypesLoading: Boolean = false,
    val starterTypesError: String? = null,
    val selectedStarter: String = "Moss",
    val destination: Destination = Destination.HOME,
    val activityMode: ActivityMode = ActivityMode.WALK,
    val activityId: String? = null,
    val activityActive: Boolean = false,
    val activityPaused: Boolean = false,
    val activityStarting: Boolean = false,
    val resumeAfterPermission: Boolean = false,
    val activityStatus: String? = null,
    val localDistanceM: Int = 0,
    val verifiedDistanceM: Int = 0,
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val pendingSamples: Int = 0,
    val activityError: String? = null,
    val excludedRewardReason: String? = null,
    val routePoints: List<ActivitySample> = emptyList(),
    val routeLoading: Boolean = false,
    val selectedHistoryActivityId: String? = null,
    val activityHistory: List<ActivitySummary> = emptyList(),
    val historyLoading: Boolean = false,
    val historyError: String? = null,
    val weeklyStats: WeeklyActivityStats? = null,
    val weeklyStatsLoading: Boolean = false,
    val weeklyStatsError: String? = null,
    val inventory: List<InventoryEntry> = emptyList(),
    val inventoryLoading: Boolean = false,
    val inventoryError: String? = null,
    val inventoryBusyItem: String? = null,
    val friendSearchQuery: String = "",
    val friendSearchResults: List<FriendProfile> = emptyList(),
    val friends: FriendDirectory = FriendDirectory(emptyList(), emptyList()),
    val socialError: String? = null,
    val leaderboard: List<LeaderboardRow> = emptyList(),
    val leaderboardType: String = "fitness",
    val battleIdInput: String = "",
    val battle: BattleState? = null,
    val battleError: String? = null,
    val battleBusy: Boolean = false,
    val confirmSurrender: Boolean = false,
    val battleInbox: List<BattleState> = emptyList(),
    val battleInboxLoading: Boolean = false,
    val battleInboxError: String? = null,
    val nearbySpawns: List<NearbySpawn> = emptyList(),
    val claimCandidate: NearbySpawn? = null,
    val toastMessage: String? = null,
)

/** Backend-backed auth/profile state plus local presentation state for preview-only screens. */
class StrideViewModel(private val repository: StrideRepository, application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(StrideUiState())
    private val activityStore = ActivityStore(application)
    private val actionPreferences = application.getSharedPreferences("stride_pending_actions", Application.MODE_PRIVATE)
    private var friendSearchJob: Job? = null
    private var lastNearbyRefreshAt = 0L
    val state: StateFlow<StrideUiState> = mutableState.asStateFlow()

    init { restoreSession() }

    private fun restoreSession() = viewModelScope.launch {
        val token = apiCall { repository.restoreToken() }.getOrNull()
        if (token == null) {
            mutableState.update { it.copy(isLoading = false) }
            return@launch
        }
        apiCall { loadAccount(token) }.onFailure { error ->
            if ((error as? ApiException)?.statusCode == 401) {
                repository.clearToken()
                withContext(Dispatchers.IO) { activityStore.clearActiveAccount() }
            }
            mutableState.update { it.copy(isLoading = false, isAuthenticated = false, user = null, character = null, errorMessage = error.userMessage()) }
        }
    }

    fun setAuthMode(mode: AuthMode) = mutableState.update { it.copy(authMode = mode, errorMessage = null) }
    fun setUsername(value: String) = mutableState.update { it.copy(usernameInput = value.take(24), errorMessage = null) }
    fun setPassword(value: String) = mutableState.update { it.copy(passwordInput = value.take(72), errorMessage = null) }
    fun clearError() = mutableState.update { it.copy(errorMessage = null) }

    /** Ends this device session. The trail stays local and returns with the same account. */
    fun signOut() = viewModelScope.launch {
        ActivityTrackingService.stop(getApplication())
        runCatching { repository.clearToken() }
        withContext(Dispatchers.IO) { activityStore.clearActiveAccount() }
        actionPreferences.edit().remove(ACTIVE_BATTLE).apply()
        mutableState.value = StrideUiState(isLoading = false)
    }

    fun submitAuth() = viewModelScope.launch {
        val current = mutableState.value
        val username = current.usernameInput.trim()
        if (!username.matches(Regex("[A-Za-z0-9_]{3,24}"))) {
            mutableState.update { it.copy(errorMessage = "Use 3–24 letters, numbers, or underscores for your username.") }
            return@launch
        }
        if (current.passwordInput.length !in 10..72) {
            mutableState.update { it.copy(errorMessage = "Your password needs 10–72 characters.") }
            return@launch
        }
        mutableState.update { it.copy(isLoading = true, errorMessage = null) }
        runCatching {
            val session = repository.authenticate(username, current.passwordInput, current.authMode == AuthMode.REGISTER)
            repository.saveToken(session.token)
            loadAccount(session.token)
        }.onFailure { error ->
            mutableState.update { it.copy(isLoading = false, isAuthenticated = false, errorMessage = error.userMessage()) }
        }
    }

    private suspend fun loadAccount(token: String) {
        val user = repository.currentUser(token)
        withContext(Dispatchers.IO) { activityStore.setActiveAccount(user.id) }
        val character = repository.currentCharacter(token)
        mutableState.update {
            it.copy(
                isLoading = false,
                isAuthenticated = true,
                passwordInput = "",
                user = user,
                character = character,
                hasChosenStarter = character.type != null,
                selectedStarter = character.displayName(),
                errorMessage = null,
            )
        }
        refreshInventory(token)
        refreshStarterTypes(token)
        refreshSocial(token)
        refreshActivityData(token)
        refreshBattleInbox(token)
        restoreBattle(token)
        restoreLocalActivity()
    }

    fun chooseStarter(name: String) = viewModelScope.launch {
        val type = name
        val token = repository.restoreToken()
        if (token == null) {
            mutableState.update { it.copy(isAuthenticated = false, isLoading = false, errorMessage = "Please sign in again to choose a trail pal.") }
            return@launch
        }
        mutableState.update { it.copy(isLoading = true, errorMessage = null) }
        apiCall { repository.chooseStarter(token, type) }
            .onSuccess { character ->
                mutableState.update {
                    it.copy(isLoading = false, character = character, hasChosenStarter = true, selectedStarter = character.displayName(), toastMessage = "${character.displayName()} is ready for the trail!")
                }
            }
            .onFailure { error ->
                if ((error as? ApiException)?.statusCode == 401) {
                    repository.clearToken()
                    withContext(Dispatchers.IO) { activityStore.clearActiveAccount() }
                }
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        isAuthenticated = if ((error as? ApiException)?.statusCode == 401) false else it.isAuthenticated,
                        user = if ((error as? ApiException)?.statusCode == 401) null else it.user,
                        errorMessage = error.userMessage(),
                    )
                }
            }
    }

    private suspend fun refreshStarterTypes(token: String) {
        mutableState.update { it.copy(starterTypesLoading = true, starterTypesError = null) }
        apiCall { repository.starterTypes(token) }
            .onSuccess { types -> mutableState.update { it.copy(starterTypes = types, starterTypesLoading = false) } }
            .onFailure { error -> mutableState.update { it.copy(starterTypesLoading = false, starterTypesError = error.userMessage()) } }
    }

    fun refreshStarterTypes() = viewModelScope.launch {
        repository.restoreToken()?.let { refreshStarterTypes(it) }
    }

    fun navigate(destination: Destination) {
        mutableState.update { it.copy(destination = destination, toastMessage = null) }
        if (destination == Destination.BATTLE) refreshBattleInbox()
    }
    fun selectMode(mode: ActivityMode) = mutableState.update { it.copy(activityMode = mode) }
    fun startActivity() = viewModelScope.launch {
        if (!hasLocationPermission()) {
            mutableState.update { it.copy(activityError = "Allow location access before starting an activity.") }
            return@launch
        }
        val token = repository.restoreToken()
        if (token == null) {
            mutableState.update { it.copy(isAuthenticated = false, user = null, activityError = "Please sign in again to start an activity.") }
            return@launch
        }
        mutableState.update { it.copy(activityStarting = true, activityError = null) }
        try {
            val record = repository.startActivity(token, mutableState.value.activityMode.apiValue)
            val userId = mutableState.value.user?.id ?: error("Your account could not be restored. Sign in again.")
            try {
                withContext(Dispatchers.IO) { activityStore.create(record, userId) }
            } catch (storeError: Exception) {
                // the server window is already open; release it so the next start is not blocked
                runCatching { repository.finishActivity(token, record.id) }
                throw storeError
            }
            mutableState.update {
                it.copy(activityStarting = false, activityId = record.id, activityActive = true, activityPaused = false, activityStatus = "active", excludedRewardReason = null, toastMessage = "Activity started · move at your own pace")
            }
            try {
                ActivityTrackingService.command(getApplication(), ActivityTrackingService.ACTION_START, record.id)
            } catch (error: Exception) {
                withContext(Dispatchers.IO) { activityStore.setStatus(record.id, "paused") }
                mutableState.update { it.copy(activityActive = true, activityPaused = true, activityStatus = "paused", activityError = error.userMessage()) }
            }
            monitorActivity(record.id)
        } catch (error: Exception) {
            if (expireSession(error)) return@launch
            mutableState.update { it.copy(activityStarting = false, activityError = error.userMessage()) }
        }
    }

    fun pauseActivity() {
        val id = mutableState.value.activityId ?: return
        ActivityTrackingService.command(getApplication(), ActivityTrackingService.ACTION_PAUSE, id)
        mutableState.update { it.copy(activityPaused = true, activityStatus = "pausing", toastMessage = "Paused. Take your time.") }
    }

    fun resumeActivity() {
        val id = mutableState.value.activityId ?: return
        ActivityTrackingService.command(getApplication(), ActivityTrackingService.ACTION_RESUME, id)
        mutableState.update { it.copy(activityActive = true, activityPaused = false, activityStatus = "resuming", toastMessage = "Back on the trail") }
    }

    fun finishActivity() {
        val id = mutableState.value.activityId ?: return
        ActivityTrackingService.command(getApplication(), ActivityTrackingService.ACTION_FINISH, id)
        mutableState.update { it.copy(activityStatus = "finishing", activityError = null, toastMessage = "Saving your activity…") }
    }

    fun clearActivityError() = mutableState.update { it.copy(activityError = null) }

    fun setActivityError(message: String) = mutableState.update { it.copy(activityError = message) }

    fun markResumeAfterPermission() = mutableState.update { it.copy(resumeAfterPermission = true) }

    fun continueAfterPermission() {
        val resume = mutableState.value.resumeAfterPermission
        mutableState.update { it.copy(resumeAfterPermission = false) }
        if (resume) resumeActivity() else startActivity()
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun restoreLocalActivity() = viewModelScope.launch {
        val session = withContext(Dispatchers.IO) { activityStore.latestUnfinished() } ?: return@launch
        mutableState.update { it.withActivity(session) }
        val action = when (session.status) {
            "active" -> ActivityTrackingService.ACTION_START
            "pausing" -> ActivityTrackingService.ACTION_PAUSE
            "resuming" -> ActivityTrackingService.ACTION_RESUME
            "finishing" -> ActivityTrackingService.ACTION_FINISH
            else -> null
        }
        action?.let { ActivityTrackingService.command(getApplication(), it, session.id) }
        monitorActivity(session.id)
    }

    private fun monitorActivity(id: String) = viewModelScope.launch {
        while (true) {
            if (!mutableState.value.isAuthenticated) return@launch
            val session = withContext(Dispatchers.IO) { activityStore.get(id) } ?: return@launch
            val stateBeforeUpdate = mutableState.value
            val isLiveRouteSelected = stateBeforeUpdate.selectedHistoryActivityId == null || stateBeforeUpdate.selectedHistoryActivityId == id
            val currentRoute = if (isLiveRouteSelected) stateBeforeUpdate.routePoints else emptyList()
            val lastRouteSequence = currentRoute.lastOrNull()?.sequence ?: -1
            val appendedRoute = if (isLiveRouteSelected) {
                withContext(Dispatchers.IO) { activityStore.routePoints(id, lastRouteSequence, 1000) }
            } else emptyList()
            val localRoute = currentRoute + appendedRoute
            val wasFinished = stateBeforeUpdate.activityStatus == "finished"
            mutableState.update { current ->
                val updatedUser = if (session.userXp != null && session.userLevel != null && current.user != null) {
                    current.user.copy(xp = session.userXp, level = session.userLevel)
                } else current.user
                current.withActivity(session).copy(
                    user = updatedUser,
                    routePoints = if (current.selectedHistoryActivityId == null || current.selectedHistoryActivityId == id) localRoute else current.routePoints,
                    toastMessage = if (session.status == "finished" && current.activityStatus != "finished") "Activity saved · +${session.xpAwarded} XP" else current.toastMessage,
                )
            }
            if (session.status == "active" && session.lastLatitude != null && session.lastLongitude != null &&
                System.currentTimeMillis() - lastNearbyRefreshAt >= 20_000L) {
                val token = repository.restoreToken()
                if (token != null) {
                    lastNearbyRefreshAt = System.currentTimeMillis()
                    apiCall { repository.nearbySpawns(token, session.lastLatitude, session.lastLongitude) }
                        .onSuccess { spawns -> mutableState.update { it.copy(nearbySpawns = spawns) } }
                }
            }
            if (session.status == "finished") {
                if (!wasFinished) refreshActivityData()
                return@launch
            }
            delay(1_500)
        }
    }

    private suspend fun refreshActivityData(token: String) {
        mutableState.update { it.copy(historyLoading = true, weeklyStatsLoading = true, historyError = null, weeklyStatsError = null) }
        apiCall { repository.activities(token, 20) }
            .onSuccess { page -> mutableState.update { it.copy(activityHistory = page.items, historyLoading = false) } }
            .onFailure { error -> mutableState.update { it.copy(historyLoading = false, historyError = error.userMessage()) } }
        apiCall { repository.weeklyActivityStats(token) }
            .onSuccess { stats -> mutableState.update { it.copy(weeklyStats = stats, weeklyStatsLoading = false) } }
            .onFailure { error -> mutableState.update { it.copy(weeklyStatsLoading = false, weeklyStatsError = error.userMessage()) } }
    }

    fun refreshActivityData() = viewModelScope.launch {
        repository.restoreToken()?.let { refreshActivityData(it) }
    }

    fun showActivityRoute(activityId: String) = viewModelScope.launch {
        val token = repository.restoreToken() ?: return@launch
        mutableState.update { it.copy(selectedHistoryActivityId = activityId, routeLoading = true, activityError = null) }
        apiCall { repository.activityRoute(token, activityId) }
            .onSuccess { points -> mutableState.update { it.copy(routePoints = points, routeLoading = false) } }
            .onFailure { error -> mutableState.update { it.copy(routeLoading = false, activityError = error.userMessage()) } }
    }

    fun showLiveRoute() = viewModelScope.launch {
        val id = mutableState.value.activityId
        mutableState.update { it.copy(selectedHistoryActivityId = null, routeLoading = id != null, activityError = null) }
        val points = id?.let { activityId -> withContext(Dispatchers.IO) { activityStore.routePoints(activityId, -1, 20_000) } }.orEmpty()
        mutableState.update { it.copy(routePoints = points, routeLoading = false) }
    }

    fun refreshBattleInbox() = viewModelScope.launch {
        val token = repository.restoreToken() ?: return@launch
        refreshBattleInbox(token)
    }

    private suspend fun refreshBattleInbox(token: String) {
        mutableState.update { it.copy(battleInboxLoading = true, battleInboxError = null) }
        apiCall { repository.battleInbox(token, limit = 20) }
            .onSuccess { page -> mutableState.update { it.copy(battleInbox = page.items, battleInboxLoading = false) } }
            .onFailure { error -> mutableState.update { it.copy(battleInboxLoading = false, battleInboxError = error.userMessage()) } }
    }

    private fun StrideUiState.withActivity(session: com.stride.rpg.data.LocalActivity) = copy(
        activityId = session.id,
        activityMode = ActivityMode.fromApi(session.mode),
        activityStatus = session.status,
        activityActive = session.status in setOf("active", "paused", "pausing", "resuming", "finishing"),
        activityPaused = session.status in setOf("paused", "pausing"),
        localDistanceM = session.localDistanceM,
        verifiedDistanceM = session.verifiedDistanceM,
        lastLatitude = session.lastLatitude,
        lastLongitude = session.lastLongitude,
        pendingSamples = session.pendingSamples,
        // A new trail starts clean; within the same trail, keep the last message
        // until the recorder or a tap replaces it.
        activityError = if (activityId == session.id) session.lastError ?: activityError else session.lastError,
        excludedRewardReason = if (activityId == session.id) session.lastExcludedReason ?: excludedRewardReason else session.lastExcludedReason,
    )

    private suspend fun refreshInventory(token: String) {
        mutableState.update { it.copy(inventoryLoading = true, inventoryError = null) }
        apiCall { repository.inventory(token) }
            .onSuccess { items -> mutableState.update { it.copy(inventory = items, inventoryLoading = false) } }
            .onFailure { error -> mutableState.update { it.copy(inventoryLoading = false, inventoryError = error.userMessage()) } }
    }

    fun refreshInventory() = viewModelScope.launch {
        repository.restoreToken()?.let { refreshInventory(it) }
    }

    fun feed(item: String) = runInventoryAction("feed:$item", item) { token, key -> repository.feed(token, item, key) }
    fun upgrade(item: String) = runInventoryAction("upgrade:$item", item) { token, key -> repository.upgrade(token, item, key) }
    fun equip(item: String, slot: String) = runInventoryChange(item) { token -> repository.equip(token, item, slot) }
    fun equipMove(item: String, slot: Int) = runInventoryChange(item) { token -> repository.equipMove(token, item, slot) }

    private fun runInventoryAction(
        operation: String,
        item: String,
        action: suspend (String, String) -> Unit,
    ) = viewModelScope.launch {
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(inventoryError = "Please sign in again.") }
        mutableState.update { it.copy(inventoryError = null, inventoryBusyItem = item) }
        try {
            val key = actionKey(operation)
            action(token, key)
            clearActionKey(operation)
            refreshInventory(token)
            val character = apiCall { repository.currentCharacter(token) }.getOrNull()
            mutableState.update { current -> current.copy(character = character ?: current.character, toastMessage = if (operation.startsWith("feed:")) "$item shared · buddy XP updated" else "$item upgraded") }
        } catch (error: Exception) {
            if (expireSession(error)) return@launch
            if ((error as? ApiException)?.message?.contains("already applied", ignoreCase = true) == true) {
                clearActionKey(operation)
                refreshInventory(token)
                mutableState.update { it.copy(toastMessage = "That action was already saved. Pack refreshed.") }
            } else mutableState.update { it.copy(inventoryError = error.userMessage()) }
        } finally {
            mutableState.update { it.copy(inventoryBusyItem = null) }
        }
    }

    private fun runInventoryChange(item: String, action: suspend (String) -> Unit) = viewModelScope.launch {
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(inventoryError = "Please sign in again.") }
        mutableState.update { it.copy(inventoryBusyItem = item, inventoryError = null) }
        try {
            action(token)
            refreshInventory(token)
            val character = repository.currentCharacter(token)
            mutableState.update { it.copy(character = character, inventoryError = null, toastMessage = "$item updated") }
        } catch (error: Exception) {
            if (expireSession(error)) return@launch
            mutableState.update { it.copy(inventoryError = error.userMessage()) }
        } finally {
            mutableState.update { it.copy(inventoryBusyItem = null) }
        }
    }

    fun requestSpawnClaim(spawn: NearbySpawn) = mutableState.update { it.copy(claimCandidate = spawn) }
    fun cancelSpawnClaim() = mutableState.update { it.copy(claimCandidate = null) }

    fun confirmSpawnClaim() = viewModelScope.launch {
        val spawn = mutableState.value.claimCandidate ?: return@launch
        val activityId = mutableState.value.activityId ?: return@launch
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(activityError = "Please sign in again to claim a find.", claimCandidate = null) }
        mutableState.update { it.copy(claimCandidate = null, activityError = null) }
        try {
            repository.claimSpawn(token, spawn.id, activityId)
            refreshInventory(token)
            val current = mutableState.value
            if (current.lastLatitude != null && current.lastLongitude != null) {
                val spawns = repository.nearbySpawns(token, current.lastLatitude, current.lastLongitude)
                mutableState.update { it.copy(nearbySpawns = spawns, toastMessage = "${spawn.item} added to your pack") }
            }
        } catch (error: Exception) {
            if (expireSession(error)) return@launch
            mutableState.update { it.copy(activityError = error.userMessage()) }
        }
    }

    private suspend fun refreshSocial(token: String) {
        apiCall {
            val friends = repository.friends(token)
            val board = repository.leaderboard(token, mutableState.value.leaderboardType)
            friends to board
        }.onSuccess { (friends, board) -> mutableState.update { it.copy(friends = friends, leaderboard = board, socialError = null) } }
            .onFailure { error -> mutableState.update { it.copy(socialError = error.userMessage()) } }
    }

    fun refreshSocial() = viewModelScope.launch { repository.restoreToken()?.let { refreshSocial(it) } }
    fun setFriendSearchQuery(query: String) {
        mutableState.update { it.copy(friendSearchQuery = query, socialError = null) }
        friendSearchJob?.cancel()
        val queryValue = query.trim()
        if (queryValue.length < 2) {
            mutableState.update { it.copy(friendSearchResults = emptyList()) }
            return
        }
        friendSearchJob = viewModelScope.launch {
            delay(300)
            val token = repository.restoreToken() ?: return@launch
            apiCall { repository.searchUsers(token, queryValue) }
                .onSuccess { results -> mutableState.update { it.copy(friendSearchResults = results, socialError = null) } }
                .onFailure { error -> mutableState.update { it.copy(socialError = error.userMessage()) } }
        }
    }

    fun requestFriend(userId: String) = socialMutation { token -> repository.requestFriend(token, userId) }
    fun acceptFriend(userId: String) = socialMutation { token -> repository.acceptFriend(token, userId) }
    fun rejectFriend(userId: String) = socialMutation { token -> repository.rejectFriend(token, userId) }

    private fun socialMutation(action: suspend (String) -> Unit) = viewModelScope.launch {
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(socialError = "Please sign in again.") }
        try {
            action(token)
            refreshSocial(token)
            mutableState.update { it.copy(socialError = null, toastMessage = "Crew updated") }
        } catch (error: Exception) {
            if (expireSession(error)) return@launch
            mutableState.update { it.copy(socialError = error.userMessage()) }
        }
    }

    fun setLeaderboardType(type: String) = viewModelScope.launch {
        mutableState.update { it.copy(leaderboardType = type) }
        val token = repository.restoreToken() ?: return@launch
        apiCall { repository.leaderboard(token, type) }
            .onSuccess { rows -> mutableState.update { it.copy(leaderboard = rows) } }
            .onFailure { error -> mutableState.update { it.copy(socialError = error.userMessage()) } }
    }

    fun setBattleIdInput(value: String) = mutableState.update { it.copy(battleIdInput = value.trim().take(100), battleError = null) }

    fun createBattle(opponentId: String) = viewModelScope.launch {
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(battleError = "Please sign in again.") }
        mutableState.update { it.copy(battleBusy = true, battleError = null) }
        apiCall { repository.createBattle(token, opponentId) }
            .onSuccess { battle ->
                actionPreferences.edit().putString(ACTIVE_BATTLE, battle.id).apply()
                mutableState.update { it.copy(battle = battle, battleIdInput = battle.id, battleBusy = false, destination = Destination.BATTLE, toastMessage = "Challenge sent · share the battle code") }
                refreshBattleInbox(token)
                monitorBattle(battle.id)
            }
            .onFailure { error -> mutableState.update { it.copy(battleBusy = false, battleError = error.userMessage()) } }
    }

    fun loadBattle(battleId: String? = null) = viewModelScope.launch {
        val id = battleId?.trim() ?: mutableState.value.battleIdInput.trim()
        if (id.isBlank()) return@launch mutableState.update { it.copy(battleError = "Enter the battle code your friend shared.") }
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(battleError = "Please sign in again.") }
        mutableState.update { it.copy(battleBusy = true, battleError = null) }
        apiCall { repository.getBattle(token, id) }
            .onSuccess { battle ->
                actionPreferences.edit().putString(ACTIVE_BATTLE, battle.id).apply()
                mutableState.update { it.copy(battle = battle, battleIdInput = battle.id, battleBusy = false, battleError = null) }
                refreshBattleInbox(token)
                monitorBattle(battle.id)
            }
            .onFailure { error -> mutableState.update { it.copy(battleBusy = false, battleError = error.userMessage()) } }
    }

    fun acceptBattle() = viewModelScope.launch {
        val id = mutableState.value.battle?.id ?: mutableState.value.battleIdInput
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(battleError = "Please sign in again.") }
        mutableState.update { it.copy(battleBusy = true, battleError = null) }
        apiCall { repository.acceptBattle(token, id) }
            .onSuccess { battle ->
                mutableState.update { it.copy(battle = battle, battleBusy = false, battleError = null) }
                refreshBattleInbox(token)
                monitorBattle(battle.id)
            }
            .onFailure { error -> mutableState.update { it.copy(battleBusy = false, battleError = error.userMessage()) } }
    }

    fun requestSurrender() = mutableState.update { it.copy(confirmSurrender = true) }
    fun cancelSurrender() = mutableState.update { it.copy(confirmSurrender = false) }

    fun surrenderBattle() = viewModelScope.launch {
        val battle = mutableState.value.battle ?: return@launch
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(battleError = "Please sign in again.", confirmSurrender = false) }
        mutableState.update { it.copy(battleBusy = true, battleError = null, confirmSurrender = false) }
        apiCall { repository.surrenderBattle(token, battle.id) }
            .onSuccess { result -> mutableState.update { it.copy(battle = result, battleBusy = false) }; refreshBattleInbox(token) }
            .onFailure { error -> mutableState.update { it.copy(battleBusy = false, battleError = error.userMessage()) } }
    }

    fun submitBattleAction(action: String) = viewModelScope.launch {
        val current = mutableState.value.battle ?: return@launch
        val userId = mutableState.value.user?.id ?: return@launch
        val expected = if (current.turn % 2 == 0) current.playerOneId else current.playerTwoId
        if (expected != userId) return@launch mutableState.update { it.copy(battleError = "Waiting for your friend's turn.") }
        val token = repository.restoreToken() ?: return@launch mutableState.update { it.copy(battleError = "Please sign in again.") }
        val operationKey = "battle:${current.id}:${current.turn}"
        val key = actionKey(operationKey)
        mutableState.update { it.copy(battleBusy = true, battleError = null) }
        try {
            val battle = repository.battleAction(token, current.id, action, key)
            clearActionKey(operationKey)
            mutableState.update { it.copy(battle = battle, battleBusy = false) }
            refreshBattleInbox(token)
        } catch (error: Exception) {
            if (expireSession(error)) return@launch
            val latest = apiCall { repository.getBattle(token, current.id) }.getOrNull()
            if (latest != null && latest.turn > current.turn) clearActionKey(operationKey)
            mutableState.update { it.copy(battle = latest ?: it.battle, battleBusy = false, battleError = if ((latest?.turn ?: current.turn) > current.turn) null else error.userMessage()) }
        }
    }

    private suspend fun restoreBattle(token: String) {
        val id = actionPreferences.getString(ACTIVE_BATTLE, null) ?: return
        apiCall { repository.getBattle(token, id) }
            .onSuccess { battle -> mutableState.update { it.copy(battle = battle, battleIdInput = id) }; monitorBattle(id) }
    }

    private fun monitorBattle(id: String) = viewModelScope.launch {
        while (isActive) {
            delay(4_000)
            if (mutableState.value.battle?.id != id || mutableState.value.battle?.status !in setOf("active", "pending")) return@launch
            val token = repository.restoreToken() ?: return@launch
            apiCall { repository.getBattle(token, id) }
                .onSuccess { battle -> mutableState.update { it.copy(battle = battle) } }
        }
    }

    private companion object { const val ACTIVE_BATTLE = "active_battle_id" }

    private suspend fun actionKey(operation: String): String = withContext(Dispatchers.IO) {
        actionPreferences.getString(operation, null) ?: UUID.randomUUID().toString().also {
            check(actionPreferences.edit().putString(operation, it).commit()) { "Could not persist action retry key" }
        }
    }

    private suspend fun clearActionKey(operation: String) = withContext(Dispatchers.IO) {
        actionPreferences.edit().remove(operation).commit()
    }

    

    fun openInventory() = mutableState.update { it.copy(destination = Destination.COMPANION, toastMessage = "Your pack is waiting below") }
    fun acknowledgeMessage() = mutableState.update { it.copy(toastMessage = null) }

    /** Clears the stored session once the server rejects it; false for ordinary errors. */
    private fun expireSession(error: Throwable): Boolean {
        if ((error as? ApiException)?.statusCode != 401) return false
        viewModelScope.launch {
            runCatching { repository.clearToken() }
            withContext(Dispatchers.IO) { activityStore.clearActiveAccount() }
            actionPreferences.edit().remove(ACTIVE_BATTLE).apply()
            mutableState.value = StrideUiState(isLoading = false, errorMessage = "Your session expired. Sign in again.")
        }
        return true
    }

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            expireSession(error)
            Result.failure(error)
        }

    private fun Throwable.userMessage(): String = when (this) {
        is ApiException -> message ?: "The request could not be completed."
        else -> "We couldn't reach the trail server. Check your connection and try again."
    }
}
