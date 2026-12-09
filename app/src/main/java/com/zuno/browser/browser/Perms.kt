package com.zuno.browser.browser

import android.Manifest

/**
 * A kind of site permission a page can ask for. [key] is the persisted token used in
 * `BrowserSettings.sitePermissions` entries ("host|key|allow"); [androidPerms] are the runtime
 * permissions Gecko asks the embedder to obtain before access is possible.
 */
enum class PermKind(
    val label: String,
    val key: String,
    val androidPerms: List<String>,
) {
    CAMERA("Camera", "camera", listOf(Manifest.permission.CAMERA)),
    MICROPHONE("Microphone", "microphone", listOf(Manifest.permission.RECORD_AUDIO)),
    LOCATION("Location", "location", listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
    NOTIFICATIONS("Notifications", "notifications", listOf(Manifest.permission.POST_NOTIFICATIONS)),
    STORAGE("Unlimited storage", "storage", emptyList());

    fun encode(host: String, allowed: Boolean) = "$host|$key|${if (allowed) "allow" else "deny"}"

    companion object {
        fun fromKey(key: String): PermKind? = entries.firstOrNull { it.key == key }

        /** Decodes a persisted "host|kind|decision" entry; null when malformed. */
        fun decode(entry: String): Triple<String, PermKind, Boolean>? {
            val parts = entry.split("|")
            if (parts.size != 3) return null
            val kind = fromKey(parts[1]) ?: return null
            val allowed = when (parts[2]) {
                "allow" -> true
                "deny" -> false
                else -> return null
            }
            return Triple(parts[0], kind, allowed)
        }
    }
}

/**
 * A pending site-permission prompt for the UI layer to answer. [respond] must be called exactly
 * once (the UI guards with [done]); `remember` asks the store to persist the decision per site.
 */
class SitePermissionPrompt(
    val host: String,
    val kinds: List<PermKind>,
    private val complete: (allowed: Boolean, remember: Boolean) -> Unit,
) {
    @Volatile var done = false
        private set

    fun respond(allowed: Boolean, remember: Boolean) {
        if (done) return
        done = true
        complete(allowed, remember)
    }
}

/**
 * A pending Android runtime-permission request, bridged from the Gecko delegate (which runs
 * outside Compose) to the activity-result launcher in the UI layer.
 */
class AndroidPermissionsRequest(
    val permissions: Array<String>,
    val callback: (Map<String, Boolean>) -> Unit,
)
