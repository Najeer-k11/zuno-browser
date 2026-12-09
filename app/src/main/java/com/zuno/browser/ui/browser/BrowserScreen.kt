package com.zuno.browser.ui.browser

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.zuno.browser.browser.BrowserStore
import com.zuno.browser.browser.PermKind
import com.zuno.browser.browser.SitePermissionPrompt
import com.zuno.browser.browser.Tab
import com.zuno.browser.browser.Workspace
import com.zuno.browser.data.BrowserSettings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Switch
import androidx.compose.material.icons.rounded.Close
import com.zuno.browser.engine.GeckoEngine
import com.zuno.browser.ui.BigActionButton
import com.zuno.browser.ui.SettingIcon
import com.zuno.browser.ui.elasticClickable
import com.zuno.browser.ui.glass
import com.zuno.browser.ui.luminousElasticClickable
import com.zuno.browser.ui.isAppDark
import com.zuno.browser.ui.settings.SettingsScreen
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoView
import kotlin.math.roundToInt

/** Workspace sheet target: null = closed, [creating] = new. */
private data class WorkspaceEdit(val existing: Workspace?)

@Composable
fun ZunoRoot(
    store: BrowserStore,
    settings: BrowserSettings,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
) {
    if (!settings.onboarded) {
        com.zuno.browser.ui.onboarding.Onboarding(settings, onUpdate) { onUpdate { it.copy(onboarded = true) } }
        return
    }
    BrowserScreen(store, settings, onUpdate)
}

@Composable
fun BrowserScreen(
    store: BrowserStore,
    settings: BrowserSettings,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dark = isAppDark()

    var showSidebar by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf<Tab?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSiteInfo by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var revealOrigin by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val reveal = remember { Animatable(1f) }
    var seenPrivate by remember { mutableStateOf(store.privateMode) }
    LaunchedEffect(store.privateMode) {
        if (seenPrivate == store.privateMode) return@LaunchedEffect
        seenPrivate = store.privateMode
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
    }
    var showSettings by remember { mutableStateOf(false) }
    var libraryOpen by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var showQrScan by remember { mutableStateOf(false) }
    var showPasswords by remember { mutableStateOf(false) }
    var libraryInitial by remember { mutableStateOf(LibraryTab.BOOKMARKS) }
    fun openLibrary(t: LibraryTab) { libraryInitial = t; libraryOpen = true }
    var tabActions by remember { mutableStateOf<Tab?>(null) }
    var wsEdit by remember { mutableStateOf<WorkspaceEdit?>(null) }
    var finding by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findResult by remember { mutableStateOf(0 to 0) }

    val tab = store.selectedTab
    val fullscreen = store.fullscreen
    val inPip = store.inPip
    val customTab = store.customTabActive
    val splitTab = store.tabs.firstOrNull { it.id == store.splitTabId && it.id != tab?.id }
    val shieldOn = settings.adBlock
    val showStart = tab == null || tab.isBlank || tab.showHome

    // Gecko follows the in-app theme for prefers-color-scheme.
    LaunchedEffect(dark) {
        GeckoEngine.runtime.settings.setPreferredColorScheme(if (dark) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT)
    }

    // Immersive mode for fullscreen video.
    LaunchedEffect(fullscreen) {
        val window = activity?.window ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Dock visibility (Zen compact mode): 1 = shown, 0 = tucked away below the screen.
    val dockShown = remember { Animatable(1f) }
    val showDock = { scope.launch { dockShown.animateTo(1f, spring(dampingRatio = .72f, stiffness = 420f)) } }
    val hideDock = { scope.launch { dockShown.animateTo(0f, spring(dampingRatio = .9f, stiffness = 380f)) } }
    DisposableEffect(settings.compactMode) {
        store.onScroll = { dy ->
            when {
                !settings.compactMode -> Unit
                dy == Int.MIN_VALUE -> if (dockShown.targetValue < 1f) showDock()
                dy > 14 -> if (dockShown.targetValue > 0f) hideDock()
                dy < -14 -> if (dockShown.targetValue < 1f) showDock()
            }
        }
        onDispose { store.onScroll = null }
    }
    LaunchedEffect(tab?.id, tab?.url, settings.compactMode) { showDock() }

    // Media started but notifications are off: ask now, so the media controls can appear.
    val notifPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        com.zuno.browser.media.MediaHub.permissionHandled()
        if (!granted) store.message("Allow notifications to get media controls")
    }
    val needsPermission = com.zuno.browser.media.MediaHub.needsNotificationPermission
    LaunchedEffect(needsPermission) {
        if (needsPermission && android.os.Build.VERSION.SDK_INT >= 33) notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    // Gecko site permissions: bridge Android runtime requests into the activity-result launcher.
    val androidPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val req = store.androidPermissionRequest
        store.androidPermissionRequest = null
        req?.callback?.invoke(results)
    }
    LaunchedEffect(store.androidPermissionRequest) {
        store.androidPermissionRequest?.let { androidPermLauncher.launch(it.permissions) }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { store.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(store.openDownloadsCounter) {
        if (store.openDownloadsCounter > 0) showDownloads = true
    }

    // One-time suggestion to add uBlock Origin: Zuno Shield only covers common ad networks.
    var showUboPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(settings.uboPrompted) {
        if (settings.uboPrompted) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        GeckoEngine.listUserExtensions { list ->
            if (list.any { it.id == GeckoEngine.UBO_ID }) onUpdate { it.copy(uboPrompted = true) } else showUboPrompt = true
        }
    }
    if (showUboPrompt) {
        val close = { showUboPrompt = false; onUpdate { it.copy(uboPrompted = true) } }
        com.zuno.browser.ui.ExpressiveDialog(
            onDismiss = close,
            title = "Block more ads",
            icon = androidx.compose.material.icons.Icons.Outlined.Extension,
            text = "Zuno Shield blocks common ad networks. For the strongest blocking of in-page ads, pop-ups and video ads, add uBlock Origin, the free open-source blocker from Mozilla's add-on store. You can remove it any time in Settings.",
            confirmLabel = "Add uBlock Origin",
            onConfirm = {
                close()
                store.message("Installing uBlock Origin…")
                GeckoEngine.installUBlockOrigin { r -> store.message(r.fold({ "$it installed" }, { "Couldn't install: ${it.message}" })) }
            },
            dismissLabel = "Not now",
        )
    }

    // GeckoView instance (kept for the life of the screen).
    var geckoView by remember { mutableStateOf<GeckoView?>(null) }

    fun screenshot(fullPage: Boolean) {
        val view = geckoView ?: run { store.message("Page isn't loaded yet"); return }
        val req = if (fullPage) view.captureFullPage() else view.capturePixels()
        req.accept(
            { bmp -> if (bmp != null) store.saveScreenshot(bmp) else store.message("Couldn't capture screenshot") },
            { store.message("Couldn't capture screenshot") },
        )
    }

    // App lock: framework biometric prompt (no extra dependency); locked state lives here so
    // the overlay can cover the browser until the user authenticates.
    fun canBiometricAuth(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 28) return false
        val act = activity ?: return false
        val bm = act.getSystemService(android.hardware.biometrics.BiometricManager::class.java) ?: return false
        val authenticators = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
            android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
        return bm.canAuthenticate(authenticators) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
    }

    fun promptBiometric() {
        val act = activity ?: return
        if (android.os.Build.VERSION.SDK_INT < 28) return
        val executor = androidx.core.content.ContextCompat.getMainExecutor(act)
        val builder = android.hardware.biometrics.BiometricPrompt.Builder(act)
            .setTitle("Unlock Zuno")
            .setSubtitle("Confirm it's you to continue")
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
        }
        builder.build().authenticate(
            android.os.CancellationSignal(),
            executor,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) {
                    locked = false
                }
            },
        )
    }

    LaunchedEffect(locked) { if (locked) promptBiometric() }
    LaunchedEffect(Unit) { if (settings.appLock && canBiometricAuth()) locked = true }
    // GeckoView's SurfaceView is destroyed while the app is in the background; on return Gecko
    // only repainted part of it (the rest stayed black). Normally we pause the session with the
    // activity, which forces a full composite on resume. A tab playing media is kept active instead
    // (background play), and gets re-attached to the view on return to force the repaint.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val currentSettings by androidx.compose.runtime.rememberUpdatedState(settings)
    DisposableEffect(lifecycleOwner) {
        var pausedOnStop: org.mozilla.geckoview.GeckoSession? = null
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    store.downloads.foreground = false
                    val s = store.selectedTab?.session
                    val keepPlaying = currentSettings.backgroundPlay && com.zuno.browser.media.MediaHub.isPlaying(s)
                    if (s != null && !keepPlaying) {
                        if (!currentSettings.backgroundPlay) com.zuno.browser.media.MediaHub.pause()
                        s.setActive(false)
                        pausedOnStop = s
                    } else pausedOnStop = null
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    store.downloads.foreground = true
                    if (currentSettings.appLock && canBiometricAuth()) locked = true
                    val s = store.selectedTab?.session
                    val view = geckoView
                    if (s != null && pausedOnStop === s) {
                        s.setActive(true)
                    } else if (s != null && view != null && view.session === s) {
                        view.releaseSession()
                        view.setSession(s)
                    }
                    pausedOnStop = null
                    view?.post { view.requestLayout(); view.invalidate() }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val navInset = WindowInsets.navigationBars
    val reservePx = with(density) { BAR_RESERVE.roundToPx() + navInset.getBottom(this) }
    LaunchedEffect(geckoView, reservePx, fullscreen) { geckoView?.setDynamicToolbarMaxHeight(if (fullscreen) 0 else reservePx) }
    LaunchedEffect(geckoView) {
        androidx.compose.runtime.snapshotFlow { dockShown.value }.collect { v ->
            // Clipping is relative to the dynamic-toolbar max height: 0 = dock fully shown,
            // -max = dock fully hidden (fixed-bottom page elements drop to the screen edge).
            geckoView?.setVerticalClipping(-(reservePx * (1f - v)).roundToInt())
        }
    }

    fun toggleShieldForSite(t: Tab) {
        val host = t.host
        if (host.isBlank()) return
        val allowed = store.isAllowlisted(t.url)
        onUpdate { s -> s.copy(allowlist = if (allowed) s.allowlist.filterNot { host == it || host.endsWith(".$it") }.toSet() else s.allowlist + host) }
        store.message(if (allowed) "Shield on for $host" else "Shield paused for $host")
        scope.launch { kotlinx.coroutines.delay(250); t.session?.reload() }
    }

    BackHandler {
        when {
            locked -> Unit
            showSiteInfo -> showSiteInfo = false
            libraryOpen -> libraryOpen = false
            showPasswords -> showPasswords = false
            showSettings -> showSettings = false
            searchOpen -> searchOpen = false
            finding -> { finding = false; tab?.let { store.clearFind(it) } }
            showSidebar -> showSidebar = false
            fullscreen -> store.exitFullscreen()
            splitTab != null -> store.clearSplit()
            customTab -> { store.closeCustomTab(); activity?.finish() }
            store.goBack() -> Unit
            else -> activity?.moveTaskToBack(true)
        }
    }

    Box(Modifier.fillMaxSize().background(cs.background)) {
        // 1. Web content.
        val bgArgb = cs.background.toArgb()
        Box(Modifier.fillMaxSize().then(if (fullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars))) {
            if (splitTab != null && !fullscreen) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val landscape = maxWidth > maxHeight
                    Box(Modifier.fillMaxSize()) {
                        if (landscape) {
                            Row(Modifier.fillMaxSize()) {
                                GeckoPane(tab?.session, store.sessionVersion, bgArgb, Modifier.weight(1f).fillMaxHeight()) { geckoView = it }
                                Box(Modifier.width(3.dp).fillMaxHeight().background(cs.primary.copy(alpha = .35f)))
                                GeckoPane(splitTab.session, store.sessionVersion, bgArgb, Modifier.weight(1f).fillMaxHeight())
                            }
                        } else {
                            Column(Modifier.fillMaxSize()) {
                                GeckoPane(tab?.session, store.sessionVersion, bgArgb, Modifier.weight(1f).fillMaxWidth()) { geckoView = it }
                                Box(Modifier.height(3.dp).fillMaxWidth().background(cs.primary.copy(alpha = .35f)))
                                GeckoPane(splitTab.session, store.sessionVersion, bgArgb, Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                        Box(
                            Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(cs.errorContainer)
                                .elasticClickable { store.clearSplit() }
                                .semantics { contentDescription = "Exit split view" },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, null, tint = cs.onErrorContainer, modifier = Modifier.size(20.dp)) }
                    }
                }
            } else {
                GeckoPane(tab?.session, store.sessionVersion, bgArgb, Modifier.fillMaxSize()) { geckoView = it }
            }
        }

        // 2. Start page for blank tabs / empty workspaces.
        AnimatedVisibility(showStart && !inPip && splitTab == null && !customTab, enter = fadeIn(tween(220)), exit = fadeOut(tween(160))) {
            StartPage(
                store = store,
                blockedTotal = settings.blockedTotal,
                shieldOn = shieldOn,
                // The homepage reuses the tab behind it, except pinned tabs (those get a new tab).
                onSearch = { search = tab?.takeIf { !it.essential }; searchOpen = true },
                onOpen = { store.selectTab(it) },
                onTabActions = { tabActions = it },
            )
        }

        // 3. Wavy progress under the status bar.
        val loading = tab?.loading == true && !showStart && !fullscreen && !inPip
        val progress by animateFloatAsState((tab?.progress ?: 0) / 100f, tween(260), label = "progress")
        AnimatedVisibility(
            loading,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(400)),
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 6.dp),
        ) {
            LinearWavyProgressIndicator(progress = { progress.coerceAtLeast(.05f) }, modifier = Modifier.fillMaxWidth().height(10.dp))
        }

        // 4. Dock / find bar.
        if (!fullscreen && !inPip && !customTab) {
            val hiddenPx = with(density) { (BAR_HEIGHT + 24.dp).roundToPx() + navInset.getBottom(this) }
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .offset { IntOffset(0, ((1f - dockShown.value) * hiddenPx).roundToInt()) }
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = BAR_GAP),
            ) {
                AnimatedContent(
                    finding,
                    transitionSpec = { (fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = .8f, stiffness = 420f)) { it / 2 }) togetherWith fadeOut(tween(120)) },
                    label = "dockMode",
                ) { isFinding ->
                    if (isFinding && tab != null) {
                        FindBar(
                            query = findQuery,
                            onQuery = { q -> findQuery = q; store.findInPage(tab, q) { c, t -> findResult = c to t } },
                            current = findResult.first, total = findResult.second,
                            onPrev = { store.findInPage(tab, findQuery, backwards = true) { c, t -> findResult = c to t } },
                            onNext = { store.findInPage(tab, findQuery) { c, t -> findResult = c to t } },
                            onClose = { finding = false; store.clearFind(tab) },
                        )
                    } else {
                        BrowserDock(
                            tab = tab?.takeIf { !it.showHome },
                            tabCount = store.modeTabs.size,
                            shieldOn = shieldOn && tab?.let { !store.isAllowlisted(it.url) } != false,
                            onTabs = { showSidebar = true },
                            onAddress = { search = tab?.takeIf { (!it.isBlank && !it.showHome) || (it.showHome && !it.essential) }; searchOpen = true },
                            onShield = { if (tab != null && !tab.isBlank) showSiteInfo = true else showMenu = true },
                            onMenu = { showMenu = true },
                            onNewTab = { search = null; searchOpen = true },
                            onSwipeTab = { dir ->
                                val list = store.modeTabs
                                val i = list.indexOf(tab)
                                list.getOrNull(if (i < 0) 0 else i + dir)?.let { store.selectTab(it) }
                            },
                        )
                    }
                }
            }
        }

        // 5. Toasts (glass pills, see ZunoToast) sit above the dock.
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = BAR_RESERVE + 10.dp, start = 16.dp, end = 16.dp),
        ) { data -> ZunoToast(data.visuals.message) }

        // 6. Zen sidebar.
        SidebarOverlay(
            open = showSidebar,
            onClose = { showSidebar = false },
        ) {
            TabSidebar(
                store = store,
                onSelect = { store.selectTab(it); showSidebar = false },
                onNewTab = { search = null; searchOpen = true; showSidebar = false },
                onTabActions = { tabActions = it },
                onAddWorkspace = { wsEdit = WorkspaceEdit(null) },
                onEditWorkspace = { wsEdit = WorkspaceEdit(it) },
                onSettings = { showSettings = true },
                onPrivateChipAt = { revealOrigin = it },
                onLibrary = { openLibrary(LibraryTab.BOOKMARKS) },
            )
        }

        // 6b. Private-mode reveal: a soft circle of the new mode's colour expands from the mask chip.
        if (reveal.value < 1f) {
            val tint = cs.primary
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val o = revealOrigin ?: androidx.compose.ui.geometry.Offset(size.width / 2f, size.height)
                val maxR = kotlin.math.hypot(maxOf(o.x, size.width - o.x), maxOf(o.y, size.height - o.y))
                val p = reveal.value
                drawCircle(tint.copy(alpha = .32f * (1f - p)), radius = maxR * p, center = o)
                drawCircle(tint.copy(alpha = .5f * (1f - p)), radius = maxR * p, center = o, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6.dp.toPx() * (1f - p)))
            }
        }

        // 7. Address / new tab.
        AnimatedVisibility(
            searchOpen,
            enter = slideInVertically(spring(dampingRatio = .82f, stiffness = 380f)) { it / 5 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it / 6 } + fadeOut(tween(180)),
        ) {
            SearchOverlay(store, editing = search, onDismiss = { searchOpen = false })
        }

        // 8. Settings slides in from the right.
        AnimatedVisibility(
            showSettings,
            enter = slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { it },
            exit = slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { it },
        ) {
            SettingsScreen(store, settings, onUpdate, onBack = { showSettings = false }, onOpenLibrary = { openLibrary(it) }, onOpenPasswords = { showPasswords = true })
        }

        // 9. Library slides in from the right, like Settings.
        AnimatedVisibility(
            libraryOpen,
            enter = slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { it },
            exit = slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { it },
        ) {
            LibraryScreen(store, initial = libraryInitial, onBack = { libraryOpen = false })
        }

        // 10. Passwords slide in from the right, like Settings and Library.
        AnimatedVisibility(
            showPasswords,
            enter = slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { it },
            exit = slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { it },
        ) {
            PasswordsScreen(store, onBack = { showPasswords = false })
        }
    }

    // Sheets and dialogs.
    if (showMenu) {
        MenuSheet(
            store = store,
            tab = tab,
            shieldOn = shieldOn,
            onToggleShieldForSite = { tab?.let { toggleShieldForSite(it) } },
            onFind = { showMenu = false; findQuery = ""; findResult = 0 to 0; finding = true },
            onSettings = { showMenu = false; showSettings = true },
            onDownloads = { showMenu = false; showDownloads = true },
            onNewPrivate = { showMenu = false; store.switchPrivateMode(!store.privateMode) },
            onDismiss = { showMenu = false },
            onLibrary = { showMenu = false; openLibrary(it) },
            onScreenshot = { fullPage -> showMenu = false; screenshot(fullPage) },
            onScanQr = { showMenu = false; showQrScan = true },
        )
    }
    if (showSiteInfo && tab != null) {
        SiteInfoSheet(
            store = store,
            tab = tab,
            shieldOn = shieldOn,
            onToggleShield = { toggleShieldForSite(tab) },
            onSettings = { showSiteInfo = false; showSettings = true },
            onDismiss = { showSiteInfo = false },
        )
    }
    if (showDownloads) DownloadsSheet(store) { showDownloads = false }
    tabActions?.let { t -> TabActionsSheet(store, t) { tabActions = null } }
    wsEdit?.let { e ->
        WorkspaceSheet(
            existing = e.existing,
            canDelete = store.workspaces.size > 1,
            onSave = { name, icon ->
                if (e.existing == null) store.addWorkspace(name, icon) else store.editWorkspace(e.existing.id, name, icon)
                wsEdit = null
            },
            onDelete = { e.existing?.let { store.deleteWorkspace(it.id) }; wsEdit = null },
            onDismiss = { wsEdit = null },
        )
    }
    store.contextMenu?.let { req -> ContextMenuSheet(store, req) { store.contextMenu = null } }
    store.prompt?.let { p -> PromptHost(p) { if (store.prompt === p) store.prompt = null } }
    store.permissionPrompt?.let { p ->
        SitePermissionDialog(p) { allowed, remember ->
            store.permissionPrompt = null
            p.respond(allowed, remember)
        }
    }
    store.pendingLogin?.let { p ->
        com.zuno.browser.ui.ExpressiveDialog(
            onDismiss = { store.dismissPendingLogin() },
            icon = Icons.Outlined.Lock,
            title = "Save login?",
            text = "Save ${p.username.ifBlank { "this login" }} for ${p.host} in your encrypted vault? Zuno will fill it next time you visit.",
            confirmLabel = "Save",
            dismissLabel = "Never",
            onConfirm = { store.savePendingLogin() },
        )
    }
    if (showQrScan) {
        QrScanSheet(
            onDismiss = { showQrScan = false },
            onResult = { text ->
                showQrScan = false
                if (text.startsWith("http")) store.newTab(text) else store.submit(text, newTab = true)
            },
        )
    }

    if (locked) {
        Box(
            Modifier.fillMaxSize().background(cs.background).windowInsetsPadding(WindowInsets.statusBars),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Box(
                    Modifier.size(84.dp).clip(androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Lock, null, Modifier.size(40.dp), tint = cs.onPrimaryContainer) }
                Spacer(Modifier.height(20.dp))
                Text("Zuno is locked", style = MaterialTheme.typography.titleLargeEmphasized, color = cs.onSurface)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Unlock with your fingerprint, face, or device PIN",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                BigActionButton("Unlock", { promptBiometric() }, Modifier.width(220.dp))
            }
        }
    }
}

/** Scrim + glass panel sliding in from the left, spring-driven; drag the scrim left to close. */
@Composable
private fun SidebarOverlay(open: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = isAppDark()
    val progress = remember { Animatable(0f) }
    var drag by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(open) {
        drag = 0
        progress.animateTo(if (open) 1f else 0f, if (open) spring(dampingRatio = .8f, stiffness = 380f) else spring(dampingRatio = 1f, stiffness = 520f))
    }
    if (!open && progress.value == 0f) return
    val scrimAlpha by animateFloatAsState(if (open) .42f else 0f, tween(260), label = "scrim")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = minOf(maxWidth * .88f, 420.dp)
        val widthPx = with(LocalDensity.current) { panelWidth.toPx() }
        Box(
            Modifier.fillMaxSize().background(cs.scrim.copy(alpha = scrimAlpha))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .pointerInput("drag") {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (drag < -widthPx * .25f) onClose()
                            else scope.launch { drag = 0 }
                        },
                    ) { change, amount ->
                        change.consume()
                        drag = (drag + amount.roundToInt()).coerceIn(-widthPx.roundToInt(), 0)
                    }
                },
        )
        val panelShape = RoundedCornerShape(topEnd = 32.dp, bottomEnd = 32.dp)
        Box(
            Modifier.width(panelWidth).fillMaxHeight()
                .graphicsLayer { translationX = -widthPx * (1f - progress.value) + drag }
                .clip(panelShape)
                // Opaque base: the web page must not bleed through the tab list.
                .background(if (dark) cs.surfaceContainer else cs.surfaceContainerLow)
                .glass(panelShape, if (dark) cs.surfaceContainer.copy(alpha = .97f) else cs.surfaceContainerLow.copy(alpha = .97f), .88f, shadowElevation = 24.dp),
        ) { content() }
    }
}

/** Expressive prompt for a site asking to use the camera, microphone, location, and so on. */
@Composable
private fun SitePermissionDialog(prompt: SitePermissionPrompt, onChoose: (allowed: Boolean, remember: Boolean) -> Unit) {
    var remember by remember(prompt) { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    com.zuno.browser.ui.ExpressiveDialog(
        onDismiss = { onChoose(false, remember) },
        icon = permKindIcon(prompt.kinds.first()),
        title = "${prompt.host} wants access",
        text = "Allow this site to use the following?",
        confirmLabel = "Allow",
        dismissLabel = "Block",
        onConfirm = { onChoose(true, remember) },
    ) {
        Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            prompt.kinds.forEach { kind ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .055f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingIcon(permKindIcon(kind))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(kind.label, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                        Text(permKindDescription(kind), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .luminousElasticClickable(shape = RoundedCornerShape(20.dp), onClick = { remember = !remember })
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingIcon(Icons.Outlined.History)
                Spacer(Modifier.width(14.dp))
                Text("Remember for this site", style = MaterialTheme.typography.titleMedium, color = cs.onSurface, modifier = Modifier.weight(1f))
                Switch(checked = remember, onCheckedChange = { remember = it })
            }
        }
    }
}

private fun permKindIcon(kind: PermKind): androidx.compose.ui.graphics.vector.ImageVector = when (kind) {
    PermKind.CAMERA -> Icons.Outlined.PhotoCamera
    PermKind.MICROPHONE -> Icons.Outlined.Mic
    PermKind.LOCATION -> Icons.Outlined.LocationOn
    PermKind.NOTIFICATIONS -> Icons.Outlined.Notifications
    PermKind.STORAGE -> Icons.Outlined.Storage
}

private fun permKindDescription(kind: PermKind): String = when (kind) {
    PermKind.CAMERA -> "Take photos and record video"
    PermKind.MICROPHONE -> "Record audio"
    PermKind.LOCATION -> "Know your location"
    PermKind.NOTIFICATIONS -> "Show notifications"
    PermKind.STORAGE -> "Store more data on this device"
}

/** One GeckoView pane bound to [session]; reattaches whenever [version] or the session changes. */
@Composable
private fun GeckoPane(
    session: org.mozilla.geckoview.GeckoSession?,
    version: Int,
    bgArgb: Int,
    modifier: Modifier = Modifier,
    onView: ((GeckoView) -> Unit)? = null,
) {
    AndroidView(
        factory = { ctx -> GeckoView(ctx).also { onView?.invoke(it) } },
        update = { view ->
            @Suppress("UNUSED_EXPRESSION") version
            if (session != null && session.isOpen) {
                if (view.session !== session) {
                    view.setSession(session)
                    session.compositorController.setClearColor(bgArgb)
                }
            } else if (view.session != null && (session == null || view.session?.isOpen == false)) {
                view.releaseSession()
            }
        },
        modifier = modifier,
    )
}

