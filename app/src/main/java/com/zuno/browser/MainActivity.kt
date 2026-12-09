package com.zuno.browser

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.zuno.browser.ui.browser.ZunoRoot
import com.zuno.browser.ui.theme.DarkMode
import com.zuno.browser.ui.theme.ExpressiveTheme
import com.zuno.browser.ui.theme.Palette
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as ZunoApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val settings by app.settings.collectAsStateWithLifecycle()
            // Private mode recolours the whole app (dark violet) so it's unmistakable.
            val theme = if (app.store.privateMode) {
                settings.theme.copy(darkMode = DarkMode.DARK, dynamicColor = false, palette = Palette.VIOLET)
            } else settings.theme
            // Gecko asked (via the store) for picture-in-picture: enter it on this activity.
            LaunchedEffect(app.store.pipEnterCounter) {
                if (app.store.pipEnterCounter > 0) enterPipNow()
            }
            ExpressiveTheme(theme) {
                ZunoRoot(
                    store = app.store,
                    settings = settings,
                    onUpdate = { f -> lifecycleScope.launch { app.repo.update(f) } },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        app.store.saveNow()
    }

    /** The user is leaving (Home/recents): offer the playing video to picture-in-picture. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        app.store.enterPipIfVideoPlaying()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        app.store.inPip = isInPictureInPictureMode
    }

    private fun enterPipNow() {
        if (isInPictureInPictureMode) return
        val rect = Rect()
        window.decorView.getGlobalVisibleRect(rect)
        val builder = PictureInPictureParams.Builder()
            .setSourceRectHint(rect)
            .setAspectRatio(Rational(16, 9))
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            builder.setSeamlessResizeEnabled(true)
        }
        runCatching { enterPictureInPictureMode(builder.build()) }
    }

    /** VIEW (links from other apps), SEND (shared text) and WEB_SEARCH open in a new tab. */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val store = app.store
        if (intent.getStringExtra("open_downloads") != null) store.openDownloadsCounter++
        val isCustomTab = androidx.browser.customtabs.CustomTabsSessionToken.getSessionTokenFromIntent(intent) != null
        when (intent.action) {
            Intent.ACTION_MAIN -> store.customTabActive = false
            Intent.ACTION_VIEW -> intent.dataString?.let { url ->
                if (isCustomTab) {
                    store.openCustomTab(url)
                } else {
                    store.customTabActive = false
                    store.newTab(url, external = true)
                }
            }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                val url = Regex("https?://\\S+").find(text)?.value
                store.submit(url ?: text, newTab = true)
            }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")?.let { store.submit(it, newTab = true) }
        }
    }
}
