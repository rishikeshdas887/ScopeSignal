package com.scopesignal.validation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Vague words and phrases that need clarification, with plain-language reasons. */
public final class VagueWords {

    private static final Map<String, String> TERMS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("modern", "Design direction is a matter of taste. Ask for a reference or concrete style choices.");
        m.put("simple", "Simple has no agreed limit. Ask what can be left out and what must stay.");
        m.put("user-friendly", "Ease of use needs a concrete acceptance condition, for example a task done in three clicks.");
        m.put("quickly", "Quickly is not a date. Ask for the target delivery date.");
        m.put("asap", "ASAP gives no date. Ask for the target delivery date.");
        m.put("soon", "Soon gives no date. Ask for the target delivery date.");
        m.put("attractive", "Attractive is subjective. Ask for a design reference or a list of preferred styles.");
        m.put("professional", "Professional is subjective. Ask what look and quality level the client expects.");
        m.put("clean", "Clean is subjective. Ask for a reference or specific layout choices.");
        m.put("nice", "Nice is subjective. Ask what the client wants to see.");
        m.put("fast", "Fast needs a target, for example page load time or delivery date.");
        m.put("intuitive", "Intuitive needs a concrete user task and success condition.");
        m.put("engaging", "Engaging is subjective. Ask which actions the visitor should take.");
        m.put("minimal", "Minimal needs a limit. Ask which elements must be present and which can be removed.");
        m.put("scalable", "Scalable needs numbers, for example expected users or pages.");
        m.put("robust", "Robust needs concrete failure cases and quality expectations.");
        m.put("creative", "Creative is open-ended. Ask for a direction or reference.");
        m.put("affordable", "Affordable is a budget. Ask for the budget range.");
        m.put("good-looking", "Good-looking is subjective. Ask for a design reference.");
        m.put("responsive", "Responsive needs target devices and screen sizes.");
        m.put("easy", "Easy needs a concrete task and success condition.");
        m.put("great", "Great is subjective. Ask what success looks like.");
        m.put("cool", "Cool is subjective. Ask for a reference or style choices.");
        m.put("beautiful", "Beautiful is subjective. Ask for a design reference or preferred style.");
        m.put("sleek", "Sleek is subjective. Ask for a reference or style choices.");
        m.put("high quality", "High quality needs a measurable acceptance condition.");
        TERMS = Collections.unmodifiableMap(m);
    }

    private VagueWords() {
    }

    public static Map<String, String> terms() {
        return TERMS;
    }

    public static String reasonFor(String term) {
        if (term == null) {
            return "";
        }
        return TERMS.getOrDefault(term.toLowerCase(Locale.ROOT),
                "This term is open to interpretation. Ask the client to define it.");
    }

    /** Returns the lexicon terms that occur in the text, in lexicon order. */
    public static List<String> findTerms(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        for (String term : TERMS.keySet()) {
            Pattern p = Pattern.compile("(?<![a-z])" + Pattern.quote(term) + "(?![a-z])");
            if (p.matcher(lower).find()) {
                found.add(term);
            }
        }
        return found;
    }
}
