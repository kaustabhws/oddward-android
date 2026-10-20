package com.oddward.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.view.WindowCompat
import com.oddward.app.account.AccountMode
import com.oddward.app.account.AccountScreen
import com.oddward.app.account.AccountViewModel
import com.oddward.app.account.AccountStage
import com.oddward.app.account.AccountJourneyScreen
import com.oddward.app.discovery.DiscoveryHost
import com.oddward.app.discovery.DiscoveryViewModel
import com.oddward.app.discovery.LocalDiscoverySettings
import com.oddward.app.discovery.SearchViewModel
import com.oddward.app.onboarding.GuestEntryScreen
import com.oddward.app.onboarding.OnboardingScreen
import com.oddward.app.onboarding.WelcomeScreen

enum class EntryScreen { Welcome, Discover, Stories, SignIn, SignUp, Reset, Guest }

@Composable
fun OddwardApp(model: AccountViewModel = viewModel(factory = AccountViewModel.factory(LocalContext.current)),
    discovery: DiscoveryViewModel = viewModel(factory = DiscoveryViewModel.factory(LocalContext.current)),
    search: SearchViewModel = viewModel(factory = SearchViewModel.factory(LocalContext.current))) {
    val context = LocalContext.current
    val runtime = remember(context) { com.oddward.app.offline.OfflineRuntime.get(context) }
    val uid = model.state.identity?.uid
    LaunchedEffect(uid, model.state.sessionConfirmed) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runtime.activate(uid, model.state.sessionConfirmed) } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { runtime.schedule() }
    com.oddward.app.offline.OfflineHost(runtime, uid) { OddwardContent(model, discovery, search) }
}

@Composable
private fun OddwardContent(model: AccountViewModel = viewModel(factory = AccountViewModel.factory(LocalContext.current)),
    discovery: DiscoveryViewModel = viewModel(factory = DiscoveryViewModel.factory(LocalContext.current)),
    search: SearchViewModel = viewModel(factory = SearchViewModel.factory(LocalContext.current))) {
    val context = LocalContext.current
    val settings = remember(context) { LocalDiscoverySettings(context) }
    var routes by rememberSaveable { mutableStateOf(listOf(if (settings.introSeen()) EntryScreen.Guest.name else EntryScreen.Welcome.name)) }
    val current = EntryScreen.valueOf(routes.last())
    val activity = LocalActivity.current
    val state = model.state
    LaunchedEffect(Unit) { model.start() }
    LaunchedEffect(state.identity?.uid) { if (state.identity == null) discovery.clear() }
    var previousOwner by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.identity?.uid) {
        if (previousOwner != null && state.identity == null) search.clear()
        previousOwner = state.identity?.uid
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (state.stage in listOf(AccountStage.VerifyEmail, AccountStage.Ready, AccountStage.Connection)) model.refresh()
    }
    val offline = com.oddward.app.offline.LocalOffline.current
    var confirmSignOut by remember(state.identity?.uid) { mutableStateOf(false) }
    fun completeSignOut() { com.oddward.app.offline.OfflineRuntime.get(context).signOut(); search.clear(); discovery.clear(); routes = listOf(EntryScreen.Welcome.name); model.signOut() }
    fun signOut() {
        if (offline?.state?.let { it.edits.isNotEmpty() || it.hasDraft } == true) confirmSignOut = true else completeSignOut()
    }
    if (confirmSignOut) com.oddward.app.offline.PendingSignOutDialog({ confirmSignOut = false }, { confirmSignOut = false; completeSignOut() })
    if (state.stage == AccountStage.Ready || (state.stage == AccountStage.Entry && current == EntryScreen.Guest)) {
        SideEffect { activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).apply {
            isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true
        } } }
        DiscoveryHost(model, discovery, { routes = routes + EntryScreen.SignIn.name }, ::signOut, settings::markIntroSeen, search)
        return
    }
    if (state.stage != AccountStage.Entry && !(state.stage == AccountStage.Ready && current == EntryScreen.Guest)) {
        val journeyBack = {
            when {
                state.stage == AccountStage.Ready -> routes = listOf(EntryScreen.Guest.name)
                state.stage == AccountStage.Profile && state.account?.display_name != null -> model.cancelProfile()
                else -> Unit
            }
        }
        BackHandler { journeyBack() }
        SideEffect { activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).apply {
            isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true
        } } }
        AccountJourneyScreen(model, journeyBack, ::signOut, { routes = listOf(EntryScreen.Guest.name) })
        return
    }
    val darkChrome = current == EntryScreen.Welcome || current == EntryScreen.SignIn
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !darkChrome
                isAppearanceLightNavigationBars = current != EntryScreen.Welcome
            }
        }
    }
    fun navigate(screen: EntryScreen) { routes = routes + screen.name }
    fun back() { if (routes.size > 1) routes = routes.dropLast(1) }
    fun switchAccount(screen: EntryScreen) {
        routes = routes.dropLastWhile { it in listOf(EntryScreen.SignIn.name, EntryScreen.SignUp.name, EntryScreen.Reset.name) } + screen.name
    }
    BackHandler(routes.size > 1) {
        if (current in listOf(EntryScreen.SignIn, EntryScreen.SignUp, EntryScreen.Reset)) model.signOut()
        back()
    }
    when (current) {
        EntryScreen.Welcome -> WelcomeScreen(
            onStart = { navigate(EntryScreen.Discover) },
            onSignIn = { navigate(EntryScreen.SignIn) },
            onGuest = { navigate(EntryScreen.Guest) },
        )
        EntryScreen.Discover -> OnboardingScreen(0,
            onNext = { navigate(EntryScreen.Stories) }, onSkip = { navigate(EntryScreen.SignUp) })
        EntryScreen.Stories -> OnboardingScreen(1,
            onNext = { navigate(EntryScreen.SignUp) }, onSkip = { navigate(EntryScreen.SignUp) })
        EntryScreen.Guest -> GuestEntryScreen(signedIn = state.stage == AccountStage.Ready) { routes = listOf(EntryScreen.Welcome.name) }
        EntryScreen.SignIn, EntryScreen.SignUp, EntryScreen.Reset -> AccountScreen(
            mode = when (current) {
                EntryScreen.SignIn -> AccountMode.SignIn
                EntryScreen.SignUp -> AccountMode.SignUp
                else -> AccountMode.Reset
            },
            onBack = { model.signOut(); back() },
            onSignIn = { if (!state.busy) { model.clearForm(); switchAccount(EntryScreen.SignIn) } },
            onSignUp = { if (!state.busy) { model.clearForm(); switchAccount(EntryScreen.SignUp) } },
            onReset = { if (!state.busy) { model.clearForm(); navigate(EntryScreen.Reset) } },
            model = model,
        )
    }
}
