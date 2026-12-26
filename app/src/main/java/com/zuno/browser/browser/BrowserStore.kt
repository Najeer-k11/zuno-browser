package com.zuno.browser.browser

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zuno.browser.data.BrowserSettings
import com.zuno.browser.data.SettingsRepository
import com.zuno.browser.data.activeEngine
import com.zuno.browser.engine.GeckoEngine
import com.zuno.browser.media.MediaHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoViewPrintDocumentAdapter
import org.mozilla.geckoview.PictureInPictureController
import org.mozilla.geckoview.TranslationsController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** A long-press on page content. */
data class ContextMenuRequest(val tab: Tab, val linkUri: String?, val srcUri: String?, val title: String?, val isImage: Boolean)

/**
 * The browser's state: workspaces, tabs and their Gecko sessions. Lives for the whole process so
 * sessions survive activity recreation. All methods are main-thread.
 */
class BrowserStore(private val context: Context, private val repo: SettingsRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val file = File(context.filesDir, "tabs.json")
    private val historyFile = File(context.filesDir, "history.json")
    private val bookmarksFile = File(context.filesDir, "bookmarks.json")
    private val closedFile = File(context.filesDir, "closed.json")
    private val shortcutsFile = File(context.filesDir, "shortcuts.json")

    val workspaces = mutableStateListOf<Workspace>()
    val tabs = mutableStateListOf<Tab>()
    val history = mutableStateListOf<HistoryEntry>()
    val bookmarks = mutableStateListOf<BookmarkEntry>()
    /** User-added shortcut tiles on the start page (independent of open tabs). */
    val shortcuts = mutableStateListOf<ShortcutEntry>()
    /** Incremented when a download notification is tapped; the UI opens the downloads sheet. */
    var openDownloadsCounter by mutableIntStateOf(0)
    /** Secondary tab shown beside the selected one in split view, or null when split is off. */
    var splitTabId by mutableStateOf<String?>(null)
    /** Recently closed tabs, most recent first; reopenable from the library. */
    val closedTabs = mutableStateListOf<ClosedTab>()
    val downloads = Downloads(context, scope) { message(it) }

    var activeWorkspaceId by mutableStateOf("")
        private set
    var selectedTabId by mutableStateOf<String?>(null)
        private set
    /** Last selected tab per workspace, so switching workspaces returns to where you were. */
    private val lastSelected = HashMap<String, String?>()

    var fullscreen by mutableStateOf(false)
        private set
    var prompt by mutableStateOf<PromptRequest?>(null)
    var contextMenu by mutableStateOf<ContextMenuRequest?>(null)
    /** A site-permission prompt waiting for the user (camera/mic/location/…) in the UI layer. */
    var permissionPrompt by mutableStateOf<SitePermissionPrompt?>(null)
    /** An Android runtime-permission request waiting for the activity launcher in the UI layer. */
    var androidPermissionRequest by mutableStateOf<AndroidPermissionsRequest?>(null)
    /** Incremented when Gecko asks to enter picture-in-picture; the activity acts on it. */
    var pipEnterCounter by mutableIntStateOf(0)
    /** True while the activity is in picture-in-picture mode (UI chrome hides itself). */
    var inPip by mutableStateOf(false)
    /** Fetched site icons by host, decoded once and shared by every badge in the UI. */
    val favicons = mutableStateMapOf<String, Bitmap>()
    private val failedFaviconHosts = mutableSetOf<String>()
    /** Caps concurrent favicon HTTP fetches so startup warmup can't starve the first page load. */
    private val faviconGate = Semaphore(4)
    /** Decrypted vault entries; plaintext only lives here while [vaultUnlocked]. */
    val passwordEntries = mutableStateListOf<PasswordEntry>()
    var vaultUnlocked by mutableStateOf(false)
    /** A captured login waiting for the user's save decision. */
    var pendingLogin by mutableStateOf<PendingLogin?>(null)

    /** Vertical scroll deltas of the selected tab (positive = content moved up / reading down). */
    var onScroll: ((Int) -> Unit)? = null
    /** Fired when a tab's session must be (re)attached to the GeckoView. */
    var sessionVersion by mutableStateOf(0)
        private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    var settings: BrowserSettings = BrowserSettings()
        private set

    private var saveJob: Job? = null
    private var pendingBlocked = 0L
    private var blockedJob: Job? = null

    val activeWorkspace: Workspace? get() = workspaces.firstOrNull { it.id == activeWorkspaceId }
    val selectedTab: Tab? get() = tabs.firstOrNull { it.id == selectedTabId }
    val essentials: List<Tab> get() = tabs.filter { it.essential && !it.private }

    fun tabsIn(workspaceId: String): List<Tab> = tabs.filter { it.workspaceId == workspaceId && !it.essential && !it.private }

    // -----------------------------------------------------------------------------------------
    // Private mode: an app-wide mode with its own tab set. Private tabs are never persisted,
    // never recorded in history, and run in Gecko's private browsing context.
    // -----------------------------------------------------------------------------------------

    var privateMode by mutableStateOf(false)
        private set
    private var lastPrivateSelected: String? = null
    private var lastNormalSelected: String? = null

    val privateTabs: List<Tab> get() = tabs.filter { it.private }

    /** Tabs of the current mode, in sidebar order (used for counts and swipe-to-switch). */
    val modeTabs: List<Tab> get() = if (privateMode) privateTabs else tabsIn(activeWorkspaceId)

    fun switchPrivateMode(on: Boolean) {
        if (on == privateMode) return
        val current = selectedTab
        if (on) lastNormalSelected = current?.id else lastPrivateSelected = current?.id
        privateMode = on
        val target = if (on) lastPrivateSelected?.let { id -> tabs.firstOrNull { it.id == id && it.private } } ?: privateTabs.lastOrNull()
        else lastNormalSelected?.let { id -> tabs.firstOrNull { it.id == id && !it.private } } ?: tabsIn(activeWorkspaceId).lastOrNull()
        selectTab(target)
    }

    /** Closes every private tab (Gecko drops the private session's cookies and storage with them). */
    fun closeAllPrivate() {
        privateTabs.forEach { t -> t.session?.let { MediaHub.forget(it); it.close() }; t.session = null; tabs.remove(t) }
        lastPrivateSelected = null
        if (privateMode) switchPrivateMode(false) else sessionVersion++
    }

    init {
        load()
        // Restore the selected tab's page right away; others wake lazily when selected.
        selectedTab?.takeIf { !it.isBlank }?.let { ensureSession(it) }
        GeckoEngine.onShieldReady = { tabs.forEach { t -> t.session?.let { attachShield(t, it) } } }
        GeckoEngine.onReaderReady = { tabs.forEach { t -> t.session?.let { attachReader(t, it) } } }
        GeckoEngine.onLoginReady = { tabs.forEach { t -> t.session?.let { attachLogins(t, it) } } }
        // Warm the favicon cache for restored tabs and saved bookmarks — but only after the
        // first page has had the network to itself. Firing up to ~200 HTTPS favicon requests
        // during cold start measurably delays that first navigation (DNS/radio/bandwidth
        // contention); icons for pages actually visited still fetch immediately on navigation.
        scope.launch {
            delay(FAVICON_WARMUP_DELAY_MS)
            tabs.filter { !it.private && !it.isBlank }.take(50).forEach { maybeFetchFavicon(it.url) }
            bookmarks.take(100).forEach { maybeFetchFavicon(it.url) }
            shortcuts.take(50).forEach { maybeFetchFavicon(it.url) }
        }
    }

    private var settingsApplied = false

    fun updateSettings(s: BrowserSettings) {
        val allowChanged = s.allowlist != settings.allowlist
        val jsChanged = settingsApplied && s.javaScript != settings.javaScript
        val imagesChanged = settingsApplied && s.blockImages != settings.blockImages
        settings = s
        settingsApplied = true
        if (allowChanged) tabs.forEach { t -> t.session?.settings?.useTrackingProtection = !isAllowlisted(t.url) }
        // Same story for the image switch: reload the visible tab so it takes effect at once.
        if (imagesChanged) selectedTab?.let { t ->
            val ses = t.session
            if (ses != null && !t.isBlank && !MediaHub.isPlaying(ses)) ses.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
        }
        // The JavaScript switch only affects documents loaded after it flips; pages already open
        // (and back/forward cache entries) keep the old behaviour until reloaded. Reload live tabs
        // so the change is visible immediately (background tabs playing media are left alone).
        if (jsChanged) tabs.forEach { t ->
            val ses = t.session ?: return@forEach
            if (!t.isBlank && (t.id == selectedTabId || !MediaHub.isPlaying(ses))) ses.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
        }
    }

    fun isAllowlisted(url: String): Boolean {
        val h = hostOf(url)
        if (h.isBlank()) return false
        return settings.allowlist.any { h == it || h.endsWith(".$it") }
    }

    // -----------------------------------------------------------------------------------------
    // Persistence
    // -----------------------------------------------------------------------------------------

    private fun load() {
        runCatching {
            if (file.exists()) {
                val root = JSONObject(file.readText())
                // Per-entry guards: one damaged row (older build, torn write) skips that entry
                // instead of aborting the whole restore — after days away this is the launch path.
                root.optJSONArray("workspaces")?.let { a ->
                    for (i in 0 until a.length()) runCatching { Workspace.fromJson(a.getJSONObject(i)) }
                        .onSuccess { workspaces += it }
                }
                root.optJSONArray("tabs")?.let { a ->
                    for (i in 0 until a.length()) runCatching { Tab.fromJson(a.getJSONObject(i)) }
                        .onSuccess { tabs += it }
                }
                activeWorkspaceId = root.optString("active")
                selectedTabId = root.optString("selected").takeIf { s -> s.isNotBlank() && tabs.any { it.id == s } }
                root.optJSONObject("last")?.let { o -> o.keys().forEach { k -> lastSelected[k] = o.optString(k).ifBlank { null } } }
            }
        }
        if (workspaces.isEmpty()) {
            workspaces += Workspace.new("Personal", "leaf")
            workspaces += Workspace.new("Work", "briefcase")
        }
        if (workspaces.none { it.id == activeWorkspaceId }) activeWorkspaceId = workspaces.first().id
        // Orphaned tabs (workspace deleted while app was killed) land in the active workspace.
        tabs.filter { t -> workspaces.none { it.id == t.workspaceId } }.forEach { it.workspaceId = activeWorkspaceId }
        // No default tabs. Earlier builds seeded four Essentials; drop them if they were never opened.
        val seeded = setOf("https://wikipedia.org", "https://github.com", "https://news.ycombinator.com", "https://www.youtube.com")
        tabs.removeAll { it.essential && it.url in seeded && it.savedState == null }
        // One kind of pinning now: pinned tabs live in the grid at the top of the sidebar.
        tabs.filter { it.pinned }.forEach { it.pinned = false; it.essential = true }
        runCatching {
            if (historyFile.exists()) {
                val a = JSONArray(historyFile.readText())
                for (i in 0 until a.length()) runCatching { HistoryEntry.fromJson(a.getJSONObject(i)) }.onSuccess { history += it }
            }
        }
        runCatching {
            if (bookmarksFile.exists()) {
                val a = JSONArray(bookmarksFile.readText())
                for (i in 0 until a.length()) runCatching { BookmarkEntry.fromJson(a.getJSONObject(i)) }.onSuccess { bookmarks += it }
            }
        }
        runCatching {
            if (shortcutsFile.exists()) {
                val a = JSONArray(shortcutsFile.readText())
                for (i in 0 until a.length()) runCatching { ShortcutEntry.fromJson(a.getJSONObject(i)) }.onSuccess { shortcuts += it }
            }
        }
        runCatching {
            if (closedFile.exists()) {
                val a = JSONArray(closedFile.readText())
                for (i in 0 until a.length()) runCatching { ClosedTab.fromJson(a.getJSONObject(i)) }.onSuccess { closedTabs += it }
            }
        }
        // Closed tabs pointing at a deleted workspace land in the active one.
        closedTabs.filter { c -> workspaces.none { it.id == c.workspaceId } }
            .forEach { closedTabs[closedTabs.indexOf(it)] = it.copy(workspaceId = activeWorkspaceId) }
    }

    fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(600)
            saveNow()
        }
    }

    /**
     * write-temp-then-rename so a kill mid-save (the OS reclaims idle apps without warning)
     * can never leave a half-written file behind. The temp name is unique per write, so
     * overlapping saves can't interleave into the same temp file either.
     */
    private fun writeAtomically(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + "." + System.nanoTime() + ".tmp")
        // A failed write (disk full) must not strand a unique .tmp per save attempt.
        try { tmp.writeText(text) } catch (e: java.io.IOException) { tmp.delete(); throw e }
        if (!tmp.renameTo(target)) {
            // rename refused (e.g. target is a directory): fall back to a direct write and
            // drop the temp rather than losing this save silently.
            runCatching { target.writeText(text) }
            tmp.delete()
        }
    }

    fun saveNow() {
        val root = JSONObject()
            .put("workspaces", JSONArray(workspaces.map { it.toJson() }))
            .put("tabs", JSONArray(tabs.filter { !it.private }.map { it.toJson() }))
            .put("active", activeWorkspaceId)
            .put("selected", selectedTab?.takeIf { !it.private }?.id ?: "")
            .put("last", JSONObject().apply { lastSelected.forEach { (k, v) -> put(k, v ?: "") } })
        val hist = JSONArray(history.take(500).map { it.toJson() })
        val marks = JSONArray(bookmarks.map { it.toJson() })
        val cuts = JSONArray(shortcuts.map { it.toJson() })
        val closed = JSONArray(closedTabs.take(MAX_CLOSED).map { it.toJson() })
        scope.launch(Dispatchers.IO) {
            // Independent writes: one failing file must not skip saving the others.
            listOf(
                file to root, historyFile to hist, bookmarksFile to marks,
                shortcutsFile to cuts, closedFile to closed,
            ).forEach { (f, json) ->
                runCatching { writeAtomically(f, json.toString()) }
                    .onFailure { Log.w(TAG, "save failed: ${f.name}", it) }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Tabs
    // -----------------------------------------------------------------------------------------

    fun newTab(
        url: String,
        select: Boolean = true,
        private: Boolean = privateMode,
        parent: Tab? = null,
        workspaceId: String = activeWorkspaceId,
        fromHome: Boolean = false,
        external: Boolean = false,
    ): Tab {
        val tab = Tab(workspaceId = workspaceId, url = url, private = private, parentId = parent?.id, fromHome = fromHome, external = external)
        val idx = parent?.let { p -> tabs.indexOf(p).takeIf { it >= 0 }?.plus(1) } ?: tabs.size
        tabs.add(idx, tab)
        if (select) selectTab(tab)
        scheduleSave()
        return tab
    }

    fun selectTab(tab: Tab?) {
        // Selecting the split pane's tab makes it the primary tab and ends split view.
        if (tab != null && tab.id == splitTabId) splitTabId = null
        val previous = selectedTab
        // Selecting a tab of the other kind switches the whole app into that mode.
        if (tab != null && tab.private != privateMode) {
            if (tab.private) lastNormalSelected = previous?.id else lastPrivateSelected = previous?.id
            privateMode = tab.private
        }
        if (tab != null && !tab.essential && tab.workspaceId != activeWorkspaceId) {
            activeWorkspaceId = tab.workspaceId
        }
        if (tab != null && tab !== previous) tab.showHome = false
        selectedTabId = tab?.id
        lastSelected[activeWorkspaceId] = tab?.id
        tab?.lastActive = System.currentTimeMillis()
        if (previous !== tab && !(settings.backgroundPlay && MediaHub.isPlaying(previous?.session))) previous?.session?.setActive(false)
        if (tab != null && !tab.isBlank) ensureSession(tab)
        tab?.session?.setActive(true)
        unloadIdleTabs()
        sessionVersion++
        scheduleSave()
    }

    fun closeTab(tab: Tab) {
        if (tab.id == splitTabId) splitTabId = null
        if (!tab.private && !tab.isBlank) recordClosed(tab)
        val wasSelected = tab.id == selectedTabId
        val siblings = when { tab.private -> privateTabs; tab.essential -> essentials; else -> tabsIn(tab.workspaceId) }
        val index = siblings.indexOf(tab)
        tab.session?.let { MediaHub.forget(it) }
        tab.session?.close()
        tab.session = null
        tabs.remove(tab)
        if (wasSelected) {
            val parent = tab.parentId?.let { p -> tabs.firstOrNull { it.id == p && it.private == tab.private } }
            val rest = if (tab.private) privateTabs else tabsIn(activeWorkspaceId)
            val next = parent?.takeIf { it.private || it.workspaceId == activeWorkspaceId || it.essential }
                ?: rest.getOrNull(index.coerceAtMost(rest.size - 1)).takeIf { !tab.essential }
                ?: rest.lastOrNull()
            selectTab(next)
        }
        scheduleSave()
    }

    /** Zen's "clear" under the separator: closes every unpinned tab in the workspace. */
    fun clearUnpinned(workspaceId: String) {
        tabsIn(workspaceId).filter { !it.pinned }.forEach { closeTab(it) }
    }

    /** Pinned tabs sit in the grid at the top of the sidebar, shared by every workspace. */
    fun togglePin(tab: Tab) {
        if (tab.private) return
        tab.essential = !tab.essential
        tab.pinned = false
        if (!tab.essential) tab.workspaceId = activeWorkspaceId
        scheduleSave()
    }

    fun moveToWorkspace(tab: Tab, workspaceId: String) {
        tab.essential = false
        tab.workspaceId = workspaceId
        if (tab.id == selectedTabId) {
            selectTab(tabsIn(activeWorkspaceId).lastOrNull())
        }
        scheduleSave()
    }

    /** Toggles split view with [tab] beside the selected tab. */
    fun toggleSplit(tab: Tab) {
        if (splitTabId == tab.id) {
            clearSplit()
            return
        }
        if (tab.id == selectedTabId) {
            message("Choose another tab for split view")
            return
        }
        splitTabId = tab.id
        ensureSession(tab).setActive(true)
    }

    fun clearSplit() {
        val pane = tabs.firstOrNull { it.id == splitTabId }
        splitTabId = null
        pane?.session?.let { if (!MediaHub.isPlaying(it)) it.setActive(false) }
    }

    /** True while the activity is showing a Custom Tab (chromeless single-tab mode). */
    var customTabActive by mutableStateOf(false)
    private var customTabRef: Tab? = null

    /** Opens (or reuses) the single Custom Tab session for [url] and selects it. */
    fun openCustomTab(url: String): Tab {
        val existing = customTabRef?.takeIf { tabs.contains(it) }
        val tab = existing ?: Tab(workspaceId = activeWorkspaceId, url = url, external = true).also {
            customTabRef = it
            tabs.add(it)
        }
        customTabActive = true
        if (existing == null) {
            ensureSession(tab)
        } else {
            tab.url = url
            tab.session?.loadUri(url) ?: ensureSession(tab)
        }
        selectTab(tab)
        scheduleSave()
        return tab
    }

    /** Leaves Custom Tab mode, closing its tab and session. */
    fun closeCustomTab() {
        val tab = customTabRef ?: run { customTabActive = false; return }
        customTabRef = null
        customTabActive = false
        if (tabs.contains(tab)) closeTab(tab)
    }

    /** Closes every other tab in [tab]'s group (workspace / essentials / private), keeping [tab]. */
    fun closeOthers(tab: Tab) {
        val siblings = when {
            tab.private -> privateTabs
            tab.essential -> essentials
            else -> tabsIn(tab.workspaceId)
        }
        siblings.filter { it.id != tab.id }.forEach { closeTab(it) }
        selectTab(tab)
        scheduleSave()
    }

    fun duplicate(tab: Tab) {
        val copy = newTab(tab.url, select = true, parent = tab, private = tab.private)
        copy.title = tab.title
    }

    fun move(tab: Tab, toIndexInWorkspace: Int) {
        val list = tabsIn(tab.workspaceId)
        val target = list.getOrNull(toIndexInWorkspace) ?: return
        val from = tabs.indexOf(tab)
        val to = tabs.indexOf(target)
        if (from < 0 || to < 0 || from == to) return
        tabs.removeAt(from)
        tabs.add(to, tab)
        tab.pinned = target.pinned
        scheduleSave()
    }

    // -----------------------------------------------------------------------------------------
    // Workspaces
    // -----------------------------------------------------------------------------------------

    fun switchWorkspace(id: String) {
        if (privateMode) { activeWorkspaceId = id; switchPrivateMode(false); return }
        if (id == activeWorkspaceId) return
        activeWorkspaceId = id
        val remembered = lastSelected[id]?.let { r -> tabs.firstOrNull { it.id == r } }
        selectTab(remembered ?: tabsIn(id).lastOrNull())
    }

    fun addWorkspace(name: String, icon: String): Workspace {
        val ws = Workspace.new(name.ifBlank { "Space ${workspaces.size + 1}" }, icon)
        workspaces += ws
        switchWorkspace(ws.id)
        scheduleSave()
        return ws
    }

    fun editWorkspace(id: String, name: String, icon: String) {
        val i = workspaces.indexOfFirst { it.id == id }
        if (i >= 0) workspaces[i] = workspaces[i].copy(name = name.ifBlank { workspaces[i].name }, icon = icon)
        scheduleSave()
    }

    fun deleteWorkspace(id: String) {
        if (workspaces.size <= 1) return
        tabsIn(id).forEach { it.session?.close(); tabs.remove(it) }
        workspaces.removeAll { it.id == id }
        lastSelected.remove(id)
        if (activeWorkspaceId == id) {
            activeWorkspaceId = ""
            switchWorkspace(workspaces.first().id)
        }
        scheduleSave()
    }

    // -----------------------------------------------------------------------------------------
    // Navigation
    // -----------------------------------------------------------------------------------------

    /** Address-bar submit: navigates [tab] (or a new tab) to the resolved input. */
    fun submit(input: String, tab: Tab? = selectedTab, newTab: Boolean = false, private: Boolean = privateMode) {
        val url = resolveInput(input) { settings.activeEngine().url(it) }
        if (url.isBlank()) return
        // A search from the homepage always starts a fresh history, so back returns to the homepage:
        //  - homepage behind an ordinary tab: that tab is replaced in place (count unchanged);
        //  - homepage behind a pinned tab: the pinned tab keeps its page, the search gets a new tab.
        if (tab != null && !newTab && tab.showHome) {
            tab.showHome = false
            if (tab.essential) { newTab(url, private = private, fromHome = true); return }
            replaceWithNewTab(tab, url, private)
            return
        }
        if (tab == null || newTab) {
            newTab(url, private = private, fromHome = true)
        } else {
            tab.showHome = false
            tab.url = url
            if (tab.session == null) ensureSession(tab) else tab.session?.loadUri(url)
            selectTab(tab)
        }
    }

    /** Swaps [old] for a brand-new tab at the same position (fresh history, same workspace). */
    private fun replaceWithNewTab(old: Tab, url: String, private: Boolean) {
        val idx = tabs.indexOf(old)
        val fresh = Tab(workspaceId = old.workspaceId, url = url, private = private, fromHome = true)
        old.session?.let { MediaHub.forget(it); it.close() }
        old.session = null
        if (idx >= 0) tabs[idx] = fresh else tabs.add(fresh)
        selectTab(fresh)
        scheduleSave()
    }

    fun goBack(): Boolean {
        val tab = selectedTab ?: return false
        if (tab.showHome) return false                      // already on the homepage: leave the app
        if (tab.canGoBack) { tab.session?.goBack(); return true }
        // Tab opened by a link from another tab: close it and return to that tab.
        val parent = tab.parentId?.let { p -> tabs.firstOrNull { it.id == p } }
        if (parent != null && !tab.essential) { closeTab(tab); selectTab(parent); return true }
        // First page of any tab: show the homepage (tab is kept), like Chrome's new-tab page.
        // Tabs opened by another app skip this so back returns to that app.
        if (!tab.external && !tab.isBlank) { tab.showHome = true; sessionVersion++; return true }
        return false
    }

    fun goForward() {
        val tab = selectedTab ?: return
        if (tab.showHome) { tab.showHome = false; sessionVersion++; return }   // forward from the homepage = the page again
        tab.session?.goForward()
    }

    fun reload() {
        val tab = selectedTab ?: return
        if (tab.loading) tab.session?.stop() else tab.session?.reload()
    }

    fun toggleDesktop(tab: Tab) {
        tab.desktop = !tab.desktop
        tab.session?.settings?.apply {
            userAgentMode = if (tab.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            viewportMode = if (tab.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        }
        tab.session?.reload()
    }

    fun findInPage(tab: Tab, text: String, backwards: Boolean = false, onResult: (Int, Int) -> Unit) {
        val finder = tab.session?.finder ?: return
        if (text.isEmpty()) { finder.clear(); onResult(0, 0); return }
        val flags = if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else 0
        finder.find(text, flags).accept({ r -> onResult(r?.current ?: 0, r?.total ?: 0) }, { onResult(0, 0) })
    }

    fun clearFind(tab: Tab) { tab.session?.finder?.clear() }

    fun exitFullscreen() { selectedTab?.session?.exitFullScreen() }

    fun clearHistory() {
        history.clear()
        scheduleSave()
    }

    fun deleteHistoryEntry(entry: HistoryEntry) {
        history.remove(entry)
        scheduleSave()
    }

    // -----------------------------------------------------------------------------------------
    // Bookmarks
    // -----------------------------------------------------------------------------------------

    fun bookmarkFor(url: String): BookmarkEntry? = bookmarks.firstOrNull { it.url == url }

    fun isBookmarked(url: String): Boolean = bookmarkFor(url) != null

    /** Toggles the bookmark for [tab]'s page. Returns true when a bookmark was added. */
    fun toggleBookmark(tab: Tab): Boolean {
        val existing = bookmarkFor(tab.url) ?: return run {
            bookmarks.add(0, BookmarkEntry(url = tab.url, title = tab.displayTitle))
            scheduleSave()
            true
        }
        bookmarks.remove(existing)
        scheduleSave()
        return false
    }

    fun updateBookmark(id: String, title: String, folder: String) {
        bookmarks.firstOrNull { it.id == id }?.let {
            it.title = title.trim().ifBlank { hostOf(it.url) }
            it.folder = folder.trim().ifBlank { "Bookmarks" }
        }
        scheduleSave()
    }

    fun deleteBookmark(id: String) {
        bookmarks.removeAll { it.id == id }
        scheduleSave()
    }

    val bookmarkFolders: List<String> get() = bookmarks.map { it.folder }.distinct().sorted()

    fun shortcutFor(url: String): ShortcutEntry? = shortcuts.firstOrNull { it.url == url }

    /** Adds a start-page shortcut. Returns false when the URL is blank or already present. */
    fun addShortcut(title: String, url: String): Boolean {
        val u = url.trim()
        if (u.isBlank() || shortcutFor(u) != null) return false
        shortcuts += ShortcutEntry(title = title.trim().ifBlank { hostOf(u) }, url = u)
        maybeFetchFavicon(u)
        scheduleSave()
        return true
    }

    fun updateShortcut(id: String, title: String, url: String) {
        val u = url.trim()
        if (u.isBlank()) return
        shortcuts.firstOrNull { it.id == id }?.let {
            it.title = title.trim().ifBlank { hostOf(u) }
            it.url = u
        }
        maybeFetchFavicon(u)
        scheduleSave()
    }

    fun deleteShortcut(id: String) {
        shortcuts.removeAll { it.id == id }
        scheduleSave()
    }

    // -----------------------------------------------------------------------------------------
    // Recently closed tabs
    // -----------------------------------------------------------------------------------------

    private fun recordClosed(tab: Tab) {
        closedTabs.add(0, ClosedTab(tab.url, tab.displayTitle, tab.workspaceId, tab.essential, tab.savedState))
        while (closedTabs.size > MAX_CLOSED) closedTabs.removeAt(closedTabs.lastIndex)
        scheduleSave()
    }

    fun restoreClosed(closed: ClosedTab) {
        closedTabs.remove(closed)
        val ws = closed.workspaceId.takeIf { id -> workspaces.any { it.id == id } } ?: activeWorkspaceId
        val tab = Tab(
            workspaceId = ws,
            url = closed.url,
            title = closed.title,
            essential = closed.essential,
            savedState = closed.savedState,
        )
        tabs.add(tab)
        selectTab(tab)
        scheduleSave()
    }

    fun removeClosed(closed: ClosedTab) {
        closedTabs.remove(closed)
        scheduleSave()
    }

    fun clearClosed() {
        closedTabs.clear()
        scheduleSave()
    }

    /** Shows the start page behind the selected tab (the menu's Home action). */
    fun goHome() {
        val tab = selectedTab ?: return
        if (tab.isBlank || tab.showHome) return
        tab.showHome = true
        sessionVersion++
    }

    /** Jumps within the selected tab's back/forward stack (long-press Back/Forward sheets). */
    fun goToHistoryIndex(index: Int) {
        val tab = selectedTab ?: return
        val current = tab.historyIndex
        if (current < 0 || index == current || index !in tab.historyStack.indices) return
        val session = tab.session ?: return
        repeat(kotlin.math.abs(index - current)) { if (index < current) session.goBack() else session.goForward() }
    }

    fun message(text: String) { _messages.tryEmit(text) }

    // -----------------------------------------------------------------------------------------
    // Sessions
    // -----------------------------------------------------------------------------------------

    private fun sessionSettings(tab: Tab) = GeckoSessionSettings.Builder()
        .usePrivateMode(tab.private)
        .useTrackingProtection(!isAllowlisted(tab.url))
        .userAgentMode(if (tab.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        .viewportMode(if (tab.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        .build()

    /** Creates and opens the tab's session if it is unloaded, restoring history when available. */
    fun ensureSession(tab: Tab): GeckoSession {
        tab.session?.let { return it }
        val session = GeckoSession(sessionSettings(tab))
        wire(tab, session)
        session.open(GeckoEngine.runtime)
        // The saved state was written by whatever build last had this tab open, possibly days
        // (and updates) ago; a damaged or format-incompatible blob must fall back to a fresh
        // load of the tab's URL instead of crashing the launch — and the state is dropped so
        // onCrash recovery can't loop on the same poisoned blob.
        val restored = runCatching {
            val state = tab.savedState?.let { GeckoSession.SessionState.fromString(it) }
            if (state != null) {
                // Drop the blob before Gecko sees it: if it rejects or crashes on it, onCrash
                // recovery reloads the URL fresh instead of retrying the same state forever.
                // A successful restore re-saves state via onSessionStateChange.
                tab.savedState = null
                session.restoreState(state)
                true
            } else false
        }.getOrElse { e ->
            Log.w(TAG, "dropping unreadable saved session state for ${tab.url}", e)
            tab.savedState = null
            false
        }
        if (!restored && !tab.isBlank) session.loadUri(tab.url)
        tab.session = session
        tab.loaded = true
        return session
    }

    /** Zen-style tab unloading: keep at most [MAX_LIVE] sessions; the rest sleep with saved state. */
    private fun unloadIdleTabs() {
        val live = tabs.filter { it.session != null && it.id != selectedTabId && it.id != splitTabId && !it.private && !MediaHub.isPlaying(it.session) }
            .sortedByDescending { it.lastActive }
        live.drop(MAX_LIVE - 1).forEach { t ->
            t.session?.close()
            t.session = null
            t.loading = false
        }
    }

    private fun attachShield(tab: Tab, session: GeckoSession) {
        GeckoEngine.attachShield(session, object : WebExtension.MessageDelegate {
            override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                val o = message as? JSONObject ?: return null
                if (o.optString("type") == "blocked") {
                    val count = o.optInt("count")
                    val delta = count - tab.adsBlocked
                    if (delta > 0) countBlocked(delta.toLong())
                    tab.adsBlocked = count
                } else if (o.optString("type") == "pull-refresh" && tab.id == selectedTabId) {
                    session.reload()
                } else if (o.optString("type") == "theme") {
                    // Hex (or null) reported by the Shield content script; unparseable = no tint.
                    tab.themeColor = runCatching { android.graphics.Color.parseColor(o.optString("color")) }.getOrNull()
                }
                return null
            }
        })
    }

    private fun attachReader(tab: Tab, session: GeckoSession) {
        GeckoEngine.attachReader(session, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                tab.readerPort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, p: WebExtension.Port) {
                        val o = message as? JSONObject ?: return
                        when (o.optString("type")) {
                            "available" -> tab.readerAvailable = o.optBoolean("ok")
                            "state" -> {
                                tab.readerActive = o.optBoolean("active")
                                tab.readerAvailable = true
                            }
                        }
                    }

                    override fun onDisconnect(p: WebExtension.Port) {
                        if (tab.readerPort === p) {
                            tab.readerPort = null
                            tab.readerAvailable = false
                            tab.readerActive = false
                        }
                    }
                })
            }
        })
    }

    /** Toggles the simplified reading view on [tab]'s page via the Reader extension. */
    fun toggleReader(tab: Tab) {
        val port = tab.readerPort ?: run { message("Reader isn't ready for this page yet"); return }
        runCatching { port.postMessage(JSONObject().put("type", "toggle")) }
            .onFailure { message("Reader isn't ready for this page yet") }
    }

    // -----------------------------------------------------------------------------------------
    // Password vault: entries are decrypted in memory only while unlocked, and re-encrypted
    // on every change. Capture/fill flow through the Logins extension's per-tab port.
    // -----------------------------------------------------------------------------------------

    private fun attachLogins(tab: Tab, session: GeckoSession) {
        GeckoEngine.attachLogins(session, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                tab.loginPort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, p: WebExtension.Port) = Unit
                    override fun onDisconnect(p: WebExtension.Port) {
                        if (tab.loginPort === p) tab.loginPort = null
                    }
                })
            }

            override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                val o = message as? JSONObject ?: return null
                when (o.optString("type")) {
                    "login" -> handleCapturedLogin(tab, o)
                    "login-fields" -> handleLoginFields(tab, o)
                }
                return null
            }
        })
    }

    private fun handleCapturedLogin(tab: Tab, o: JSONObject) {
        if (tab.private) return
        val url = o.optString("url").ifBlank { tab.url }
        val host = hostOf(url)
        val username = o.optString("username")
        val password = o.optString("password")
        if (host.isBlank() || password.isBlank()) return
        if (vaultUnlocked) {
            val existing = passwordEntries.firstOrNull { it.host == host && it.username == username }
            if (existing != null && existing.password == password) {
                existing.lastUsed = System.currentTimeMillis()
                persistVault()
                return
            }
        }
        pendingLogin = PendingLogin(host, url, username, password)
    }

    private fun handleLoginFields(tab: Tab, o: JSONObject) {
        if (tab.private || !vaultUnlocked) return
        val url = o.optString("url").ifBlank { tab.url }
        val host = hostOf(url)
        val entry = passwordEntries.firstOrNull { it.host == host } ?: return
        entry.lastUsed = System.currentTimeMillis()
        persistVault()
        runCatching {
            tab.loginPort?.postMessage(
                JSONObject().put("type", "fill").put("username", entry.username).put("password", entry.password),
            )
        }
    }

    /** Decrypts the vault into memory. Returns false when the stored data can't be read. */
    fun unlockVault(): Boolean {
        val cipherText = settings.vaultCipher
        passwordEntries.clear()
        if (cipherText.isNotBlank()) {
            val ok = runCatching {
                val arr = JSONArray(VaultCrypto.decrypt(cipherText))
                for (i in 0 until arr.length()) passwordEntries += PasswordEntry.fromJson(arr.getJSONObject(i))
            }.isSuccess
            if (!ok) {
                passwordEntries.clear()
                return false
            }
        }
        vaultUnlocked = true
        tabs.forEach { t ->
            if (!t.private) runCatching { t.loginPort?.postMessage(JSONObject().put("type", "check")) }
        }
        return true
    }

    fun lockVault() {
        passwordEntries.clear()
        vaultUnlocked = false
    }

    private fun persistVault() {
        val cipherText = runCatching {
            VaultCrypto.encrypt(JSONArray(passwordEntries.map { it.toJson() }).toString())
        }.getOrElse { return }
        scope.launch { repo.update { it.copy(vaultCipher = cipherText) } }
    }

    /** Saves the pending captured login (unlocking the vault in memory as a side effect). */
    fun savePendingLogin() {
        val pending = pendingLogin ?: return
        pendingLogin = null
        if (!vaultUnlocked && !unlockVault()) {
            message("Couldn't open the vault")
            return
        }
        val existing = passwordEntries.firstOrNull { it.host == pending.host && it.username == pending.username }
        if (existing != null) {
            existing.password = pending.password
            existing.url = pending.url
            existing.lastUsed = System.currentTimeMillis()
        } else {
            passwordEntries.add(0, PasswordEntry(host = pending.host, url = pending.url, username = pending.username, password = pending.password, lastUsed = System.currentTimeMillis()))
        }
        persistVault()
    }

    fun dismissPendingLogin() {
        pendingLogin = null
    }

    fun addPasswordEntry(hostInput: String, username: String, password: String) {
        if (!vaultUnlocked) return
        val host = normalizeVaultHost(hostInput)
        if (host.isBlank()) return
        passwordEntries.add(0, PasswordEntry(host = host, username = username, password = password))
        persistVault()
    }

    fun updatePasswordEntry(id: String, hostInput: String, username: String, password: String) {
        if (!vaultUnlocked) return
        val host = normalizeVaultHost(hostInput)
        if (host.isBlank()) return
        passwordEntries.firstOrNull { it.id == id }?.let {
            it.host = host
            it.username = username
            it.password = password
        }
        persistVault()
    }

    fun deletePasswordEntry(id: String) {
        if (!vaultUnlocked) return
        passwordEntries.removeAll { it.id == id }
        persistVault()
    }

    fun clearVault() {
        if (!vaultUnlocked) return
        passwordEntries.clear()
        persistVault()
    }

    private fun normalizeVaultHost(input: String): String {
        val t = input.trim().lowercase()
        if (t.isBlank()) return ""
        return hostOf(if (t.contains("://")) t else "https://$t")
    }

    private fun countBlocked(delta: Long) {
        pendingBlocked += delta
        if (blockedJob?.isActive == true) return
        blockedJob = scope.launch {
            delay(2000)
            val d = pendingBlocked
            pendingBlocked = 0
            repo.addBlocked(d)
        }
    }

    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    private fun wire(tab: Tab, session: GeckoSession) {
        attachShield(tab, session)
        attachReader(tab, session)
        attachLogins(tab, session)

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true
                tab.progress = 5
                tab.adsBlocked = 0
                tab.trackersBlocked = 0
                tab.detectedLanguage = null
                tab.translated = false
                tab.readerAvailable = false
                tab.readerActive = false
                tab.readerPort = null
                tab.loginPort = null
                tab.themeColor = null
            }
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 100
            }
            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress
            }
            override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) {
                tab.secure = securityInfo.isSecure
                tab.security = SiteSecurity(
                    isSecure = securityInfo.isSecure,
                    isException = securityInfo.isException,
                    host = securityInfo.host,
                    securityMode = securityInfo.securityMode,
                    mixedActive = securityInfo.mixedModeActive,
                    mixedPassive = securityInfo.mixedModePassive,
                    certificate = securityInfo.certificate,
                )
            }
            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                if (!tab.private) {
                    tab.savedState = sessionState.toString()
                    scheduleSave()
                }
            }
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                if (url == null || url == "about:blank" && tab.url.isNotBlank() && tab.url != "about:blank") return
                tab.url = url
                session.settings.useTrackingProtection = !isAllowlisted(url)
                if (!tab.private) maybeFetchFavicon(url)
                if (url.startsWith("http")) runCatching { tab.loginPort?.postMessage(JSONObject().put("type", "check")) }
                scheduleSave()
            }
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canGoBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canGoForward = canGoForward }

            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                // Tab-under: a page opens a popup and, without a tap, sends its own tab to an ad
                // site, so pressing Back later lands on the ad. Block it like Chrome does.
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_CURRENT &&
                    !request.hasUserGesture && !request.isRedirect &&
                    System.currentTimeMillis() - tab.popupOpenedAt < TAB_UNDER_WINDOW_MS &&
                    uri.startsWith("http") && !sameSite(uri, tab.url)
                ) {
                    message("Blocked a redirect to ${hostOf(uri)}")
                    return GeckoResult.deny()
                }
                val scheme = uri.substringBefore(':', "").lowercase()
                if (scheme in INTERNAL_SCHEMES) return null
                openExternally(uri)
                return GeckoResult.deny()
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                tab.popupOpenedAt = System.currentTimeMillis()
                val child = newTab(uri, select = false, private = tab.private, parent = tab)
                val s = GeckoSession(sessionSettings(child))
                wire(child, s)
                child.session = s
                child.loaded = true
                // Gecko opens and loads it; select once it is open so the view attaches it.
                scope.launch(Dispatchers.Main) {
                    var waited = 0
                    while (!s.isOpen && waited < 2000) { delay(25); waited += 25 }
                    if (tabs.contains(child)) selectTab(child)
                }
                return GeckoResult.fromValue(s)
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                tab.title = title.orEmpty()
                if (!tab.private && !tab.isBlank && tab.url.startsWith("http")) recordHistory(tab.url, tab.title)
                scheduleSave()
            }
            override fun onCloseRequest(session: GeckoSession) { closeTab(tab) }
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { fullscreen = fullScreen }
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) { downloads.start(response, tab.private) }
            override fun onCrash(session: GeckoSession) { recover(tab) }
            override fun onKill(session: GeckoSession) { recover(tab) }
            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: GeckoSession.ContentDelegate.ContextElement) {
                val isImage = element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE
                if (element.linkUri == null && !isImage) return
                contextMenu = ContextMenuRequest(tab, element.linkUri, element.srcUri, element.title ?: element.altText, isImage)
            }
        }

        session.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                val dy = scrollY - tab.lastScrollY
                tab.lastScrollY = scrollY
                if (tab.id == selectedTabId) onScroll?.invoke(if (scrollY <= 0) Int.MIN_VALUE else dy)
            }
        }

        session.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                tab.trackersBlocked++
                countBlocked(1)
            }
        }

        session.setTranslationsSessionDelegate(object : TranslationsController.SessionTranslation.Delegate {
            override fun onTranslationStateChange(
                session: GeckoSession,
                state: TranslationsController.SessionTranslation.TranslationState?,
            ) {
                state?.detectedLanguages?.let { d ->
                    if (d.isDocLangTagSupported) tab.detectedLanguage = d.docLangTag
                    tab.translationTarget = d.userLangTag
                }
                tab.translated = state?.hasVisibleChange == true
                if (state?.error != null) message("Translation failed")
            }
        })

        session.setPictureInPictureDelegate(object : PictureInPictureController.SessionPictureInPicture.Delegate {
            override fun onEnterPictureInPicture(session: GeckoSession, placementToken: String) {
                session.sessionPictureInPicture.setKeepActive(true)
                pipEnterCounter++
            }

            override fun onExitPictureInPicture(session: GeckoSession) {
                session.sessionPictureInPicture.setKeepActive(false)
            }
        })

        session.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onHistoryStateChange(session: GeckoSession, historyList: GeckoSession.HistoryDelegate.HistoryList) {
                tab.historyIndex = historyList.currentIndex
                tab.historyStack = historyList.map { it.uri to it.title }
            }
        }

        session.permissionDelegate = permissionDelegate(tab)
        session.printDelegate = object : GeckoSession.PrintDelegate {
            override fun onPrint(session: GeckoSession) { printTab(tab) }
            override fun onPrint(pdfInputStream: InputStream) { printStream(pdfInputStream, tab) }
            override fun onPrintWithStatus(pdfInputStream: InputStream): GeckoResult<Boolean> {
                val finish = GeckoResult<Boolean>()
                try {
                    val pm = context.getSystemService(PrintManager::class.java)
                    pm.print(
                        tab.displayTitle.ifBlank { "Document" },
                        GeckoViewPrintDocumentAdapter(pdfInputStream, context, finish),
                        PrintAttributes.Builder().build(),
                    )
                } catch (e: Exception) {
                    finish.completeExceptionally(e)
                }
                return finish
            }
        }

        session.promptDelegate = Prompts(this)
        session.mediaSessionDelegate = MediaHub.delegate { tab.host }
    }

    // -----------------------------------------------------------------------------------------
    // Site permissions: Gecko asks via PermissionDelegate; the UI shows the prompt and runs the
    // Android runtime-permission launcher. Decisions can be remembered per site (never from
    // private tabs, so a private visit can't leak into the stored list).
    // -----------------------------------------------------------------------------------------

    fun sitePermissionDecision(host: String, kind: PermKind): Boolean? {
        if (host.isBlank()) return null
        val perms = settings.sitePermissions
        if (kind.encode(host, true) in perms) return true
        if (kind.encode(host, false) in perms) return false
        return null
    }

    fun setSitePermission(host: String, kind: PermKind, allowed: Boolean) {
        if (host.isBlank()) return
        scope.launch {
            repo.update { s ->
                s.copy(sitePermissions = (s.sitePermissions - kind.encode(host, true) - kind.encode(host, false)) + kind.encode(host, allowed))
            }
        }
    }

    fun clearSitePermission(entry: String) {
        scope.launch { repo.update { it.copy(sitePermissions = it.sitePermissions - entry) } }
    }

    private fun promptSitePermission(host: String, kinds: List<PermKind>, respond: (Boolean, Boolean) -> Unit) {
        permissionPrompt?.respond(false, false)
        permissionPrompt = SitePermissionPrompt(host, kinds, respond)
    }

    /** Bridges Gecko's Android-permission requests to the UI layer's activity-result launcher. */
    fun requestAndroidPermissions(permissions: Array<String>, callback: (Map<String, Boolean>) -> Unit) {
        androidPermissionRequest?.callback?.invoke(emptyMap())
        androidPermissionRequest = AndroidPermissionsRequest(permissions, callback)
    }

    private fun isAndroidGranted(permission: String): Boolean {
        if (permission == android.Manifest.permission.POST_NOTIFICATIONS && Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    private fun permissionDelegate(tab: Tab): GeckoSession.PermissionDelegate {
        return object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<String>?,
                callback: GeckoSession.PermissionDelegate.Callback,
            ) {
                val missing = permissions.orEmpty().filter { !isAndroidGranted(it) }
                if (missing.isEmpty()) {
                    callback.grant()
                    return
                }
                requestAndroidPermissions(missing.toTypedArray()) { results ->
                    val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
                    val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
                    val granted = missing.all { p -> results[p] == true || (p == fine && results[coarse] == true) }
                    if (granted) callback.grant() else callback.reject()
                }
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int> {
                val kind = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> PermKind.LOCATION
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> PermKind.NOTIFICATIONS
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> PermKind.STORAGE
                    // Everything else (autoplay, DRM media keys, storage access, …) keeps
                    // Gecko's own default policy, like Firefox's delegate does.
                    else -> return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT)
                }
                val host = hostOf(perm.uri)
                return when (sitePermissionDecision(host, kind)) {
                    true -> GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                    false -> GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                    null -> {
                        val result = GeckoResult<Int>()
                        perm.notifyShown()
                        promptSitePermission(host, listOf(kind)) { allowed, remember ->
                            if (remember && !tab.private) setSitePermission(host, kind, allowed)
                            result.complete(
                                if (allowed) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                                else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY,
                            )
                        }
                        result
                    }
                }
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                val host = hostOf(uri)
                val camVideo = video?.filter { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_CAMERA }.orEmpty()
                val hasCam = camVideo.isNotEmpty()
                val hasMic = !audio.isNullOrEmpty()
                val hasScreen = video?.any { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_SCREEN } == true
                if (hasScreen && !hasCam) {
                    message("Screen sharing isn't supported in Zuno yet")
                    callback.reject()
                    return
                }
                if (!hasCam && !hasMic) {
                    callback.reject()
                    return
                }
                val kinds = mutableListOf<PermKind>().apply {
                    if (hasCam) add(PermKind.CAMERA)
                    if (hasMic) add(PermKind.MICROPHONE)
                }
                val grant = { callback.grant(camVideo.firstOrNull(), audio?.firstOrNull()) }
                when {
                    kinds.any { sitePermissionDecision(host, it) == false } -> callback.reject()
                    kinds.all { sitePermissionDecision(host, it) == true } -> grant()
                    else -> promptSitePermission(host, kinds) { allowed, remember ->
                        if (remember && !tab.private) kinds.forEach { setSitePermission(host, it, allowed) }
                        if (allowed) grant() else callback.reject()
                    }
                }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Print / PDF / screenshots
    // -----------------------------------------------------------------------------------------

    fun printTab(tab: Tab) {
        val session = tab.session ?: run { message("Page isn't loaded yet"); return }
        session.saveAsPdf().accept(
            { stream -> if (stream != null) printStream(stream, tab) else message("Couldn't print this page") },
            { message("Couldn't print this page") },
        )
    }

    fun printStream(stream: InputStream, tab: Tab) {
        try {
            val pm = context.getSystemService(PrintManager::class.java)
            pm.print(
                tab.displayTitle.ifBlank { "Document" },
                GeckoViewPrintDocumentAdapter(stream, context),
                PrintAttributes.Builder().build(),
            )
        } catch (e: Exception) {
            message("Couldn't print this page")
        }
    }

    fun saveTabAsPdf(tab: Tab) {
        val session = tab.session ?: run { message("Page isn't loaded yet"); return }
        session.saveAsPdf().accept(
            { stream ->
                if (stream != null) downloads.saveStream(stream, pdfFileName(tab), "application/pdf", tab.private)
                else message("Couldn't save this page as PDF")
            },
            { message("Couldn't save this page as PDF") },
        )
    }

    private fun pdfFileName(tab: Tab): String {
        val base = tab.displayTitle.ifBlank { tab.host }
            .replace(Regex("[^A-Za-z0-9 _-]+"), "").trim().trim('-', '_', ' ')
            .ifBlank { "Page" }
        return "${base.take(60)}.pdf"
    }

    /** Saves a captured page bitmap into Pictures/Zuno. */
    fun saveScreenshot(bitmap: Bitmap) {
        scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                val name = "Zuno-${System.currentTimeMillis()}.png"
                val resolver = context.contentResolver
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Zuno")
                    }
                    val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("insert")
                    resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: error("open")
                } else {
                    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Zuno").apply { mkdirs() }
                    File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                bitmap.recycle()
            }.isSuccess
            withContext(Dispatchers.Main) {
                message(if (ok) "Screenshot saved to Pictures/Zuno" else "Couldn't save screenshot")
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Translate / picture-in-picture / favicons / bookmark import
    // -----------------------------------------------------------------------------------------

    /** Translates the selected tab's page into the user's language (downloading the model once). */
    fun translateSelectedTab() {
        val tab = selectedTab ?: return
        val session = tab.session ?: return
        val from = tab.detectedLanguage
        if (from.isNullOrBlank()) {
            message("Couldn't detect this page's language")
            return
        }
        val to = tab.translationTarget?.takeIf { it.isNotBlank() } ?: Locale.getDefault().toLanguageTag()
        fun base(tag: String) = tag.substringBefore('-').lowercase(Locale.ROOT)
        if (base(from) == base(to)) {
            message("This page is already in your language")
            return
        }
        val translation = session.sessionTranslation ?: run { message("Translation isn't available here"); return }
        message("Translating…")
        translation.translate(
            from,
            to,
            TranslationsController.SessionTranslation.TranslationOptions.Builder().downloadModel(true).build(),
        ).accept({ }, { message("Couldn't translate this page") })
    }

    /** Restores the selected tab's page to its original language after translating. */
    fun restoreSelectedTranslation() {
        val translation = selectedTab?.session?.sessionTranslation ?: return
        translation.restoreOriginalPage().accept({ }, { message("Couldn't restore the original page") })
    }

    /** Asks Gecko to put the selected tab's playing video into picture-in-picture, if any. */
    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    fun enterPipIfVideoPlaying() {
        val session = selectedTab?.session ?: return
        if (!MediaHub.isPlaying(session)) return
        session.sessionPictureInPicture.request().accept({ }, { })
    }

    fun faviconForHost(host: String): Bitmap? = favicons[host]

    /** Fetches /favicon.ico (then the apple touch icon) for [url]'s host, once, off the main thread. */
    fun maybeFetchFavicon(url: String) {
        if (!url.startsWith("http")) return
        val host = hostOf(url)
        if (host.isBlank() || host in favicons || host in failedFaviconHosts) return
        failedFaviconHosts += host
        scope.launch(Dispatchers.IO) {
            val bmp = faviconGate.withPermit {
                loadFaviconFromDisk(host) ?: fetchFavicon(host)?.also { saveFaviconToDisk(host, it) }
            }
            withContext(Dispatchers.Main) {
                if (bmp != null) {
                    favicons[host] = bmp
                    failedFaviconHosts -= host
                }
            }
        }
    }

    /** Favicons survive restarts via the cache dir (downscaled PNGs keyed by host). */
    private fun faviconFile(host: String): File =
        File(File(context.cacheDir, "favicons"), host.replace(Regex("[^A-Za-z0-9.\\-]"), "_") + ".png")

    private fun loadFaviconFromDisk(host: String): Bitmap? = runCatching {
        val f = faviconFile(host)
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }.getOrNull()

    private fun saveFaviconToDisk(host: String, bmp: Bitmap) {
        runCatching {
            val f = faviconFile(host)
            f.parentFile?.mkdirs()
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun fetchFavicon(host: String): Bitmap? {
        for (path in listOf("/favicon.ico", "/apple-touch-icon.png")) {
            val bmp = runCatching {
                val conn = (URL("https://$host$path").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) Zuno")
                }
                if (conn.responseCode != 200) return@runCatching null
                val bytes = conn.inputStream.use { input ->
                    val buf = ByteArray(1024)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (total < 512 * 1024) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                    out.toByteArray()
                }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                val maxDim = 144
                if (decoded.width > maxDim || decoded.height > maxDim) {
                    val scale = maxDim.toFloat() / maxOf(decoded.width, decoded.height)
                    Bitmap.createScaledBitmap(
                        decoded,
                        (decoded.width * scale).toInt().coerceAtLeast(1),
                        (decoded.height * scale).toInt().coerceAtLeast(1),
                        true,
                    ).also { if (it !== decoded) decoded.recycle() }
                } else {
                    decoded
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }
        return null
    }

    /** Merges imported bookmarks, skipping URLs already saved. Returns how many were added. */
    fun importBookmarks(imported: List<BookmarkEntry>): Int {
        val existing = bookmarks.map { it.url }.toSet()
        val fresh = imported.filter { it.url.isNotBlank() && it.url !in existing }
        bookmarks.addAll(0, fresh)
        if (fresh.isNotEmpty()) scheduleSave()
        return fresh.size
    }

    private fun recover(tab: Tab) {
        tab.session = null
        tab.loading = false
        if (tab.id == selectedTabId) {
            ensureSession(tab)
            sessionVersion++
        }
    }

    private fun recordHistory(url: String, title: String) {
        history.removeAll { it.url == url }
        history.add(0, HistoryEntry(url, title, System.currentTimeMillis()))
        if (history.size > 600) history.removeRange(500, history.size)
    }

    private fun openExternally(uri: String) {
        val intent = runCatching {
            if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        }.getOrNull() ?: return
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            val fallback = if (uri.startsWith("intent:")) intent.getStringExtra("browser_fallback_url") else null
            if (fallback != null) selectedTab?.session?.loadUri(fallback)
            else message("No app can open this link")
        }
    }

    companion object {
        private const val TAG = "ZunoStore"
        const val MAX_LIVE = 5
        const val MAX_CLOSED = 25
        private const val FAVICON_WARMUP_DELAY_MS = 2_500L
        private const val TAB_UNDER_WINDOW_MS = 5_000L
        private val INTERNAL_SCHEMES = setOf("http", "https", "about", "data", "blob", "file", "resource", "moz-extension", "javascript", "view-source", "chrome")
    }
}
