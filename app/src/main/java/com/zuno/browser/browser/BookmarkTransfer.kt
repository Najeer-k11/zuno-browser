package com.zuno.browser.browser

/**
 * Bookmark import/export in the Netscape HTML format understood by every major browser.
 * Pure string logic (no Android APIs) so it can be unit-tested on the JVM.
 */
object BookmarkTransfer {

    fun htmlEscape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun htmlUnescape(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")

    fun toHtml(marks: List<BookmarkEntry>): String = buildString {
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

    fun parseHtml(text: String): List<BookmarkEntry> {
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
}
