package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSourcePagesTest {
    @Test
    fun `grouped page prefers valid opened icon and falls back to observed search icon`() {
        val search = source(title = "Search").copy(faviconUrl = "https://example.com/search.png?v=3#icon")
        val opened = source(title = "Opened", kind = "extracted_page").copy(faviconUrl = "https://example.com/opened.png")

        assertEquals("https://example.com/opened.png", MessageWebSources(1, listOf(search, opened)).displayPages().single().faviconUrl)
        assertEquals(
            "https://example.com/search.png?v=3",
            MessageWebSources(1, listOf(search, opened.copy(faviconUrl = "https://localhost/icon"))).displayPages().single().faviconUrl,
        )
        assertEquals(null, MessageWebSources(1, listOf(search.copy(faviconUrl = null))).displayPages().single().faviconUrl)
    }

    @Test
    fun `search and opened observations form one opened cited page in either order`() {
        val search = source(title = "Search headline", cited = true)
        val opened = source(title = "Opened headline", kind = "extracted_page")

        listOf(listOf(search, opened), listOf(opened, search)).forEach { entries ->
            val sources = MessageWebSources(1, entries)
            val original = sources.entries.toList()
            val page = sources.displayPages().single()

            assertEquals("Opened headline", page.title)
            assertTrue(page.opened)
            assertTrue(page.citedInAnswer)
            assertEquals(opened.observedAt, page.observedAt)
            assertEquals(original, sources.entries)
            assertEquals(2, sources.entries.size)
        }
    }

    @Test
    fun `late descriptive opened title wins over earlier placeholders and search title`() {
        val entries =
            listOf(
                source(title = "Search headline"),
                source(title = "example.com", kind = "extracted_page"),
                source(title = "https://example.com/page", kind = "extracted_page"),
                source(title = "   ", kind = "extracted_page"),
                source(title = "  Full opened headline  ", kind = "extracted_page"),
            )

        assertEquals("Full opened headline", MessageWebSources(1, entries).displayPages().single().title)
    }

    @Test
    fun `descriptive search title fills placeholder opened title and domain is final fallback`() {
        val placeholders = listOf(null, "", " \t ", "EXAMPLE.COM", "https://EXAMPLE.com:443/page#part")

        placeholders.forEach { placeholder ->
            val opened = source(title = placeholder, kind = "extracted_page")

            assertEquals(
                "Search headline",
                MessageWebSources(1, listOf(source(title = " Search headline "), opened)).displayPages().single().title,
            )
            assertEquals("example.com", MessageWebSources(1, listOf(opened)).displayPages().single().title)
        }
    }

    @Test
    fun `host casing default ports fragments and empty root paths share page identity`() {
        val sources =
            MessageWebSources(
                1,
                listOf(
                    source(url = "HTTPS://EXAMPLE.COM:443#search"),
                    source(url = "https://example.com/#opened", kind = "extracted_page"),
                    source(url = "http://EXAMPLE.com:80/page#a"),
                    source(url = "http://example.com/page#b"),
                ),
            )

        assertEquals(listOf("https://example.com/#opened", "http://example.com/page#a"), sources.displayPages().map { it.url })
    }

    @Test
    fun `query path protocol and nondefault ports remain separate`() {
        val urls =
            listOf(
                "https://example.com/page?a=1&b=2",
                "https://example.com/page?a=2&b=2",
                "https://example.com/page?b=2&a=1",
                "https://example.com/Page?a=1&b=2",
                "http://example.com/page?a=1&b=2",
                "https://example.com:8443/page?a=1&b=2",
                "https://example.com/page",
                "https://example.com/page?",
            )

        assertEquals(urls, MessageWebSources(1, urls.map { source(url = it) }).displayPages().map { it.url })
    }

    @Test
    fun `encoded path and query remain byte preserving`() {
        val urls = listOf("https://example.com/a%2Fb?q=x%2Fy", "https://example.com/a/b?q=x/y")

        assertEquals(urls, MessageWebSources(1, urls.map { source(url = it) }).displayPages().map { it.url })
    }

    @Test
    fun `cited first order is stable and status is aggregated across all observations`() {
        val sources =
            MessageWebSources(
                1,
                listOf(
                    source(url = "https://example.com/first"),
                    source(url = "https://example.com/second", cited = true),
                    source(url = "https://example.com/third"),
                    source(url = "https://example.com/first#citation", kind = "extracted_page", cited = true),
                    source(url = "https://example.com/fourth"),
                ),
            )
        val pages = sources.displayPages()

        assertEquals(listOf("first#citation", "second", "third", "fourth"), pages.map { it.url.substringAfterLast('/') })
        assertEquals(listOf(true, true, false, false), pages.map { it.citedInAnswer })
        assertEquals(listOf(true, false, false, false), pages.map { it.opened })
    }

    @Test
    fun `unsafe malformed and unknown observations cannot become display links`() {
        val unsafe =
            listOf(
                "javascript:alert(1)",
                "file:///private",
                "https://user:password@example.com/page",
                "http://localhost/",
                "http://127.0.0.1/",
                "https://example.com/bad path",
                "https://example.com/page\n",
                "https://example.com/page\u007f",
                "https://example.com/page\t",
                "not a URL",
            )
        val sources = MessageWebSources(1, unsafe.map { source(url = it) } + source(kind = "unknown"))

        assertTrue(sources.displayPages().isEmpty())
        assertEquals(unsafe.size + 1, sources.entries.size)
        assertEquals(1, sources.copy(entries = sources.entries + source()).displayPages().size)
    }

    @Test
    fun `null empty and future versions have no display pages`() {
        assertTrue((null as MessageWebSources?).displayPages().isEmpty())
        assertTrue(MessageWebSources(1, emptyList()).displayPages().isEmpty())
        assertTrue(MessageWebSources(2, listOf(source())).displayPages().isEmpty())
        assertFalse(MessageWebSources(1, listOf(source())).displayPages().single().opened)
    }

    private fun source(
        url: String = "https://example.com/page",
        title: String? = null,
        kind: String = "search_result",
        cited: Boolean = false,
    ) = MessageWebSource("$kind:$url", "tool", url, title, kind, "2026-10-24T12:00:00Z", cited)
}
