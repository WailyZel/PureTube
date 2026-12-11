package com.example.data.remote

import com.example.domain.gateway.SponsorBlockGateway
import com.example.domain.model.SponsorSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class SponsorBlockHashEntry(
    @SerialName("videoID") val videoId: String,
    val segments: List<SponsorBlockSegmentDto> = emptyList()
)

@Serializable
private data class SponsorBlockSegmentDto(
    @SerialName("UUID") val uuid: String = "",
    val category: String = "",
    val actionType: String = "skip",
    val segment: List<Float> = emptyList()
)

/**
 * Privacy-preserving k-anonymity SponsorBlock client using 4-hex SHA-256 prefix lookup.
 */
@Singleton
class SponsorBlockApi @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json
) : SponsorBlockGateway {

    override suspend fun getSkipSegments(videoId: String): List<SponsorSegment> =
        withContext(Dispatchers.IO) {
            runCatching {
                val hashPrefix = sha256Hex(videoId).take(4)
                val url =
                    "https://sponsor.ajay.app/api/skipSegments/$hashPrefix" +
                        "?categories=[\"sponsor\",\"selfpromo\",\"interaction\",\"intro\",\"outro\"]"
                val request = Request.Builder().url(url).get().build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching emptyList()
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) return@runCatching emptyList()
                    val entries = json.decodeFromString<List<SponsorBlockHashEntry>>(body)
                    entries.firstOrNull { it.videoId == videoId }
                        ?.segments
                        ?.mapNotNull { dto ->
                            if (dto.segment.size >= 2 && dto.actionType == "skip") {
                                SponsorSegment(
                                    uuid = dto.uuid,
                                    category = dto.category,
                                    actionType = dto.actionType,
                                    startSec = dto.segment[0],
                                    endSec = dto.segment[1]
                                )
                            } else null
                        }.orEmpty()
                }
            }.getOrDefault(emptyList())
        }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
