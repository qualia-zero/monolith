package com.monolith.core.common

import com.monolith.core.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class M3uPlaylistParserTest {

    @Test
    fun `parses extended m3u with titles and relative paths`() {
        val baseDir = createTempDir(prefix = "monolith_m3u_")
        try {
            val playlistFile = File(baseDir, "album.m3u")
            val content = """
                #EXTM3U
                #EXTINF:180,Erster Titel
                track1.mp3
                #EXTINF:240 tvg-name="Fallback Name",
                https://example.com/stream2.mp3
                # Kompletter Kommentar
                sub/track3.flac
            """.trimIndent()

            val entries = M3uPlaylistParser.parse(content, baseUri = playlistFile.toURI().toString())
            assertEquals(3, entries.size)
            assertEquals("Erster Titel", entries[0].second)
            assertEquals(File(baseDir, "track1.mp3").canonicalFile.toURI().toString(), entries[0].first)
            assertEquals("Fallback Name", entries[1].second)
            assertEquals("https://example.com/stream2.mp3", entries[1].first)
            assertEquals("track3.flac", entries[2].second)
            assertEquals(File(baseDir, "sub/track3.flac").canonicalFile.toURI().toString(), entries[2].first)
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun `does not split hls manifests`() {
        val hls = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.0,
            segment0.ts
            #EXTINF:10.0,
            segment1.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        assertTrue(M3uPlaylistParser.isHlsManifest(hls))
        assertTrue(M3uPlaylistParser.parse(hls, "https://example.com/live/index.m3u8").isEmpty())
    }

    @Test
    fun `strips utf8 bom and keeps iptv m3u8 stream entries`() {
        val content = "\uFEFF#EXTM3U\n#EXTINF:-1,Sender Eins\nhttps://example.com/live/channel1.m3u8\n"
        assertFalse(M3uPlaylistParser.isHlsManifest(content))
        val entries = M3uPlaylistParser.parse(content, "file:///storage/emulated/0/tv.m3u")
        assertEquals(1, entries.size)
        assertEquals("https://example.com/live/channel1.m3u8", entries[0].first)
        assertEquals("Sender Eins", entries[0].second)
    }

    @Test
    fun `mime normalizer recognizes m3u and m3u8`() {
        assertTrue(MimeNormalizer.isM3uPlaylistFileName("playlist.m3u"))
        assertTrue(MimeNormalizer.isM3uPlaylistFileName("live.M3U8?token=abc"))
        assertFalse(MimeNormalizer.isM3uPlaylistFileName("movie.mp4"))
        assertEquals(FileCategory.VIDEO, MimeNormalizer.categorize("playlist.m3u", false))
        assertEquals(FileCategory.VIDEO, MimeNormalizer.categorize("playlist.m3u8", false))
        assertEquals("application/x-mpegurl", MimeNormalizer.normalizeMime("playlist.m3u"))
        assertEquals("application/vnd.apple.mpegurl", MimeNormalizer.normalizeMime("playlist.m3u8"))
    }
}
