package com.jaime.addtracksspotifynowplaying.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure title-parsing logic extracted verbatim from {@code GetNowPlayingNotifications} and
 * {@code Spotify.supportedSearch/unsupportedSearch}. No Android dependencies.
 */
public final class TitleParser {

    /**
     * Separator used by Pixel "Now Playing" between song and artist, keyed by the device
     * language (Locale.getDefault().getLanguage()). Languages without an entry (e.g. pl, ru,
     * ja) use the "unsupported" path, which strips all punctuation instead.
     */
    public static final Map<String, String> SEPARATORS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("en", " by ");
        m.put("es", " de ");
        m.put("de", " von ");
        m.put("fr", " par ");
        m.put("it", " di ");
        m.put("nl", " van ");
        m.put("pt", " de ");
        SEPARATORS = Collections.unmodifiableMap(m);
    }

    private TitleParser() {
    }

    /** @return the separator for the language, or null when the language is unsupported. */
    public static String separatorFor(String languageCode) {
        return SEPARATORS.get(languageCode);
    }

    /**
     * Original {@code supportedSearch} query building: split on the separator (regex split, so
     * trailing empty parts are dropped) and join the parts with a single space. When the title
     * does not contain the separator the original code fell back to an EMPTY string.
     */
    public static String joinSupported(String separator, String title) {
        String[] parts = title.split(separator);
        if (parts.length > 1) {
            return String.join(" ", parts);
        }
        return "";
    }

    /** Original {@code unsupportedSearch} normalization. */
    public static String normalizeUnsupported(String title) {
        String s = title.replaceAll("\\p{P}", " ");
        s = s.replaceAll("(?i)feat", " ");
        s = s.replaceAll("(?i)ft", " ");
        s = s.replaceAll("(?i)remix", " ");
        s = s.replaceAll("  +", " ").trim();
        return s;
    }

    /** Growing word prefixes tried one by one when the full normalized query finds nothing. */
    public static List<String> prefixQueries(String normalized) {
        List<String> out = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        for (String word : normalized.split(" ")) {
            buffer.append(word);
            out.add(buffer.toString());
            buffer.append(" ");
        }
        return out;
    }
}
