package com.stride.rpg.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsKabaddi
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import com.stride.rpg.AuthMode
import com.stride.rpg.ActivityMode
import com.stride.rpg.Destination
import com.stride.rpg.StrideUiState
import com.stride.rpg.StrideViewModel
import com.stride.rpg.model.InventoryEntry
import com.stride.rpg.model.NearbySpawn
import com.stride.rpg.model.itemDisplayName
import com.stride.rpg.model.starterDisplayName
import com.stride.rpg.model.xpProgress
import kotlinx.coroutines.delay
import java.time.Instant
import kotlin.math.roundToInt
import com.stride.rpg.ui.theme.Canvas as CanvasColor
import com.stride.rpg.ui.theme.Coral
import com.stride.rpg.ui.theme.Ink
import com.stride.rpg.ui.theme.Leaf
import com.stride.rpg.ui.theme.LeafDeep
import com.stride.rpg.ui.theme.Lavender
import com.stride.rpg.ui.theme.Muted
import com.stride.rpg.ui.theme.Sky
import com.stride.rpg.ui.theme.Sun

private val CardShape = RoundedCornerShape(24.dp)

@Composable
fun StrideApp(viewModel: StrideViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { snackbar.showSnackbar(it); viewModel.acknowledgeMessage() }
    }

    if (state.isLoading) {
        LoadingScreen()
        return
    }

    if (!state.isAuthenticated) {
        AuthScreen(state, viewModel)
        return
    }

    if (!state.hasChosenStarter) {
        StarterPicker(state.starterTypes, state.starterTypesError ?: state.errorMessage, state.starterTypesLoading, { viewModel.refreshStarterTypes() }, { type -> viewModel.chooseStarter(type) }, viewModel::signOut)
        return
    }

    if (state.publicProfileUserId != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissPublicProfile,
            title = { Text(state.selectedPublicProfile?.username ?: "Trailblazer profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.publicProfileLoading) CircularProgressIndicator(color = LeafDeep)
                    state.publicProfileError?.let { error ->
                        Text(error, color = Color(0xFFB3261E))
                        TextButton(onClick = { state.publicProfileUserId?.let(viewModel::showPublicProfile) }) { Text("RETRY") }
                    }
                    state.selectedPublicProfile?.let { profile ->
                        Text("Level ${profile.level} · ${profile.xp} XP", color = Ink, fontWeight = FontWeight.Bold)
                        Text(if (profile.characterType == "unselected") "Choosing a companion" else "${starterDisplayName(profile.characterType)} (${profile.characterType}) · level ${profile.characterLevel}", color = Muted)
                        Text("Routes and live location are private.", color = Muted, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = viewModel::dismissPublicProfile) { Text("CLOSE") } },
        )
    }

    Scaffold(
        containerColor = CanvasColor,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { TrailNavigation(state.destination, viewModel::navigate) },
    ) { insets ->
        when (state.destination) {
            Destination.HOME -> HomeScreen(state, Modifier.padding(insets), onStart = { viewModel.navigate(Destination.EXPLORE) }, onBag = viewModel::openInventory, onSignOut = viewModel::signOut)
            Destination.EXPLORE -> ActivityScreen(state, Modifier.padding(insets), viewModel)
            Destination.COMPANION -> CompanionScreen(state, Modifier.padding(insets), viewModel)
            Destination.BATTLE -> BattleScreen(state, Modifier.padding(insets), viewModel)
            Destination.SOCIAL -> SocialScreen(state, Modifier.padding(insets), viewModel)
        }
    }
}

@Composable
private fun LoadingScreen() {
    Column(Modifier.fillMaxSize().background(CanvasColor), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(color = LeafDeep)
        Spacer(Modifier.height(14.dp))
        Text("Finding your trail…", color = Ink, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AuthScreen(state: StrideUiState, viewModel: StrideViewModel) {
    Column(Modifier.fillMaxSize().background(CanvasColor).padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) {
        Text("STRIDE CLUB", color = LeafDeep, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Spacer(Modifier.height(15.dp))
        Text(if (state.authMode == AuthMode.LOGIN) "Welcome back,\ntrailblazer." else "Make room for\na new adventure.", color = Ink, fontSize = 31.sp, lineHeight = 36.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(8.dp))
        Text("Your account keeps your buddy and progress safe across devices.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(22.dp))
        OutlinedTextField(
            value = state.usernameInput,
            onValueChange = viewModel::setUsername,
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(9.dp))
        OutlinedTextField(
            value = state.passwordInput,
            onValueChange = viewModel::setPassword,
            label = { Text("Password (10+ characters)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        )
        state.errorMessage?.let { error ->
            Text(error, color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { viewModel.submitAuth() },
            enabled = !state.isLoading,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(17.dp),
            colors = ButtonDefaults.buttonColors(containerColor = LeafDeep, contentColor = Color.White),
        ) {
            if (state.isLoading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            else Text(if (state.authMode == AuthMode.LOGIN) "SIGN IN" else "CREATE ACCOUNT", fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }
        Text(
            if (state.authMode == AuthMode.LOGIN) "New to the trail? Create an account" else "Already have an account? Sign in",
            color = LeafDeep,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable { viewModel.setAuthMode(if (state.authMode == AuthMode.LOGIN) AuthMode.REGISTER else AuthMode.LOGIN) }.padding(16.dp),
        )
        Text("Connect to the Stride API over HTTPS to continue.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TrailNavigation(selected: Destination, onSelect: (Destination) -> Unit) {
    val entries = listOf(
        Triple(Destination.HOME, "Camp", Icons.Rounded.Home),
        Triple(Destination.EXPLORE, "Trail", Icons.Rounded.Explore),
        Triple(Destination.COMPANION, "Pals", Icons.Rounded.Favorite),
        Triple(Destination.BATTLE, "Duel", Icons.Rounded.SportsKabaddi),
        Triple(Destination.SOCIAL, "Crew", Icons.Rounded.EmojiEvents),
    )
    NavigationBar(containerColor = Color.White) {
        entries.forEach { (destination, label, icon) ->
            NavigationBarItem(
                selected = selected == destination,
                onClick = { onSelect(destination) },
                icon = { Icon(icon, contentDescription = label) },
                label = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = LeafDeep, indicatorColor = Color(0xFFE4F8D8), unselectedIconColor = Muted),
            )
        }
    }
}

@Composable
private fun StarterPicker(
    types: List<com.stride.rpg.model.StarterType>,
    error: String?,
    loading: Boolean,
    onRetry: () -> Unit,
    onChoose: (String) -> Unit,
    onSignOut: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(CanvasColor).padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 32.dp, bottom = 32.dp),
    ) {
        item {
            Text("STRIDE CLUB", color = LeafDeep, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(24.dp))
            Text("Your next great\nstory starts outside.", color = Ink, fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text("Pick a trail buddy. Every little outing helps them grow.", color = Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
            error?.let { Text(it, color = Color(0xFFB3261E), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp)) }
            if (error != null) TextButton(onClick = onRetry) { Text("TRY AGAIN", color = LeafDeep, fontWeight = FontWeight.Black) }
            if (loading) CircularProgressIndicator(color = LeafDeep, modifier = Modifier.padding(top = 12.dp))
            if (!loading && types.isEmpty() && error == null) Text("No trail pals are available right now.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(25.dp))
        }
        items(types, key = { it.id }) { type ->
            val name = when (type.id) { "fox" -> "Moss"; "bear" -> "Bramble"; "wolf" -> "Pip"; else -> type.id.replaceFirstChar { it.uppercase() } }
            val note = when (type.characterClass) { "guardian" -> "The steady bear"; "mage" -> "The curious fox"; "assassin" -> "The bold wolf"; else -> type.characterClass.replaceFirstChar { it.uppercase() } }
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp).clickable(enabled = !loading) { onChoose(type.id) },
                shape = CardShape,
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(15.dp)) {
                    BuddyPortrait(name, Modifier.size(76.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
                        Text(name, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text(note, color = Muted, fontSize = 13.sp)
                    }
                    Icon(Icons.Rounded.PlayArrow, null, tint = LeafDeep)
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            Text("A gentle pace wins this game. Rest days count as part of the adventure.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            TextButton(onClick = onSignOut) { Text("SIGN OUT OF THIS ACCOUNT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Black) }
        }
    }
}

@Composable
private fun HomeScreen(state: StrideUiState, modifier: Modifier, onStart: () -> Unit, onBag: () -> Unit, onSignOut: () -> Unit) {
    val user = requireNotNull(state.user)
    val character = requireNotNull(state.character)
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WELCOME TO THE TRAIL", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                    Text("Hey, ${user.username}.", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                }
                Text("LEVEL ${user.level}", color = LeafDeep, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFFE2F7D5)).padding(horizontal = 12.dp, vertical = 9.dp))
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFE5F8D8))) {
                Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("YOUR TRAIL PAL", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(state.selectedStarter, color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Black)
                        Text("Level ${character.level}  ·  growing at your pace", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(12.dp))
                        ProgressTrack(character.xpProgress())
                        Text("${character.xp} buddy XP", color = LeafDeep, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    }
                    BuddyPortrait(state.selectedStarter, Modifier.size(108.dp))
                }
            }
        }
        item {
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = Leaf, contentColor = Ink), elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp)) {
                Icon(Icons.Rounded.Explore, null); Spacer(Modifier.width(9.dp)); Text("HEAD OUTSIDE", fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your progress", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                Text("All-time account", color = Muted, fontSize = 12.sp)
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Star, null, tint = Sun, modifier = Modifier.size(29.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("${user.xp} total XP", color = Ink, fontWeight = FontWeight.ExtraBold)
                        Text("Level ${user.level} · from your account", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.clickable(onClick = onBag)) {
                Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF3CB)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Inventory2, null, tint = Color(0xFF9A6A00)) }
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        Text("Your trail pack", color = Ink, fontWeight = FontWeight.ExtraBold)
                        Text("${state.inventory.sumOf { it.quantity }} items · synced from your account", color = Muted, fontSize = 12.sp)
                    }
                    Text("OPEN", color = LeafDeep, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth().padding(17.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("THIS WEEK", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                            Text("Your miles, your rhythm.", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        TextButton(onClick = onStart) { Text("GO OUT", color = LeafDeep, fontWeight = FontWeight.Black) }
                    }
                    when {
                        state.weeklyStatsLoading -> CircularProgressIndicator(color = LeafDeep, modifier = Modifier.size(22.dp).padding(top = 4.dp))
                        state.weeklyStatsError != null -> Text("Weekly totals unavailable · ${state.weeklyStatsError}", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                        state.weeklyStats != null -> {
                            val stats = state.weeklyStats
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("${stats.activities}", "OUTINGS", Icons.Rounded.Explore, LeafDeep, Modifier.weight(1f))
                                StatTile(formatDistance(stats.verifiedDistanceM), "VERIFIED", Icons.Rounded.Map, Sky, Modifier.weight(1f))
                                StatTile("${stats.xpAwarded}", "XP EARNED", Icons.Rounded.Star, Sun, Modifier.weight(1f))
                            }
                            Text("Walk ${stats.byMode["walking"] ?: 0}  ·  Run ${stats.byMode["running"] ?: 0}  ·  Ride ${stats.byMode["cycling"] ?: 0}", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                        else -> Text("No completed outings in the last 7 days yet.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
        item {
            TextButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("SIGN OUT OF THIS ACCOUNT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp) }
        }
    }
}

@Composable
private fun ActivityScreen(state: StrideUiState, modifier: Modifier, viewModel: StrideViewModel) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val discoveredSpawnIds = remember(state.activityId) { mutableSetOf<String>() }
    LaunchedEffect(state.activityId, state.activityStatus, state.nearbySpawns) {
        val newlyFound = state.nearbySpawns.filter { !it.marker().locked && it.id !in discoveredSpawnIds }
        discoveredSpawnIds.addAll(newlyFound.map { it.id })
        if (state.activityStatus == "active" && newlyFound.isNotEmpty()) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    var askedNotifications by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        askedNotifications = true
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true || results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locationGranted) {
            viewModel.continueAfterPermission()
        } else viewModel.setActivityError("Location permission is needed to record your route. You can change it in Settings.")
    }

    fun requestTrackingPermissions(resume: Boolean = false) {
        val permissions = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (resume) viewModel.markResumeAfterPermission()
        permissionLauncher.launch(permissions.toTypedArray())
    }

    state.claimCandidate?.let { spawn ->
        CollectibleDetails(
            spawn = spawn,
            activityStatus = state.activityStatus,
            verifiedDistanceM = state.verifiedDistanceM,
            busy = state.claimBusy,
            claimError = state.claimError,
            onClaim = { viewModel.confirmSpawnClaim() },
            onClose = viewModel::cancelSpawnClaim,
        )
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 16.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item {
            Text("THE NEIGHBORHOOD", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
            Text("Choose your kind of trail", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Black)
            Text("Your exact route stays private. Nearby map visibility is optional and approximate.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        item { TrailMapCard(state, viewModel) }
        if (state.selectedHistoryActivityId == null) {
            item { NearbyPlayersPanel(state, viewModel) }
            item { NearbyFindsStatus(state, viewModel::refreshNearbySpawns) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ModeButton("Walk", ActivityMode.WALK, state.activityMode, Icons.Rounded.DirectionsWalk, viewModel::selectMode, Modifier.weight(1f), enabled = !state.activityActive && !state.activityStarting)
                ModeButton("Run", ActivityMode.RUN, state.activityMode, Icons.Rounded.DirectionsRun, viewModel::selectMode, Modifier.weight(1f), enabled = !state.activityActive && !state.activityStarting)
                ModeButton("Ride", ActivityMode.CYCLE, state.activityMode, Icons.Rounded.DirectionsBike, viewModel::selectMode, Modifier.weight(1f), enabled = !state.activityActive && !state.activityStarting)
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    val active = state.activityActive
                    Text(
                        when {
                            state.activityStatus == "finishing" -> "SAVING YOUR TRAIL"
                            state.activityStatus == "finished" -> "TRAIL COMPLETE"
                            active && state.activityPaused -> "PAUSED · NO RUSH"
                            active -> "YOU'RE OUT THERE"
                            else -> "NO RUSH. JUST YOU."
                        },
                        color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(if (active || state.activityStatus == "finished") "${formatDistance(state.localDistanceM)} recorded" else "A short loop counts.", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text(
                        if (active || state.activityStatus == "finished") "${formatDistance(state.verifiedDistanceM)} verified by the server · ${state.pendingSamples} points waiting to sync"
                        else "Find a safe path, then let your pal tag along.",
                        color = Muted, fontSize = 12.sp,
                    )
                    if (state.activityStatus == "finished") Text("+XP is included in your account total", color = LeafDeep, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    state.excludedRewardReason?.let { reason -> Text("Some GPS points did not count toward rewards: ${reason.replace('_', ' ')}.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp)) }
                    state.activityError?.let { error -> Text(error, color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                    Spacer(Modifier.height(14.dp))
                    val requestLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    val requestNotification = !askedNotifications && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    Button(
                        onClick = {
                            when {
                                state.activityStatus in setOf("finishing", "pausing", "resuming") -> Unit
                                state.activityPaused -> if (requestLocation || requestNotification) requestTrackingPermissions(resume = true) else viewModel.resumeActivity()
                                state.activityActive -> viewModel.pauseActivity()
                                requestLocation || requestNotification -> requestTrackingPermissions()
                                else -> viewModel.startActivity()
                            }
                        },
                        enabled = !state.activityStarting && state.activityStatus !in setOf("finishing", "pausing", "resuming"),
                        modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = if (state.activityActive && !state.activityPaused) Coral else Leaf, contentColor = Ink),
                    ) {
                        Icon(if (state.activityActive && !state.activityPaused) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                state.activityStarting -> "STARTING…"
                                state.activityStatus == "finishing" -> "SAVING…"
                                state.activityStatus == "pausing" -> "PAUSING…"
                                state.activityStatus == "resuming" -> "RESUMING…"
                                !state.activityActive -> when (state.activityMode) {
                                    ActivityMode.WALK -> "START A WALK"
                                    ActivityMode.RUN -> "START A RUN"
                                    ActivityMode.CYCLE -> "START A RIDE"
                                }
                                state.activityPaused -> "RESUME"
                                else -> "PAUSE ACTIVITY"
                            },
                            fontWeight = FontWeight.Black,
                        )
                    }
                    if (state.activityActive && state.activityStatus !in setOf("finishing", "pausing", "resuming")) {
                        OutlinedButton(onClick = viewModel::finishActivity, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(48.dp), shape = RoundedCornerShape(15.dp)) { Text("FINISH ACTIVITY", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Favorite, null, tint = Coral, modifier = Modifier.size(20.dp))
                Text("  Collectibles wait for a safe stop", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Text("No sprinting to spawns. Pull over or step aside before interacting.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 28.dp, top = 3.dp))
        }
        if (state.selectedHistoryActivityId == null) {
            items(state.nearbySpawns, key = { it.id }) { spawn ->
                NearbySpawnCard(spawn, state.activityStatus, state.verifiedDistanceM) { viewModel.requestSpawnClaim(spawn) }
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("YOUR RECENT TRAILS", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                            Text("Every outing counts.", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        TextButton(onClick = { viewModel.refreshActivityData() }) { Text("REFRESH", color = LeafDeep, fontWeight = FontWeight.Black) }
                    }
                    if (state.selectedHistoryActivityId != null) TextButton(onClick = viewModel::showLiveRoute) { Text("SHOW LIVE TRAIL", color = LeafDeep, fontWeight = FontWeight.Bold) }
                    state.historyError?.let { Text(it, color = Color(0xFFB3261E), fontSize = 11.sp) }
                    if (state.historyLoading && state.activityHistory.isEmpty()) CircularProgressIndicator(color = LeafDeep, modifier = Modifier.size(22.dp).padding(top = 6.dp))
                    if (!state.historyLoading && state.activityHistory.isEmpty() && state.historyError == null) Text("Finished trails will show up here after your first outing.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    state.activityHistory.forEach { outing ->
                        Row(Modifier.fillMaxWidth().clickable { viewModel.showActivityRoute(outing.id) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${outing.mode.replaceFirstChar { it.uppercase() }} · ${formatDistance(outing.verifiedDistanceM)}", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("${outing.startedAt.take(10)} · ${outing.durationSeconds / 60} min · +${outing.xpAwarded} XP", color = Muted, fontSize = 11.sp)
                            }
                            Text(if (state.selectedHistoryActivityId == outing.id) "SHOWING" else "ROUTE", color = LeafDeep, fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    if (state.historyHasMore) TextButton(onClick = { viewModel.loadMoreActivityHistory() }, enabled = !state.historyLoading) {
                        Text(if (state.historyLoading) "LOADING…" else "MORE TRAILS", color = LeafDeep, fontWeight = FontWeight.Bold)
                    }
                    if (state.routeLoading) CircularProgressIndicator(color = LeafDeep, modifier = Modifier.size(20.dp))
                }
            }
        }
        item { Text("GPS fixes are saved on this device first, then uploaded for server verification. Approximate local distance is not a reward.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun NearbyFindsStatus(state: StrideUiState, onRefresh: () -> Unit) {
    val canRefresh = state.activityStatus == "active" && state.lastLatitude != null && state.lastLongitude != null
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("NEARBY FINDS", color = LeafDeep, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            if (canRefresh) {
                TextButton(onClick = onRefresh, enabled = !state.nearbyLoading && !state.claimBusy) {
                    Text(if (state.nearbyLoading) "Refreshing…" else "Refresh")
                }
            }
        }
        val message = when {
            state.nearbyError != null -> "Couldn’t refresh finds. ${state.nearbyError}"
            state.activityStatus == "paused" -> "Resume the trail to update finds and claim."
            state.activityStatus != "active" -> "Start a trail to discover collectibles."
            state.lastLatitude == null || state.lastLongitude == null -> "Waiting for GPS. Enable precise location and try under open sky."
            state.remainingDistanceM != null && state.remainingDistanceM > 0 -> "${formatDistance(state.remainingDistanceM)} of verified travel to the next personal find."
            state.nearbyLoading && state.nearbySpawns.isEmpty() -> "Looking for collectibles…"
            state.nearbySpawns.isEmpty() && (state.pendingSamples > 0 || state.nextMilestoneDistanceM == null) -> "Waiting for your GPS points to sync."
            state.nearbySpawns.isEmpty() -> "No finds nearby yet. Keep recording to unlock one."
            else -> null
        }
        message?.let { Text(it, color = Muted, fontSize = 12.sp) }
    }
}

@Composable
private fun CollectibleImage(spawn: NearbySpawn) {
    val density = LocalDensity.current.density
    val appearance = spawn.marker()
    val image = remember(appearance, density) { appearance.bitmap(density).asImageBitmap() }
    Image(image, contentDescription = null, modifier = Modifier.size(40.dp))
}

private fun collectibleStatus(spawn: NearbySpawn, activityStatus: String?, verifiedDistanceM: Int): String? = when {
    spawn.locked || spawn.unavailableReason == "level_required" -> "Reach level ${spawn.minUserLevel} to claim."
    activityStatus != "active" || spawn.unavailableReason == "activity_required" -> "Record an active trail to claim."
    spawn.preview || spawn.unavailableReason == "distance_required" ||
        (spawn.available == null && verifiedDistanceM < spawn.requiredDistanceM) ->
        "${formatDistance((spawn.requiredDistanceM - verifiedDistanceM).coerceAtLeast(0))} of verified travel to unlock."
    spawn.unavailableReason == "outside_radius" -> "Get within ${spawn.claimRadiusM} m to claim."
    spawn.unavailableReason == "fresh_location_required" -> "Wait for a fresh, accurate GPS fix."
    spawn.unavailableReason == "stop_required" -> "Stop somewhere safe and wait for GPS to confirm."
    spawn.available == false -> "This find is unavailable right now."
    else -> null
}

@Composable
internal fun CollectibleDetails(
    spawn: NearbySpawn,
    activityStatus: String?,
    verifiedDistanceM: Int,
    busy: Boolean,
    claimError: String?,
    onClaim: () -> Unit,
    onClose: () -> Unit,
) {
    val rarity = spawn.marker().rarity
    val status = collectibleStatus(spawn, activityStatus, verifiedDistanceM)
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                CollectibleImage(spawn)
                Text(itemDisplayName(spawn.item))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${rarity.label} · ${if (spawn.personal) "Personal find" else "Shared find"}", color = Color(rarity.color), fontWeight = FontWeight.Bold)
                spawn.distanceM?.let { Text("${formatDistance(it.roundToInt())} away · Claim radius ${spawn.claimRadiusM} m") }
                Text(status ?: "Claim while stopped in a safe spot within ${spawn.claimRadiusM} m.")
                claimError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (status == null || busy) {
                TextButton(onClick = onClaim, enabled = !busy) {
                    Text(if (busy) "Claiming…" else "Claim find", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Close") } },
        containerColor = Color.White,
    )
}

@Composable
private fun NearbySpawnCard(spawn: NearbySpawn, activityStatus: String?, verifiedDistanceM: Int, onDetails: () -> Unit) {
    val rarity = spawn.marker().rarity
    Card(onClick = onDetails, shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            CollectibleImage(spawn)
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                Text(itemDisplayName(spawn.item), color = Ink, fontWeight = FontWeight.ExtraBold)
                Text(rarity.label, color = Color(rarity.color), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Text(collectibleStatus(spawn, activityStatus, verifiedDistanceM) ?: "Ready to claim", color = Muted, fontSize = 11.sp)
            }
            Text("Details", color = LeafDeep, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatDistance(meters: Int): String = if (meters >= 1_000) "${"%.2f".format(meters / 1_000.0)} km" else "$meters m"

@Composable
private fun TrailMapCard(state: StrideUiState, viewModel: StrideViewModel) {
    val uriHandler = LocalUriHandler.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val mapHeight = if (landscape) (configuration.screenHeightDp * 0.65f).coerceAtLeast(220f).dp
        else (configuration.screenHeightDp * 0.5f).coerceAtLeast(300f).dp
    val mapContent: @Composable (Modifier) -> Unit = { mapModifier ->
        TrailMap(
            route = state.routePoints,
            spawns = if (state.selectedHistoryActivityId == null) state.nearbySpawns else emptyList(),
            players = if (state.selectedHistoryActivityId == null) state.nearbyPlayers else emptyList(),
            currentLatitude = if (state.selectedHistoryActivityId == null) state.lastLatitude else null,
            currentLongitude = if (state.selectedHistoryActivityId == null) state.lastLongitude else null,
            styleUrl = com.stride.rpg.BuildConfig.MAP_STYLE_URL,
            routeKey = state.selectedHistoryActivityId?.let { "history:$it" } ?: "live:${state.activityId}",
            live = state.selectedHistoryActivityId == null,
            onSpawnSelected = { id ->
                state.nearbySpawns.firstOrNull { it.id == id }?.let(viewModel::requestSpawnClaim)
            },
            modifier = mapModifier.height(mapHeight),
        )
    }
    val mapDetails: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(com.stride.rpg.BuildConfig.MAP_ATTRIBUTION, color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f).clickable { uriHandler.openUri("https://www.openstreetmap.org/copyright") })
            Text("Report a map issue", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { uriHandler.openUri("https://www.openstreetmap.org/fixthemap") })
        }
        val legend = if (state.selectedHistoryActivityId == null) {
            "Blue dot: you · Green pins: nearby players · Shaped pins: collectibles"
        } else {
            "Green line: recorded route"
        }
        Text(legend, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
    Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
        if (landscape) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                mapContent(Modifier.weight(1f))
                Column(Modifier.weight(1f).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (state.selectedHistoryActivityId == null) "YOUR TRAIL" else "PAST TRAIL", color = LeafDeep, fontWeight = FontWeight.Black)
                    if (state.selectedHistoryActivityId == null) {
                        Text("${formatDistance(state.localDistanceM)} recorded", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("${formatDistance(state.verifiedDistanceM)} verified", color = Muted)
                    }
                    Text(if (state.selectedHistoryActivityId == null) "Pan to explore. Tap Follow location to return to your latest recorded GPS fix." else "Pan to explore. Tap Fit route to see the complete trail.", color = Muted, fontSize = 12.sp)
                    mapDetails()
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(8.dp)) {
                mapContent(Modifier.fillMaxWidth())
                mapDetails()
            }
        }
    }
}

@Composable
private fun NearbyPlayersPanel(state: StrideUiState, viewModel: StrideViewModel) {
    val user = state.user
    Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PLAYERS NEARBY", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Text("Meet your trail neighbors", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
                Switch(
                    checked = user?.shareNearby == true,
                    onCheckedChange = viewModel::setNearbyVisibility,
                    enabled = user != null && !state.nearbyVisibilityBusy,
                    modifier = Modifier.semantics { contentDescription = "Share approximate position with nearby players" },
                )
            }
            Text("When enabled, your position is shared as an approximate map pin while you record. You can turn this off anytime.", color = Muted, fontSize = 11.sp)
            if (state.activityStatus != "active") {
                Text("Start recording to find nearby players.", color = Muted, fontSize = 12.sp)
            } else if (state.nearbyPlayersError != null) {
                Text(state.nearbyPlayersError, color = Muted, fontSize = 12.sp)
            } else if (state.nearbyPlayers.isEmpty()) {
                Text("Nearby players appear here when they enable sharing and start recording.", color = Muted, fontSize = 12.sp)
            } else state.nearbyPlayers.forEach { person ->
                val friend = state.friends.friends.any { it.id == person.id }
                val sent = state.friends.pendingSent.any { it.id == person.id }
                val received = state.friends.pendingReceived.any { it.id == person.id }
                Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Sky.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                        Text(person.username.take(1).uppercase(), color = LeafDeep, fontWeight = FontWeight.Black)
                    }
                    Column(Modifier.weight(1f).clickable { viewModel.showPublicProfile(person.id) }.padding(horizontal = 10.dp)) {
                        Text(person.username, color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Level ${person.level} · about ${person.distanceM} m away", color = Muted, fontSize = 10.sp)
                    }
                    if (friend) {
                        Button(onClick = { viewModel.createBattle(person.id) }, enabled = !state.battleBusy, colors = ButtonDefaults.buttonColors(containerColor = Lavender, contentColor = Ink)) { Text("CHALLENGE", fontSize = 9.sp, fontWeight = FontWeight.Black) }
                    } else {
                        OutlinedButton(onClick = { if (received) viewModel.acceptFriend(person.id) else if (!sent) viewModel.requestFriend(person.id) }, enabled = !sent) {
                            Text(if (received) "ACCEPT" else if (sent) "SENT" else "ADD", fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeButton(label: String, mode: ActivityMode, selected: ActivityMode, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: (ActivityMode) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val active = mode == selected
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(if (active) Color(0xFFE2F7D5) else Color.White).border(1.dp, if (active) Leaf else Color(0xFFE3EAE0), RoundedCornerShape(18.dp)).clickable(enabled = enabled) { onClick(mode) }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (active) LeafDeep else Muted)
        Text(label, color = if (active) LeafDeep else Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CompanionScreen(state: StrideUiState, modifier: Modifier, viewModel: StrideViewModel) {
    val character = requireNotNull(state.character)
    val uriHandler = LocalUriHandler.current
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 18.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item {
            Text("YOUR LITTLE LEGEND", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
            Text("Growing together", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFE6F7D9))) {
                Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    BuddyPortrait(state.selectedStarter, Modifier.size(146.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(state.selectedStarter, color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text("Level ${character.level}", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp)); ProgressTrack(character.xpProgress())
                    Text("${character.xp} buddy XP", color = LeafDeep, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
                    Spacer(Modifier.height(15.dp))
                    Text("EQUIPPED", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.Start))
                    val equipmentText = character.equipment.entries.joinToString(" · ") { (slot, item) -> "$slot: ${itemDisplayName(item)}" }.ifBlank { "No armour equipped" }
                    val moveText = character.moves.toSortedMap().entries.joinToString(" · ") { (slot, item) -> "$slot: ${itemDisplayName(item)}" }.ifBlank { "No moves equipped" }
                    Text(equipmentText, color = Ink, fontSize = 12.sp, modifier = Modifier.align(Alignment.Start).padding(top = 6.dp))
                    Text(moveText, color = Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.Start).padding(top = 4.dp))
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Your trail pack", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold); Text("Cards and snacks saved to your account", color = Muted, fontSize = 12.sp) }
                TextButton(onClick = { viewModel.refreshInventory() }) { Text("REFRESH", color = LeafDeep, fontWeight = FontWeight.Black, fontSize = 10.sp) }
            }
        }
        state.inventoryError?.let { error -> item { Text(error, color = Color(0xFFB3261E), fontSize = 12.sp) } }
        if (state.inventoryLoading && state.inventory.isEmpty()) item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LeafDeep) } }
        if (!state.inventoryLoading && state.inventory.isEmpty()) item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Text("Your pack is empty. A verified outing can bring home a snack or card.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(18.dp))
            }
        }
        items(state.inventory, key = { it.item }) { entry -> InventoryCard(entry, state, viewModel) }
        item { Text("Pack items and equipment are loaded from your account.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text("Companion art: Twemoji", color = LeafDeep, fontSize = 10.sp, modifier = Modifier.clickable { uriHandler.openUri("https://github.com/jdecked/twemoji") })
                Text(" · ", color = Muted, fontSize = 10.sp)
                Text("CC BY 4.0", color = LeafDeep, fontSize = 10.sp, modifier = Modifier.clickable { uriHandler.openUri("https://creativecommons.org/licenses/by/4.0/") })
            }
        }
    }
}

@Composable
private fun InventoryCard(entry: InventoryEntry, state: StrideUiState, viewModel: StrideViewModel) {
    val equipped = state.character?.equipment?.containsValue(entry.item) == true || state.character?.moves?.containsValue(entry.item) == true
    var choosingSlot by remember(entry.item) { mutableStateOf(false) }
    if (choosingSlot) {
        AlertDialog(
            onDismissRequest = { choosingSlot = false },
            title = { Text("Equip ${itemDisplayName(entry.item)}") },
            text = {
                Column {
                    Text("Choose a slot. An existing item in that slot will be replaced.")
                    val slots = if (entry.type == "armour") listOf("head", "body", "legs") else (1..4).map { it.toString() }
                    slots.forEach { slot ->
                        val occupying = if (entry.type == "armour") state.character?.equipment?.get(slot) else state.character?.moves?.get(slot.toInt())
                        val slotName = if (entry.type == "armour") slot.replaceFirstChar { it.uppercase() } else "Move $slot"
                        TextButton(
                            onClick = {
                                choosingSlot = false
                                if (entry.type == "armour") viewModel.equip(entry.item, slot) else viewModel.equipMove(entry.item, slot.toInt())
                            },
                            enabled = state.inventoryBusyItem == null,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("$slotName · ${occupying?.let(::itemDisplayName) ?: "Empty"}") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingSlot = false }) { Text("CANCEL") } },
        )
    }
    Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tint = when (entry.type) { "food" -> Sun; "armour" -> Sky; else -> Lavender }
                Box(Modifier.size(45.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                    Icon(when (entry.type) { "food" -> Icons.Rounded.Favorite; "armour" -> Icons.Rounded.Shield; else -> Icons.Rounded.Waves }, null, tint = tint)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(itemDisplayName(entry.item), color = Ink, fontWeight = FontWeight.ExtraBold)
                    Text("${entry.type.replaceFirstChar { it.uppercase() }} · ${entry.quantity} owned · level ${entry.level}", color = Muted, fontSize = 11.sp)
                }
                if (equipped) Text("EQUIPPED", color = LeafDeep, fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                when {
                    entry.type == "food" && entry.quantity > 0 -> Button(onClick = { viewModel.feed(entry.item) }, enabled = state.inventoryBusyItem == null, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = LeafDeep)) { Text(if (state.inventoryBusyItem == entry.item) "FEEDING…" else "FEED PAL", fontSize = 10.sp, fontWeight = FontWeight.Black) }
                    entry.type == "armour" || entry.type == "move" -> {
                        val cost = if (entry.level == 0) 1 else 5 * entry.level
                        Button(onClick = { viewModel.upgrade(entry.item) }, enabled = entry.quantity >= cost && state.inventoryBusyItem == null, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = LeafDeep)) {
                            Text(if (entry.level == 0) "UNLOCK · $cost CARD" else "UPGRADE · $cost CARDS", fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                        if (entry.level > 0) OutlinedButton(onClick = { choosingSlot = true }, enabled = !equipped && state.inventoryBusyItem == null, modifier = Modifier.weight(1f)) { Text("CHOOSE SLOT", fontSize = 9.sp, fontWeight = FontWeight.Black) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BattleScreen(state: StrideUiState, modifier: Modifier, viewModel: StrideViewModel) {
    val battle = state.battle
    val userId = state.user?.id
    val deadlineMs = battle?.turnDeadline?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    var clockMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(battle?.id, battle?.status, deadlineMs) {
        while (deadlineMs != null && deadlineMs > System.currentTimeMillis()) {
            clockMs = System.currentTimeMillis()
            delay(1_000)
        }
        clockMs = System.currentTimeMillis()
        if (battle?.status == "active" && deadlineMs != null) {
            viewModel.refreshCurrentBattle()
        }
    }
    if (state.confirmSurrender) AlertDialog(
        onDismissRequest = viewModel::cancelSurrender,
        title = { Text("Leave this duel?") },
        text = { Text("The other player will be declared the winner.") },
        confirmButton = { TextButton(onClick = { viewModel.surrenderBattle() }) { Text("SURRENDER", color = Color(0xFFB3261E), fontWeight = FontWeight.Black) } },
        dismissButton = { TextButton(onClick = viewModel::cancelSurrender) { Text("KEEP PLAYING", color = LeafDeep) } },
        containerColor = Color.White,
    )
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("FRIENDLY DUEL", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
            Text("Play kind. Play clever.", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text("Server-run turns · 20 seconds per move", color = Muted, fontSize = 12.sp)
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth().padding(15.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("DUELS FOR YOU", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                            Text("Pick up where you left off.", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        TextButton(onClick = { viewModel.refreshBattleInbox() }) { Text("REFRESH", color = LeafDeep, fontWeight = FontWeight.Black) }
                    }
                    state.battleInboxError?.let { Text(it, color = Color(0xFFB3261E), fontSize = 11.sp) }
                    if (state.battleInboxLoading && state.battleInbox.isEmpty()) CircularProgressIndicator(color = LeafDeep, modifier = Modifier.size(20.dp))
                    if (!state.battleInboxLoading && state.battleInbox.isEmpty() && state.battleInboxError == null) Text("Your friend challenges will land here.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    state.battleInbox.forEach { inboxBattle ->
                        val opponentId = if (inboxBattle.playerOneId == userId) inboxBattle.playerTwoId else inboxBattle.playerOneId
                        val opponentName = inboxBattle.playerUsernames[opponentId]
                            ?: state.friends.friends.firstOrNull { it.id == opponentId }?.username
                            ?: "Friend"
                        val title = when {
                            inboxBattle.status == "pending" && inboxBattle.playerTwoId == userId -> "Invite from $opponentName"
                            inboxBattle.status == "pending" -> "Waiting for $opponentName"
                            inboxBattle.status == "active" && ((inboxBattle.turn % 2 == 0 && inboxBattle.playerOneId == userId) || (inboxBattle.turn % 2 == 1 && inboxBattle.playerTwoId == userId)) -> "Your turn vs $opponentName"
                            inboxBattle.status == "active" -> "Waiting on $opponentName"
                            inboxBattle.status == "cancelled" -> "Cancelled vs $opponentName"
                            inboxBattle.winnerId == userId -> "Won vs $opponentName"
                            else -> "Duel complete vs $opponentName"
                        }
                        Row(Modifier.fillMaxWidth().clickable { viewModel.loadBattle(inboxBattle.id) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(title, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("${inboxBattle.id.take(12)} · ${inboxBattle.status.uppercase()}", color = Muted, fontSize = 10.sp)
                            }
                            Text("OPEN", color = LeafDeep, fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    if (state.battleInboxHasMore) TextButton(onClick = { viewModel.loadMoreBattles() }, enabled = !state.battleInboxLoading) {
                        Text(if (state.battleInboxLoading) "LOADING…" else "MORE BATTLES", color = LeafDeep, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = state.battleIdInput, onValueChange = viewModel::setBattleIdInput, label = { Text("Battle code") }, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(15.dp))
                Button(onClick = { viewModel.loadBattle() }, enabled = !state.battleBusy, colors = ButtonDefaults.buttonColors(containerColor = LeafDeep)) { Text("OPEN", fontWeight = FontWeight.Black) }
            }
        }
        state.battleError?.let { error -> item { Text(error, color = Color(0xFFB3261E), fontSize = 12.sp) } }
        if (battle == null) item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFE9E5FB))) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.SportsKabaddi, null, tint = Lavender, modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(9.dp))
                    Text("Your next duel starts with a friend.", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                    Text("Find a friend in Crew, send a challenge, then share its code so they can join.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (battle != null) {
            item {
                Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFE9E5FB))) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(battle.status.uppercase(), color = Lavender, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                        Spacer(Modifier.height(5.dp))
                        val heading = when {
                            battle.status == "pending" && battle.playerTwoId == userId -> "Challenge received"
                            battle.status == "pending" -> "Challenge sent"
                            battle.status == "active" -> "Turn ${battle.turn + 1}"
                            battle.status == "cancelled" -> if (battle.endReason == "declined") "Challenge declined" else "Challenge cancelled"
                            battle.winnerId == userId -> if (battle.endReason.isNullOrBlank()) "You win!" else "You win · ${battle.endReason}"
                            else -> if (battle.endReason.isNullOrBlank()) "Duel complete" else "Duel complete · ${battle.endReason}"
                        }
                        Text(heading, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        val remaining = deadlineMs?.let { ((it - clockMs) / 1000).coerceAtLeast(0) }
                        if (battle.status == "active" && remaining != null) {
                            val myTurn = (battle.turn % 2 == 0 && battle.playerOneId == userId) || (battle.turn % 2 == 1 && battle.playerTwoId == userId)
                            Text(if (myTurn) "Your move · ${remaining}s left" else "Their move · ${remaining}s left", color = if (myTurn) LeafDeep else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("Share this code with your friend", color = Muted, fontSize = 11.sp)
                        SelectionContainer { Text(battle.id, color = LeafDeep, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(7.dp)) }
                        if (battle.status != "pending") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                val currentUserId = userId.orEmpty()
                                val opponentId = if (battle.playerOneId == currentUserId) battle.playerTwoId else battle.playerOneId
                                BattlePlayerCard("You", battle.hp[currentUserId].orZero(), battle.energy[currentUserId].orZero(), battle.snapshots[currentUserId]?.maxHp ?: 100, state.selectedStarter, Modifier.weight(1f))
                                Text("VS", color = Lavender, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp))
                                val opponent = battle.playerUsernames[opponentId]
                                    ?: state.friends.friends.firstOrNull { it.id == opponentId }?.username
                                    ?: "Friend"
                                val opponentBuddy = starterDisplayName(battle.snapshots[opponentId]?.characterType)
                                BattlePlayerCard(opponent, battle.hp[opponentId].orZero(), battle.energy[opponentId].orZero(), battle.snapshots[opponentId]?.maxHp ?: 100, opponentBuddy, Modifier.weight(1f))
                            }
                        }
                        if (battle.status == "pending" && battle.playerTwoId == userId) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                Button(onClick = { viewModel.acceptBattle() }, enabled = !state.battleBusy, modifier = Modifier.weight(1f).height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = Lavender, contentColor = Ink)) { Text("ACCEPT DUEL", fontWeight = FontWeight.Black) }
                                OutlinedButton(onClick = { viewModel.surrenderBattle() }, enabled = !state.battleBusy, modifier = Modifier.height(48.dp)) { Text("DECLINE", fontWeight = FontWeight.Bold) }
                            }
                        } else if (battle.status == "pending") {
                            Text("Waiting for your friend to accept.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                            TextButton(onClick = { viewModel.surrenderBattle() }, enabled = !state.battleBusy) { Text("CANCEL CHALLENGE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        }
                        if (battle.status == "active") {
                            val yourTurn = (battle.turn % 2 == 0 && battle.playerOneId == userId) || (battle.turn % 2 == 1 && battle.playerTwoId == userId)
                            Text(if (yourTurn) "Your turn. Pick a move." else "Waiting for the other player.", color = if (yourTurn) LeafDeep else Muted, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
                            if (yourTurn) {
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(top = 8.dp)) {
                                    Button(onClick = { viewModel.submitBattleAction("strike") }, enabled = !state.battleBusy, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = LeafDeep)) { Text("STRIKE", fontWeight = FontWeight.Black, fontSize = 10.sp) }
                                    Button(onClick = { viewModel.submitBattleAction("heavy") }, enabled = !state.battleBusy && battle.energy[userId.orEmpty()].orZero() >= 2, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink)) { Text("HEAVY · 2", fontWeight = FontWeight.Black, fontSize = 10.sp) }
                                    Button(onClick = { viewModel.submitBattleAction("guard") }, enabled = !state.battleBusy, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Sky, contentColor = Ink)) { Text("GUARD", fontWeight = FontWeight.Black, fontSize = 10.sp) }
                                }
                            }
                        }
                        if (battle.status == "active") TextButton(onClick = viewModel::requestSurrender) { Text("SURRENDER", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shield, null, tint = Sky, modifier = Modifier.size(26.dp))
                    Column(Modifier.padding(start = 12.dp)) { Text("A fair fight", color = Ink, fontWeight = FontWeight.ExtraBold); Text("Battle turns and results come from the server. Friendly matches use the same turn rules.", color = Muted, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun BattlePlayerCard(name: String, hp: Int, energy: Int, maxHp: Int, buddy: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BuddyPortrait(buddy, Modifier.size(74.dp))
        Text(name, color = Ink, fontWeight = FontWeight.Black, fontSize = 12.sp)
        Text("$hp HP · $energy energy", color = Muted, fontSize = 10.sp)
        ProgressTrack((hp.toFloat() / maxHp.coerceAtLeast(1)).coerceIn(0f, 1f))
    }
}

private fun Int?.orZero(): Int = this ?: 0

@Composable
private fun SocialScreen(state: StrideUiState, modifier: Modifier, viewModel: StrideViewModel) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 18.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("THE TRAIL CREW", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
            Text("Good miles, better company.", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
        }
        item { OutlinedTextField(value = state.friendSearchQuery, onValueChange = viewModel::setFriendSearchQuery, label = { Text("Find people by username") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) }
        state.socialError?.let { error -> item { Text(error, color = Color(0xFFB3261E), fontSize = 12.sp) } }
        if (state.friendSearchResults.isNotEmpty()) item { Text("MATCHING TRAILBLAZERS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp) }
        items(state.friendSearchResults, key = { "search:${it.id}" }) { person ->
            val connected = state.friends.friends.any { it.id == person.id }
            val sent = state.friends.pendingSent.any { it.id == person.id }
            val received = state.friends.pendingReceived.any { it.id == person.id }
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(person.username.take(1).uppercase(), color = Sky, fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.clip(CircleShape).background(Sky.copy(alpha = .15f)).padding(11.dp))
                    Column(Modifier.weight(1f).clickable { viewModel.showPublicProfile(person.id) }.padding(horizontal = 12.dp)) { Text(person.username, color = Ink, fontWeight = FontWeight.ExtraBold); Text("Level ${person.level}", color = Muted, fontSize = 11.sp) }
                    OutlinedButton(onClick = { if (received) viewModel.acceptFriend(person.id) else viewModel.requestFriend(person.id) }, enabled = !connected && !sent) { Text(if (connected) "FRIENDS" else if (received) "ACCEPT" else if (sent) "SENT" else "ADD", fontSize = 10.sp, fontWeight = FontWeight.Black) }
                }
            }
        }
        if (state.friends.pendingReceived.isNotEmpty()) item { Text("REQUESTS FOR YOU", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp) }
        items(state.friends.pendingReceived, key = { "pending:${it.id}" }) { person ->
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { viewModel.showPublicProfile(person.id) }) { Text(person.username, color = Ink, fontWeight = FontWeight.ExtraBold); Text("Wants to join your crew", color = Muted, fontSize = 11.sp) }
                    TextButton(onClick = { viewModel.rejectFriend(person.id) }) { Text("SKIP", color = Muted, fontWeight = FontWeight.Bold) }
                    Button(onClick = { viewModel.acceptFriend(person.id) }, colors = ButtonDefaults.buttonColors(containerColor = LeafDeep)) { Text("ACCEPT", fontSize = 10.sp, fontWeight = FontWeight.Black) }
                }
            }
        }
        if (state.friends.pendingSent.isNotEmpty()) item {
            Text("Waiting for ${state.friends.pendingSent.joinToString { it.username }} to accept your request.", color = Muted, fontSize = 11.sp)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your friends", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { viewModel.refreshSocial() }) { Text("REFRESH", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black) }
            }
        }
        if (state.friends.friends.isEmpty()) item { Text("Your crew is just getting started. Search by username above.", color = Muted, fontSize = 12.sp) }
        items(state.friends.friends, key = { "friend:${it.id}" }) { person ->
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFFE2F7D5)), contentAlignment = Alignment.Center) { Text(person.username.take(1).uppercase(), color = LeafDeep, fontWeight = FontWeight.Black) }
                    Column(Modifier.weight(1f).clickable { viewModel.showPublicProfile(person.id) }.padding(horizontal = 12.dp)) { Text(person.username, color = Ink, fontWeight = FontWeight.ExtraBold); Text("Level ${person.level}", color = Muted, fontSize = 11.sp) }
                    Button(onClick = { viewModel.createBattle(person.id) }, enabled = !state.battleBusy, colors = ButtonDefaults.buttonColors(containerColor = Lavender, contentColor = Ink)) { Text("CHALLENGE", fontSize = 9.sp, fontWeight = FontWeight.Black) }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Crew board", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { viewModel.setLeaderboardScope("friends") }) { Text("FRIENDS", color = if (state.leaderboardScope == "friends") LeafDeep else Muted, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                TextButton(onClick = { viewModel.setLeaderboardScope("all") }) { Text("ALL", color = if (state.leaderboardScope == "all") LeafDeep else Muted, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                TextButton(onClick = { viewModel.setLeaderboardType("fitness") }) { Text("FITNESS", color = if (state.leaderboardType == "fitness") LeafDeep else Muted, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                TextButton(onClick = { viewModel.setLeaderboardType("combat") }) { Text("DUEL", color = if (state.leaderboardType == "combat") LeafDeep else Muted, fontSize = 9.sp, fontWeight = FontWeight.Black) }
            }
        }
        if (state.leaderboard.isEmpty()) item { Text("No leaderboard entries yet.", color = Muted, fontSize = 12.sp) }
        items(state.leaderboard, key = { "rank:${it.id}" }) { row ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Color.White).padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#${row.rank}", color = LeafDeep, fontWeight = FontWeight.Black, modifier = Modifier.width(42.dp))
                Text(row.username, color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).clickable { viewModel.showPublicProfile(row.id) })
                Text("${row.score} ${if (state.leaderboardType == "fitness") "XP" else "rating"}", color = Muted, fontSize = 11.sp)
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1CD))) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Favorite, null, tint = Coral)
                    Text("  Exact routes stay private. Approximate nearby visibility is opt-in while recording.", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier = Modifier) {
    val size by animateFloatAsState(targetValue = 1f, label = "tile")
    Card(modifier = modifier, shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).then(Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = tint, modifier = Modifier.size((19 * size).dp))
            Text(value, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Black)
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProgressTrack(progress: Float) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(Color(0xFFD1E9C4))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(10.dp).clip(CircleShape).background(Leaf))
    }
}

@Composable
private fun BuddyPortrait(name: String, modifier: Modifier = Modifier) {
    val image = when (name) {
        "Bramble" -> com.stride.rpg.R.drawable.companion_bear
        "Pip" -> com.stride.rpg.R.drawable.companion_wolf
        else -> com.stride.rpg.R.drawable.companion_fox
    }
    androidx.compose.foundation.Image(painterResource(image), contentDescription = "$name, your Stride companion", modifier = modifier)
}
