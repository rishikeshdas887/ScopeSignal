package com.scopesignal.validation;

import java.util.Optional;

/**
 * Finds a quote inside a source text in a forgiving way (case, curly quotes,
 * dashes, whitespace) and returns the exact original text span.
 */
public final class NormalizedSource {

    private final String original;
    private final String normalized;
    private final int[] startInOriginal;
    private final int[] endInOriginal;

    private NormalizedSource(String original, String normalized, int[] startInOriginal, int[] endInOriginal) {
        this.original = original;
        this.normalized = normalized;
        this.startInOriginal = startInOriginal;
        this.endInOriginal = endInOriginal;
    }

    public static NormalizedSource of(String original) {
        String text = original == null ? "" : original;
        StringBuilder norm = new StringBuilder(text.length());
        int[] starts = new int[text.length()];
        int[] ends = new int[text.length()];
        int count = 0;

        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            char mapped = mapChar(cp);
            if (mapped == 0) {
                i += charCount;
                continue;
            }
            if (mapped == ' ') {
                // Collapse whitespace runs into one space, only between words.
                int j = i;
                while (j < text.length()) {
                    int cp2 = text.codePointAt(j);
                    if (mapChar(cp2) != ' ') {
                        break;
                    }
                    j += Character.charCount(cp2);
                }
                if (count > 0 && j < text.length()) {
                    norm.append(' ');
                    starts[count] = i;
                    ends[count] = i + charCount;
                    count++;
                }
                i = j;
                continue;
            }
            norm.append(mapped);
            starts[count] = i;
            ends[count] = i + charCount;
            count++;
            i += charCount;
        }
        return new NormalizedSource(text, norm.toString(), starts, ends);
    }

    /** Normalises a quote the same way as the source and trims it. */
    static String normalizeQuote(String quote) {
        if (quote == null) {
            return "";
        }
        return of(quote).normalized.trim();
    }

    /** Returns the exact source substring when the quote is found. */
    public Optional<String> find(String quote) {
        String needle = normalizeQuote(quote);
        if (needle.isEmpty()) {
            return Optional.empty();
        }
        int idx = normalized.indexOf(needle);
        if (idx < 0) {
            return Optional.empty();
        }
        int from = startInOriginal[idx];
        int to = endInOriginal[idx + needle.length() - 1];
        return Optional.of(original.substring(from, to));
    }

    private static char mapChar(int cp) {
        if (cp == '\u00A0' || cp == '\u2007' || cp == '\u202F' || Character.isWhitespace(cp)) {
            return ' ';
        }
        // Curly single quotes
        if (cp == '\u2018' || cp == '\u2019' || cp == '\u201A' || cp == '\u201B' || cp == '\u2032') {
            return '\'';
        }
        // Curly double quotes
        if (cp == '\u201C' || cp == '\u201D' || cp == '\u201E' || cp == '\u201F' || cp == '\u2033') {
            return '"';
        }
        // Dashes
        if (cp == '\u2010' || cp == '\u2011' || cp == '\u2012' || cp == '\u2013' || cp == '\u2014' || cp == '\u2212') {
            return '-';
        }
        if (cp == '\u200B' || cp == '\u200C' || cp == '\u200D' || cp == '\uFEFF') {
            return 0; // zero-width characters are dropped
        }
        return Character.toLowerCase((char) cp);
    }
}
