package com.zuno.browser.ui.browser

import com.zuno.browser.ui.AppIcons

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.zuno.browser.browser.monogram
import com.zuno.browser.ui.SheetHeaderButton
import com.zuno.browser.ui.SheetShape
import com.zuno.browser.ui.isAppDark
import com.zuno.browser.ui.luminousElasticClickable

/**
 * A site's badge on an expressive shape: its real favicon when [bitmap] is available,
 * otherwise a monogram letter on the shape.
 */
@Composable
fun SiteBadge(
    label: String,
    size: Dp,
    selected: Boolean = false,
    polygon: RoundedPolygon = MaterialShapes.Cookie9Sided,
    style: TextStyle = if (size >= 44.dp) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.labelLargeEmphasized,
    bitmap: android.graphics.Bitmap? = null,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).clip(polygon.toShape()).background(if (selected) cs.primary else cs.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(size * 0.72f),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
        } else {
            Text(monogram(label), style = style, color = if (selected) cs.onPrimary else cs.onPrimaryContainer)
        }
    }
}

/** Rotating Cookie12Sided with a counter-rotating Sunny: the hero "moment" of the start page. */
@Composable
fun HeroShapes(outer: Dp, inner: Dp, content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "hero")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "rot")
    val breathe by t.animateFloat(.96f, 1.04f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(outer), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(outer).graphicsLayer { rotationZ = rot; scaleX = breathe; scaleY = breathe }
                .clip(MaterialShapes.Cookie12Sided.toShape()).background(cs.primaryContainer),
        )
        Box(
            Modifier.size(inner).graphicsLayer { rotationZ = -rot * 1.5f }
                .clip(MaterialShapes.Sunny.toShape()).background(cs.primary),
        )
        content()
    }
}

/** Square-ish quick action used in rows inside sheets (Back, Forward, Reload, Share…). */
@Composable
fun ActionTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, active: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val cs = MaterialTheme.colorScheme
    val bg = when {
        active -> cs.primary
        !enabled -> cs.onSurface.copy(alpha = .06f)
        else -> cs.surfaceContainerHigh
    }
    val fg = when {
        active -> cs.onPrimary
        !enabled -> cs.onSurface.copy(alpha = .38f)
        else -> cs.onSurface
    }
    Column(
        modifier.clip(shape).background(bg).luminousElasticClickable(enabled = enabled, shape = shape, maxStretchPercent = .05f, onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMediumEmphasized, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Icon chip in the sheet colour language: primaryContainer in light, primary in dark. */
@Composable
fun chipColors(): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    return if (isAppDark()) cs.primary to cs.onPrimary else cs.primaryContainer to cs.onPrimaryContainer
}

/** Address-bar style borderless search field (library filters, tab search). */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 52.dp)
            .clip(RoundedCornerShape(26.dp)).background(cs.primary.copy(alpha = .055f))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Search, null, tint = cs.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant.copy(alpha = .6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .luminousElasticClickable(shape = CircleShape, onClick = { onChange("") })
                    .semantics { contentDescription = "Clear search" },
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.Close, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
        }
    }
}

fun formatCount(n: Long): String = when {
    n >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 10_000 -> String.format(java.util.Locale.US, "%.1fk", n / 1_000.0)
    else -> String.format(java.util.Locale.US, "%,d", n)
}

/** 48dp round icon action for list rows (Edit, Delete, Reveal…): meets the minimum touch target. */
@Composable
fun RowIconAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .luminousElasticClickable(shape = CircleShape, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
}

/** errorContainer pill for "Clear" / "Remove all" header actions. Always confirm behind it. */
@Composable
fun DestructivePill(label: String, icon: ImageVector, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.height(46.dp).clip(shape).background(cs.errorContainer)
            .luminousElasticClickable(shape = shape, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = cs.onErrorContainer, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onErrorContainer)
    }
}

/** Uppercase label over a borderless primary-tinted field: the form field used inside edit sheets. */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    password: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(label.uppercase(), style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .055f))
                .padding(start = 18.dp, end = if (trailing != null) 4.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                visualTransformation = visualTransformation,
                keyboardOptions = if (password) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
    }
}

/**
 * Create / edit flow: full-height sheet with the Cancel · title · Save header. Save stays
 * disabled until [canSave].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(
    title: String,
    canSave: Boolean,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = SheetShape) {
        SheetBody {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SheetHeaderButton("Cancel", primary = false, onClick = onDismiss)
                Text(title, style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.onSurface)
                SheetHeaderButton("Save", primary = true, icon = AppIcons.Check, enabled = canSave, onClick = onSave)
            }
            content()
        }
    }
}

/** Centred empty / status state: Cookie9Sided badge, emphasized title, supporting line, optional action. */
@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(34.dp), tint = cs.onPrimaryContainer) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = cs.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}
