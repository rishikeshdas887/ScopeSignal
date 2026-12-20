package com.scopesignal.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.scopesignal.ai.AiExtraction.ExtractedRequirement;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SourceType;

class EvidenceValidatorTest {

    private static final String SOURCE =
            "Hi, we need a modern five-page website built quickly for our small consulting business. "
                    + "The client will provide the content.";

    private final EvidenceValidator validator = new EvidenceValidator();

    private Requirement validateOne(ExtractedRequirement candidate) {
        List<Requirement> result = validator.validate(SOURCE, List.of(candidate));
        assertThat(result).hasSize(1);
        return result.get(0);
    }

    @Test
    void confirmedRequirementWithExactQuoteIsAccepted() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.DELIVERABLE,
                "The website must contain five pages.",
                RequirementStatus.CONFIRMED,
                "five-page website"));

        assertThat(r.status()).isEqualTo(RequirementStatus.CONFIRMED);
        assertThat(r.reviewState()).isEqualTo(ReviewState.ACCEPTED);
        assertThat(r.evidence().verified()).isTrue();
        assertThat(r.evidence().sourceType()).isEqualTo(SourceType.ORIGINAL_REQUEST);
        assertThat(r.evidence().quote()).isEqualTo("five-page website");
        assertThat(r.evidence().verificationNote()).contains("found");
    }

    @Test
    void quoteThatIsNotInSourceIsFlaggedForReview() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.FEATURE,
                "The site must have a booking form.",
                RequirementStatus.CONFIRMED,
                "booking form"));

        assertThat(r.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(r.evidence().verified()).isFalse();
        assertThat(r.evidence().sourceType()).isEqualTo(SourceType.AI_SUGGESTION);
        assertThat(r.reviewNote()).contains("not found");
    }

    @Test
    void matchIgnoresCaseWhitespaceAndCurlyQuotesAndReturnsOriginalText() {
        String source = "We want a \u201Cmodern\u201D five\u2011page site built.";
        List<Requirement> result = validator.validate(source, List.of(new ExtractedRequirement(
                RequirementCategory.DELIVERABLE,
                "The website must look modern.",
                RequirementStatus.UNCLEAR,
                "\"MODERN\"   FIVE-PAGE")));

        Requirement r = result.get(0);
        assertThat(r.evidence().verified()).isTrue();
        assertThat(r.evidence().quote()).isEqualTo("\u201Cmodern\u201D five\u2011page");
    }

    @Test
    void missingItemWithQuoteIsClearedAndFlagged() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.PAGE_COMPONENT,
                "The names of the pages are not specified.",
                RequirementStatus.MISSING,
                "five-page website"));

        assertThat(r.status()).isEqualTo(RequirementStatus.MISSING);
        assertThat(r.evidence().quote()).isEmpty();
        assertThat(r.evidence().verified()).isFalse();
        assertThat(r.evidence().sourceType()).isEqualTo(SourceType.AI_SUGGESTION);
        assertThat(r.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(r.reviewNote()).contains("must not have a quotation");
    }

    @Test
    void missingItemWithoutQuoteIsAcceptedAsMissing() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.PAGE_COMPONENT,
                "The names of the pages are not specified.",
                RequirementStatus.MISSING,
                ""));

        assertThat(r.status()).isEqualTo(RequirementStatus.MISSING);
        assertThat(r.reviewState()).isEqualTo(ReviewState.ACCEPTED);
        assertThat(r.evidence().sourceType()).isEqualTo(SourceType.AI_SUGGESTION);
    }

    @Test
    void confirmedRequirementWithVagueTermIsDowngradedToUnclear() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.DELIVERABLE,
                "The website must look modern.",
                RequirementStatus.CONFIRMED,
                "modern"));

        assertThat(r.status()).isEqualTo(RequirementStatus.UNCLEAR);
        assertThat(r.reviewNote()).contains("vague term");
        assertThat(r.evidence().verified()).isTrue();
    }

    @Test
    void requirementThatAddsNumbersNotInQuoteIsFlagged() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.DELIVERABLE,
                "The website must contain seven pages.",
                RequirementStatus.CONFIRMED,
                "five-page website"));

        assertThat(r.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(r.reviewNote()).contains("adds details");
        assertThat(r.evidence().verified()).isTrue();
    }

    @Test
    void requirementWithDigitFormOfQuoteNumberIsNotFlagged() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.DELIVERABLE,
                "The website must contain 5 pages.",
                RequirementStatus.CONFIRMED,
                "five-page website"));

        assertThat(r.reviewState()).isEqualTo(ReviewState.ACCEPTED);
    }

    @Test
    void quoteTooShortIsFlagged() {
        Requirement r = validateOne(new ExtractedRequirement(
                RequirementCategory.DELIVERABLE,
                "The website must be built.",
                RequirementStatus.CONFIRMED,
                "a"));

        assertThat(r.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(r.evidence().verified()).isFalse();
        assertThat(r.reviewNote()).contains("No supporting quotation");
    }
}
