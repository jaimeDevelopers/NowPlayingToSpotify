package com.jaime.addtracksspotifynowplaying.core

import com.jaime.addtracksspotifynowplaying.core.NowPlayingFormat.SPLIT_FIELDS
import com.jaime.addtracksspotifynowplaying.core.NowPlayingFormat.TEXT_WITH_SEPARATOR
import com.jaime.addtracksspotifynowplaying.core.NowPlayingFormat.TITLE_ONLY
import com.jaime.addtracksspotifynowplaying.core.NowPlayingFormat.TITLE_WITH_SEPARATOR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingExtractorTest {

    private val by = " by "
    private val hint = "Tap to see your song history" // android.text of the legacy notification (Pixel 3)

    private fun x(f: NotificationFields, sep: String? = by, legacy: Boolean = false) = NowPlayingExtractor.extract(f, sep, legacy)

    // ---- legacy notification (verified on a Pixel 3, Android 12) --------------------------------

    @Test
    fun legacySongByArtistTitleIsUsedAsIsAndTheHintIgnored() {
        assertEquals(ExtractedSong("The River by Bruce Springsteen", TITLE_WITH_SEPARATOR),
            x(NotificationFields("The River by Bruce Springsteen", text = hint), legacy = true))
    }

    @Test
    fun legacyTitleIsHandedOverExactlyAsPosted() {
        // TitleParser's characterization (whitespace not collapsed) depends on the raw title.
        assertEquals("Song  by  Artist", x(NotificationFields("Song  by  Artist", text = hint), legacy = true)?.title)
    }

    @Test
    fun legacyLanguagesWithoutSeparatorNeverAppendTheHint() {
        assertEquals(ExtractedSong("Przez twe oczy zielone – Akcent", TITLE_ONLY),
            x(NotificationFields("Przez twe oczy zielone – Akcent", text = "Kliknij, aby zobaczyć historię"), sep = null, legacy = true))
    }

    // ---- 2026 formats (unverified): split fields ------------------------------------------------

    @Test
    fun songInTitleArtistInText() {
        assertEquals(ExtractedSong("Bohemian Rhapsody by Queen", SPLIT_FIELDS, "text"), x(NotificationFields("Bohemian Rhapsody", text = "Queen")))
    }

    @Test
    fun artistInSubTextOrBigText() {
        assertEquals(ExtractedSong("Bohemian Rhapsody by Queen", SPLIT_FIELDS, "subText"), x(NotificationFields("Bohemian Rhapsody", subText = "Queen")))
        assertEquals(ExtractedSong("Bohemian Rhapsody by Queen", SPLIT_FIELDS, "bigText"),
            x(NotificationFields("Bohemian Rhapsody", bigText = "Queen\nTap to open")))
    }

    @Test
    fun leadingByAndAlbumSuffixAreRemoved() {
        assertEquals("Bohemian Rhapsody by Queen", x(NotificationFields("Bohemian Rhapsody", text = "by Queen · A Night at the Opera"))?.title)
        assertEquals("Despacito de Luis Fonsi", x(NotificationFields("Despacito", text = "de Luis Fonsi • Vida"), sep = " de ")?.title)
    }

    @Test
    fun splitOnALegacyChannelForASupportedLanguageWhoseTitleLacksTheSeparator() {
        assertEquals(ExtractedSong("Bohemian Rhapsody by Queen", SPLIT_FIELDS, "text"),
            x(NotificationFields("Bohemian Rhapsody", text = "Queen"), legacy = true))
    }

    @Test
    fun languagesWithoutSeparatorJoinWithADash() {
        assertEquals(ExtractedSong("夜に駆ける – YOASOBI", SPLIT_FIELDS, "text"), x(NotificationFields("夜に駆ける", text = "YOASOBI"), sep = null))
    }

    @Test
    fun fieldsEqualToTheTitleAreSkipped() {
        assertEquals(ExtractedSong("Song by Artist", SPLIT_FIELDS, "subText"), x(NotificationFields("Song", text = "Song", subText = "Artist")))
    }

    @Test
    fun wholeSongInTextWhenThereIsNoTitle() {
        assertEquals(ExtractedSong("Bohemian Rhapsody by Queen", TEXT_WITH_SEPARATOR, "text"), x(NotificationFields(null, text = "Bohemian Rhapsody by Queen")))
        assertNull(x(NotificationFields("   ", text = "Queen")))
        assertNull(x(NotificationFields()))
    }

    @Test
    fun titleOnly() {
        assertEquals(ExtractedSong("Bohemian Rhapsody", TITLE_ONLY), x(NotificationFields("Bohemian Rhapsody")))
    }
}
