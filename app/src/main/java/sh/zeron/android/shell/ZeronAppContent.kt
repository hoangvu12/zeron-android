package sh.zeron.android.shell

import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.BackHandler
import sh.zeron.android.design.modalLayerBackground
import sh.zeron.android.design.ModalLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import sh.zeron.android.ZeronApplication
import sh.zeron.android.auth.OrgPicker
import sh.zeron.android.onboarding.OnboardingHost
import sh.zeron.android.core.FontGate
import sh.zeron.android.design.FontGateHost
import sh.zeron.android.design.ProvideFeedback
import sh.zeron.android.design.ZeronTheme
import sh.zeron.android.sessions.LocalRowActions
import sh.zeron.android.shell.tablet.LocalShowSidebar
import sh.zeron.android.shell.tablet.Sidebar
import sh.zeron.android.voice.LocalVoiceController
import sh.zeron.android.voice.LocalVoiceStage
import sh.zeron.android.voice.VoiceHost
import sh.zeron.android.voice.VoiceStageHost
import sh.zeron.android.voice.VoiceStagePresenter

/**
 * The real app content wiring (android-ui-parity #35) — the only place
 * that touches the neighbour tickets' composables:
 *
 * `ZeronTheme(appearance)` (01 — the appearance value is ticket 96's
 * `Prefs.appearance` flow) → [SystemBarsEffect] →
 * [AppearanceWindowEffect] (96: the window background follows the launch
 * colour of the effective appearance) → `ProvideFeedback`
 * (05, once, at the root) → `FontGateHost` (03, the flow — a late
 * `FontGate.fail` recomposes to the fatal screen) → the root presentation
 * registry + `RouterHooks` provider (32; 76/95 assign the
 * implementations) → [RootHosts] (the overlay host stack, 14–19/31, with
 * 42's app-scoped toaster and `LocalRowActions`) → [AppRoot].
 *
 * `LocalAppRouter` is **not** provided here: each shell provides its own
 * (32 phone, 106 tablet). Ticket 36's hooks also live here (outside
 * `AppRoot`): the hub's welcome-root tracking over `rootState.kind`, and
 * each shell's router attached/detached after its first frame through
 * [DeepLinkRouterEffect]. Ticket 108's [ShellStateScope] (35's
 * `shellScope` inside `AppRoot`) owns the hoisted shell state both shells
 * read.
 */
@Composable
fun ZeronAppContent(app: ZeronApplication, rootState: AppRootState) {
    // 36: the deep-link hub follows the root the cross-fade is heading
    // to (its `kind`), never composition lifetimes — during the 350 ms
    // fade both roots are composed but links are already dropped on the
    // welcome target. `kind == null` (Loading/CoreFailed) reports `false`
    // with no router attached, so cold-start links stay held.
    val hub = app.deepLinks
    LaunchedEffect(rootState) {
        snapshotFlow { rootState.kind }.collect { kind ->
            hub.showingWelcomeRoot(kind == RootKind.Welcome)
        }
    }
    // 96's preference flow: the DataStore-backed appearance, `System` until
    // the first disk read (the platform's own persisted per-app mode has
    // already covered the splash), then the stored choice.
    val appearance by app.appearance.collectAsState()
    ZeronTheme(appearance) { // 01 (ProvideReduceMotion 04, ProvideGlass 07 inside)
        SystemBarsEffect(ZeronTheme.isDark)
        // 96: the DecorView background keeps the effective launch colour,
        // so an in-place switch never shows the stale window background
        // through a whole-tree redraw.
        AppearanceWindowEffect(ZeronTheme.isDark)
        ProvideFeedback { // 05: once, at the root
            // The flow, not the snapshot: a late FontGate.fail (ticket
            // 60's loaders) recomposes this to the fatal screen.
            val fontStatus by FontGate.statusFlow.collectAsState()
            FontGateHost(fontStatus) { // 03: keep this wrapper
                val presentations = remember { RootPresentations() }
                CompositionLocalProvider(LocalRouterHooks provides app.routerHooks) { // 32: one per app root
                    RootHosts(
                        presentations,
                        toaster = app.appToaster, // 42's app-scoped toaster
                        alerts = app.appAlerts, // android-next#04's app-scoped alert state
                    ) { // 42's app-scoped toaster
                        // 42's row actions, provided inside the root
                        // ToastHost so every screen can write and the
                        // toasts land in the root host.
                        // #61: voice for every entry point, and the stage over the app.
                        val voiceStage = remember { VoiceStagePresenter() }
                        CompositionLocalProvider(
                            LocalRowActions provides app.rowActions,
                            // iOS 1.0.2: the row gestures follow Activity.
                            sh.zeron.android.sessions.LocalActivityOn provides app.prefs.activityOn,
                            LocalVoiceController provides app.voice,
                            LocalVoiceStage provides voiceStage,
                        ) {
                            // #15: "Choose an organization" over whatever started the sign-in.
                            OrgPicker(app.authSession)
                            // #60: the call's prompt, screen wake, haptics and failure toast.
                            VoiceHost(app.voice, app.appToaster)
                            Box(Modifier.fillMaxSize()) {
                                // #63: the app under the call stage, onboarding
                                // or the debug welcome page is hidden from
                                // TalkBack while one of them is up.
                                val onboardingUp by app.onboarding.screen.collectAsState()
                                val welcomeUp by app.debugWelcome.collectAsState()
                                val covered = voiceStage.showing || onboardingUp != null || welcomeUp
                                Box(Modifier.fillMaxSize().then(sh.zeron.android.design.modalBackground(overlayUp = covered))) {
                                    AppRootContent(
                                        app = app,
                                        rootState = rootState,
                                        presentations = presentations,
                                    )
                                }
                                // #61: the call stage, over the shell and under
                                // onboarding; its transcript button opens the chat.
                                VoiceStageHost(app.voice, voiceStage) { chatId ->
                                    app.deepLinks.submit(DeepLink.OpenChat(chatId))
                                }
                                // #17: onboarding over the root (Welcome before
                                // signing in, the shell after); the root swap
                                // under it never shows.
                                OnboardingHost(app)
                                // #63: the debug `welcome` route's page.
                                val debugWelcome by app.debugWelcome.collectAsState()
                                if (debugWelcome) DebugWelcomeOverlay(onClose = app::closeDebugWelcome)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * [AppRoot] with the app's slots wired.
 *
 * 108: [ShellStateScope] wraps both shell slots inside the root (35's
 * `shellScope`), so 106's hoisted block — the split state, the sidebar
 * state, the phone-router slot, the settings slot and the tablet router —
 * now lives there (created once, surviving every Phone ↔ Split switch),
 * and the slots below only **read** it through [LocalShellStates].
 * `isCollapsed` has exactly one writer (the scope's `SideEffect`); the
 * scope's `onDispose` releases every hoisted session when the shell layer
 * itself leaves composition.
 */
@Composable
private fun AppRootContent(
    app: ZeronApplication,
    rootState: AppRootState,
    presentations: RootPresentations,
) {
    val input by app.rootInput.collectAsState()
    AppRoot(
        input = input,
        state = rootState,
        presentations = presentations,
        // #17: Get started cross-dissolves into onboarding (appearance, or
        // sync when this phone has seen it); sign-in (#15) runs from there.
        welcome = { WelcomeScreen(onGetStarted = app.onboarding::getStarted) },
        // 108: the shell-state scope above the Phone ↔ Split switch (35's
        // `shellScope`). Everything the two shells share — 26's tab state,
        // 33's split state, 105's sidebar, 106's slots and tablet router —
        // is remembered inside it, so the open session's NavEntry and the
        // phone router survive the switch, and the carry-over owns what
        // moves across it.
        shellScope = { shellKind, content -> ShellStateScope(shellKind, content) },
        phone = {
            // 108: the hoisted shell state, read through the scope's local.
            val s = LocalShellStates.current
            s.saveable.SaveableStateProvider("phone") {
                // 36: the phone router (32's `onRouter` — the
                // `window.rootViewController as? AppRouter` port) is attached
                // after the shell's first frame, never during its composition.
                // The shell state is the scope's — the Sessions stack survives
                // the Phone ↔ Split round trip (one `MainTabState`, like iOS's
                // one `MainTabController`). 106/108: `presence` forwards the tab
                // shell's session appear/close into the carry-over through
                // 106's `tabPresence`, and the slot keeps the router for the
                // tablet router's collapsed delegation.
                var phoneRouter by remember { mutableStateOf<AppRouter?>(null) }
                // #63: the folded inspector's sheet hides the tab shell
                // from TalkBack while it is up.
                ModalLayer {
                Box(Modifier.fillMaxSize()) {
                    MainTabShell(
                        state = s.tabs,
                        modifier = modalLayerBackground(),
                        presence = s.presence,
                        onRouter = { router -> phoneRouter = router; s.phoneSlot.attach(router) },
                    )
                    // #45: folded with the inspector open, it rides along as a
                    // sheet over the tab shell (with a Close).
                    InspectorSheet(s.inspector, s.tablet, phoneRouter ?: AppRouter.Noop)
                }
                }
                phoneRouter?.let { DeepLinkRouterEffect(app.deepLinks, it) }
                // 106: the slot drops the phone router when this shell leaves
                // (the 840 dp expand cancels its scope, together with this
                // slot's disposal), so a collapsed delegation keeps the latest
                // call pending for the fresh shell instead of calling a dead
                // router.
                DisposableEffect(phoneRouter) {
                    val attached = phoneRouter
                    onDispose { attached?.let { s.phoneSlot.detach(it) } }
                }
            }
        },
        split = {
            // 108: the hoisted shell state, read through the scope's local.
            val s = LocalShellStates.current
            s.saveable.SaveableStateProvider("split") {
                CompositionLocalProvider(LocalAppRouter provides s.tabletRouter) {
                    // 104: the presenter must be created INSIDE this provider —
                    // it captures currentCompositionLocalContext, so the card's
                    // rows reach this router. The split registers it in the
                    // settings slot while composed.
                    val presenter = rememberSettingsDialogPresenter()
                    DisposableEffect(presenter) {
                        s.settingsSlot.presenter = presenter
                        onDispose {
                            if (s.settingsSlot.presenter === presenter) s.settingsSlot.presenter = null
                        }
                    }
                    // 36: the split's router attached after its first frame,
                    // like the phone slot's.
                    DeepLinkRouterEffect(app.deepLinks, s.tabletRouter)
                    // #45 (iOS `followInspector`): another session came up —
                    // the open panel follows it.
                    val inspectorPresenter = remember(s) { InspectorPresenter(s.inspector, s.tablet) }
                    val showSidebar: () -> Unit = remember(s) { { s.tablet.sidebarVisible = true } }
                    LaunchedEffect(s) {
                        snapshotFlow { s.tablet.currentChatId }.collect { id -> id?.let { s.inspector.follow(it) } }
                    }
                    SplitRoot(
                        shell = s.tablet,
                        sidebar = { shown ->
                            // 105: the sidebar pane (its rows read
                            // `s.tablet.currentChatId` for the highlight);
                            // 107: the bottom toolbar fills the slot — gear
                            // (Settings), ⋯ (the options menu bound to the
                            // sidebar's own stack) and the accent +.
                            Sidebar(
                                state = s.sidebar,
                                currentChatId = s.tablet.currentChatId,
                                shown = shown,
                                toolbar = { stack -> SidebarToolbar(stack) },
                                onHide = { s.tablet.sidebarVisible = false },
                            )
                        },
                        // 106: the pane renders the router's persistent detail
                        // stack — the slot's DetailRoot argument is ignored on
                        // purpose (the stack is the source of truth; 33 step 5:
                        // no NavStack, no key(detailGeneration) here).
                        detail = { _ ->
                            // #45: sessions beside the sidebar present their
                            // companions in the inspector column.
                            CompositionLocalProvider(
                                LocalCompanionsPresenter provides inspectorPresenter,
                                LocalShowSidebar provides showSidebar.takeIf { !s.tablet.sidebarVisible },
                            ) {
                                TabletDetailHost(s.tabletRouter.detailStack)
                            }
                        },
                        router = s.tabletRouter,
                        inspector = s.inspector,
                        inspectorContent = { InspectorHost(s.inspector, s.tablet, s.tabletRouter) },
                    )
                }
            }
        },
    )
}

/**
 * The debug `welcome` route (#63, iOS presents `SignInViewController`
 * full screen over the root): the Welcome page over the shell, signed in
 * all along. It takes every touch; Back or "Get started" closes it — the
 * real flow (onboarding, sign-in) belongs to the signed-out root.
 */
@Composable
private fun DebugWelcomeOverlay(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    WelcomeScreen(
        onGetStarted = onClose,
        modifier = Modifier
            .testTag("debug-welcome")
            .pointerInput(Unit) { detectTapGestures { } },
    )
}
