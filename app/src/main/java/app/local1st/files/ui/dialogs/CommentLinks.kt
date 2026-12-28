package app.local1st.files.ui.dialogs

import java.net.URI

internal data class CommentLinkRange(val start: Int, val end: Int, val url: String)

internal fun findCommentLinkRanges(text: String): List<CommentLinkRange> =
    HTTP_URL.findAll(text).mapNotNull { match ->
        val candidate = match.value.trimEndPunctuation()
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return@mapNotNull null
        val scheme = uri.scheme?.lowercase() ?: return@mapNotNull null
        if (scheme != "http" && scheme != "https" || uri.host.isNullOrBlank()) {
            return@mapNotNull null
        }
        CommentLinkRange(
            match.range.first,
            match.range.first + candidate.length,
            scheme + candidate.substring(scheme.length),
        )
    }.toList()

private val HTTP_URL = Regex("(?i)https?://[^\\p{Z}\\s<>\\\"']+")

private fun String.trimEndPunctuation(): String {
    var end = length
    val unmatchedClosers = mapOf(')' to '(', ']' to '[', '}' to '{', '）' to '（', '】' to '【', '」' to '「', '』' to '『')
        .mapValues { (closer, opener) -> (count { it == closer } - count { it == opener }).coerceAtLeast(0) }
        .toMutableMap()
    while (end > 0) {
        val char = this[end - 1]
        if (char in TRAILING_PUNCTUATION) {
            end--
        } else if (char in unmatchedClosers && unmatchedClosers.getValue(char) > 0) {
            unmatchedClosers[char] = unmatchedClosers.getValue(char) - 1
            end--
        } else {
            break
        }
    }
    return take(end)
}

private const val TRAILING_PUNCTUATION = ".,!?;:。、！？；："
