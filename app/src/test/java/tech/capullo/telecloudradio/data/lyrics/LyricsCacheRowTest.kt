package tech.capullo.telecloudradio.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.capullo.audio.lyrics.LyricLine
import tech.capullo.audio.lyrics.LyricsSource
import tech.capullo.telecloudradio.data.db.LyricsEntity
import tech.capullo.telecloudradio.data.lyrics.LyricsRepository.Companion.KIND_NONE
import tech.capullo.telecloudradio.data.lyrics.LyricsRepository.Companion.KIND_PLAIN
import tech.capullo.telecloudradio.data.lyrics.LyricsRepository.Companion.KIND_SYNCED
import tech.capullo.telecloudradio.data.lyrics.LyricsRepository.Companion.LYRICS_RETRY_DAYS
import tech.capullo.telecloudradio.data.lyrics.LyricsRepository.Companion.toLyrics

// The parser and the best-match cases are in capullo-audio, with the code they test.
class LyricsCacheRowTest {

    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun `a none row is retried after the retry days, lyrics never`() {
        val fetched = 1_000_000L
        val none = LyricsEntity(1, 2, KIND_NONE, null, null, fetched)
        val retryAt = fetched + LYRICS_RETRY_DAYS * day
        assertTrue(LyricsRepository.isFresh(none, retryAt - 1))
        assertFalse(LyricsRepository.isFresh(none, retryAt))
        val synced = LyricsEntity(1, 2, KIND_SYNCED, "lrclib-get", "[00:01.00]a", fetched)
        assertTrue(LyricsRepository.isFresh(synced, fetched + 1_000 * day))
    }

    @Test
    fun `a cache row reads back as the lyrics it stored`() {
        val synced = LyricsEntity(1, 2, KIND_SYNCED, "lrclib-search", "[00:01.00]a\n[00:02.00]b", 0).toLyrics()!!
        assertEquals(LyricsSource.LRCLIB_SEARCH, synced.source)
        assertTrue(synced.synced)
        assertEquals(listOf(LyricLine(1_000, "a"), LyricLine(2_000, "b")), synced.lines)
        val plain = LyricsEntity(1, 2, KIND_PLAIN, "lrclib-get", "a\nb", 0).toLyrics()!!
        assertEquals(LyricsSource.LRCLIB_GET, plain.source)
        assertFalse(plain.synced)
        assertNull(LyricsEntity(1, 2, KIND_NONE, null, null, 0).toLyrics())
        assertNull(LyricsEntity(1, 2, KIND_SYNCED, "unknown-source", "[00:01.00]a", 0).toLyrics())
    }
}
