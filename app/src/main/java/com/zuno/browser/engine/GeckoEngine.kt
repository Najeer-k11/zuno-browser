package com.zuno.browser.engine

import android.content.Context
import android.util.Log
import com.zuno.browser.data.BrowserSettings
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * Owns the single [GeckoRuntime] of the process (Gecko allows exactly one) and Zuno Shield,
 * the bundled ad-blocking WebExtension.
 *
 * Blocking is layered:
 *  1. Gecko Enhanced Tracking Protection with the ad, analytics, social, cryptomining and
 *     fingerprinting categories (Disconnect lists, shipped and updated by Gecko itself).
 *  2. Zuno Shield: network blocking against a bundled host list + cosmetic hiding of ad slots.
 *  3. Gecko's cookie-banner service, auto-rejecting consent popups.
 * Per-site allowlisting turns off (1) per session and (2) via the extension's config channel.
 */
object GeckoEngine {
    private const val TAG = "ZunoEngine"
    private const val SHIELD_ID = "shield@zuno.browser"
    private const val SHIELD_URI = "resource://android/assets/zunoblock/"
    const val NATIVE_APP = "zunoshield"
    private const val READER_ID = "reader@zuno.browser"
    private const val READER_URI = "resource://android/assets/zunoreader/"
    const val READER_NATIVE_APP = "zunoreader"
    private const val LOGIN_ID = "login@zuno.browser"
    private const val LOGIN_URI = "resource://android/assets/zunologins/"
    const val LOGIN_NATIVE_APP = "zunologins"
    const val UBO_ID = "uBlock0@raymondhill.net"

    lateinit var runtime: GeckoRuntime
        private set

    var shield: WebExtension? = null
        private set
    var reader: WebExtension? = null
        private set
    var logins: WebExtension? = null
        private set
    private var shieldPort: WebExtension.Port? = null
    private var lastSettings: BrowserSettings? = null

    /** Called when Shield (re)attaches, so the store can wire existing sessions to it. */
    var onShieldReady: ((WebExtension) -> Unit)? = null

    /** Called when the Reader extension (re)attaches, so the store can wire existing sessions. */
    var onReaderReady: ((WebExtension) -> Unit)? = null

    /** Called when the Logins extension (re)attaches, so the store can wire existing sessions. */
    var onLoginReady: ((WebExtension) -> Unit)? = null

    val isReady get() = ::runtime.isInitialized

    fun init(context: Context, settings: BrowserSettings) {
        if (isReady) return
        val cb = ContentBlocking.Settings.Builder()
            .antiTracking(trackingCategories(settings.strictTracking))
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .enhancedTrackingProtectionLevel(
                if (settings.strictTracking) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT,
            )
            .build()
        val rs = GeckoRuntimeSettings.Builder()
            .contentBlocking(cb)
            .javaScriptEnabled(settings.javaScript)
            .allowInsecureConnections(if (settings.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
            .fontSizeFactor(fontFactor(settings.textScale))
            .consoleOutput(false)
            .aboutConfigEnabled(true)
            .build()
        runtime = GeckoRuntime.create(context.applicationContext, rs)
        runtime.settings.setGlobalPrivacyControl(settings.globalPrivacyControl)
        lastSettings = settings
        setCookieBannerMode(settings.cookieBanners)
        applyDnsAndImagePrefs(settings)
        installExtensionPrompt()
        installShield()
        installReader()
        installLogins()
    }

    /** 100% maps to 0 (feature disabled = unchanged); anything else is a straight text zoom. */
    private fun fontFactor(percent: Int): Float = if (percent == 100) 0f else percent / 100f

    private fun trackingCategories(strict: Boolean): Int {
        val base = ContentBlocking.AntiTracking.AD or ContentBlocking.AntiTracking.ANALYTIC or
            ContentBlocking.AntiTracking.SOCIAL or ContentBlocking.AntiTracking.CRYPTOMINING or
            ContentBlocking.AntiTracking.FINGERPRINTING
        return if (strict) ContentBlocking.AntiTracking.STRICT or base else base
    }

    /** Pushes setting changes into the live runtime and Shield. */
    fun apply(settings: BrowserSettings) {
        if (!isReady) return
        val old = lastSettings
        lastSettings = settings
        val rs = runtime.settings
        if (old?.strictTracking != settings.strictTracking) {
            rs.contentBlocking.setAntiTracking(trackingCategories(settings.strictTracking))
            rs.contentBlocking.setEnhancedTrackingProtectionLevel(
                if (settings.strictTracking) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT,
            )
        }
        if (old?.javaScript != settings.javaScript) rs.setJavaScriptEnabled(settings.javaScript)
        if (old?.httpsOnly != settings.httpsOnly) {
            rs.setAllowInsecureConnections(if (settings.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
        }
        if (old?.globalPrivacyControl != settings.globalPrivacyControl) rs.setGlobalPrivacyControl(settings.globalPrivacyControl)
        if (old?.cookieBanners != settings.cookieBanners) setCookieBannerMode(settings.cookieBanners)
        if (old?.secureDns != settings.secureDns || old?.blockImages != settings.blockImages) applyDnsAndImagePrefs(settings)
        if (old?.textScale != settings.textScale) runCatching { rs.setFontSizeFactor(fontFactor(settings.textScale)) }
        if (old?.adBlock != settings.adBlock || old.allowlist != settings.allowlist || old.backgroundPlay != settings.backgroundPlay || old.pullToRefresh != settings.pullToRefresh) pushShieldConfig()
    }

    /** Secure DNS (mode 2 = TRR first, 0 = off) and image blocking (1 = allow, 2 = block). */
    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    private fun applyDnsAndImagePrefs(s: BrowserSettings) {
        runCatching {
            GeckoPreferenceController.setGeckoPref("network.trr.mode", if (s.secureDns) 2 else 0, GeckoPreferenceController.PREF_BRANCH_USER)
            GeckoPreferenceController.setGeckoPref("permissions.default.image", if (s.blockImages) 2 else 1, GeckoPreferenceController.PREF_BRANCH_USER)
        }.onFailure { Log.w(TAG, "dns/image prefs", it) }
    }

    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    private fun setCookieBannerMode(on: Boolean) {
        // 1 = reject all, 0 = off. Private-browsing mode follows the same choice.
        val mode = if (on) 1 else 0
        runCatching {
            GeckoPreferenceController.setGeckoPref("cookiebanners.service.mode", mode, GeckoPreferenceController.PREF_BRANCH_USER)
            GeckoPreferenceController.setGeckoPref("cookiebanners.service.mode.privateBrowsing", mode, GeckoPreferenceController.PREF_BRANCH_USER)
        }.onFailure { Log.w(TAG, "cookie banner pref", it) }
    }

    private fun installShield() {
        runtime.webExtensionController.ensureBuiltIn(SHIELD_URI, SHIELD_ID).accept(
            { ext ->
                if (ext == null) return@accept
                shield = ext
                ext.setMessageDelegate(object : WebExtension.MessageDelegate {
                    override fun onConnect(port: WebExtension.Port) {
                        shieldPort = port
                        port.setDelegate(object : WebExtension.PortDelegate {
                            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                                if ((message as? JSONObject)?.optString("type") == "ready") pushShieldConfig()
                            }
                            override fun onDisconnect(port: WebExtension.Port) {
                                if (shieldPort === port) shieldPort = null
                            }
                        })
                        pushShieldConfig()
                    }
                }, NATIVE_APP)
                onShieldReady?.invoke(ext)
            },
            { e -> Log.e(TAG, "Zuno Shield failed to install", e) },
        )
    }

    private fun installLogins() {
        runtime.webExtensionController.ensureBuiltIn(LOGIN_URI, LOGIN_ID).accept(
            { ext ->
                if (ext == null) return@accept
                logins = ext
                onLoginReady?.invoke(ext)
            },
            { e -> Log.e(TAG, "Zuno Logins failed to install", e) },
        )
    }

    private fun installReader() {
        runtime.webExtensionController.ensureBuiltIn(READER_URI, READER_ID).accept(
            { ext ->
                if (ext == null) return@accept
                reader = ext
                onReaderReady?.invoke(ext)
            },
            { e -> Log.e(TAG, "Zuno Reader failed to install", e) },
        )
    }

    private fun pushShieldConfig() {
        val s = lastSettings ?: return
        val msg = JSONObject()
            .put("type", "config")
            .put("enabled", s.adBlock)
            .put("allow", JSONArray(s.allowlist.toList()))
            .put("bgPlay", s.backgroundPlay)
            .put("pullRefresh", s.pullToRefresh)
        runCatching { shieldPort?.postMessage(msg) }
    }

    /** Auto-accept install prompts for extensions the user explicitly asked to install. */
    private fun installExtensionPrompt() {
        runtime.webExtensionController.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> =
                GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, false, false))
        })
    }

    /** One-tap install of uBlock Origin from addons.mozilla.org, for users wanting full filter lists. */
    fun installUBlockOrigin(onDone: (Result<String>) -> Unit) =
        installExtension("https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi", "uBlock Origin", onDone)

    /** Installs an extension from an .xpi URL (install prompts are auto-accepted: the user tapped Install). */
    fun installExtension(url: String, fallbackName: String, onDone: (Result<String>) -> Unit) {
        runtime.webExtensionController
            .install(url)
            .accept(
                { ext -> onDone(Result.success(ext?.metaData?.name ?: fallbackName)) },
                { e -> onDone(Result.failure(e ?: Exception("Install failed"))) },
            )
    }

    /** Enables or disables an installed extension, returning the updated metadata. */
    fun setExtensionEnabled(ext: WebExtension, enabled: Boolean, onDone: (WebExtension.MetaData?) -> Unit) {
        val source = WebExtensionController.EnableSource.USER
        val request = if (enabled) runtime.webExtensionController.enable(ext, source) else runtime.webExtensionController.disable(ext, source)
        request.accept({ updated -> onDone(updated?.metaData ?: ext.metaData) }, { onDone(null) })
    }

    fun listUserExtensions(onResult: (List<WebExtension>) -> Unit) {
        runtime.webExtensionController.list().accept(
            { list -> onResult(list.orEmpty().filter { it.id != SHIELD_ID && it.id != READER_ID && it.id != LOGIN_ID }) },
            { onResult(emptyList()) },
        )
    }

    fun uninstall(ext: WebExtension, onDone: () -> Unit) {
        runtime.webExtensionController.uninstall(ext).accept({ onDone() }, { onDone() })
    }

    /** Wire a session to Shield so its content script can report blocked counts. */
    fun attachShield(session: GeckoSession, delegate: WebExtension.MessageDelegate) {
        val ext = shield ?: return
        session.webExtensionController.setMessageDelegate(ext, delegate, NATIVE_APP)
    }

    /** Wire a session to Reader so the app can toggle the simplified view per tab. */
    fun attachReader(session: GeckoSession, delegate: WebExtension.MessageDelegate) {
        val ext = reader ?: return
        session.webExtensionController.setMessageDelegate(ext, delegate, READER_NATIVE_APP)
    }

    /** Wire a session to Logins so captured credentials and autofill requests flow per tab. */
    fun attachLogins(session: GeckoSession, delegate: WebExtension.MessageDelegate) {
        val ext = logins ?: return
        session.webExtensionController.setMessageDelegate(ext, delegate, LOGIN_NATIVE_APP)
    }

    /** Cookies, storage and cache for one site (and its subdomains). */
    fun clearSiteData(host: String, onDone: () -> Unit) {
        val base = host.removePrefix("www.")
        runtime.storageController.clearDataFromBaseDomain(base, StorageController.ClearFlags.ALL).accept({ onDone() }, { onDone() })
    }

    fun clearBrowsingData(onDone: () -> Unit) = clearBrowsingData(StorageController.ClearFlags.ALL, onDone)

    /** Clears only the selected storage categories (cookies/site data, caches, site settings). */
    fun clearBrowsingData(flags: Long, onDone: () -> Unit) {
        runtime.storageController.clearData(flags).accept({ onDone() }, { onDone() })
    }
}
