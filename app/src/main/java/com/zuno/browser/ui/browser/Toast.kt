package com.zuno.browser.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zuno.browser.ui.glass
import com.zuno.browser.ui.isAppDark
import kotlinx.coroutines.launch

/**
 * Zuno's toast: a frosted-glass pill matching the dock (same tint, radius and soft shadow) with a
 * cookie-shaped tonal icon badge. Springs up from the dock. Replaces the stock M3 snackbar.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZunoToast(message: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val dark = isAppDark()
    val tint = if (dark) cs.surfaceContainer.copy(alpha = .88f) else cs.surfaceContainerLow.copy(alpha = .84f)
    val error = isErrorMessage(message)
    val shape = RoundedCornerShape(BAR_HEIGHT / 2)

    val scale = remember { Animatable(.82f) }
    val lift = remember { Animatable(24f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(message) {
        launch { alpha.animateTo(1f, tween(140)) }
        launch { lift.animateTo(0f, spring(dampingRatio = .62f, stiffness = 420f)) }
        scale.animateTo(1f, spring(dampingRatio = .58f, stiffness = 420f))
    }

    Row(
        modifier
            .widthIn(max = 460.dp)
            .heightIn(min = 52.dp)
            .graphicsLayer {
                scaleX = scale.value; scaleY = scale.value
                translationY = lift.value.dp.toPx(); this.alpha = alpha.value
                transformOrigin = TransformOrigin(.5f, 1f)
            }
            // Solid base under the glass sheen so busy pages never show through the text.
            .background(if (dark) cs.surfaceContainer else cs.surfaceContainerLow, shape)
            .glass(shape, tint, .88f, shadowElevation = 10.dp)
            .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                .background(if (error) cs.errorContainer else cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(toastIcon(message), null, Modifier.size(20.dp), tint = if (error) cs.onErrorContainer else cs.onPrimaryContainer)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun isErrorMessage(m: String): Boolean {
    val s = m.lowercase()
    return s.startsWith("couldn't") || s.contains("failed") || s.startsWith("no app")
}

private fun toastIcon(m: String): ImageVector {
    val s = m.lowercase()
    return when {
        isErrorMessage(m) -> Icons.Outlined.ErrorOutline
        s.contains("copied") -> Icons.Outlined.ContentCopy
        s.contains("block") || s.contains("shield") -> Icons.Outlined.Shield
        s.contains("download") || s.startsWith("saved") -> Icons.Outlined.Download
        s.contains("install") || s.contains("ublock") || s.contains("extension") -> Icons.Outlined.Extension
        else -> Icons.Outlined.Info
    }
}
