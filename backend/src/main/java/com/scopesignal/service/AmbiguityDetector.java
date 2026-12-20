package com.scopesignal.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiExtraction.ExtractedAmbiguity;
import com.scopesignal.model.Ambiguity;
import com.scopesignal.model.Requirement;
import com.scopesignal.validation.NormalizedSource;
import com.scopesignal.validation.VagueWords;

/**
 * Finds vague words with a fixed lexicon, merges them with the AI candidates
 * and links each ambiguity to the requirements that mention the term.
 * An AI ambiguity is kept only when the source really contains the term, and
 * its quote is replaced by the exact source text.
 */
@Component
public class AmbiguityDetector {

    static final int MAX_AMBIGUITIES = 40;

    public List<Ambiguity> merge(
            String source, List<ExtractedAmbiguity> aiAmbiguities, List<Requirement> requirements) {
        List<Ambiguity> merged = new ArrayList<>();
        Set<String> seenTerms = new HashSet<>();

        NormalizedSource normalizedSource = NormalizedSource.of(source == null ? "" : source);
        for (ExtractedAmbiguity a : aiAmbiguities) {
            String term = a.term().trim();
            String key = term.toLowerCase(Locale.ROOT);
            if (key.isEmpty() || seenTerms.contains(key)) {
                continue;
            }
            String termOccurrence = occurrence(source, term);
            if (termOccurrence == null) {
                // The model named a vague term that is not in the request: do not show it.
                continue;
            }
            seenTerms.add(key);
            String rawQuote = a.quote() == null ? "" : a.quote().trim();
            String quote = normalizedSource.find(rawQuote).orElse(termOccurrence);
            merged.add(new Ambiguity("", term, quote, a.whyUnclear().trim(),
                    relatedIds(requirements, term), "AI"));
        }

        for (String term : VagueWords.findTerms(source)) {
            if (!seenTerms.add(term)) {
                continue;
            }
            String found = occurrence(source, term);
            String quote = found == null ? term : found;
            merged.add(new Ambiguity("", term, quote, VagueWords.reasonFor(term),
                    relatedIds(requirements, term), "LEXICON"));
        }

        List<Ambiguity> capped = merged.size() > MAX_AMBIGUITIES ? merged.subList(0, MAX_AMBIGUITIES) : merged;
        List<Ambiguity> result = new ArrayList<>();
        int n = 0;
        for (Ambiguity a : capped) {
            n++;
            result.add(new Ambiguity("amb-" + n, a.term(), a.quote(), a.whyUnclear(),
                    a.relatedRequirementIds(), a.source()));
        }
        return List.copyOf(result);
    }

    private static List<String> relatedIds(List<Requirement> requirements, String term) {
        String lower = term.toLowerCase(Locale.ROOT);
        return requirements.stream()
                .filter(r -> r.text().toLowerCase(Locale.ROOT).contains(lower)
                        || r.evidence().quote().toLowerCase(Locale.ROOT).contains(lower))
                .map(Requirement::id)
                .toList();
    }

    /** Exact source text of the first whole-word occurrence of term, or null when absent. */
    private static String occurrence(String source, String term) {
        if (source == null || term == null || term.isBlank()) {
            return null;
        }
        Pattern p = Pattern.compile("(?i)(?<![a-z0-9])" + Pattern.quote(term) + "(?![a-z0-9])");
        Matcher m = p.matcher(source);
        if (!m.find()) {
            return null;
        }
        return NormalizedSource.of(source).find(m.group()).orElse(m.group());
    }
}
