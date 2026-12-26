package com.zuno.browser.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zuno.browser.ui.theme.DarkMode
import com.zuno.browser.ui.theme.Palette
import com.zuno.browser.ui.theme.ThemeSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// A settings file damaged by a kill mid-write (the OS reclaims idle apps) must not crash every
// launch: fall back to defaults and let the app open. replaceFileCorruptionHandler swaps the
// bad file out instead of rethrowing CorruptionException on each read.
private val Context.dataStore by preferencesDataStore(
    "zuno_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

enum class SearchEngine(val label: String, val template: String, val suggestTemplate: String? = null) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/ac/?q=%s&type=list"),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?q=%s"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s", "https://search.brave.com/api/suggest?q=%s"),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=%s", "https://www.ecosia.org/search/sugg?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s", "https://suggestqueries.google.com/complete/search?client=firefox&q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s", "https://api.bing.com/qsonhs.aspx?type=CB&q=%s");

    fun url(query: String): String = template.replace("%s", android.net.Uri.encode(query))
}

/** A resolved search engine (preset or custom) as label + URL template. */
data class ResolvedEngine(val label: String, val template: String) {
    fun url(query: String): String = template.replace("%s", android.net.Uri.encode(query))
}

/** Splits a stored "label|template" custom-engine entry; null when malformed. */
fun decodeCustomEngine(entry: String): ResolvedEngine? {
    val i = entry.indexOf('|')
    if (i <= 0 || i == entry.lastIndex) return null
    val template = entry.substring(i + 1)
    if (!template.contains("%s")) return null
    return ResolvedEngine(entry.substring(0, i), template)
}

/** The engine actually used for searches: the selected custom engine, else the preset. */
fun BrowserSettings.activeEngine(): ResolvedEngine {
    if (customEngine.isNotBlank() && customEngine in customEngines) {
        decodeCustomEngine(customEngine)?.let { return it }
    }
    return ResolvedEngine(searchEngine.label, searchEngine.template)
}

data class BrowserSettings(
    val theme: ThemeSettings = ThemeSettings(),
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    /** Zuno Shield network + cosmetic blocking. */
    val adBlock: Boolean = true,
    /** Gecko Enhanced Tracking Protection: strict instead of standard. */
    val strictTracking: Boolean = true,
    /** Auto-reject cookie consent banners (Gecko cookie banner service). */
    val cookieBanners: Boolean = true,
    val httpsOnly: Boolean = false,
    val globalPrivacyControl: Boolean = true,
    /** Zen-style compact mode: the dock slides away while scrolling down. */
    val compactMode: Boolean = true,
    /** Keep web audio/video playing with Zuno in the background (YouTube, YouTube Music, …). */
    val backgroundPlay: Boolean = true,
    val javaScript: Boolean = true,
    /** Pull down from the top of a page to reload it. */
    val pullToRefresh: Boolean = true,
    /** Fetch live suggestions from the search engine while typing (off by default: queries leave the device). */
    val searchSuggestions: Boolean = false,
    /** Require biometric/device-credential unlock when Zuno resumes. */
    val appLock: Boolean = false,
    /** Use encrypted DNS (TRR) for lookups. */
    val secureDns: Boolean = true,
    /** Block images on web pages (faster loads, plainer pages). */
    val blockImages: Boolean = false,
    /** Web-text zoom percent (100 = unchanged). */
    val textScale: Int = 100,
    /** User-defined search engines, encoded "label|template" (template contains %s). */
    val customEngines: Set<String> = emptySet(),
    /** The currently selected custom engine entry, or "" when a preset engine is active. */
    val customEngine: String = "",
    /** AES-GCM encrypted password vault (Base64 IV||ciphertext), "" until first saved login. */
    val vaultCipher: String = "",
    /** Hosts (no www.) where blocking is off. */
    val allowlist: Set<String> = emptySet(),
    /** Remembered per-site permission decisions, encoded "host|kind|allow|deny" (see PermKind). */
    val sitePermissions: Set<String> = emptySet(),
    val blockedTotal: Long = 0,
    val onboarded: Boolean = false,
    /** The one-time "add uBlock Origin" suggestion has been shown (or uBO was already there). */
    val uboPrompted: Boolean = false,
)

class SettingsRepository(private val context: Context) {
    private object K {
        val dynamic = booleanPreferencesKey("dynamic_color")
        val palette = stringPreferencesKey("palette")
        val dark = stringPreferencesKey("dark_mode")
        val amoled = booleanPreferencesKey("amoled")
        val engine = stringPreferencesKey("search_engine")
        val adBlock = booleanPreferencesKey("ad_block")
        val strict = booleanPreferencesKey("strict_tracking")
        val banners = booleanPreferencesKey("cookie_banners")
        val https = booleanPreferencesKey("https_only")
        val gpc = booleanPreferencesKey("gpc")
        val compact = booleanPreferencesKey("compact_mode")
        val bgPlay = booleanPreferencesKey("background_play")
        val js = booleanPreferencesKey("javascript")
        val ptr = booleanPreferencesKey("pull_to_refresh")
        val sugg = booleanPreferencesKey("search_suggestions")
        val lock = booleanPreferencesKey("app_lock")
        val dns = booleanPreferencesKey("secure_dns")
        val blockImg = booleanPreferencesKey("block_images")
        val textScale = intPreferencesKey("text_scale")
        val customEngines = stringSetPreferencesKey("custom_engines")
        val customEngine = stringPreferencesKey("custom_engine")
        val vault = stringPreferencesKey("vault_cipher")
        val allow = stringSetPreferencesKey("allowlist")
        val sitePerms = stringSetPreferencesKey("site_permissions")
        val blocked = longPreferencesKey("blocked_total")
        val onboarded = booleanPreferencesKey("onboarded")
        val uboPrompted = booleanPreferencesKey("ubo_prompted")
    }

    val settings: Flow<BrowserSettings> = context.dataStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings() = BrowserSettings(
        theme = ThemeSettings(
            dynamicColor = this[K.dynamic] ?: true,
            palette = this[K.palette]?.let { n -> Palette.entries.firstOrNull { it.name == n } } ?: Palette.CONCEPT,
            darkMode = this[K.dark]?.let { n -> DarkMode.entries.firstOrNull { it.name == n } } ?: DarkMode.SYSTEM,
            amoledBlack = this[K.amoled] ?: false,
        ),
        searchEngine = this[K.engine]?.let { n -> SearchEngine.entries.firstOrNull { it.name == n } } ?: SearchEngine.DUCKDUCKGO,
        adBlock = this[K.adBlock] ?: true,
        strictTracking = this[K.strict] ?: true,
        cookieBanners = this[K.banners] ?: true,
        httpsOnly = this[K.https] ?: false,
        globalPrivacyControl = this[K.gpc] ?: true,
        compactMode = this[K.compact] ?: true,
        backgroundPlay = this[K.bgPlay] ?: true,
        javaScript = this[K.js] ?: true,
        pullToRefresh = this[K.ptr] ?: true,
        searchSuggestions = this[K.sugg] ?: false,
        appLock = this[K.lock] ?: false,
        secureDns = this[K.dns] ?: true,
        blockImages = this[K.blockImg] ?: false,
        textScale = this[K.textScale] ?: 100,
        customEngines = this[K.customEngines] ?: emptySet(),
        customEngine = this[K.customEngine] ?: "",
        vaultCipher = this[K.vault] ?: "",
        allowlist = this[K.allow] ?: emptySet(),
        sitePermissions = this[K.sitePerms] ?: emptySet(),
        blockedTotal = this[K.blocked] ?: 0L,
        onboarded = this[K.onboarded] ?: false,
        uboPrompted = this[K.uboPrompted] ?: false,
    )

    suspend fun update(transform: (BrowserSettings) -> BrowserSettings) {
        context.dataStore.edit { p ->
            val s = transform(p.toSettings())
            p[K.dynamic] = s.theme.dynamicColor
            p[K.palette] = s.theme.palette.name
            p[K.dark] = s.theme.darkMode.name
            p[K.amoled] = s.theme.amoledBlack
            p[K.engine] = s.searchEngine.name
            p[K.adBlock] = s.adBlock
            p[K.strict] = s.strictTracking
            p[K.banners] = s.cookieBanners
            p[K.https] = s.httpsOnly
            p[K.gpc] = s.globalPrivacyControl
            p[K.compact] = s.compactMode
            p[K.bgPlay] = s.backgroundPlay
            p[K.js] = s.javaScript
            p[K.ptr] = s.pullToRefresh
            p[K.sugg] = s.searchSuggestions
            p[K.lock] = s.appLock
            p[K.dns] = s.secureDns
            p[K.blockImg] = s.blockImages
            p[K.textScale] = s.textScale
            p[K.customEngines] = s.customEngines
            p[K.customEngine] = s.customEngine
            p[K.vault] = s.vaultCipher
            p[K.allow] = s.allowlist
            p[K.sitePerms] = s.sitePermissions
            p[K.blocked] = s.blockedTotal
            p[K.onboarded] = s.onboarded
            p[K.uboPrompted] = s.uboPrompted
        }
    }

    suspend fun addBlocked(delta: Long) {
        if (delta <= 0) return
        context.dataStore.edit { p -> p[K.blocked] = (p[K.blocked] ?: 0L) + delta }
    }
}
