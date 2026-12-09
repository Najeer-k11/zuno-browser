package com.zuno.browser.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Https
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zuno.browser.BuildConfig
import com.zuno.browser.browser.BrowserStore
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.ui.graphics.SolidColor
import com.zuno.browser.browser.PermKind
import com.zuno.browser.data.activeEngine
import com.zuno.browser.data.decodeCustomEngine
import com.zuno.browser.browser.monogram
import com.zuno.browser.data.BrowserSettings
import com.zuno.browser.data.SearchEngine
import com.zuno.browser.engine.GeckoEngine
import androidx.compose.material.icons.outlined.BookmarkBorder
import com.zuno.browser.ui.ChoiceSheet
import com.zuno.browser.ui.browser.LibraryTab
import com.zuno.browser.ui.ExpressiveDialog
import com.zuno.browser.ui.PalettePickerRow
import com.zuno.browser.ui.browser.formatCount
import com.zuno.browser.ui.elasticClickable
import com.zuno.browser.ui.groupContainer
import com.zuno.browser.ui.isAppDark
import com.zuno.browser.ui.luminousElasticClickable
import com.zuno.browser.ui.theme.DarkMode
import org.mozilla.geckoview.WebExtension


/**
 * Zuno's settings: a Shield panel with quick tiles up top, then sections of connected
 * segmented rows (each row its own rounded piece; outer corners large, inner corners small).
 */
@Composable
fun SettingsScreen(
    store: BrowserStore,
    settings: BrowserSettings,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onBack: () -> Unit,
    onOpenLibrary: (LibraryTab) -> Unit = {},
    onOpenPasswords: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    var isDefaultBrowser by remember { mutableStateOf(isDefaultBrowser(context)) }
    val roleLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { isDefaultBrowser = isDefaultBrowser(context) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) isDefaultBrowser = isDefaultBrowser(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var enginePicker by remember { mutableStateOf(false) }
    var allowDialog by remember { mutableStateOf(false) }
    var sitePermDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    var textScalePicker by remember { mutableStateOf(false) }
    var customEngineDialog by remember { mutableStateOf(false) }
    var customLabel by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var extensionsDialog by remember { mutableStateOf(false) }
    var browsingExt by remember { mutableStateOf(false) }
    var extQuery by remember { mutableStateOf("") }
    var amoResults by remember { mutableStateOf<List<AmoResult>>(emptyList()) }
    var amoSearching by remember { mutableStateOf(false) }
    var installingSlug by remember { mutableStateOf<String?>(null) }
    var clearCookies by remember { mutableStateOf(true) }
    var clearCache by remember { mutableStateOf(true) }
    var clearSiteSettings by remember { mutableStateOf(false) }
    var extensions by remember { mutableStateOf<List<WebExtension>>(emptyList()) }
    var installing by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) { GeckoEngine.listUserExtensions { extensions = it } }

    Column(Modifier.fillMaxSize().background(cs.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            // Header.
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainerHigh).elasticClickable(onClick = onBack)
                    .semantics { contentDescription = "Back" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = cs.onSurface) }
            Spacer(Modifier.height(18.dp))
            Text("Settings", style = MaterialTheme.typography.displaySmallEmphasized, color = cs.onBackground, modifier = Modifier.padding(start = 4.dp))
            Text(
                "Zuno Browser ${BuildConfig.VERSION_NAME.removeSuffix("-debug")}",
                style = MaterialTheme.typography.titleMediumEmphasized, color = cs.primary, modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.height(20.dp))

            // Shield panel.
            ShieldHero(settings.adBlock, settings.blockedTotal) { onUpdate { it.copy(adBlock = !it.adBlock) } }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickTile(Icons.Outlined.GppGood, "Strict", "tracking", settings.strictTracking, Modifier.weight(1f)) { onUpdate { it.copy(strictTracking = !it.strictTracking) } }
                QuickTile(Icons.Outlined.Cookie, "Reject", "cookie banners", settings.cookieBanners, Modifier.weight(1f)) { onUpdate { it.copy(cookieBanners = !it.cookieBanners) } }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickTile(Icons.Outlined.Https, "HTTPS", "only", settings.httpsOnly, Modifier.weight(1f)) { onUpdate { it.copy(httpsOnly = !it.httpsOnly) } }
                QuickTile(Icons.Outlined.PrivacyTip, "Privacy", "control (GPC)", settings.globalPrivacyControl, Modifier.weight(1f)) { onUpdate { it.copy(globalPrivacyControl = !it.globalPrivacyControl) } }
            }

            // Look.
            SectionTitle("Look")
            Segments(
                {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RowBadge(Icons.Outlined.BrightnessAuto)
                            Spacer(Modifier.width(14.dp))
                            Text("Theme", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                        }
                        Spacer(Modifier.height(12.dp))
                        ThemeSegments(settings.theme.darkMode) { m -> onUpdate { it.copy(theme = it.theme.copy(darkMode = m)) } }
                    }
                },
                {
                    ToggleRow(Icons.Outlined.Contrast, "Pure black", "True-black surfaces in dark mode", settings.theme.amoledBlack) { v ->
                        onUpdate { it.copy(theme = it.theme.copy(amoledBlack = v)) }
                    }
                },
                {
                    PalettePickerRow(
                        dark = isAppDark(),
                        dynamic = settings.theme.dynamicColor,
                        selected = settings.theme.palette,
                        onDynamic = { onUpdate { it.copy(theme = it.theme.copy(dynamicColor = true)) } },
                        onSelect = { p -> onUpdate { it.copy(theme = it.theme.copy(dynamicColor = false, palette = p)) } },
                    )
                },
            )

            // Browsing.
            SectionTitle("Browsing")
            Segments(
                {
                    NavRow(
                        Icons.Outlined.Language, "Default browser",
                        if (isDefaultBrowser) "Zuno is your default" else "Tap to set Zuno",
                    ) {
                        if (isDefaultBrowser) store.message("Zuno is already your default browser")
                        else roleLauncher.launch(defaultBrowserIntent(context))
                    }
                },
                { NavRow(Icons.Outlined.Search, "Search engine", settings.activeEngine().label) { enginePicker = true } },
                {
                    NavRow(
                        Icons.Outlined.Edit, "Custom engines",
                        if (settings.customEngine.isNotBlank()) "Custom: ${settings.activeEngine().label}" else "${settings.customEngines.size} added",
                    ) { customEngineDialog = true }
                },
                { ToggleRow(Icons.Outlined.UnfoldLess, "Compact mode", "Bar slides away while you scroll", settings.compactMode) { v -> onUpdate { it.copy(compactMode = v) } } },
                { ToggleRow(Icons.Outlined.Headphones, "Background play", "Keep music and videos playing when you leave Zuno", settings.backgroundPlay) { v -> onUpdate { it.copy(backgroundPlay = v) } } },
                { ToggleRow(Icons.Outlined.Code, "JavaScript", if (settings.javaScript) "Needed for videos and most sites" else "Off: videos, menus and many sites won't work", settings.javaScript) { v -> onUpdate { it.copy(javaScript = v) } } },
                { ToggleRow(Icons.Outlined.Refresh, "Pull to refresh", "Drag down from the top of a page to reload it", settings.pullToRefresh) { v -> onUpdate { it.copy(pullToRefresh = v) } } },
                { ToggleRow(Icons.Outlined.Lightbulb, "Search suggestions", "Live suggestions from ${settings.searchEngine.label} while typing", settings.searchSuggestions) { v -> onUpdate { it.copy(searchSuggestions = v) } } },
                {
                    ToggleRow(
                        Icons.Outlined.Lock, "App lock",
                        if (android.os.Build.VERSION.SDK_INT < 28) "Requires Android 9 or later" else "Fingerprint, face, or PIN unlock when Zuno resumes",
                        settings.appLock,
                    ) { v ->
                        if (v && android.os.Build.VERSION.SDK_INT < 28) store.message("App lock requires Android 9 or later")
                        else onUpdate { it.copy(appLock = v) }
                    }
                },
                { ToggleRow(Icons.Outlined.Security, "Secure DNS", "Encrypted DNS lookups", settings.secureDns) { v -> onUpdate { it.copy(secureDns = v) } } },
                { ToggleRow(Icons.Outlined.Image, "Block images", "Pages load faster; some sites may look broken", settings.blockImages) { v -> onUpdate { it.copy(blockImages = v) } } },
                { NavRow(Icons.Outlined.TextFields, "Text size", "${settings.textScale}%") { textScalePicker = true } },
            )

            // Shield extras.
            SectionTitle("Blocking")
            val ubo = extensions.firstOrNull { it.id == GeckoEngine.UBO_ID }
            val rows = buildList<@Composable () -> Unit> {
                add { NavRow(Icons.Outlined.Block, "Allowed sites", if (settings.allowlist.isEmpty()) "None" else "${settings.allowlist.size} paused") { allowDialog = true } }
                add { NavRow(Icons.Outlined.Security, "Site permissions", if (settings.sitePermissions.isEmpty()) "None remembered" else "${settings.sitePermissions.size} remembered") { sitePermDialog = true } }
                add {
                    NavRow(
                        Icons.Outlined.Extension, "uBlock Origin",
                        when {
                            installing -> "Installing…"
                            ubo != null -> "Installed · tap to remove"
                            else -> "Add full filter lists"
                        },
                        badge = if (ubo != null) "On" else "Get",
                    ) {
                        if (installing) return@NavRow
                        if (ubo != null) GeckoEngine.uninstall(ubo) { refresh++ }
                        else {
                            installing = true
                            GeckoEngine.installUBlockOrigin { r ->
                                installing = false
                                store.message(r.fold({ "$it installed" }, { "Couldn't install: ${it.message}" }))
                                refresh++
                            }
                        }
                    }
                }
                add { NavRow(Icons.Outlined.Extension, "Extensions", if (extensions.isEmpty()) "None installed" else "${extensions.size} installed") { extensionsDialog = true } }
            }
            Segments(*rows.toTypedArray())

            // Data.
            SectionTitle("Data")
            Segments(
                {
                    NavRow(
                        Icons.Outlined.Password, "Passwords",
                        if (store.vaultUnlocked) "${store.passwordEntries.size} saved" else "Locked",
                    ) { onOpenPasswords() }
                },
                { NavRow(Icons.Outlined.BookmarkBorder, "Bookmarks", "${store.bookmarks.size} saved") { onOpenLibrary(LibraryTab.BOOKMARKS) } },
                { NavRow(Icons.Outlined.History, "History", "${store.history.size} entries") { onOpenLibrary(LibraryTab.HISTORY) } },
                { NavRow(Icons.Outlined.DeleteSweep, "Clear browsing data", "Cookies, cache and site storage", danger = true) { clearDialog = true } },
            )

            // Footer.
            Spacer(Modifier.height(36.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(48.dp).clip(MaterialShapes.Cookie12Sided.toShape()).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Text("Z", style = MaterialTheme.typography.titleLargeEmphasized, color = cs.onPrimaryContainer) }
                Spacer(Modifier.height(10.dp))
                Text("Zuno Browser", style = MaterialTheme.typography.titleMediumEmphasized, color = cs.onSurface)
                Text(
                    "Version ${BuildConfig.VERSION_NAME}\nGeckoView ${org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION} · MPL 2.0\nGoogle Sans Flex · SIL OFL 1.1",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(28.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }

    if (enginePicker) {
        ChoiceSheet(
            title = "Search engine",
            value = settings.searchEngine,
            options = SearchEngine.entries,
            label = { it.label },
            subtitle = { android.net.Uri.parse(it.template).host?.removePrefix("www.") },
            leading = { e, sel -> EngineBadge(e.label, sel) },
            onDismiss = { enginePicker = false },
            onSelect = { e -> onUpdate { it.copy(searchEngine = e, customEngine = "") }; enginePicker = false },
        )
    }
    if (textScalePicker) {
        ChoiceSheet(
            title = "Text size",
            value = settings.textScale,
            options = listOf(90, 100, 110, 125, 150, 175, 200),
            label = { "$it%" },
            subtitle = { if (it == 100) "Default" else null },
            onDismiss = { textScalePicker = false },
            onSelect = { v -> onUpdate { it.copy(textScale = v) }; textScalePicker = false },
        )
    }

    if (customEngineDialog) {
        ExpressiveDialog(
            onDismiss = { customEngineDialog = false },
            icon = Icons.Outlined.Search,
            title = "Custom engines",
            text = "Add any search engine by its query URL — use %s where the search text goes. Tap an engine to use it.",
            confirmLabel = "Done",
            onConfirm = { customEngineDialog = false },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsTextField("Name", customLabel) { customLabel = it }
                SettingsTextField("Search URL", customUrl) { customUrl = it }
                com.zuno.browser.ui.SheetHeaderButton(
                    "Add engine",
                    primary = true,
                    enabled = customLabel.isNotBlank() && customUrl.contains("%s"),
                    onClick = {
                        val entry = "${customLabel.trim().replace("|", " ")}|${customUrl.trim()}"
                        onUpdate { it.copy(customEngines = it.customEngines + entry, customEngine = entry) }
                        customLabel = ""
                        customUrl = ""
                        store.message("Custom engine added and selected")
                    },
                )
                if (settings.customEngines.isEmpty()) {
                    Text(
                        "No custom engines yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                } else {
                    settings.customEngines.sorted().forEach { entry ->
                        val decoded = decodeCustomEngine(entry)
                        val selected = settings.customEngine == entry
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                .background(cs.surfaceContainerHighest)
                                .elasticClickable {
                                    onUpdate { it.copy(customEngine = entry) }
                                    store.message("${decoded?.label ?: entry} is now your search engine")
                                    customEngineDialog = false
                                }
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EngineBadge(decoded?.label ?: entry, selected)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(decoded?.label ?: entry, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    decoded?.let { android.net.Uri.parse(it.template).host?.removePrefix("www.") }.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selected) Icon(Icons.Rounded.Check, "Selected", tint = cs.primary, modifier = Modifier.size(22.dp))
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).elasticClickable {
                                    onUpdate {
                                        it.copy(
                                            customEngines = it.customEngines - entry,
                                            customEngine = if (it.customEngine == entry) "" else it.customEngine,
                                        )
                                    }
                                }.semantics { contentDescription = "Remove ${decoded?.label ?: entry}" },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Close, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(extQuery, browsingExt) {
        if (browsingExt && extQuery.trim().length >= 2) {
            kotlinx.coroutines.delay(350)
            amoSearching = true
            amoResults = searchAmo(extQuery.trim())
            amoSearching = false
        } else if (extQuery.isBlank()) {
            amoResults = emptyList()
        }
    }

    if (extensionsDialog) {
        ExpressiveDialog(
            onDismiss = { extensionsDialog = false; browsingExt = false },
            icon = Icons.Outlined.Extension,
            title = "Extensions",
            text = if (browsingExt) "Search Mozilla's add-on store. Installing accepts each extension's permissions."
                   else "Installed extensions. Zuno Shield and Reader are built in.",
            confirmLabel = "Done",
            onConfirm = { extensionsDialog = false; browsingExt = false },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!browsingExt) {
                    if (extensions.isEmpty()) {
                        Text(
                            "No extensions installed yet. uBlock Origin lives in the row above; browse the store to add more.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    extensions.forEach { ext ->
                        val meta = ext.metaData
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHighest)
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RowBadge(Icons.Outlined.Extension)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(meta.name ?: ext.id, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    meta.description?.takeIf { it.isNotBlank() } ?: if (meta.enabled) "Enabled" else "Disabled",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val optionsUrl = meta.optionsPageUrl
                            if (!optionsUrl.isNullOrBlank()) {
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape).elasticClickable {
                                        extensionsDialog = false
                                        store.newTab(optionsUrl)
                                        onBack()
                                    }.semantics { contentDescription = "Open ${meta.name ?: ext.id} options" },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                            }
                            Switch(
                                checked = meta.enabled,
                                onCheckedChange = { v -> GeckoEngine.setExtensionEnabled(ext, v) { refresh++ } },
                            )
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).elasticClickable {
                                    GeckoEngine.uninstall(ext) { refresh++ }
                                    store.message("${meta.name ?: ext.id} removed")
                                }.semantics { contentDescription = "Remove ${meta.name ?: ext.id}" },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Delete, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                        }
                    }
                    com.zuno.browser.ui.SheetHeaderButton("Browse add-ons", primary = true, icon = Icons.Rounded.Add, onClick = { browsingExt = true })
                } else {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .07f))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        BasicTextField(
                            value = extQuery,
                            onValueChange = { extQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (amoSearching) {
                        Text("Searching…", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    } else if (extQuery.trim().length >= 2 && amoResults.isEmpty()) {
                        Text("No add-ons matched.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                    amoResults.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHighest)
                                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(r.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(
                                        if (r.users > 0) "${formatCount(r.users.toLong())} users" else null,
                                        r.summary?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (r.fileUrl != null) {
                                com.zuno.browser.ui.SheetHeaderButton(
                                    if (installingSlug == r.slug) "Installing…" else "Install",
                                    primary = true,
                                    enabled = installingSlug == null,
                                    onClick = {
                                        installingSlug = r.slug
                                        GeckoEngine.installExtension(r.fileUrl, r.name) { res ->
                                            installingSlug = null
                                            store.message(res.fold({ "$it installed" }, { "Couldn't install: ${it.message}" }))
                                            refresh++
                                        }
                                    },
                                )
                            }
                        }
                    }
                    com.zuno.browser.ui.SheetHeaderButton("Back to installed", primary = false, onClick = { browsingExt = false; extQuery = "" })
                }
            }
        }
    }

    if (clearDialog) {
        ExpressiveDialog(
            onDismiss = { clearDialog = false },
            icon = Icons.Outlined.DeleteSweep,
            title = "Clear browsing data?",
            text = "Choose what to remove. History is managed separately in your library.",
            confirmLabel = "Clear",
            dismissLabel = "Cancel",
            destructive = true,
            onConfirm = {
                clearDialog = false
                val flags =
                    (if (clearCookies) org.mozilla.geckoview.StorageController.ClearFlags.SITE_DATA else 0L) or
                        (if (clearCache) org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES else 0L) or
                        (if (clearSiteSettings) org.mozilla.geckoview.StorageController.ClearFlags.SITE_SETTINGS else 0L)
                if (flags == 0L) {
                    store.message("Nothing selected to clear")
                } else {
                    GeckoEngine.clearBrowsingData(flags) { store.message("Browsing data cleared") }
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ToggleRow(Icons.Outlined.Cookie, "Cookies & site data", "Signs you out of sites", clearCookies) { clearCookies = it }
                ToggleRow(Icons.Outlined.DeleteSweep, "Cache", "Saved page files and images", clearCache) { clearCache = it }
                ToggleRow(Icons.Outlined.Security, "Site settings", "Saved permissions and preferences per site", clearSiteSettings) { clearSiteSettings = it }
            }
        }
    }
    if (allowDialog) {
        ExpressiveDialog(
            onDismiss = { allowDialog = false },
            icon = Icons.Outlined.Block,
            title = "Allowed sites",
            text = if (settings.allowlist.isEmpty()) "Shield is active everywhere. Pause it for a site from the shield in the address bar." else "Zuno Shield is paused on these sites.",
            confirmLabel = "Done",
        ) {
            if (settings.allowlist.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    settings.allowlist.sorted().forEach { host ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHighest).padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(host, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).elasticClickable { onUpdate { it.copy(allowlist = it.allowlist - host) } }
                                    .semantics { contentDescription = "Remove $host" },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Close, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                        }
                    }
                }
            }
        }
    }
    if (sitePermDialog) {
        ExpressiveDialog(
            onDismiss = { sitePermDialog = false },
            icon = Icons.Outlined.Security,
            title = "Site permissions",
            text = if (settings.sitePermissions.isEmpty()) "No remembered decisions. When a site asks for your camera, microphone or location, you can allow or block it and choose to remember the choice here." else "Remembered choices, per site. Remove one and Zuno will ask again next time.",
            confirmLabel = "Done",
        ) {
            if (settings.sitePermissions.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    settings.sitePermissions.sorted().forEach { entry ->
                        val decoded = PermKind.decode(entry)
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHighest).padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(decoded?.first ?: entry, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (decoded != null) "${decoded.second.label} · ${if (decoded.third) "Allowed" else "Blocked"}" else entry,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (decoded?.third == false) cs.error else cs.onSurfaceVariant,
                                )
                            }
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).elasticClickable { store.clearSitePermission(entry) }
                                    .semantics { contentDescription = "Forget $entry" },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Close, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pieces
// ---------------------------------------------------------------------------------------------

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 28.dp, bottom = 10.dp),
    )
}

/** Connected segments: 24dp outer corners, 6dp inner corners, 3dp gaps. */
@Composable
private fun Segments(vararg rows: @Composable () -> Unit) {
    val bg = groupContainer()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEachIndexed { i, row ->
            val big = 24.dp
            val small = 6.dp
            val shape: Shape = RoundedCornerShape(
                topStart = if (i == 0) big else small, topEnd = if (i == 0) big else small,
                bottomStart = if (i == rows.lastIndex) big else small, bottomEnd = if (i == rows.lastIndex) big else small,
            )
            Box(Modifier.fillMaxWidth().clip(shape).background(bg)) { row() }
        }
    }
}

/** Round leading badge: secondaryContainer circle with the icon in onSecondaryContainer. */
@Composable
private fun RowBadge(icon: ImageVector, danger: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (danger) cs.errorContainer else cs.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (danger) cs.onErrorContainer else cs.onSecondaryContainer, modifier = Modifier.size(21.dp)) }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().luminousElasticClickable(shape = RoundedCornerShape(6.dp), maxStretchPercent = .02f, maxTranslateDp = 1.dp) { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowBadge(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NavRow(icon: ImageVector, title: String, value: String?, badge: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().luminousElasticClickable(shape = RoundedCornerShape(6.dp), maxStretchPercent = .02f, maxTranslateDp = 1.dp, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowBadge(icon, danger)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (danger) cs.error else cs.onSurface)
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badge != null) {
            Box(Modifier.clip(RoundedCornerShape(14.dp)).background(cs.primary).padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(badge, style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onPrimary)
            }
        } else {
            Icon(Icons.Rounded.ChevronRight, null, tint = cs.onSurfaceVariant)
        }
    }
}

/** Big Shield tile: blocked counter + master switch. "Not yours" content -> tertiary family. */
@Composable
private fun ShieldHero(on: Boolean, blocked: Long, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (on) cs.tertiaryContainer else cs.surfaceContainerHigh, tween(260), label = "heroBg")
    val fg = if (on) cs.onTertiaryContainer else cs.onSurface
    val rot by animateFloatAsState(if (on) 0f else -90f, spring(dampingRatio = .5f, stiffness = 260f), label = "heroRot")
    val shape = RoundedCornerShape(32.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(bg)
            .luminousElasticClickable(shape = shape, maxStretchPercent = .03f, onClick = onToggle)
            .semantics { role = Role.Switch; selected = on }
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(64.dp).graphicsLayer { rotationZ = rot }.clip(MaterialShapes.SoftBurst.toShape())
                .background(if (on) cs.tertiary else cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Shield, null, tint = if (on) cs.onTertiary else cs.onSurfaceVariant, modifier = Modifier.size(30.dp).graphicsLayer { rotationZ = -rot })
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(if (on) formatCount(blocked) else "Off", style = MaterialTheme.typography.displaySmallEmphasized, color = fg)
            Text(if (on) "ads & trackers blocked by Zuno Shield" else "Zuno Shield isn't blocking ads", style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = .8f))
        }
        Switch(checked = on, onCheckedChange = { onToggle() })
    }
}

/** Quick-settings style tile; fills with primary when on. */
@Composable
private fun QuickTile(icon: ImageVector, title: String, subtitle: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (on) cs.primaryContainer else groupContainer(), tween(220), label = "tileBg")
    val corner: Dp by animateDpAsState(if (on) 28.dp else 20.dp, spring(dampingRatio = .55f, stiffness = 500f), label = "tileCorner")
    val shape = RoundedCornerShape(corner)
    Row(
        modifier.height(76.dp).clip(shape).background(bg)
            .luminousElasticClickable(shape = shape, maxStretchPercent = .05f, onClick = onClick)
            .semantics { role = Role.Switch; selected = on }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val chipBg by animateColorAsState(if (on) cs.primary else cs.surfaceContainerHighest, tween(220), label = "tileChip")
        Box(
            Modifier.size(40.dp).clip(if (on) MaterialShapes.Cookie9Sided.toShape() else CircleShape).background(chipBg),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (on) cs.onPrimary else cs.onSurfaceVariant, modifier = Modifier.size(21.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = if (on) cs.onPrimaryContainer else cs.onSurface, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = (if (on) cs.onPrimaryContainer else cs.onSurfaceVariant).copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** System / Light / Dark as a connected segmented control. */
@Composable
private fun ThemeSegments(value: DarkMode, onSelect: (DarkMode) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val items = listOf(
        DarkMode.SYSTEM to Icons.Outlined.BrightnessAuto,
        DarkMode.LIGHT to Icons.Outlined.LightMode,
        DarkMode.DARK to Icons.Outlined.DarkMode,
    )
    Row(Modifier.fillMaxWidth().padding(start = 54.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        items.forEachIndexed { i, (mode, icon) ->
            val sel = mode == value
            val outer by animateDpAsState(if (sel) 22.dp else 18.dp, spring(dampingRatio = .55f, stiffness = 500f), label = "segOuter")
            val inner by animateDpAsState(if (sel) 22.dp else 6.dp, spring(dampingRatio = .55f, stiffness = 500f), label = "segInner")
            val shape = RoundedCornerShape(
                topStart = if (i == 0) outer else inner, bottomStart = if (i == 0) outer else inner,
                topEnd = if (i == items.lastIndex) outer else inner, bottomEnd = if (i == items.lastIndex) outer else inner,
            )
            val bg by animateColorAsState(if (sel) cs.primary else cs.surfaceContainerHighest, tween(200), label = "segBg")
            val fg by animateColorAsState(if (sel) cs.onPrimary else cs.onSurfaceVariant, tween(200), label = "segFg")
            Row(
                Modifier.weight(1f).height(44.dp).clip(shape).background(bg)
                    .luminousElasticClickable(shape = shape, maxStretchPercent = .05f) { onSelect(mode) }
                    .semantics { role = Role.RadioButton; selected = sel },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(if (sel) Icons.Rounded.Check else icon, null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(mode.label, style = MaterialTheme.typography.labelLargeEmphasized, color = fg)
            }
        }
    }
}

/** Search engine monogram on a cookie; flips to primary when selected. */
@Composable
private fun EngineBadge(label: String, selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) cs.primary else cs.secondaryContainer, tween(220), label = "engBg")
    Box(Modifier.size(44.dp).clip(MaterialShapes.Cookie7Sided.toShape()).background(bg), contentAlignment = Alignment.Center) {
        Text(monogram(label), style = MaterialTheme.typography.titleMediumEmphasized, color = if (selected) cs.onPrimary else cs.onSecondaryContainer)
    }
}

private fun isDefaultBrowser(context: android.content.Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 29) return false
    val rm = context.getSystemService(android.app.role.RoleManager::class.java) ?: return false
    return rm.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER) &&
        rm.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)
}

/** Labelled borderless field (address-bar style) used by the custom-engine dialog. */
@Composable
private fun SettingsTextField(label: String, value: String, onChange: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(label.uppercase(), style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .07f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private data class AmoResult(
    val name: String,
    val slug: String,
    val summary: String?,
    val users: Int,
    val fileUrl: String?,
)

/** Searches Mozilla's add-on store (AMO API v5) for extensions matching [query]. */
private suspend fun searchAmo(query: String): List<AmoResult> =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val url = "https://addons.mozilla.org/api/v5/search/?q=${android.net.Uri.encode(query)}&type=extension&sort=users"
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) Zuno")
            }
            if (conn.responseCode != 200) return@runCatching emptyList()
            val root = org.json.JSONObject(conn.inputStream.bufferedReader().readText())
            val results = root.optJSONArray("results") ?: return@runCatching emptyList()
            (0 until results.length()).mapNotNull { i ->
                val r = results.optJSONObject(i) ?: return@mapNotNull null
                val fileUrl = r.optJSONObject("current_version")?.optJSONObject("file")?.optString("url")
                AmoResult(
                    name = r.optJSONObject("name")?.optString("en")?.takeIf { it.isNotBlank() }
                        ?: r.optString("slug"),
                    slug = r.optString("slug"),
                    summary = r.optJSONObject("summary")?.optString("en")?.takeIf { it.isNotBlank() },
                    users = r.optInt("average_daily_users"),
                    fileUrl = fileUrl?.takeIf { it.startsWith("http") },
                )
            }
        }.getOrDefault(emptyList())
    }

private fun defaultBrowserIntent(context: android.content.Context): android.content.Intent {
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val rm = context.getSystemService(android.app.role.RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)) {
            return rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER)
        }
    }
    return android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
}
