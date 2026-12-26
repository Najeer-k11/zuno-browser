package com.zuno.browser

import com.zuno.browser.browser.BookmarkEntry
import com.zuno.browser.browser.BookmarkTransfer
import com.zuno.browser.data.BrowserSettings
import com.zuno.browser.data.SearchEngine
import com.zuno.browser.data.activeEngine
import com.zuno.browser.data.decodeCustomEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarkTransferTest {

    @Test
    fun roundTripPreservesFoldersAndEntities() {
        val marks = listOf(
            BookmarkEntry(
                url = "https://example.com/a?x=1&y=2",
                title = "A <B> & \"C\"",
                folder = "Work Stuff",
                created = 1700000000000L,
            ),
            BookmarkEntry(url = "https://news.site/", title = "Example News", folder = "Bookmarks"),
        )
        val parsed = BookmarkTransfer.parseHtml(BookmarkTransfer.toHtml(marks))
        assertEquals(2, parsed.size)
        assertEquals("https://example.com/a?x=1&y=2", parsed[0].url)
        assertEquals("A <B> & \"C\"", parsed[0].title)
        assertEquals("Work Stuff", parsed[0].folder)
        assertEquals("Example News", parsed[1].title)
        assertEquals("Bookmarks", parsed[1].folder)
    }

    @Test
    fun parsesFlatBookmarksAndSkipsNonHttp() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <DL><p>
             <DT><A HREF="https://one.example/">One</A>
             <DT><A HREF="javascript:void(0)">Bad</A>
             <DT><H3 FOLDED>Folder Two</H3>
             <DL><p>
              <DT><A HREF="https://two.example/path" ADD_DATE="1700000000">Two &amp; Three</A>
             </DL><p>
            </DL><p>
        """.trimIndent()
        val parsed = BookmarkTransfer.parseHtml(html)
        assertEquals(2, parsed.size)
        assertEquals("Bookmarks", parsed[0].folder)
        assertEquals("One", parsed[0].title)
        assertEquals("Folder Two", parsed[1].folder)
        assertEquals("Two & Three", parsed[1].title)
    }

    @Test
    fun escapeUnescapeAreInverseForSpecials() {
        val raw = "<a href=\"x\">&amp;already</a>"
        assertEquals(raw, BookmarkTransfer.htmlUnescape(BookmarkTransfer.htmlEscape(raw)))
    }
}

class EngineSelectionTest {

    @Test
    fun decodeCustomEngineValidatesShape() {
        assertEquals(
            "https://html.duckduckgo.com/html/?q=%s",
            decodeCustomEngine("DDG|https://html.duckduckgo.com/html/?q=%s")?.template,
        )
        assertEquals("DDG", decodeCustomEngine("DDG|https://x/?q=%s")?.label)
        assertNull(decodeCustomEngine("no-pipe-here"))
        assertNull(decodeCustomEngine("Label|https://example.com/search?q="))
        assertNull(decodeCustomEngine("|https://x/?q=%s"))
        assertNull(decodeCustomEngine("Label|"))
    }

    @Test
    fun activeEnginePrefersSelectedCustom() {
        val entry = "Mine|https://example.com/s?q=%s"
        val withCustom = BrowserSettings(customEngines = setOf(entry), customEngine = entry)
        assertEquals("Mine", withCustom.activeEngine().label)
        assertEquals("https://example.com/s?q=%s", withCustom.activeEngine().template)
    }

    @Test
    fun activeEngineFallsBackToPreset() {
        val entry = "Mine|https://example.com/s?q=%s"
        assertEquals(
            SearchEngine.DUCKDUCKGO.label,
            BrowserSettings(customEngines = setOf(entry), customEngine = "").activeEngine().label,
        )
        // Stale selection (engine deleted) falls back to the preset.
        assertEquals(
            SearchEngine.GOOGLE.label,
            BrowserSettings(searchEngine = SearchEngine.GOOGLE, customEngines = emptySet(), customEngine = entry)
                .activeEngine().label,
        )
    }
}
