package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.web.dto.RequirementUpdateRequest;

class RequirementServiceTest {

    static final String SESSION_ID = "00000000-0000-4000-8000-0000000000a1";

    private SessionStore store;
    private RequirementService service;
    private BriefService briefService;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        service = new RequirementService(store);
        briefService = new BriefService(store);
    }

    private static Requirement requirement(String id, RequirementCategory category, String text,
                                           RequirementStatus status, String quote, boolean verified,
                                           SourceType sourceType, ReviewState reviewState) {
        return new Requirement(id, category, text, status,
                new Evidence(quote, sourceType, "src", verified, ""), reviewState, "", null, List.of());
    }

    private String putSession(Requirement... requirements) {
        AnalysisResult analysis = new AnalysisResult("summary", List.of(requirements), List.of(), List.of(),
                List.of(), "test-model", Instant.now().toString());
        store.put(new SessionState(SESSION_ID, Instant.now(), "Build a five-page website for a consulting firm.", analysis));
        return SESSION_ID;
    }

    @Test
    void acceptFlaggedRequirementMakesItUsableAndClearsTheCachedBrief() {
        String id = putSession(requirement("req-1", RequirementCategory.FEATURE,
                "The site must have a booking form.", RequirementStatus.CONFIRMED, "booking form", false,
                SourceType.AI_SUGGESTION, ReviewState.NEEDS_REVIEW));
        assertThat(briefService.getBrief(id).deliverables()).isEmpty();

        Requirement accepted = service.review(id, "req-1", "accept");

        assertThat(accepted.reviewState()).isEqualTo(ReviewState.ACCEPTED);
        assertThat(accepted.reviewNote()).contains("Accepted by the freelancer");
        assertThat(accepted.evidence().verified()).isFalse();
        assertThat(briefService.getBrief(id).features())
                .containsExactly("The site must have a booking form.");
    }

    @Test
    void rejectFlaggedRequirementKeepsItOutOfTheBrief() {
        String id = putSession(requirement("req-1", RequirementCategory.FEATURE,
                "The site must have a booking form.", RequirementStatus.CONFIRMED, "booking form", false,
                SourceType.AI_SUGGESTION, ReviewState.NEEDS_REVIEW));

        Requirement rejected = service.review(id, "req-1", "REJECT");

        assertThat(rejected.reviewState()).isEqualTo(ReviewState.REJECTED);
        assertThat(rejected.reviewNote()).contains("Rejected by the freelancer");
        assertThat(briefService.getBrief(id).features()).isEmpty();
    }

    @Test
    void reviewRejectsUnknownDecisionAndUnknownRequirement() {
        String id = putSession(requirement("req-1", RequirementCategory.DELIVERABLE,
                "The website must contain five pages.", RequirementStatus.CONFIRMED, "five-page website", true,
                SourceType.ORIGINAL_REQUEST, ReviewState.ACCEPTED));

        assertValidation(() -> service.review(id, "req-1", "MAYBE"), "decision", "Choose ACCEPT or REJECT");
        assertValidation(() -> service.review(id, "req-1", null), "decision", "Choose ACCEPT or REJECT");
        assertNotFound(() -> service.review(id, "req-99", "ACCEPT"));
        assertNotFound(() -> service.review("missing", "req-1", "ACCEPT"));
    }

    @Test
    void editVerifiedRequirementBecomesFreelancerEditWithTraceableEvidence() {
        String id = putSession(requirement("req-1", RequirementCategory.DELIVERABLE,
                "The website must contain five pages.", RequirementStatus.CONFIRMED, "five-page website", true,
                SourceType.ORIGINAL_REQUEST, ReviewState.ACCEPTED));

        Requirement edited = service.update(id, "req-1",
                new RequirementUpdateRequest("  The website must have five pages.  ", RequirementStatus.CONFIRMED, null));

        assertThat(edited.text()).isEqualTo("The website must have five pages.");
        assertThat(edited.status()).isEqualTo(RequirementStatus.CONFIRMED);
        assertThat(edited.reviewState()).isEqualTo(ReviewState.EDITED_BY_FREELANCER);
        assertThat(edited.reviewNote()).isEmpty();
        assertThat(edited.evidence().sourceType()).isEqualTo(SourceType.FREELANCER_EDIT);
        assertThat(edited.evidence().verified()).isTrue();
        assertThat(edited.evidence().quote()).isEqualTo("five-page website");
        ScopeBrief brief = briefService.getBrief(id);
        assertThat(brief.deliverables()).containsExactly("The website must have five pages.");
        assertThat(brief.confirmedChecklist()).extracting(c -> c.label())
                .containsExactly("The website must have five pages.");
    }

    @Test
    void editWithVagueWordDowngradesConfirmedToUnclear() {
        String id = putSession(requirement("req-1", RequirementCategory.DELIVERABLE,
                "The website must contain five pages.", RequirementStatus.CONFIRMED, "five-page website", true,
                SourceType.ORIGINAL_REQUEST, ReviewState.ACCEPTED));

        Requirement edited = service.update(id, "req-1",
                new RequirementUpdateRequest("The website must look modern.", null, null));

        assertThat(edited.status()).isEqualTo(RequirementStatus.UNCLEAR);
        assertThat(edited.reviewState()).isEqualTo(ReviewState.EDITED_BY_FREELANCER);
        assertThat(edited.reviewNote()).contains("vague term");
        ScopeBrief brief = briefService.getBrief(id);
        assertThat(brief.deliverables()).isEmpty();
        assertThat(brief.unresolvedDecisions()).contains("The website must look modern.");
    }

    @Test
    void editAddingANumberNotInTheQuoteIsFlaggedForReview() {
        String id = putSession(requirement("req-1", RequirementCategory.DELIVERABLE,
                "The website must contain five pages.", RequirementStatus.CONFIRMED, "five-page website", true,
                SourceType.ORIGINAL_REQUEST, ReviewState.ACCEPTED));

        Requirement edited = service.update(id, "req-1",
                new RequirementUpdateRequest("The website must contain seven pages.", null, null));

        assertThat(edited.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(edited.reviewNote()).contains("adds details");
        assertThat(briefService.getBrief(id).deliverables()).isEmpty();
    }

    @Test
    void editWithUnverifiedQuoteStaysFlaggedUntilExplicitlyAccepted() {
        String id = putSession(requirement("req-1", RequirementCategory.FEATURE,
                "The site must have a booking form.", RequirementStatus.CONFIRMED, "booking form", false,
                SourceType.AI_SUGGESTION, ReviewState.NEEDS_REVIEW));

        Requirement edited = service.update(id, "req-1",
                new RequirementUpdateRequest("The site must have a contact form.", null, null));

        assertThat(edited.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(edited.reviewNote()).contains("not found");
        assertThat(edited.evidence().sourceType()).isEqualTo(SourceType.FREELANCER_EDIT);
        assertThat(edited.evidence().verified()).isFalse();
        assertThat(briefService.getBrief(id).features()).isEmpty();

        service.review(id, "req-1", "ACCEPT");
        assertThat(briefService.getBrief(id).features())
                .containsExactly("The site must have a contact form.");
    }

    @Test
    void editToConfirmedWithoutAVerifiedQuoteNeedsReviewAndMovingToMissingClearsTheQuote() {
        String id = putSession(requirement("req-1", RequirementCategory.PAGE_COMPONENT,
                "The names of the pages are not specified.", RequirementStatus.MISSING, "", false,
                SourceType.AI_SUGGESTION, ReviewState.ACCEPTED));

        Requirement promoted = service.update(id, "req-1",
                new RequirementUpdateRequest("Home, About and Contact pages.", RequirementStatus.CONFIRMED, null));
        assertThat(promoted.status()).isEqualTo(RequirementStatus.CONFIRMED);
        assertThat(promoted.reviewState()).isEqualTo(ReviewState.NEEDS_REVIEW);
        assertThat(promoted.reviewNote()).contains("No supporting quotation");
        assertThat(promoted.evidence().quote()).isEmpty();
        assertThat(promoted.evidence().verified()).isFalse();
        assertThat(briefService.getBrief(id).deliverables()).isEmpty();

        Requirement demoted = service.update(id, "req-1",
                new RequirementUpdateRequest("The pages are not specified.", RequirementStatus.MISSING, null));
        assertThat(demoted.status()).isEqualTo(RequirementStatus.MISSING);
        assertThat(demoted.evidence().quote()).isEmpty();
        assertThat(demoted.evidence().verified()).isFalse();
        assertThat(demoted.reviewNote()).contains("No quotation");
    }

    @Test
    void editValidationAndNotFound() {
        String id = putSession(requirement("req-1", RequirementCategory.DELIVERABLE,
                "The website must contain five pages.", RequirementStatus.CONFIRMED, "five-page website", true,
                SourceType.ORIGINAL_REQUEST, ReviewState.ACCEPTED));

        assertValidation(() -> service.update(id, "req-1", null), "requirement", "Send the requirement fields");
        assertValidation(() -> service.update(id, "req-1", new RequirementUpdateRequest("  ", null, null)),
                "text", "Add the requirement text");
        assertValidation(() -> service.update(id, "req-1", new RequirementUpdateRequest("a".repeat(501), null, null)),
                "text", "too long");
        assertNotFound(() -> service.update(id, "req-99", new RequirementUpdateRequest("Valid text.", null, null)));
        assertNotFound(() -> service.update("missing", "req-1", new RequirementUpdateRequest("Valid text.", null, null)));
    }

    @Test
    void clientAnswerRequirementIsChangedOnlyInTheClientResponsesTab() {
        String id = putSession(requirement("req-1", RequirementCategory.DATE_MILESTONE,
                "Launch deadline: 15 March 2027.", RequirementStatus.CONFIRMED, "The launch date is 15 March 2027.",
                true, SourceType.CLIENT_RESPONSE, ReviewState.EDITED_BY_FREELANCER));

        assertValidation(() -> service.review(id, "req-1", "ACCEPT"), "requirementId", "Client responses tab");
        assertValidation(() -> service.update(id, "req-1", new RequirementUpdateRequest("New wording.", null, null)),
                "requirementId", "Client responses tab");
    }

    private void assertValidation(Runnable action, String field, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.code()).isEqualTo("VALIDATION_FAILED");
                    assertThat(api.getMessage()).contains(messagePart);
                    assertThat(api.fields()).containsKey(field);
                });
    }

    private void assertNotFound(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
