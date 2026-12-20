package com.scopesignal.validation;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts numeric values from text, including simple number words. */
public final class NumberWords {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z]+|\\d+(?:\\.\\d+)?");

    private static final Map<String, String> WORDS = Map.ofEntries(
            Map.entry("zero", "0"), Map.entry("one", "1"), Map.entry("two", "2"),
            Map.entry("three", "3"), Map.entry("four", "4"), Map.entry("five", "5"),
            Map.entry("six", "6"), Map.entry("seven", "7"), Map.entry("eight", "8"),
            Map.entry("nine", "9"), Map.entry("ten", "10"), Map.entry("eleven", "11"),
            Map.entry("twelve", "12"), Map.entry("thirteen", "13"), Map.entry("fourteen", "14"),
            Map.entry("fifteen", "15"), Map.entry("sixteen", "16"), Map.entry("seventeen", "17"),
            Map.entry("eighteen", "18"), Map.entry("nineteen", "19"), Map.entry("twenty", "20"),
            Map.entry("thirty", "30"), Map.entry("forty", "40"), Map.entry("fifty", "50"),
            Map.entry("sixty", "60"), Map.entry("seventy", "70"), Map.entry("eighty", "80"),
            Map.entry("ninety", "90"), Map.entry("hundred", "100"), Map.entry("thousand", "1000"),
            Map.entry("first", "1"), Map.entry("second", "2"), Map.entry("third", "3"),
            Map.entry("fourth", "4"), Map.entry("fifth", "5"), Map.entry("sixth", "6"),
            Map.entry("seventh", "7"), Map.entry("eighth", "8"), Map.entry("ninth", "9"),
            Map.entry("tenth", "10"));

    private NumberWords() {
    }

    /** Returns numeric values as plain strings, for example "5" or "2.5". */
    public static Set<String> numbersIn(String text) {
        Set<String> values = new LinkedHashSet<>();
        if (text == null) {
            return values;
        }
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            String tok = m.group().toLowerCase(Locale.ROOT);
            if (Character.isDigit(tok.charAt(0))) {
                values.add(normalizeNumber(tok));
            } else if (WORDS.containsKey(tok)) {
                values.add(WORDS.get(tok));
            }
        }
        return values;
    }

    /** Values in {@code text} that do not appear in {@code allowed}. */
    public static List<String> numbersNotSupportedBy(String text, String allowed) {
        Set<String> permitted = numbersIn(allowed);
        return numbersIn(text).stream().filter(n -> !permitted.contains(n)).toList();
    }

    private static String normalizeNumber(String raw) {
        try {
            return new BigDecimal(raw).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return raw;
        }
    }
}
