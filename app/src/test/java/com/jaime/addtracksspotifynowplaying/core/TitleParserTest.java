package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;

/** Characterization tests: they pin the ORIGINAL Java behavior, quirks included. */
public class TitleParserTest {

    private static String supported(String lang, String title) {
        return TitleParser.joinSupported(TitleParser.separatorFor(lang), title);
    }

    // ---- separator table -------------------------------------------------------------

    @Test
    public void separatorTable() {
        assertEquals(" by ", TitleParser.separatorFor("en"));
        assertEquals(" de ", TitleParser.separatorFor("es"));
        assertEquals(" von ", TitleParser.separatorFor("de"));
        assertEquals(" par ", TitleParser.separatorFor("fr"));
        assertEquals(" di ", TitleParser.separatorFor("it"));
        assertEquals(" van ", TitleParser.separatorFor("nl"));
        assertEquals(" de ", TitleParser.separatorFor("pt"));
        assertEquals(7, TitleParser.SEPARATORS.size());
    }

    @Test
    public void polishRussianJapaneseAndUnknownUseTheUnsupportedPath() {
        assertNull(TitleParser.separatorFor("pl"));
        assertNull(TitleParser.separatorFor("ru"));
        assertNull(TitleParser.separatorFor("ja"));
        assertNull(TitleParser.separatorFor("xx"));
        assertNull(TitleParser.separatorFor(""));
    }

    // ---- every supported language ------------------------------------------------------

    @Test
    public void english() {
        assertEquals("Bohemian Rhapsody Queen", supported("en", "Bohemian Rhapsody by Queen"));
    }

    @Test
    public void spanish() {
        assertEquals("Despacito Luis Fonsi", supported("es", "Despacito de Luis Fonsi"));
    }

    @Test
    public void german() {
        assertEquals("Atemlos durch die Nacht Helene Fischer",
                supported("de", "Atemlos durch die Nacht von Helene Fischer"));
    }

    @Test
    public void french() {
        assertEquals("La Vie en rose Édith Piaf", supported("fr", "La Vie en rose par Édith Piaf"));
    }

    @Test
    public void italian() {
        assertEquals("Volare Domenico Modugno", supported("it", "Volare di Domenico Modugno"));
    }

    @Test
    public void dutch() {
        assertEquals("Dromen zijn bedrog Marco Borsato", supported("nl", "Dromen zijn bedrog van Marco Borsato"));
    }

    @Test
    public void portuguese() {
        assertEquals("Garota Ipanema Tom Jobim", supported("pt", "Garota de Ipanema de Tom Jobim"));
    }

    // ---- unsupported path (pl / ru / ja and any other locale) ---------------------------

    @Test
    public void polishEnDashIsPunctuationAndBecomesASpace() {
        assertEquals("Przez twe oczy zielone Akcent",
                TitleParser.normalizeUnsupported("Przez twe oczy zielone – Akcent"));
    }

    @Test
    public void russianCommaFormat() {
        assertEquals("Группа крови Кино", TitleParser.normalizeUnsupported("Группа крови, Кино"));
    }

    @Test
    public void japaneseParenthesesFormat() {
        assertEquals("夜に駆ける YOASOBI", TitleParser.normalizeUnsupported("夜に駆ける (YOASOBI)"));
        // Full-width parentheses are Unicode punctuation too.
        assertEquals("夜に駆ける YOASOBI", TitleParser.normalizeUnsupported("夜に駆ける（YOASOBI）"));
    }

    @Test
    public void unsupportedStripsFeatFtRemixCaseInsensitively() {
        assertEquals("Song Other Artist", TitleParser.normalizeUnsupported("Song (feat. Other) - Artist"));
        assertEquals("Song Other", TitleParser.normalizeUnsupported("Song FT. Other"));
        assertEquals("Song Artist", TitleParser.normalizeUnsupported("Song (Remix) - Artist"));
    }

    @Test
    public void quirkFtIsRemovedInsideWords() {
        // Pre-existing quirk kept on purpose: "ft" is removed anywhere, even inside words.
        assertEquals("Le Outside Alone", TitleParser.normalizeUnsupported("Left Outside Alone"));
    }

    // ---- edge cases --------------------------------------------------------------------

    @Test
    public void separatorWordInsideTheSongTitleIsRemovedEverywhere() {
        assertEquals("Stand Me Ben E. King", supported("en", "Stand by Me by Ben E. King"));
        assertEquals("Hijo la Luna Mecano", supported("es", "Hijo de la Luna de Mecano"));
    }

    @Test
    public void multipleArtistsAreKeptAsIs() {
        assertEquals("Under Pressure Queen & David Bowie", supported("en", "Under Pressure by Queen & David Bowie"));
        assertEquals("Song A, B and C", supported("en", "Song by A, B and C"));
    }

    @Test
    public void separatorIsCaseSensitive() {
        assertEquals("", supported("en", "Song BY Artist"));
    }

    @Test
    public void extraWhitespaceIsNotCollapsed() {
        assertEquals("Song   Artist", supported("en", "Song  by  Artist"));
    }

    @Test
    public void unicodeTitles() {
        assertEquals("Café Tacvba Eres", supported("en", "Café Tacvba by Eres"));
        assertEquals("Ça plane pour moi Plastic Bertrand", supported("fr", "Ça plane pour moi par Plastic Bertrand"));
        assertEquals("Song 🎵 Artist", supported("en", "Song 🎵 by Artist"));
    }

    @Test
    public void malformedTitles() {
        assertEquals("", supported("en", ""));
        assertEquals("", supported("en", "Just a title"));
        assertEquals("", supported("en", "Song by "));          // trailing empty part dropped
        assertEquals(" Artist", supported("en", " by Artist"));  // leading empty part kept
        assertEquals("", TitleParser.normalizeUnsupported(""));
        assertEquals("", TitleParser.normalizeUnsupported("  ...  "));
    }

    @Test
    public void prefixQueries() {
        assertEquals(Arrays.asList("Song", "Song Of", "Song Of Artist"), TitleParser.prefixQueries("Song Of Artist"));
        assertEquals(Arrays.asList(""), TitleParser.prefixQueries(""));
    }
}
