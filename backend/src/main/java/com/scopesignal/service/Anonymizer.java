package com.scopesignal.service;

import java.util.regex.Pattern;

/** Removes common personal details from comments before public display. */
public final class Anonymizer {

    private static final Pattern EMAIL = Pattern.compile("(?i)\\b[\\w.+-]+@[\\w-]+\\.[\\w.-]+\\b");
    private static final Pattern URL = Pattern.compile("(?i)\\bhttps?://\\S+");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?\\d[\\d\\s().-]{6,}\\d)(?!\\d)");
    private static final Pattern HANDLE = Pattern.compile("(?<!\\w)@[A-Za-z0-9_]{2,}");

    private Anonymizer() {
    }

    public static String clean(String comment) {
        if (comment == null) {
            return null;
        }
        String text = EMAIL.matcher(comment).replaceAll("[removed]");
        text = URL.matcher(text).replaceAll("[removed]");
        text = PHONE.matcher(text).replaceAll("[removed]");
        text = HANDLE.matcher(text).replaceAll("[removed]");
        text = text.replaceAll("\\s+", " ").trim();
        if (text.length() > 500) {
            text = text.substring(0, 499) + "…";
        }
        return text.isEmpty() ? null : text;
    }
}
