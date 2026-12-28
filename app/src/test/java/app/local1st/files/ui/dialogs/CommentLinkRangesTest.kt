package app.local1st.files.ui.dialogs

import org.junit.Assert.assertEquals
import org.junit.Test

class CommentLinkRangesTest {

    @Test
    fun findsOnlyValidHttpAndHttpsUrls() {
        val text = "日本語\nSee HTTPS://example.com/a?q=one&b=two#section, then http://localhost:8080/x. http://127.0.0.1/a"

        assertEquals(
            listOf(
                "HTTPS://example.com/a?q=one&b=two#section",
                "http://localhost:8080/x",
                "http://127.0.0.1/a",
            ),
            findCommentLinkRanges(text).map { text.substring(it.start, it.end) },
        )
    }

    @Test
    fun normalizesOnlySchemeForAndroidIntentAndKeepsDisplayedRange() {
        val text = "HTTPS://Example.com/Case?Key=Value"
        val link = findCommentLinkRanges(text).single()
        assertEquals(text, text.substring(link.start, link.end))
        assertEquals("https://Example.com/Case?Key=Value", link.url)
    }

    @Test
    fun excludesUnmatchedClosingPunctuationButKeepsBalancedParentheses() {
        val text = "(https://example.com/a_(b)), next https://example.org/x] https://example.jp/終わり）。"

        assertEquals(
            listOf("https://example.com/a_(b)", "https://example.org/x", "https://example.jp/終わり"),
            findCommentLinkRanges(text).map { text.substring(it.start, it.end) },
        )
    }

    @Test
    fun ignoresOtherSchemesMalformedUrisAndBareHosts() {
        val text = "javascript:alert(1) https://%zz/path http:// https://example.com/%zz example.com"

        assertEquals(
            emptyList<String>(),
            findCommentLinkRanges(text).map { text.substring(it.start, it.end) },
        )
    }

    @Test
    fun returnsNoRangesWhenThereIsNoUrl() {
        assertEquals(emptyList<CommentLinkRange>(), findCommentLinkRanges("日本語だけ\nexample.com"))
    }
}
