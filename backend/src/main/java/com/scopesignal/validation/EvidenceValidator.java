package com.scopesignal.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiExtraction.ExtractedRequirement;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SourceType;

/**
 * Backend gate for evidence integrity. AI candidates are checked against the
 * original request; anything unsupported is flagged for human review.
 */
@Component
public class EvidenceValidator {

    public static final String NOTE_VERIFIED = "Quotation found in the original request.";
    public static final String NOTE_NOT_FOUND = "Quotation not found in the original request.";
    public static final String NOTE_MISSING_QUOTE = "Missing items must not have a quotation.";
    public static final String NOTE_NO_QUOTE = "No supporting quotation was supplied for this requirement.";
    public static final String NOTE_QUOTE_TOO_SHORT = "The supporting quotation is too short to verify.";
    public static final String NOTE_VAGUE = "Contains a vague term; the client must confirm its meaning.";
    public static final String NOTE_EXTRA_DETAIL = "Requirement adds details that are not in the quotation.";

    public List<Requirement> validate(String source, List<ExtractedRequirement> candidates) {
        NormalizedSource normalizedSource = NormalizedSource.of(source);
        List<Requirement> results = new ArrayList<>();

        for (int i = 0; i < candidates.size(); i++) {
            ExtractedRequirement candidate = candidates.get(i);
            String id = "req-" + (i + 1);
            String text = candidate.text().trim();
            RequirementStatus status = candidate.status();
            String rawQuote = candidate.quote() == null ? "" : candidate.quote().trim();

            boolean verified = false;
            String quote = rawQuote;
            SourceType sourceType;
            String evidenceNote;
            ReviewState reviewState = ReviewState.ACCEPTED;
            List<String> notes = new ArrayList<>();

            if (status == RequirementStatus.MISSING) {
                if (!rawQuote.isEmpty()) {
                    quote = "";
                    reviewState = ReviewState.NEEDS_REVIEW;
                    notes.add(NOTE_MISSING_QUOTE);
                    evidenceNote = NOTE_MISSING_QUOTE;
                } else {
                    evidenceNote = "No quotation: this item describes information that is missing.";
                }
                sourceType = SourceType.AI_SUGGESTION;
            } else if (rawQuote.length() < 3) {
                sourceType = SourceType.AI_SUGGESTION;
                reviewState = ReviewState.NEEDS_REVIEW;
                notes.add(NOTE_NO_QUOTE);
                evidenceNote = NOTE_QUOTE_TOO_SHORT;
            } else {
                Optional<String> found = normalizedSource.find(rawQuote);
                if (found.isPresent()) {
                    verified = true;
                    quote = found.get();
                    sourceType = SourceType.ORIGINAL_REQUEST;
                    evidenceNote = NOTE_VERIFIED;
                } else {
                    sourceType = SourceType.AI_SUGGESTION;
                    reviewState = ReviewState.NEEDS_REVIEW;
                    notes.add(NOTE_NOT_FOUND);
                    evidenceNote = NOTE_NOT_FOUND;
                }
            }

            if (status == RequirementStatus.CONFIRMED && !VagueWords.findTerms(text).isEmpty()) {
                status = RequirementStatus.UNCLEAR;
                notes.add(NOTE_VAGUE);
            }

            if (verified) {
                List<String> extra = NumberWords.numbersNotSupportedBy(text, quote);
                if (!extra.isEmpty()) {
                    reviewState = ReviewState.NEEDS_REVIEW;
                    notes.add(NOTE_EXTRA_DETAIL);
                }
            }

            String sourceId = sourceType == SourceType.ORIGINAL_REQUEST ? "original" : "ai-suggestion-" + id;
            Evidence evidence = new Evidence(quote, sourceType, sourceId, verified, evidenceNote);

            results.add(new Requirement(
                    id,
                    candidate.category(),
                    text,
                    status,
                    evidence,
                    reviewState,
                    String.join(" ", notes),
                    null,
                    List.of()));
        }
        return List.copyOf(results);
    }
}
