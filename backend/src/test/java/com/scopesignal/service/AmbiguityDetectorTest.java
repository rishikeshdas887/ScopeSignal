package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.scopesignal.ai.AiExtraction.ExtractedAmbiguity;
import com.scopesignal.model.Ambiguity;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SourceType;

class AmbiguityDetectorTest {

    private static final String SOURCE =
            "Hi, we need a modern five-page website built quickly. The client will provide the content.";

    private final AmbiguityDetector detector = new AmbiguityDetector();

    private static Requirement requirement(String id, String text, String quote) {
        return new Requirement(id, RequirementCategory.DELIVERABLE, text, RequirementStatus.UNCLEAR,
                new Evidence(quote, SourceType.ORIGINAL_REQUEST, "original", true, "found"),
                ReviewState.ACCEPTED, "", null, List.of());
    }

    @Test
    void lexiconFindsVagueTermsTheAiMissed() {
        List<Ambiguity> result = detector.merge(SOURCE, List.of(), List.of());

        assertThat(result).extracting(Ambiguity::term).contains("modern", "quickly");
        assertThat(result).allMatch(a -> a.source().equals("LEXICON"));
        assertThat(result).allMatch(a -> !a.id().isBlank());
        Ambiguity modern = result.stream().filter(a -> a.term().equals("modern")).findFirst().orElseThrow();
        assertThat(modern.quote()).isEqualTo("modern");
        assertThat(modern.whyUnclear()).contains("taste");
    }

    @Test
    void aiAmbiguityWinsOverLexiconDuplicateAndLinksRequirements() {
        Requirement modernReq = requirement("req-1", "The request asks for 'modern'.", "modern");

        List<Ambiguity> result = detector.merge(SOURCE,
                List.of(new ExtractedAmbiguity("Modern", "modern", "Custom explanation from the model.")),
                List.of(modernReq));

        long modernCount = result.stream().filter(a -> a.term().equalsIgnoreCase("modern")).count();
        assertThat(modernCount).isEqualTo(1);
        Ambiguity modern = result.stream().filter(a -> a.term().equalsIgnoreCase("modern")).findFirst().orElseThrow();
        assertThat(modern.source()).isEqualTo("AI");
        assertThat(modern.whyUnclear()).isEqualTo("Custom explanation from the model.");
        assertThat(modern.relatedRequirementIds()).containsExactly("req-1");
    }

    @Test
    void aiAmbiguityWhoseTermIsNotInTheSourceIsDropped() {
        List<Ambiguity> result = detector.merge(SOURCE,
                List.of(new ExtractedAmbiguity("synergy", "synergy", "Invented by the model.")),
                List.of());

        assertThat(result).extracting(Ambiguity::term).doesNotContain("synergy");
    }

    @Test
    void aiAmbiguityWithFabricatedQuoteUsesTheExactSourceText() {
        List<Ambiguity> result = detector.merge(SOURCE,
                List.of(new ExtractedAmbiguity("modern", "a stylish modern design", "Why it matters.")),
                List.of());

        Ambiguity modern = result.stream().filter(a -> a.term().equals("modern")).findFirst().orElseThrow();
        assertThat(modern.source()).isEqualTo("AI");
        assertThat(modern.quote()).isEqualTo("modern");
        assertThat(SOURCE).contains(modern.quote());
    }

    @Test
    void idsAreReassignedInOrder() {
        List<Ambiguity> result = detector.merge(SOURCE, List.of(), List.of());
        for (int i = 0; i < result.size(); i++) {
            assertThat(result.get(i).id()).isEqualTo("amb-" + (i + 1));
        }
    }
}
