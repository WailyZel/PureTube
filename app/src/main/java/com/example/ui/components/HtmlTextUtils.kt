package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.text.Spanned
import android.text.style.URLSpan
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.text.HtmlCompat

private const val TAG_URL = "url"
private const val TAG_TIMESTAMP = "timestamp"

private val TIMESTAMP_REGEX = Regex("""\b(?:(\d{1,2}):)?(\d{1,2}):(\d{2})\b""")
private val RAW_URL_REGEX = Regex("""https?://[^\s<>()]+""")

/**
 * Parses HTML-formatted YouTube descriptions into clean plain text and highlighted clickable
 * URLs + video timestamps (e.g., 01:23, 1:05:12).
 */
fun parseHtmlDescriptionToAnnotated(
    rawHtml: String,
    linkColor: Color,
    timestampColor: Color
): AnnotatedString {
    if (rawHtml.isBlank()) return AnnotatedString("")

    val spanned: Spanned = HtmlCompat.fromHtml(rawHtml, HtmlCompat.FROM_HTML_MODE_COMPACT)
    val urlSpans = spanned.getSpans(0, spanned.length, URLSpan::class.java)
    val plainText = spanned.toString()
        .replace('\u00A0', ' ')
        .replace(Regex("\n{3,}"), "\n\n")
        .trimEnd()

    return buildAnnotatedString {
        append(plainText)
        val urlRanges = mutableListOf<IntRange>()

        // Apply URL spans parsed from <a href="..."> tags
        urlSpans.forEach { span ->
            val start = spanned.getSpanStart(span).coerceIn(0, plainText.length)
            val end = spanned.getSpanEnd(span).coerceIn(0, plainText.length)
            if (start < end && !span.url.isNullOrBlank()) {
                urlRanges.add(start until end)
                addStyle(
                    style = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    ),
                    start = start,
                    end = end
                )
                addStringAnnotation(
                    tag = TAG_URL,
                    annotation = span.url,
                    start = start,
                    end = end
                )
            }
        }

        // Also highlight any plain-text http/https URLs not already annotated
        RAW_URL_REGEX.findAll(plainText).forEach { match ->
            val start = match.range.first
            val end = match.range.last + 1
            val overlapsUrl = urlRanges.any { r -> r.first < end && start <= r.last }
            if (!overlapsUrl) {
                urlRanges.add(start until end)
                addStyle(
                    style = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    ),
                    start = start,
                    end = end
                )
                addStringAnnotation(
                    tag = TAG_URL,
                    annotation = match.value,
                    start = start,
                    end = end
                )
            }
        }

        // Highlight clickable timestamps (MM:SS or HH:MM:SS)
        TIMESTAMP_REGEX.findAll(plainText).forEach { match ->
            val start = match.range.first
            val end = match.range.last + 1
            val overlapsUrl = urlRanges.any { r -> r.first < end && start <= r.last }
            if (!overlapsUrl) {
                val seconds = parseTimestampToSeconds(match.value)
                if (seconds >= 0L) {
                    addStyle(
                        style = SpanStyle(
                            color = timestampColor,
                            fontWeight = FontWeight.SemiBold
                        ),
                        start = start,
                        end = end
                    )
                    addStringAnnotation(
                        tag = TAG_TIMESTAMP,
                        annotation = seconds.toString(),
                        start = start,
                        end = end
                    )
                }
            }
        }
    }
}

fun parseTimestampToSeconds(label: String): Long {
    val parts = label.trim().split(":").mapNotNull { it.toLongOrNull() }
    return when (parts.size) {
        2 -> parts[0] * 60L + parts[1]
        3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
        else -> -1L
    }
}

fun stripHtmlForPlainText(rawHtml: String): String {
    if (rawHtml.isBlank()) return ""
    return HtmlCompat.fromHtml(rawHtml, HtmlCompat.FROM_HTML_MODE_COMPACT)
        .toString()
        .replace('\u00A0', ' ')
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

@Suppress("DEPRECATION")
@Composable
fun HtmlDescriptionText(
    rawHtml: String,
    maxLines: Int,
    onTimestampClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
) {
    val context = LocalContext.current
    val linkColor = MaterialTheme.colorScheme.primary
    val timestampColor = MaterialTheme.colorScheme.primary

    val annotated = remember(rawHtml, linkColor, timestampColor) {
        parseHtmlDescriptionToAnnotated(rawHtml, linkColor, timestampColor)
    }

    ClickableText(
        text = annotated,
        style = style,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
        onClick = { offset ->
            val ts = annotated.getStringAnnotations(TAG_TIMESTAMP, offset, offset).firstOrNull()
            if (ts != null) {
                ts.item.toLongOrNull()?.let { secs -> onTimestampClick(secs * 1000L) }
                return@ClickableText
            }
            val url = annotated.getStringAnnotations(TAG_URL, offset, offset).firstOrNull()
            if (url != null) {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.item))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
        }
    )
}
