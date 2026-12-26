package com.monolith.core.vfs

import org.junit.Assert.assertEquals
import org.junit.Test

class GoogleDriveStreamProxyTest {

    private val chunk = GoogleDriveStreamProxy.CHUNK_SIZE_BYTES
    private val maxParallel = GoogleDriveStreamProxy.MAX_PARALLEL_CHUNKS

    @Test
    fun disablesParallelismWhenPreloadIsOff() {
        assertEquals(
            1,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 500L * 1024L * 1024L,
                contentLength = 500L * 1024L * 1024L,
                maxPrefetchBytes = 0L,
            ),
        )
    }

    @Test
    fun usesFullParallelismWhenPreloadIsUnlimited() {
        assertEquals(
            maxParallel,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 2L * 1024L * 1024L * 1024L,
                contentLength = 2L * 1024L * 1024L * 1024L,
                maxPrefetchBytes = Long.MAX_VALUE,
            ),
        )
    }

    @Test
    fun capsParallelismToPreloadBudget() {
        assertEquals(
            2,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 500L * 1024L * 1024L,
                contentLength = 500L * 1024L * 1024L,
                maxPrefetchBytes = 2L * chunk,
            ),
        )
    }

    @Test
    fun usesSingleStreamForSmallRangeRequests() {
        assertEquals(
            1,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 500L * 1024L * 1024L,
                contentLength = 256L * 1024L,
                maxPrefetchBytes = Long.MAX_VALUE,
            ),
        )
        assertEquals(
            1,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 500L * 1024L * 1024L,
                contentLength = chunk,
                maxPrefetchBytes = Long.MAX_VALUE,
            ),
        )
    }

    @Test
    fun scalesParallelismToNeededChunks() {
        assertEquals(
            2,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 500L * 1024L * 1024L,
                contentLength = chunk + 1024L,
                maxPrefetchBytes = Long.MAX_VALUE,
            ),
        )
        assertEquals(
            1,
            GoogleDriveStreamProxy.computeParallelism(
                totalSize = 0L,
                contentLength = 10L * chunk,
                maxPrefetchBytes = Long.MAX_VALUE,
            ),
        )
    }
}
