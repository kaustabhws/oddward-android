package com.oddward.app.discovery

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.content.ActivityNotFoundException
import android.location.LocationManager
import android.provider.Settings
import androidx.core.location.LocationManagerCompat
import androidx.core.net.toUri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oddward.app.R
import com.oddward.app.account.AccountStage
import com.oddward.app.account.AccountViewModel
import com.oddward.app.ui.*
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene

@Composable fun DiscoveryHost(account: AccountViewModel, model: DiscoveryViewModel, onSignIn: () -> Unit,
    onSignOut: () -> Unit, onIntroComplete: () -> Unit,
    search: SearchViewModel = viewModel(factory = SearchViewModel.factory(LocalContext.current))) {
    val context = LocalContext.current
    val a = account.state; val signedIn = a.stage == AccountStage.Ready
    val s = model.state
    val density = LocalDensity.current
    val scroll = remember(density) { DockScrollConnection(with(density) { 28.dp.toPx() }, with(density) { 12.dp.toPx() }) }
    val homeList = rememberLazyListState()
    val searchList = rememberLazyListState()
    var searchFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(search.state.query, search.state.filters, search.state.kind) { searchList.scrollToItem(0) }
    val owner = if (signedIn) a.identity?.uid else null
    LaunchedEffect(owner) { search.bind(owner) }
    LaunchedEffect(s.locality, s.feedInterest, s.collection?.id) { homeList.scrollToItem(0); scroll.expand() }
    var adding by remember { mutableStateOf(false) }
    val gateway = remember(context) { AndroidLocationGateway(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val readAccess = {
        val manager = context.getSystemService(LocationManager::class.java)
        (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) to
            (manager != null && LocationManagerCompat.isLocationEnabled(manager))
    }
    val refreshAccess = { val (granted, enabled) = readAccess(); model.locationAccess(granted, enabled) }
    val autoLocate = {
        val current = model.state
        if (current.step == SetupStep.Location && current.locationOnboarding && current.locationGranted && current.locationEnabled &&
            current.locationStatus == null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) model.locate(gateway)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshAccess(); autoLocate() }
    LaunchedEffect(s.step, a.identity?.uid) { refreshAccess() }
    val openSettings: (String) -> Unit = { action ->
        try { context.startActivity(Intent(action).apply {
            if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) data = ("package:" + context.packageName).toUri()
        }) } catch (_: ActivityNotFoundException) { model.locationDenied() }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refreshAccess()
        if (granted) model.locate(gateway) else model.locationDenied()
    }
    val allow = {
        refreshAccess()
        if (model.state.locationGranted) model.locate(gateway)
        else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    LaunchedEffect(if (signedIn) a.identity?.uid else null, if (signedIn) a.account?.preferences else null) {
        val (granted, enabled) = readAccess()
        model.open(if (signedIn) a.identity?.uid else null, if (signedIn) a.account?.preferences else null, granted, enabled)
    }
    LaunchedEffect(s.step) { if (s.step == SetupStep.Done) onIntroComplete() }
    LaunchedEffect(s.step, s.locationOnboarding, s.locationGranted, s.locationEnabled) { autoLocate() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.cancelLocation() }
    DisposableEffect(s.step) { onDispose { if (s.step == SetupStep.Location) model.cancelLocation() } }
    val unchanged = s.preferences.setup_complete && s.preferences.interests.toSet() == s.interests && s.preferences.locality_slug == s.locality
    val waitingForSession = signedIn && !a.sessionConfirmed && !unchanged
    val saving = a.busy && a.sessionConfirmed
    val finish = {
        val current = model.state
        model.cancelLocation()
        if (current.preferences.setup_complete && current.preferences.interests.toSet() == current.interests && current.preferences.locality_slug == current.locality)
            if (current.step == SetupStep.Location) model.finishDeviceLocation() else model.cancelInterests()
        else if (signedIn) account.completeSetup(current.interests, current.locality, model::setupSaved) else model.guestComplete()
    }
    LaunchedEffect(s.step, s.locationOnboarding, s.locationStatus, s.locationBusy, saving, waitingForSession) {
        if (!saving && !waitingForSession && model.takeLocationCompletion()) finish()
    }
    val setupBack = {
        if (!saving) {
            if (s.preferences.setup_complete && s.locationOnboarding) finish()
            else if (s.preferences.setup_complete) model.cancelInterests() else model.backToInterests()
        }
    }
    if (s.step == SetupStep.Starting) { Box(Modifier.fillMaxSize().background(C.Porcelain)); return }
    if (s.step != SetupStep.Done) {
        BackHandler(s.step == SetupStep.Location || s.preferences.setup_complete) { setupBack() }
        AnimatedContent(s.step, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) }, label = "setup transition") { step ->
            if (step == SetupStep.Interests) InterestsScreen(s, saving, a.notice != null,
                model::toggleInterest, { if (s.preferences.setup_complete) finish() else model.chooseLocation() },
                if (s.preferences.setup_complete) setupBack else null,
                waitingForSession, if (waitingForSession && !a.busy) account::refresh else null)
            else LocationScreen(s, saving, a.notice != null, allow, finish, setupBack,
                { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }, { openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS) },
                waitingForSession, if (waitingForSession && !a.busy) account::refresh else null)
        }
        return
    }
    if (s.detailId != null) {
        BackHandler { model.closePlace() }
        PlaceDetailScreen(s, model)
        return
    }
    if (search.state.active && search.state.owner == (owner ?: "guest") && s.collection == null) {
        AnimatedContent(search.state.draft != null, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "search filters transition") { filters ->
            if (filters) SearchFiltersScreen(search, s.localities)
            else SearchScreen(search, searchList, searchFocus, { searchFocus = false }, model::showPlace, model::openCollection)
        }
        return
    }
    BackHandler(adding || s.collection != null || s.tab != MainTab.Home) {
        when { adding -> adding = false; s.tab != MainTab.Home -> model.select(MainTab.Home); else -> model.closeCollection() }
    }
    GlassScene(Modifier.fillMaxSize(), background = {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            DiscoveryHeader(s.localities.find { it.slug == (s.collection?.locality_slug ?: s.locality) }?.name ?: "Guwahati", !signedIn || a.sessionConfirmed, model::chooseLocation)
            AnimatedContent(if (adding) null else s.tab, modifier = Modifier.weight(1f), transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "destination transition") { tab ->
                when (tab) {
                    MainTab.Home -> HomeContent(s, model, homeList, scroll,
                        { searchFocus = true; search.open() }, { searchFocus = false; search.open(filters = true) })
                    MainTab.You -> Column(Modifier.fillMaxSize().background(C.Porcelain).nestedScroll(scroll)
                        .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(top = 16.dp, bottom = 130.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        Eyebrow(a.account?.display_name ?: stringResource(R.string.nav_you))
                        Heading(stringResource(R.string.you_title))
                        Copy(stringResource(if (signedIn) R.string.you_account_body else R.string.you_guest_body))
                        if (signedIn && !a.sessionConfirmed) {
                            Copy(stringResource(if (a.busy) R.string.session_rechecking else R.string.session_cached_body))
                            if (!a.busy) TextAction(stringResource(R.string.retry), account::refresh)
                        }
                        val editable = !a.busy && (!signedIn || a.sessionConfirmed)
                        SolidButton(stringResource(R.string.you_interests), model::editInterests, enabled = editable)
                        SolidButton(stringResource(R.string.you_location), model::chooseLocation, background = C.Paper, color = C.Ink, enabled = editable)
                        if (signedIn) {
                            SolidButton(stringResource(R.string.you_edit_name), account::editProfile, background = C.Paper, color = C.Ink, enabled = editable)
                            TextAction(stringResource(R.string.you_signout), onSignOut)
                        } else SolidButton(stringResource(R.string.you_signin), onSignIn)
                    }
                    else -> BoundaryContent(tab) { adding = false; model.select(MainTab.Home) }
                }
            }
        }
    }, controls = {
        DiscoveryDock(s.tab, scroll.compact, { tab -> adding = false; scroll.expand(); model.select(tab) },
            { adding = true; scroll.expand() }, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 4.dp))
    })
}

@Composable private fun DiscoveryHeader(city: String, locationEnabled: Boolean, onLocation: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("discovery-header").padding(horizontal = 22.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Brand(Modifier.testTag("discovery-brand"))
        Spacer(Modifier.weight(1f))
        TextAction(city, onLocation, Modifier.testTag("discovery-city"), enabled = locationEnabled)
    }
}
