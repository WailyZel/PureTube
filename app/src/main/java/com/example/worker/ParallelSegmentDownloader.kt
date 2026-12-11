package com.example.worker

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicLong

/**
 * High-throughput parallel HTTP Range downloader.
 * Probes with a compact first chunk (up to 512 KB) to detect byte-range support rapidly,
 * then splits the remainder into 2 MB byte segments across up to [parallelConnections]
 * concurrent HTTP/2 connections writing through a shared positional [FileChannel].
 */
class ParallelSegmentDownloader(
    private val okHttpClient: OkHttpClient,
    private val userAgent: String,
    private val segmentSizeBytes: Long = DEFAULT_SEGMENT_SIZE_BYTES,
    private val parallelConnections: Int = DEFAULT_PARALLEL_CONNECTIONS
) {
    suspend fun downloadToFile(
        url: String,
        destFile: File,
        isCancelled: () -> Boolean,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        destFile.parentFile?.mkdirs()

        val probeSize = minOf(segmentSizeBytes, PROBE_CHUNK_SIZE_BYTES)
        val firstEnd = (probeSize - 1L).coerceAtLeast(0L)
        val firstRequest = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-$firstEnd")
            .build()

        val totalSize = AtomicLong(-1L)
        val downloaded = AtomicLong(0L)
        val lastReportMs = AtomicLong(0L)

        var firstSegmentEndOffset = 0L
        var handledFullStream = false
        var sharedRaf: RandomAccessFile? = null

        try {
            coroutineScope {
                okHttpClient.newCall(firstRequest).execute().use { response ->
                    if (isCancelled()) throw CancellationException("Download cancelled")
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} при загрузке потока")
                    }

                    val body = response.body ?: throw IOException("Пустой ответ сервера")
                    val contentRange = response.header("Content-Range")
                    val parsedTotal = parseTotalLengthFromContentRange(contentRange)

                    if (response.code == 206 && parsedTotal != null && parsedTotal > 0L) {
                        totalSize.set(parsedTotal)
                        val raf = RandomAccessFile(destFile, "rw")
                        sharedRaf = raf
                        raf.setLength(parsedTotal)
                        val channel = raf.channel
                        var writePos = 0L
                        val buffer = ByteArray(IO_BUFFER_SIZE)
                        body.byteStream().use { input ->
                            while (true) {
                                if (isCancelled()) throw CancellationException("Download cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                writeFully(channel, buffer, read, writePos)
                                writePos += read
                                val current = downloaded.addAndGet(read.toLong())
                                maybeReport(
                                    downloaded = current,
                                    total = parsedTotal,
                                    lastReportMs = lastReportMs,
                                    onProgress = onProgress
                                )
                            }
                        }
                        firstSegmentEndOffset = writePos
                    } else {
                        // Server ignored Range header (200 OK) or omitted Content-Range: stream once cleanly
                        val expected = body.contentLength().takeIf { it > 0L } ?: -1L
                        totalSize.set(expected)
                        FileOutputStream(destFile).use { out ->
                            val buffer = ByteArray(IO_BUFFER_SIZE)
                            body.byteStream().use { input ->
                                while (true) {
                                    if (isCancelled()) throw CancellationException("Download cancelled")
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    val current = downloaded.addAndGet(read.toLong())
                                    maybeReport(
                                        downloaded = current,
                                        total = expected.takeIf { it > 0L } ?: (current + segmentSizeBytes),
                                        lastReportMs = lastReportMs,
                                        onProgress = onProgress
                                    )
                                }
                            }
                            out.flush()
                        }
                        handledFullStream = true
                    }
                }

                if (handledFullStream) {
                    val finalBytes = destFile.length()
                    onProgress(finalBytes, finalBytes)
                    return@coroutineScope
                }

                val knownTotal = totalSize.get()
                val channel = sharedRaf?.channel
                if (firstSegmentEndOffset < knownTotal && channel != null) {
                    val segments = buildList {
                        var start = firstSegmentEndOffset
                        while (start < knownTotal) {
                            val end = minOf(start + segmentSizeBytes - 1L, knownTotal - 1L)
                            add(start to end)
                            start = end + 1L
                        }
                    }

                    val semaphore = Semaphore(parallelConnections.coerceAtLeast(1))
                    segments.map { (segStart, segEnd) ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                downloadSegmentWithRetry(
                                    url = url,
                                    channel = channel,
                                    segStart = segStart,
                                    segEnd = segEnd,
                                    totalSize = knownTotal,
                                    downloadedCounter = downloaded,
                                    lastReportMs = lastReportMs,
                                    isCancelled = isCancelled,
                                    onProgress = onProgress
                                )
                            }
                        }
                    }.awaitAll()
                }

                onProgress(knownTotal, knownTotal)
            }
        } finally {
            runCatching { sharedRaf?.close() }
        }
    }

    private suspend fun downloadSegmentWithRetry(
        url: String,
        channel: FileChannel,
        segStart: Long,
        segEnd: Long,
        totalSize: Long,
        downloadedCounter: AtomicLong,
        lastReportMs: AtomicLong,
        isCancelled: () -> Boolean,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        var attempt = 0
        var lastError: Exception? = null
        while (attempt < MAX_SEGMENT_RETRIES) {
            if (isCancelled()) throw CancellationException("Download cancelled")
            var writtenThisAttempt = 0L
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=$segStart-$segEnd")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (isCancelled()) throw CancellationException("Download cancelled")
                    if (response.code != 206) {
                        throw IOException("Ожидался HTTP 206 для сегмента $segStart-$segEnd, получен ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Пустое тело сегмента")
                    var writePos = segStart
                    val buffer = ByteArray(IO_BUFFER_SIZE)
                    body.byteStream().use { input ->
                        while (true) {
                            if (isCancelled()) throw CancellationException("Download cancelled")
                            val read = input.read(buffer)
                            if (read == -1) break
                            writeFully(channel, buffer, read, writePos)
                            writePos += read
                            writtenThisAttempt += read
                            val current = downloadedCounter.addAndGet(read.toLong())
                            maybeReport(current, totalSize, lastReportMs, onProgress)
                        }
                    }
                }
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (writtenThisAttempt > 0L) {
                    downloadedCounter.addAndGet(-writtenThisAttempt)
                }
                lastError = e
                attempt++
            }
        }
        throw lastError ?: IOException("Не удалось скачать сегмент $segStart-$segEnd")
    }

    private fun writeFully(
        channel: FileChannel,
        buffer: ByteArray,
        length: Int,
        position: Long
    ) {
        val bb = ByteBuffer.wrap(buffer, 0, length)
        var pos = position
        while (bb.hasRemaining()) {
            pos += channel.write(bb, pos)
        }
    }

    private suspend fun maybeReport(
        downloaded: Long,
        total: Long,
        lastReportMs: AtomicLong,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val prev = lastReportMs.get()
        if (now - prev >= PROGRESS_THROTTLE_MS && lastReportMs.compareAndSet(prev, now)) {
            onProgress(downloaded, total.coerceAtLeast(downloaded))
        }
    }

    companion object {
        const val DEFAULT_SEGMENT_SIZE_BYTES = 2_097_152L // 2 MB per connection
        const val PROBE_CHUNK_SIZE_BYTES = 524_288L // 512 KB initial probe
        const val DEFAULT_PARALLEL_CONNECTIONS = 8
        private const val IO_BUFFER_SIZE = 256 * 1024
        private const val PROGRESS_THROTTLE_MS = 350L
        private const val MAX_SEGMENT_RETRIES = 3

        fun parseTotalLengthFromContentRange(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val slashPart = header.substringAfterLast('/', "").trim()
            return slashPart.toLongOrNull()
        }
    }
}
