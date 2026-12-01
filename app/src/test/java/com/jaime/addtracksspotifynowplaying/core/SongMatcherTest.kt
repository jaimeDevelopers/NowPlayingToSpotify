package com.jaime.addtracksspotifynowplaying.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMatcherTest {

    private val m = SongMatcher()
    private fun c(name: String, vararg artists: String, pop: Int? = 50) = SongMatcher.Candidate(name, name, artists.toList(), pop)

    // ---- normalization (matching only) ----------------------------------------------------------

    @Test
    fun songNormalizationStripsVersionsBracketsFeatAndAccents() {
        assertEquals("bohemian rhapsody", MatchText.song("Bohemian Rhapsody - Remastered 2011"))
        assertEquals("wish you were here", MatchText.song("Wish You Were Here - 2011 Remaster"))
        assertEquals("levels", MatchText.song("Levels - Radio Edit"))
        assertEquals("hotel california", MatchText.song("Hotel California - Live On MTV, 1994"))
        assertEquals("uptown funk", MatchText.song("Uptown Funk (feat. Bruno Mars)"))
        assertEquals("stay", MatchText.song("STAY (with Justin Bieber)"))
        assertEquals("la vie en rose", MatchText.song("La Vie en rose [Bonus Track]"))
        assertEquals("corazon espinado", MatchText.song("Corazón Espinado"))
        assertEquals("paint it black", MatchText.song("Paint It, Black"))
    }

    @Test
    fun remixIsADifferentRecordingAndIsKept() {
        assertEquals("despacito remix", MatchText.song("Despacito - Remix"))
    }

    @Test
    fun withInsideATitleIsKept() {
        assertEquals("dancing with myself", MatchText.song("Dancing with Myself"))
    }

    @Test
    fun nonLatinScriptsSurvive() {
        // Cyrillic is romanized so "Кино" and Spotify's "Kino" compare as the same name.
        assertEquals("gruppa krovi", MatchText.song("Группа крови"))
        assertEquals(MatchText.artist("Kino"), MatchText.artist("Кино"))
        assertEquals("夜に駆ける", MatchText.song("夜に駆ける"))
        // Only Latin combining accents are removed: kana voicing marks stay (が is not か).
        assertEquals("がらくた", MatchText.basic("がらくた"))
    }

    @Test
    fun artistNormalizationKeepsMainArtists() {
        assertEquals("mark ronson", MatchText.artist("Mark Ronson feat. Bruno Mars"))
        assertEquals("luis fonsi daddy yankee", MatchText.artist("Luis Fonsi & Daddy Yankee"))
        assertEquals("edith piaf", MatchText.artist("Édith Piaf"))
        assertEquals("beyonce", MatchText.artist("Beyoncé"))
    }

    // ---- similarity -------------------------------------------------------------------------------

    @Test
    fun scoreIsASimilarityNotADistance() {
        assertEquals(1.0, m.sim("queen", "queen"), 0.0)
        assertTrue(m.sim("queen", "nirvana") < 0.7)
    }

    @Test
    fun tokenSetIgnoresWordOrder() {
        assertEquals(1.0, m.tokenSet("garfunkel simon", "simon garfunkel"), 0.0)
        assertEquals(1.0, m.sim("rolling stones the", "the rolling stones"), 0.0)
    }

    // ---- splitting the Now Playing title ----------------------------------------------------------

    @Test
    fun separatorInsideTheSongNameStillFindsTheRightSplit() {
        val q = m.query("Stand by Me by Ben E. King", " by ")
        assertTrue(m.score(q, c("Stand By Me", "Ben E. King")).score > 0.97)
    }

    @Test
    fun unsupportedLanguagesTryTheUsualLayoutsInBothOrders() {
        val ja = m.query("夜に駆ける (YOASOBI)", null)
        assertTrue(m.score(ja, c("夜に駆ける", "YOASOBI")).score > 0.97)
        val bracket = m.query("YOASOBI「夜に駆ける」", null)
        assertTrue(m.score(bracket, c("夜に駆ける", "YOASOBI")).score > 0.97)
        val reversed = m.query("Akcent – Przez twe oczy zielone", null)
        assertTrue(m.score(reversed, c("Przez Twe Oczy Zielone", "Akcent")).score > 0.97)
    }

    // ---- picking ------------------------------------------------------------------------------------

    @Test
    fun theOriginalArtistBeatsACoverOfTheSameSong() {
        val q = m.query("Hallelujah by Leonard Cohen", " by ")
        val pick = m.pick(q, listOf(c("Hallelujah", "Jeff Buckley", pop = 80), c("Hallelujah", "Leonard Cohen", pop = 70)))
        assertEquals("Hallelujah", pick)
        val scored = listOf(c("Hallelujah", "Jeff Buckley", pop = 80), c("Hallelujah", "Leonard Cohen", pop = 70))
            .map { m.score(q, it) }
        assertTrue(scored[1].score > scored[0].score)
    }

    @Test
    fun missingPopularityDoesNotDisqualify() {
        val q = m.query("Hurt by Johnny Cash", " by ")
        val only = SongMatcher.Candidate("cash", "Hurt", listOf("Johnny Cash"), null)
        assertEquals("cash", m.pick(q, listOf(only)))
    }

    @Test
    fun nearTiesGoToTheKnownMorePopularTrack() {
        val q = m.query("Hey Jude by The Beatles", " by ")
        val a = SongMatcher.Candidate("unknown", "Hey Jude", listOf("The Beatles"), null)
        val b = SongMatcher.Candidate("remaster", "Hey Jude - Remastered 2015", listOf("The Beatles"), 77)
        assertEquals("remaster", m.pick(q, listOf(a, b)))
    }

    @Test
    fun tributeCandidatesAreSkippedUnlessAskedFor() {
        val q = m.query("Smells Like Teen Spirit by Nirvana", " by ")
        val tribute = SongMatcher.Candidate("t", "Smells Like Teen Spirit", listOf("Nirvana Tribute Band"), 60)
        assertNull(m.pick(q, listOf(tribute)))
        val asked = m.query("A Tribute to Nirvana by Some Band", " by ")
        assertEquals("t2", m.pick(asked, listOf(SongMatcher.Candidate("t2", "A Tribute to Nirvana", listOf("Some Band"), 5))))
    }

    @Test
    fun variantsNotInTheTitleArePenalized() {
        val q = m.query("Bohemian Rhapsody by Queen", " by ")
        val studio = m.score(q, c("Bohemian Rhapsody - Remastered 2011", "Queen")).score
        val karaoke = m.score(q, c("Bohemian Rhapsody (Karaoke Version)", "Queen")).score
        assertTrue(studio - karaoke >= SongMatcher.VARIANT_PENALTY - 1e-9)
    }

    @Test
    fun artistsInDifferentScriptsFallBackToSongAndPopularity() {
        val q = m.query("Lemon (米津玄師)", null)
        val pick = m.pick(q, listOf(c("Lemon", "U2", pop = 57), c("Lemon", "Kenshi Yonezu", pop = 74)))
        assertEquals("Lemon", pick)
        val s = m.score(q, c("Lemon", "Kenshi Yonezu"))
        assertEquals(SongMatcher.UNCOMPARABLE_ARTIST_FACTOR, s.score, 1e-9)
    }

    @Test
    fun aRequestedVersionWinsOverAMorePopularPlainOne() {
        val q = m.query("Hotel California (Live) by Eagles", " by ")
        val pick = m.pick(q, listOf(c("Hotel California - 2013 Remaster", "Eagles", pop = 89), c("Hotel California - Live On MTV, 1994", "Eagles", pop = 74)))
        assertEquals("Hotel California - Live On MTV, 1994", pick)
        // ...but the plain version is still accepted when no live one exists.
        assertEquals("Hotel California - 2013 Remaster", m.pick(q, listOf(c("Hotel California - 2013 Remaster", "Eagles"))))
    }

    @Test
    fun belowTheThresholdNothingIsPicked() {
        val q = m.query("Glorbnak Thrumple by Zxqv Vortlemeyer", " by ")
        assertNull(m.pick(q, listOf(c("Glory", "Zara Larsson"), c("Thriller", "Michael Jackson"))))
    }

    @Test
    fun reportMarksTheAcceptedPick() {
        val report = StringBuilder()
        m.pick(m.query("Song by Artist", " by "), listOf(c("Song", "Artist")), report)
        assertTrue(report.toString(), report.startsWith("\n\n*Score: 1.0000 (song 1.0000, artist 1.0000)\nStream: Song by: Artist"))
    }
}
