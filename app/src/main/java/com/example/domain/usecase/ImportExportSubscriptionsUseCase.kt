package com.example.domain.usecase

import com.example.domain.model.ChannelItem
import com.example.domain.repository.ChannelRepository
import javax.inject.Inject

data class ImportResult(
    val importedCount: Int,
    val failedUrls: List<String>
)

/**
 * Parses Google Takeout CSV (subscriptions.csv) and plain URL lists,
 * and exports local subscriptions to CSV.
 */
class ImportExportSubscriptionsUseCase @Inject constructor(
    private val channelRepository: ChannelRepository
) {
    fun parseChannelUrls(rawInput: String): List<String> {
        val urls = linkedSetOf<String>()
        rawInput.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { line ->
                // Skip standard Google Takeout CSV header
                if (line.startsWith("Channel Id", ignoreCase = true) ||
                    line.startsWith("Channel URL", ignoreCase = true)
                ) {
                    return@forEach
                }

                // CSV format: channelId,channelUrl,channelTitle
                if (line.contains(",") && (line.contains("youtube.com", ignoreCase = true) || line.startsWith("UC"))) {
                    val cols = splitCsvRow(line)
                    val urlCol = cols.firstOrNull { it.contains("youtube.com", ignoreCase = true) || it.contains("youtu.be", ignoreCase = true) }
                    if (!urlCol.isNullOrBlank()) {
                        urls.add(normalizeYouTubeUrl(urlCol))
                    } else if (cols.firstOrNull()?.startsWith("UC") == true) {
                        urls.add("https://www.youtube.com/channel/${cols[0].trim()}")
                    }
                } else {
                    val normalized = normalizeYouTubeUrl(line)
                    if (normalized.isNotBlank()) {
                        urls.add(normalized)
                    }
                }
            }
        return urls.toList()
    }

    suspend fun importFromText(rawInput: String): ImportResult {
        val urls = parseChannelUrls(rawInput)
        var imported = 0
        val failed = mutableListOf<String>()
        for (url in urls) {
            val result = channelRepository.subscribeByUrl(url)
            if (result.isSuccess) {
                imported++
            } else {
                failed.add(url)
            }
        }
        return ImportResult(importedCount = imported, failedUrls = failed)
    }

    fun exportToTakeoutCsv(channels: List<ChannelItem>): String {
        val sb = StringBuilder()
        sb.appendLine("Channel Id,Channel Url,Channel Title")
        channels.forEach { ch ->
            val safeTitle = "\"" + ch.name.replace("\"", "\"\"") + "\""
            sb.appendLine("${ch.id},${ch.url},$safeTitle")
        }
        return sb.toString()
    }

    private fun normalizeYouTubeUrl(raw: String): String {
        val trimmed = raw.trim().trim('"')
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("@") -> "https://www.youtube.com/$trimmed"
            trimmed.startsWith("UC") && trimmed.length >= 20 -> "https://www.youtube.com/channel/$trimmed"
            trimmed.contains("youtube.com") -> "https://$trimmed"
            else -> ""
        }
    }

    private fun splitCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when (ch) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) {
                    result.add(current.toString().trim())
                    current.clear()
                } else {
                    current.append(ch)
                }
                else -> current.append(ch)
            }
        }
        result.add(current.toString().trim())
        return result
    }
}
