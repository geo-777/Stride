package com.stride.rpg.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Trophy
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.stride.rpg.model.xpProgress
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
        StarterPicker(error = state.errorMessage, onChoose = { name -> viewModel.chooseStarter(name) })
        return
    }

    Scaffold(
        containerColor = CanvasColor,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { TrailNavigation(state.destination, viewModel::navigate) },
    ) { insets ->
        when (state.destination) {
            Destination.HOME -> HomeScreen(state, Modifier.padding(insets), onStart = { viewModel.navigate(Destination.EXPLORE) }, onBag = viewModel::openInventory)
            Destination.EXPLORE -> ActivityScreen(state, Modifier.padding(insets), viewModel)
            Destination.COMPANION -> CompanionScreen(state, Modifier.padding(insets), viewModel::openInventory)
            Destination.BATTLE -> BattleScreen(Modifier.padding(insets))
            Destination.SOCIAL -> SocialScreen(Modifier.padding(insets))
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
        Triple(Destination.SOCIAL, "Crew", Icons.Rounded.Trophy),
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
private fun StarterPicker(error: String?, onChoose: (String) -> Unit) {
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
            Spacer(Modifier.height(25.dp))
        }
        items(listOf("Moss" to "The curious fox", "Bramble" to "The steady bear", "Pip" to "The bold wolf")) { (name, note) ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp).clickable { onChoose(name) },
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
        }
    }
}

@Composable
private fun HomeScreen(state: StrideUiState, modifier: Modifier, onStart: () -> Unit, onBag: () -> Unit) {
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
                        Text("Preview pack", color = Ink, fontWeight = FontWeight.ExtraBold)
                        Text("Sample items · inventory sync not connected", color = Muted, fontSize = 12.sp)
                    }
                    Text("OPEN", color = LeafDeep, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        item { Text("Activity totals will appear here after tracking and history sync are connected.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun ActivityScreen(state: StrideUiState, modifier: Modifier, viewModel: StrideViewModel) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true || results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val notificationGranted = Build.VERSION.SDK_INT < 33 || results[Manifest.permission.POST_NOTIFICATIONS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (locationGranted && notificationGranted) {
            viewModel.continueAfterPermission()
        } else viewModel.setActivityPermissionError("Location and activity notification permissions are needed to record your route. You can change them in Settings.")
    }

    fun requestTrackingPermissions(resume: Boolean = false) {
        val permissions = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (resume) viewModel.markResumeAfterPermission()
        permissionLauncher.launch(permissions.toTypedArray())
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 16.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item {
            Text("THE NEIGHBORHOOD", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
            Text("Choose your kind of trail", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Black)
            Text("Location is used only while you record. Your live route is private.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        item { TrailMapCard() }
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
                    state.activityError?.let { error -> Text(error, color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                    Spacer(Modifier.height(14.dp))
                    val requestLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    Button(
                        onClick = {
                            when {
                                state.activityStatus in setOf("finishing", "pausing", "resuming") -> Unit
                                state.activityPaused -> if (requestLocation) requestTrackingPermissions(resume = true) else viewModel.resumeActivity()
                                state.activityActive -> viewModel.pauseActivity()
                                requestLocation || (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) -> requestTrackingPermissions()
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
        item { Text("GPS fixes are saved on this device first, then uploaded for server verification. Approximate local distance is not a reward.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    }
}

private fun formatDistance(meters: Int): String = if (meters >= 1_000) "${"%.2f".format(meters / 1_000.0)} km" else "$meters m"

@Composable
private fun TrailMapCard() {
    Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFE9F2E1))) {
        Box(Modifier.fillMaxWidth().height(225.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val road = Color(0xFFD5E1CD)
                val path1 = Path().apply { moveTo(size.width * .06f, size.height * .68f); cubicTo(size.width * .33f, size.height * .45f, size.width * .38f, size.height * .9f, size.width * .98f, size.height * .23f) }
                val path2 = Path().apply { moveTo(size.width * .22f, -10f); cubicTo(size.width * .3f, size.height * .32f, size.width * .75f, size.height * .33f, size.width * .84f, size.height * 1.1f) }
                drawPath(path1, Color.White, style = Stroke(width = 18f, cap = StrokeCap.Round))
                drawPath(path1, road, style = Stroke(width = 3f, cap = StrokeCap.Round))
                drawPath(path2, Color.White, style = Stroke(width = 13f, cap = StrokeCap.Round))
                drawPath(path2, road, style = Stroke(width = 2f, cap = StrokeCap.Round))
                listOf(Offset(size.width * .14f, size.height * .25f), Offset(size.width * .72f, size.height * .2f), Offset(size.width * .64f, size.height * .72f), Offset(size.width * .92f, size.height * .56f)).forEachIndexed { index, point ->
                    val color = if (index == 2) Sun else Leaf
                    drawCircle(Color.White, radius = 20f, center = point)
                    drawCircle(color, radius = 15f, center = point)
                    drawCircle(Color.White, radius = 4f, center = point)
                }
                drawCircle(Color(0x333B8F08), 22f, Offset(size.width * .45f, size.height * .54f))
                drawCircle(LeafDeep, 9f, Offset(size.width * .45f, size.height * .54f))
                drawCircle(Color.White, 3f, Offset(size.width * .45f, size.height * .54f))
            }
            Row(Modifier.align(Alignment.TopStart).padding(14.dp).clip(RoundedCornerShape(30.dp)).background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Map, null, tint = LeafDeep, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("PARK LOOP", color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            Text("Preview map · demo pins", color = Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp))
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
private fun CompanionScreen(state: StrideUiState, modifier: Modifier, onInventory: () -> Unit) {
    val character = requireNotNull(state.character)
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
                    Text("COMBAT STATS · PREVIEW", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.Start))
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        StatTile("100", "heart", Icons.Rounded.Favorite, Coral, Modifier.weight(1f))
                        StatTile("12", "guard", Icons.Rounded.Shield, Sky, Modifier.weight(1f))
                        StatTile("4", "moves", Icons.Rounded.Waves, Lavender, Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Your trail pack", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold); Text("Cards, snacks & keepsakes", color = Muted, fontSize = 12.sp) }
                Text("PREVIEW", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFFE2F7D5)).padding(horizontal = 10.dp, vertical = 7.dp))
            }
        }
        items(listOf(Triple("Berry bun", "Snack · +20 trail XP", Sun), Triple("Fern guard", "Guard card · uncommon", Sky), Triple("Pounce", "Move card · ready to equip", Lavender))) { (title, detail, tint) ->
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.clickable(onClick = onInventory)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(tint.copy(alpha = .18f)), contentAlignment = Alignment.Center) { Icon(if (title.contains("bun")) Icons.Rounded.Favorite else if (title.contains("guard")) Icons.Rounded.Shield else Icons.Rounded.Waves, null, tint = tint) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(title, color = Ink, fontWeight = FontWeight.ExtraBold); Text(detail, color = Muted, fontSize = 11.sp) }
                    Text("SAMPLE", color = Muted, fontWeight = FontWeight.Black, fontSize = 9.sp)
                }
            }
        }
        item { Text("All items and combat stats above are sample content, not saved in your account. Inventory sync is not connected yet.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun BattleScreen(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text("FRIENDLY DUEL", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
        Text("Play kind. Play clever.", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFE9E5FB))) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { BuddyPortrait("Moss", Modifier.size(102.dp)); Text("YOU", color = Ink, fontWeight = FontWeight.Black) }
                    Text("VS", color = Lavender, fontSize = 21.sp, fontWeight = FontWeight.Black)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { BuddyPortrait("Bramble", Modifier.size(102.dp)); Text("FRIEND", color = Ink, fontWeight = FontWeight.Black) }
                }
                Spacer(Modifier.height(14.dp))
                Text("A tiny arena, a big high five.", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text("Battles are turn-based. Your buddy's gear is saved when a duel begins.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = Lavender, contentColor = Ink)) { Text("DUEL PREVIEW", fontWeight = FontWeight.Black, letterSpacing = .8.sp) }
            }
        }
        Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, null, tint = Sky, modifier = Modifier.size(28.dp))
                Column(Modifier.padding(start = 12.dp)) { Text("A fair fight", color = Ink, fontWeight = FontWeight.ExtraBold); Text("Same turn timer, no surprise power-ups. Friendly matches don't affect rank.", color = Muted, fontSize = 12.sp) }
            }
        }
        Spacer(Modifier.weight(1f))
        Text("Battle service is a visual preview and isn't connected yet.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SocialScreen(modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 18.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("THE TRAIL CREW", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
            Text("Good miles, better company.", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
        }
        item {
            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = Leaf, contentColor = Ink)) { Text("FRIEND SEARCH PREVIEW", fontWeight = FontWeight.Black) }
        }
        item { Text("SAMPLE CREW · NOT YOUR FRIENDS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.padding(top = 3.dp)) }
        items(listOf(Triple("You", "2.4 km · 3 good days", LeafDeep), Triple("Ari", "3.1 km · 2 good days", Sky), Triple("Niko", "1.8 km · 4 good days", Coral))) { (name, detail, tint) ->
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = .15f)), contentAlignment = Alignment.Center) { Text(name.take(1), color = tint, fontWeight = FontWeight.Black, fontSize = 18.sp) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(name, color = Ink, fontWeight = FontWeight.ExtraBold); Text(detail, color = Muted, fontSize = 11.sp) }
                    if (name == "You") Icon(Icons.Rounded.Star, null, tint = Sun) else Text("CHEER", color = LeafDeep, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        item {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1CD))) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Favorite, null, tint = Coral)
                    Text("  Your crew sees weekly totals, never your live location or route endpoints.", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item { Text("Sample crew · profiles and leaderboards are not connected yet.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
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

/** Small original geometric pal portrait; an intentional placeholder until licensed sprites are selected. */
@Composable
private fun BuddyPortrait(name: String, modifier: Modifier = Modifier) {
    val fur = when (name) { "Bramble" -> Color(0xFF9A6948); "Pip" -> Color(0xFF8A7CC7); else -> Color(0xFFDA8748) }
    val inner = when (name) { "Bramble" -> Color(0xFFEBC9A4); "Pip" -> Color(0xFFDAD3FB); else -> Color(0xFFF4C59A) }
    Canvas(modifier.aspectRatio(1f)) {
        val unit = size.minDimension
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawCircle(Color(0x22709A52), unit * .48f, Offset(cx, cy + unit * .02f))
        val earL = Path().apply { moveTo(cx - unit*.28f, cy - unit*.12f); lineTo(cx - unit*.34f, cy - unit*.47f); quadraticTo(cx-unit*.05f, cy-unit*.42f, cx-unit*.05f, cy-unit*.15f); close() }
        val earR = Path().apply { moveTo(cx + unit*.28f, cy - unit*.12f); lineTo(cx + unit*.34f, cy - unit*.47f); quadraticTo(cx+unit*.05f, cy-unit*.42f, cx+unit*.05f, cy-unit*.15f); close() }
        drawPath(earL, fur); drawPath(earR, fur)
        drawPath(Path().apply { moveTo(cx-unit*.25f, cy-unit*.19f); lineTo(cx-unit*.29f, cy-unit*.38f); quadraticTo(cx-unit*.12f, cy-unit*.34f, cx-unit*.1f, cy-unit*.18f); close() }, inner)
        drawPath(Path().apply { moveTo(cx+unit*.25f, cy-unit*.19f); lineTo(cx+unit*.29f, cy-unit*.38f); quadraticTo(cx+unit*.12f, cy-unit*.34f, cx+unit*.1f, cy-unit*.18f); close() }, inner)
        drawCircle(fur, unit*.34f, Offset(cx, cy+unit*.04f))
        drawCircle(inner, unit*.22f, Offset(cx, cy+unit*.13f))
        drawCircle(Ink, unit*.025f, Offset(cx-unit*.13f, cy+unit*.03f))
        drawCircle(Ink, unit*.025f, Offset(cx+unit*.13f, cy+unit*.03f))
        drawCircle(Ink, unit*.035f, Offset(cx, cy+unit*.13f))
        drawLine(Ink, Offset(cx, cy+unit*.16f), Offset(cx-unit*.045f, cy+unit*.20f), unit*.012f, cap = StrokeCap.Round)
        drawLine(Ink, Offset(cx, cy+unit*.16f), Offset(cx+unit*.045f, cy+unit*.20f), unit*.012f, cap = StrokeCap.Round)
        drawCircle(Color.White.copy(alpha = .8f), unit*.035f, Offset(cx-unit*.20f, cy-unit*.04f))
    }
}
