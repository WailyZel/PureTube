package com.example.worker

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ParallelSegmentDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `downloads payload byte-for-byte across multiple parallel HTTP 206 segments`() = runBlocking {
        val totalSize = 420 * 1024 // 420 KB across 7 x 64 KB chunks
        val payload = ByteArray(totalSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val rangeRequests = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newFixedThreadPool(8)
        server.createContext("/video.mp4") { exchange ->
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                rangeRequests.incrementAndGet()
                val bounds = rangeHeader.removePrefix("bytes=").split("-")
                val start = bounds[0].toLong().coerceAtLeast(0L)
                val requestedEnd = bounds.getOrNull(1)?.toLongOrNull() ?: (totalSize - 1L)
                val end = minOf(requestedEnd, totalSize - 1L)
                val len = (end - start + 1).toInt()
                val slice = payload.copyOfRange(start.toInt(), (end + 1).toInt())
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/$totalSize")
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.sendResponseHeaders(206, len.toLong())
                exchange.responseBody.use { out ->
                    out.write(slice)
                }
            } else {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { out ->
                    out.write(payload)
                }
            }
        }
        server.start()

        try {
            val destFile = File(tempFolder.root, "parallel_out.mp4")
            val downloader = ParallelSegmentDownloader(
                okHttpClient = OkHttpClient(),
                userAgent = "PureTubeTest/1.0",
                segmentSizeBytes = 64 * 1024L,
                parallelConnections = 4
            )
            var lastReportedTotal = 0L
            var lastReportedDownloaded = 0L

            downloader.downloadToFile(
                url = "http://127.0.0.1:${server.address.port}/video.mp4",
                destFile = destFile,
                isCancelled = { false },
                onProgress = { dl, total ->
                    lastReportedDownloaded = dl
                    lastReportedTotal = total
                }
            )

            assertEquals(totalSize.toLong(), destFile.length())
            assertArrayEquals(payload, destFile.readBytes())
            assertTrue("Expected >= 6 range requests, got ${rangeRequests.get()}", rangeRequests.get() >= 6)
            assertEquals(totalSize.toLong(), lastReportedDownloaded)
            assertEquals(totalSize.toLong(), lastReportedTotal)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `falls back cleanly when server returns 200 OK instead of 206`() = runBlocking {
        val payload = ByteArray(180 * 1024) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/full.m4a") { exchange ->
            requestCount.incrementAndGet()
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()

        try {
            val destFile = File(tempFolder.root, "fallback_out.m4a")
            val downloader = ParallelSegmentDownloader(
                okHttpClient = OkHttpClient(),
                userAgent = "PureTubeTest/1.0",
                segmentSizeBytes = 64 * 1024L,
                parallelConnections = 4
            )

            downloader.downloadToFile(
                url = "http://127.0.0.1:${server.address.port}/full.m4a",
                destFile = destFile,
                isCancelled = { false },
                onProgress = { _, _ -> }
            )

            assertEquals(1, requestCount.get())
            assertEquals(payload.size.toLong(), destFile.length())
            assertArrayEquals(payload, destFile.readBytes())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `uses compact 512 KB probe before parallelizing larger segments`() = runBlocking {
        val totalSize = 1_800 * 1024
        val payload = ByteArray(totalSize) { idx -> ((idx * 13 + 5) and 0xFF).toByte() }
        val rangeHeaders = mutableListOf<String>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newFixedThreadPool(8)
        server.createContext("/large.mp4") { exchange ->
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            synchronized(rangeHeaders) { rangeHeaders.add(rangeHeader ?: "") }
            val bounds = rangeHeader.removePrefix("bytes=").split("-")
            val start = bounds[0].toLong().coerceAtLeast(0L)
            val end = minOf(bounds[1].toLong(), totalSize - 1L)
            val len = (end - start + 1).toInt()
            val slice = payload.copyOfRange(start.toInt(), (end + 1).toInt())
            exchange.responseHeaders.add("Content-Range", "bytes $start-$end/$totalSize")
            exchange.sendResponseHeaders(206, len.toLong())
            exchange.responseBody.use { it.write(slice) }
        }
        server.start()

        try {
            val destFile = File(tempFolder.root, "probe_parallel.mp4")
            val downloader = ParallelSegmentDownloader(
                okHttpClient = OkHttpClient(),
                userAgent = "PureTubeTest/1.0",
                segmentSizeBytes = 700 * 1024L,
                parallelConnections = 8
            )

            downloader.downloadToFile(
                url = "http://127.0.0.1:${server.address.port}/large.mp4",
                destFile = destFile,
                isCancelled = { false },
                onProgress = { _, _ -> }
            )

            assertEquals("bytes=0-${ParallelSegmentDownloader.PROBE_CHUNK_SIZE_BYTES - 1L}", rangeHeaders.first())
            assertTrue("Expected 3 total range requests, got ${rangeHeaders.size}", rangeHeaders.size == 3)
            assertArrayEquals(payload, destFile.readBytes())
        } finally {
            server.stop(0)
        }
    }
}
