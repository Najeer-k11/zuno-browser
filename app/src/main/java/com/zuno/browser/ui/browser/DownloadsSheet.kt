package com.zuno.browser.ui.browser

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zuno.browser.browser.BrowserStore
import com.zuno.browser.browser.DownloadItem
import com.zuno.browser.browser.DownloadStatus
import com.zuno.browser.browser.hostOf
import com.zuno.browser.ui.ExpressiveDialog
import com.zuno.browser.ui.SettingIcon
import com.zuno.browser.ui.SettingsDivider
import com.zuno.browser.ui.SheetGroup
import com.zuno.browser.ui.SheetHeaderButton
import com.zuno.browser.ui.SheetShape
import com.zuno.browser.ui.elasticClickable

/** Downloads list: progress, open, share, delete; plus a shortcut to the system Downloads folder. */
@Composable
fun DownloadsSheet(store: BrowserStore, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dl = store.downloads
    var confirmDelete by remember { mutableStateOf<DownloadItem?>(null) }
    LaunchedEffect(Unit) { dl.prune() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = SheetShape) {
        SheetBody {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Downloads", style = MaterialTheme.typography.headlineMediumEmphasized, color = cs.onSurface, modifier = Modifier.weight(1f))
                SheetHeaderButton("Folder", primary = false, icon = Icons.Outlined.FolderOpen, onClick = { dl.openFolder() })
            }

            val items = dl.items.toList()
            if (items.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(72.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Download, null, Modifier.size(34.dp), tint = cs.onPrimaryContainer) }
                    Text("No downloads yet", style = MaterialTheme.typography.titleMediumEmphasized, color = cs.onSurface)
                    Text("Files you download show up here", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            } else {
                SheetGroup {
                    items.forEachIndexed { i, item ->
                        if (i > 0) SettingsDivider()
                        DownloadRow(
                            item,
                            onOpen = {
                                when (item.status) {
                                    DownloadStatus.DONE -> dl.open(item)
                                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> { dl.retry(item) { store.selectedTab?.session?.loadUri(it) ?: store.newTab(it) }; onDismiss() }
                                    DownloadStatus.RUNNING -> Unit
                                }
                            },
                            onShare = { dl.share(item) },
                            onDelete = { confirmDelete = item },
                            onCancel = { dl.cancel(item) },
                            onRemove = { dl.remove(item) },
                        )
                    }
                }
                if (items.any { it.status != DownloadStatus.RUNNING }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        SheetHeaderButton("Clear list", primary = false, onClick = { dl.clearFinished() })
                    }
                }
            }
        }
    }

    confirmDelete?.let { item ->
        ExpressiveDialog(
            onDismiss = { confirmDelete = null },
            title = "Delete file?",
            icon = Icons.Rounded.Delete,
            text = "${item.name} will be deleted from your device.",
            confirmLabel = "Delete",
            onConfirm = { dl.delete(item); confirmDelete = null },
            dismissLabel = "Cancel",
            destructive = true,
        )
    }
}

@Composable
private fun DownloadRow(
    item: DownloadItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val failed = item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELLED
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).elasticClickable(enabled = item.status != DownloadStatus.RUNNING, onClick = onOpen)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (failed) SettingIcon(Icons.Outlined.ErrorOutline, tint = cs.error) else SettingIcon(fileIcon(item.mime, item.name))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val size = { b: Long -> Formatter.formatShortFileSize(context, b) }
            val sub = when (item.status) {
                DownloadStatus.RUNNING -> item.progress?.let { p -> "${size(item.received)} of ${size(item.total)} · ${(p * 100).toInt()}%" } ?: "${size(item.received)} · Downloading…"
                DownloadStatus.DONE -> listOfNotNull(
                    item.total.takeIf { it > 0 }?.let(size),
                    hostOf(item.url).ifBlank { null },
                    DateUtils.getRelativeTimeSpanString(item.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                ).joinToString(" · ")
                DownloadStatus.FAILED -> "Failed · tap to retry"
                DownloadStatus.CANCELLED -> "Cancelled · tap to retry"
            }
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = if (failed) cs.error else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.status == DownloadStatus.RUNNING) {
                Spacer(Modifier.height(6.dp))
                val p = item.progress
                if (p != null) LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.width(4.dp))
        when (item.status) {
            DownloadStatus.RUNNING -> RowIcon(Icons.Rounded.Close, "Cancel", onCancel)
            DownloadStatus.DONE -> {
                RowIcon(Icons.Outlined.Share, "Share", onShare)
                RowIcon(Icons.Rounded.Delete, "Delete", onDelete)
            }
            else -> {
                RowIcon(Icons.Rounded.Refresh, "Retry", onOpen)
                RowIcon(Icons.Rounded.Close, "Remove", onRemove)
            }
        }
    }
}

@Composable
private fun RowIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(CircleShape).elasticClickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun fileIcon(mime: String, name: String): ImageVector {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when {
        mime.startsWith("image/") -> Icons.Outlined.Image
        mime.startsWith("video/") -> Icons.Outlined.Movie
        mime.startsWith("audio/") -> Icons.Outlined.Audiotrack
        mime == "application/pdf" || ext == "pdf" -> Icons.Outlined.PictureAsPdf
        ext == "apk" || mime == "application/vnd.android.package-archive" -> Icons.Outlined.Android
        ext in setOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2") || mime.contains("zip") || mime.contains("compressed") -> Icons.Outlined.FolderZip
        mime.startsWith("text/") || ext in setOf("doc", "docx", "odt", "rtf", "txt", "md", "xls", "xlsx", "ppt", "pptx", "csv", "epub") -> Icons.Outlined.Description
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}
