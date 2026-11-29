package com.ruskcoder.wavemusic.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec

/**
 * Reads a progressive stream as a series of fixed-size Range requests instead of one
 * open-ended request. googlevideo throttles long open-ended downloads, and short ranges
 * also recover faster after a dropped connection on flaky mobile data.
 *
 * To the player this still looks like one continuous stream.
 */
@UnstableApi
class ChunkedDataSource(
    private val upstream: DataSource,
    private val chunkBytes: Long,
) : BaseDataSource(/* isNetwork = */ true) {

    class Factory(
        private val upstream: DataSource.Factory,
        private val chunkBytes: Long,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource(), chunkBytes)
    }

    private var dataSpec: DataSpec? = null
    private var position = 0L
    private var end = C.LENGTH_UNSET.toLong() // exclusive, absolute
    private var upstreamOpen = false
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        transferInitializing(dataSpec)
        position = dataSpec.position
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.position + dataSpec.length else C.LENGTH_UNSET.toLong()

        openChunk()

        if (end == C.LENGTH_UNSET.toLong()) {
            val total = totalLength(upstream.responseHeaders)
            if (total != null) {
                end = total
            } else {
                // Server didn't report the full size, so we can't chunk. Fall back to one request.
                closeUpstream()
                val length = upstream.open(dataSpec)
                upstreamOpen = true
                opened = true
                transferStarted(dataSpec)
                return length
            }
        }

        opened = true
        transferStarted(dataSpec)
        return end - dataSpec.position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            val read = upstream.read(buffer, offset, length)
            if (read != C.RESULT_END_OF_INPUT) {
                position += read
                bytesTransferred(read)
                return read
            }
            if (end == C.LENGTH_UNSET.toLong() || position >= end) return C.RESULT_END_OF_INPUT
            closeUpstream()
            openChunk()
        }
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        dataSpec = null
        try {
            closeUpstream()
        } finally {
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun openChunk() {
        val spec = checkNotNull(dataSpec)
        val length = if (end == C.LENGTH_UNSET.toLong()) chunkBytes else minOf(chunkBytes, end - position)
        upstream.open(spec.buildUpon().setPosition(position).setLength(length).build())
        upstreamOpen = true
    }

    private fun closeUpstream() {
        if (upstreamOpen) {
            upstreamOpen = false
            upstream.close()
        }
    }

    /** Parses the total from `Content-Range: bytes 0-524287/3456789`. */
    private fun totalLength(headers: Map<String, List<String>>): Long? =
        headers.entries
            .firstOrNull { it.key?.equals("Content-Range", ignoreCase = true) == true }
            ?.value?.firstOrNull()
            ?.substringAfter('/', "")
            ?.toLongOrNull()
}
