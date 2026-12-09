package com.zuno.browser.ui.browser

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zuno.browser.browser.BookmarkEntry
import com.zuno.browser.browser.BrowserStore
import com.zuno.browser.browser.ClosedTab
import com.zuno.browser.browser.HistoryEntry
import com.zuno.browser.browser.hostOf
import com.zuno.browser.ui.BackTitleBar
import com.zuno.browser.ui.ExpressiveDialog
import com.zuno.browser.ui.SheetHeaderButton
import com.zuno.browser.ui.groupContainer
import com.zuno.browser.ui.luminousElasticClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/** Which page of the library (bookmarks / history / recently closed) a caller asked for. */
enum class LibraryTab { BOOKMARKS, HISTORY, CLOSED }

/**
 * The library: saved pages, browsing history and recently closed tabs, one segmented screen
 * in the Settings style. Opened from the page menu, the sidebar and Settings.
 */
@Composable
fun LibraryScreen(
    store: BrowserStore,
    initial: LibraryTab,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var tab by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<BookmarkEntry?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmClearClosed by remember { mutableStateOf(false) }
    LaunchedEffect(tab) { query = "" }
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(bookmarksToHtml(store.bookmarks).toByteArray(Charsets.UTF_8))
                    } ?: error("open")
                }.isSuccess
                withContext(Dispatchers.Main) { store.message(if (ok) "Bookmarks exported" else "Export failed") }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val parsed = runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: error("open")
                    parseBookmarksHtml(text)
                }.getOrDefault(emptyList())
                withContext(Dispatchers.Main) {
                    val added = store.importBookmarks(parsed)
                    store.message(if (added > 0) "Imported $added bookmark${if (added == 1) "" else "s"}" else "No new bookmarks found")
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(cs.background).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        BackTitleBar("Library", onBack)

        // Segmented tabs.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibrarySegment(Icons.Outlined.BookmarkBorder, "Bookmarks", tab == LibraryTab.BOOKMARKS, Modifier.weight(1f)) { tab = LibraryTab.BOOKMARKS }
            LibrarySegment(Icons.Outlined.History, "History", tab == LibraryTab.HISTORY, Modifier.weight(1f)) { tab = LibraryTab.HISTORY }
            LibrarySegment(Icons.AutoMirrored.Rounded.Undo, "Closed", tab == LibraryTab.CLOSED, Modifier.weight(1f)) { tab = LibraryTab.CLOSED }
        }

        when (tab) {
            LibraryTab.BOOKMARKS -> {
                SearchField(query, { query = it }, "Search bookmarks")
                val folders = store.bookmarkFolders
                if (folders.size > 1 || folder != null) {
                    LazyRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "all") { FolderChip("All", folder == null) { folder = null } }
                        items(folders, key = { "f$it" }) { f -> FolderChip(f, folder == f) { folder = f } }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (store.bookmarks.isNotEmpty()) {
                        SheetHeaderButton("Export", primary = false, icon = Icons.Outlined.Download, onClick = {
                            exportLauncher.launch("zuno-bookmarks.html")
                        })
                        Spacer(Modifier.width(8.dp))
                    }
                    SheetHeaderButton("Import", primary = true, icon = Icons.Outlined.Upload, onClick = {
                        importLauncher.launch(arrayOf("text/html", "*/*"))
                    })
                }
                val q = query.trim()
                val shown = store.bookmarks.filter { b ->
                    (folder == null || b.folder == folder) &&
                        (q.isEmpty() || b.title.contains(q, true) || b.url.contains(q, true))
                }
                if (shown.isEmpty()) {
                    EmptyLibrary(
                        Icons.Outlined.BookmarkBorder,
                        if (q.isEmpty() && store.bookmarks.isEmpty()) "No bookmarks yet" else "No matches",
                        if (q.isEmpty() && store.bookmarks.isEmpty()) "Tap the star in a page's menu to save it here." else "Nothing matches \"$q\" in this folder.",
                        Modifier.weight(1f),
                    )
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item(key = "count") { SectionLabel("${shown.size} bookmark${if (shown.size == 1) "" else "s"}") }
                        items(shown, key = { it.id }) { b ->
                            LibraryRow(
                                title = b.title.ifBlank { hostOf(b.url) },
                                subtitle = listOf(hostOf(b.url), b.folder).filter { it.isNotBlank() }.joinToString(" · "),
                                badge = hostOf(b.url).ifBlank { b.title },
                                bitmap = store.faviconForHost(hostOf(b.url)),
                                onClick = { store.newTab(b.url); onBack() },
                                onLongClick = { copyToClipboard(context, b.url); store.message("Link copied") },
                            ) {
                                SmallRound(Icons.Outlined.Edit, "Edit bookmark") { editing = b }
                                SmallRound(Icons.Rounded.Delete, "Delete bookmark") { store.deleteBookmark(b.id); store.message("Bookmark deleted") }
                            }
                        }
                        item(key = "spacer") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
                    }
                }
            }

            LibraryTab.HISTORY -> {
                SearchField(query, { query = it }, "Search history")
                val q = query.trim()
                val shown = if (q.isEmpty()) store.history else store.history.filter { it.title.contains(q, true) || it.url.contains(q, true) }
                if (shown.isEmpty()) {
                    EmptyLibrary(
                        Icons.Outlined.History,
                        if (q.isEmpty()) "No history yet" else "No matches",
                        if (q.isEmpty()) "Pages you visit will show up here." else "Nothing matches \"$q\".",
                        Modifier.weight(1f),
                    )
                } else {
                    val groups = historyGroups(shown)
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item(key = "head") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${shown.size} page${if (shown.size == 1) "" else "s"}", style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                                ClearChip { confirmClearHistory = true }
                            }
                        }
                        groups.forEach { (label, entries) ->
                            item(key = "g$label") { SectionLabel(label) }
                            items(entries, key = { "h$it.url" }) { h ->
                                LibraryRow(
                                    title = h.title.ifBlank { hostOf(h.url) },
                                    subtitle = listOf(hostOf(h.url), relativeTime(h.time)).filter { it.isNotBlank() }.joinToString(" · "),
                                    badge = hostOf(h.url).ifBlank { h.title },
                                    bitmap = store.faviconForHost(hostOf(h.url)),
                                    onClick = { store.newTab(h.url); onBack() },
                                    onLongClick = { copyToClipboard(context, h.url); store.message("Link copied") },
                                ) {
                                    SmallRound(Icons.Rounded.Delete, "Delete history entry") { store.deleteHistoryEntry(h); store.message("Removed from history") }
                                }
                            }
                        }
                        item(key = "spacer") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
                    }
                }
            }

            LibraryTab.CLOSED -> {
                if (store.closedTabs.isEmpty()) {
                    EmptyLibrary(
                        Icons.AutoMirrored.Rounded.Undo,
                        "Nothing closed recently",
                        "Tabs you close will stay here until you reopen or clear them.",
                        Modifier.weight(1f),
                    )
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item(key = "head") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${store.closedTabs.size} closed tab${if (store.closedTabs.size == 1) "" else "s"}", style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                                ClearChip { confirmClearClosed = true }
                            }
                        }
                        items(store.closedTabs.toList(), key = { "c$it.url$it.time" }) { c: ClosedTab ->
                            LibraryRow(
                                title = c.title.ifBlank { hostOf(c.url) },
                                subtitle = listOf(hostOf(c.url), relativeTime(c.time)).filter { it.isNotBlank() }.joinToString(" · "),
                                badge = hostOf(c.url).ifBlank { c.title },
                                bitmap = store.faviconForHost(hostOf(c.url)),
                                onClick = { store.restoreClosed(c); onBack() },
                            ) {
                                SmallRound(Icons.AutoMirrored.Rounded.Undo, "Reopen tab") { store.restoreClosed(c); onBack() }
                                SmallRound(Icons.Rounded.Close, "Remove from list") { store.removeClosed(c) }
                            }
                        }
                        item(key = "spacer") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
                    }
                }
            }
        }
    }

    editing?.let { b ->
        var title by remember(b.id) { mutableStateOf(b.title) }
        var folderText by remember(b.id) { mutableStateOf(b.folder) }
        ExpressiveDialog(
            onDismiss = { editing = null },
            icon = Icons.Outlined.Edit,
            title = "Edit bookmark",
            confirmLabel = "Save",
            dismissLabel = "Cancel",
            onConfirm = { store.updateBookmark(b.id, title, folderText); editing = null; store.message("Bookmark saved") },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryField("Title", title) { title = it }
                LibraryField("Folder", folderText) { folderText = it }
                if (store.bookmarkFolders.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        store.bookmarkFolders.forEach { f ->
                            FolderChip(f, folderText == f) { folderText = f }
                        }
                    }
                }
            }
        }
    }

    if (confirmClearHistory) {
        ExpressiveDialog(
            onDismiss = { confirmClearHistory = false },
            icon = Icons.Outlined.DeleteSweep,
            title = "Clear all history?",
            text = "Every page in your history will be removed. This can't be undone.",
            confirmLabel = "Clear",
            dismissLabel = "Cancel",
            destructive = true,
            onConfirm = { store.clearHistory(); confirmClearHistory = false; store.message("History cleared") },
        )
    }
    if (confirmClearClosed) {
        ExpressiveDialog(
            onDismiss = { confirmClearClosed = false },
            icon = Icons.AutoMirrored.Rounded.Undo,
            title = "Clear recently closed?",
            text = "Closed tabs will no longer be reopenable from here.",
            confirmLabel = "Clear",
            dismissLabel = "Cancel",
            destructive = true,
            onConfirm = { store.clearClosed(); confirmClearClosed = false; store.message("Recently closed cleared") },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Pieces
// ---------------------------------------------------------------------------------------------

@Composable
private fun LibrarySegment(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) cs.primaryContainer else groupContainer(), tween(200), label = "libSeg")
    val fg by animateColorAsState(if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant, tween(200), label = "libSegFg")
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(18.dp)).background(bg)
            .luminousElasticClickable(shape = RoundedCornerShape(18.dp), onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLargeEmphasized, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FolderChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) cs.primaryContainer else groupContainer(), tween(200), label = "folderChip")
    val fg by animateColorAsState(if (selected) cs.onPrimaryContainer else cs.onSurface, tween(200), label = "folderChipFg")
    Box(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(bg)
            .luminousElasticClickable(shape = RoundedCornerShape(20.dp), onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLargeEmphasized, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LibraryRow(
    title: String,
    subtitle: String,
    badge: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    bitmap: android.graphics.Bitmap? = null,
    trailing: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(groupContainer())
            .luminousElasticClickable(shape = shape, onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteBadge(badge, 44.dp, bitmap = bitmap)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
private fun SmallRound(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape)
            .luminousElasticClickable(shape = CircleShape, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(21.dp)) }
}

@Composable
private fun ClearChip(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.height(40.dp).clip(shape).background(cs.errorContainer)
            .luminousElasticClickable(shape = shape, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.DeleteSweep, null, tint = cs.onErrorContainer, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Clear", style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onErrorContainer)
    }
}

/** Labelled borderless field inside the edit-bookmark dialog (TextPrompt style). */
@Composable
private fun LibraryField(label: String, value: String, onChange: (String) -> Unit) {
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

@Composable
private fun EmptyLibrary(icon: ImageVector, title: String, subtitle: String, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(34.dp), tint = cs.onPrimaryContainer) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = cs.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp),
    )
}

private fun relativeTime(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** Buckets history entries into Today / Yesterday / Older, preserving newest-first order. */
private fun historyGroups(entries: List<HistoryEntry>): List<Pair<String, List<HistoryEntry>>> {
    val cal = Calendar.getInstance()
    val todayStart = cal.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val yesterdayStart = todayStart - 24L * 60 * 60 * 1000
    val buckets = linkedMapOf<String, MutableList<HistoryEntry>>()
    for (e in entries) {
        val label = when {
            e.time >= todayStart -> "Today"
            e.time >= yesterdayStart -> "Yesterday"
            else -> "Older"
        }
        buckets.getOrPut(label) { mutableListOf() } += e
    }
    return buckets.entries.map { it.key to it.value }
}

// ---------------------------------------------------------------------------------------------
// Bookmark import/export (Netscape HTML format, understood by every major browser)
// ---------------------------------------------------------------------------------------------

private fun htmlEscape(s: String): String = s
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun htmlUnescape(s: String): String = s
    .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
    .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")

private fun bookmarksToHtml(marks: List<BookmarkEntry>): String = buildString {
    append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
    append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
    append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
    marks.groupBy { it.folder }.forEach { (folder, items) ->
        append(" <DT><H3 FOLDED>${htmlEscape(folder)}</H3>\n  <DL><p>\n")
        items.forEach { b ->
            append("  <DT><A HREF=\"${htmlEscape(b.url)}\" ADD_DATE=\"${b.created / 1000}\">${htmlEscape(b.title)}</A>\n")
        }
        append("  </DL><p>\n")
    }
    append("</DL><p>\n")
}

private fun parseBookmarksHtml(text: String): List<BookmarkEntry> {
    val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    val folderRegex = Regex("<H3[^>]*>(.*?)</H3>", opts)
    val linkRegex = Regex("<A\\s[^>]*?HREF\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</A>", opts)
    val tagRegex = Regex("<[^>]+>")
    val folderEvents = folderRegex.findAll(text).map { m ->
        m.range.first to htmlUnescape(m.groupValues[1].replace(tagRegex, "").trim()).ifBlank { "Bookmarks" }
    }.toList()
    return linkRegex.findAll(text).mapNotNull { m ->
        val url = htmlUnescape(m.groupValues[1].trim())
        if (!url.startsWith("http")) return@mapNotNull null
        val folder = folderEvents.lastOrNull { it.first < m.range.first }?.second ?: "Bookmarks"
        val title = htmlUnescape(m.groupValues[2].replace(tagRegex, "").trim()).ifBlank { hostOf(url) }
        BookmarkEntry(url = url, title = title, folder = folder)
    }.toList()
}
