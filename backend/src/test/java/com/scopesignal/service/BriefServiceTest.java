package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ChecklistItem;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Priority;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.web.dto.BriefUpdateRequest;

class BriefServiceTest {

    private SessionStore store;
    private BriefService briefService;
    private String sessionId;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        AnalysisService analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        briefService = new BriefService(store);
    }

    @Test
    void composesBriefFromConfirmedAcceptedDataOnly() {
        ScopeBrief brief = briefService.getBrief(sessionId);

        assertThat(brief.projectTitle()).startsWith("Scope brief: Hi, we need a modern five-page website");
        assertThat(brief.objective()).isEqualTo("To be confirmed");
        assertThat(brief.deliverables()).containsExactly("The website must contain five pages.");
        assertThat(brief.clientResponsibilities()).containsExactly("The client will provide the content.");
        assertThat(brief.features()).isEmpty();
        assertThat(brief.unresolvedDecisions())
                .anyMatch(t -> t.contains("'modern'"))
                .anyMatch(t -> t.contains("delivery deadline is not specified"));
        assertThat(brief.toBeConfirmed()).contains("Deadline: To be confirmed", "Pages: To be confirmed");
        assertThat(brief.confirmedChecklist()).extracting(ChecklistItem::label)
                .containsExactly("The website must contain five pages.");
        assertThat(brief.confirmedChecklist()).extracting(ChecklistItem::requirementId)
                .containsExactly("req-1");
        assertThat(brief.disclaimer()).isEqualTo(BriefService.DISCLAIMER);
        assertThat(brief.clarificationHistory()).hasSize(store.get(sessionId).orElseThrow().analysis().questions().size());
        assertThat(brief.clarificationHistory()).allMatch(h -> h.state().equals("DRAFT") && h.answer().isEmpty());
    }

    @Test
    void needsReviewRejectedAndUnclearItemsNeverEnterConfirmedSections() {
        List<Requirement> requirements = List.of(
                requirement("req-1", RequirementCategory.DELIVERABLE, "Confirmed thing.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                requirement("req-2", RequirementCategory.DELIVERABLE, "Suspicious detail.",
                        RequirementStatus.CONFIRMED, ReviewState.NEEDS_REVIEW),
                requirement("req-3", RequirementCategory.DELIVERABLE, "Rejected thing.",
                        RequirementStatus.CONFIRMED, ReviewState.REJECTED),
                requirement("req-4", RequirementCategory.DELIVERABLE, "Vague thing.",
                        RequirementStatus.UNCLEAR, ReviewState.ACCEPTED),
                requirement("req-5", RequirementCategory.DELIVERABLE, "Edited thing.",
                        RequirementStatus.CONFIRMED, ReviewState.EDITED_BY_FREELANCER),
                requirement("req-6", RequirementCategory.OBJECTIVE, "Deliver a booking site.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED));
        ClarificationQuestion approved = new ClarificationQuestion(
                "q-1", "What is the deadline?", "It blocks planning.", Priority.HIGH, "Blocks planning.",
                AnswerType.DATE, List.of(), false, true, List.of(), true, "AI", 0);
        AnalysisResult analysis = new AnalysisResult("summary", requirements, List.of(), List.of(),
                List.of(approved), "test-model", Instant.now().toString());
        String customId = "00000000-0000-4000-8000-0000000000c1";
        store.put(new SessionState(customId, Instant.now(), "Build something", analysis));

        ScopeBrief brief = briefService.getBrief(customId);

        assertThat(brief.deliverables()).containsExactly("Confirmed thing.", "Edited thing.");
        assertThat(brief.confirmedChecklist()).extracting(ChecklistItem::label)
                .containsExactly("Confirmed thing.", "Edited thing.");
        assertThat(brief.deliverables()).doesNotContain("Suspicious detail.", "Rejected thing.", "Vague thing.");
        assertThat(brief.unresolvedDecisions()).containsExactly("Vague thing.");
        assertThat(brief.objective()).isEqualTo("Deliver a booking site.");
        assertThat(brief.clarificationHistory()).singleElement()
                .satisfies(h -> {
                    assertThat(h.state()).isEqualTo("UNANSWERED");
                    assertThat(h.question()).isEqualTo("What is the deadline?");
                });
    }

    private static Requirement requirement(String id, RequirementCategory category, String text,
                                           RequirementStatus status, ReviewState reviewState) {
        return new Requirement(id, category, text, status,
                new Evidence("", SourceType.AI_SUGGESTION, "src", false, ""), reviewState, "", null, List.of());
    }

    @Test
    void updateSavesFreelancerEditsAndKeepsServerControlledFields() {
        ScopeBrief composed = briefService.getBrief(sessionId);
        BriefUpdateRequest edit = new BriefUpdateRequest(
                "  Consulting website  ", "  A clear site for a consulting firm.  ",
                List.of("Five-page marketing website"),
                List.of("Home, About, Services, Portfolio and Contact pages"),
                List.of(), null,
                List.of("Client supplies final text and logo"),
                List.of("Developer builds and launches the site"),
                List.of("Client approves the design before build"),
                List.of("Page names"),
                List.of("Deadline: To be confirmed"));

        ScopeBrief saved = briefService.update(sessionId, edit);

        assertThat(saved.projectTitle()).isEqualTo("Consulting website");
        assertThat(saved.objective()).isEqualTo("A clear site for a consulting firm.");
        assertThat(saved.deliverables()).containsExactly("Five-page marketing website");
        assertThat(saved.constraints()).isEmpty();
        assertThat(saved.confirmedChecklist()).isEqualTo(composed.confirmedChecklist());
        assertThat(saved.clarificationHistory()).isEqualTo(composed.clarificationHistory());
        assertThat(saved.disclaimer()).isEqualTo(BriefService.DISCLAIMER);
        assertThat(saved.manualSections()).contains(
                BriefService.F_TITLE, BriefService.F_OBJECTIVE, BriefService.F_DELIVERABLES,
                BriefService.F_FEATURES, BriefService.F_CLIENT_RESP, BriefService.F_DEV_RESP,
                BriefService.F_ACCEPTANCE, BriefService.F_UNRESOLVED, BriefService.F_TO_BE_CONFIRMED);
        // Unedited sections are not marked as manual.
        assertThat(saved.manualSections()).doesNotContain(BriefService.F_CONSTRAINTS, BriefService.F_DATES);
        assertThat(briefService.getBrief(sessionId)).isEqualTo(saved);
    }

    @Test
    void manualBriefEditsSurviveRequirementAndQuestionUpdates() {
        ScopeBrief composed = briefService.getBrief(sessionId);
        BriefUpdateRequest edit = new BriefUpdateRequest(
                "My consulting brief", "My own objective sentence.",
                List.of("My own deliverable wording"),
                composed.features(), composed.constraints(), composed.datesAndMilestones(),
                composed.clientResponsibilities(), composed.developerResponsibilities(),
                composed.acceptanceCriteria(), composed.unresolvedDecisions(), composed.toBeConfirmed());
        briefService.update(sessionId, edit);

        // New accepted data arrives: a new confirmed feature and an edited question.
        SessionState before = store.get(sessionId).orElseThrow();
        AnalysisResult old = before.analysis();
        Requirement newFeature = new Requirement("req-new", RequirementCategory.FEATURE,
                "Online booking form.", RequirementStatus.CONFIRMED,
                new Evidence("booking form", SourceType.ORIGINAL_REQUEST, "original", true, "Found in the request."),
                ReviewState.ACCEPTED, "", null, List.of());
        List<Requirement> requirements = new java.util.ArrayList<>(old.requirements());
        requirements.add(newFeature);
        ClarificationQuestion renamed = new ClarificationQuestion(
                old.questions().get(0).id(), "When exactly do you need the site?", old.questions().get(0).reason(),
                old.questions().get(0).priority(), old.questions().get(0).priorityReason(),
                old.questions().get(0).answerType(), old.questions().get(0).options(),
                old.questions().get(0).allowOther(), old.questions().get(0).allowNotDecided(),
                old.questions().get(0).relatedRequirementIds(), true, old.questions().get(0).origin(), 0);
        List<ClarificationQuestion> questions = new java.util.ArrayList<>(old.questions());
        questions.set(0, renamed);
        AnalysisResult updated = new AnalysisResult(old.summary(), List.copyOf(requirements), old.ambiguities(),
                old.missingDecisions(), List.copyOf(questions), old.model(), old.generatedAt());
        store.put(before.withAnalysis(updated, Instant.now()));

        ScopeBrief merged = briefService.getBrief(sessionId);

        // Manual edits stay exactly as saved.
        assertThat(merged.projectTitle()).isEqualTo("My consulting brief");
        assertThat(merged.objective()).isEqualTo("My own objective sentence.");
        assertThat(merged.deliverables()).containsExactly("My own deliverable wording");
        // Sections without manual edits show the new accepted data.
        assertThat(merged.features()).contains("Online booking form.");
        assertThat(merged.clarificationHistory().get(0).question()).isEqualTo("When exactly do you need the site?");
        assertThat(merged.clarificationHistory().get(0).state()).isEqualTo("UNANSWERED");
        assertThat(merged.manualSections()).containsExactly(
                BriefService.F_TITLE, BriefService.F_OBJECTIVE, BriefService.F_DELIVERABLES);

        // Regenerate is the explicit way to replace manual edits.
        ScopeBrief fresh = briefService.regenerate(sessionId);
        assertThat(fresh.manualSections()).isEmpty();
        assertThat(fresh.projectTitle()).startsWith("Scope brief: Hi,");
        assertThat(fresh.features()).contains("Online booking form.");
    }

    @Test
    void savedBriefIsIdenticalToTheGeneratedBriefWhenNothingWasEdited() {
        ScopeBrief composed = briefService.getBrief(sessionId);
        BriefUpdateRequest unchanged = new BriefUpdateRequest(
                composed.projectTitle(), composed.objective(), composed.deliverables(), composed.features(),
                composed.constraints(), composed.datesAndMilestones(), composed.clientResponsibilities(),
                composed.developerResponsibilities(), composed.acceptanceCriteria(), composed.unresolvedDecisions(),
                composed.toBeConfirmed());

        ScopeBrief saved = briefService.update(sessionId, unchanged);

        assertThat(saved.manualSections()).isEmpty();
        assertThat(saved.projectTitle()).isEqualTo(composed.projectTitle());
        assertThat(saved.deliverables()).isEqualTo(composed.deliverables());
    }

    @Test
    void designReferenceIsResolvedOnlyByActualDesignGuidance() {
        String id = "00000000-0000-4000-8000-0000000000d1";

        ScopeBrief budgetOnly = briefForClientAnswer(id, "Budget: 50,000 rupees for the full site.");
        assertThat(budgetOnly.toBeConfirmed()).contains("Design reference: To be confirmed");

        ScopeBrief budgetMentioningDesign = briefForClientAnswer(id, "Design budget is 50,000 rupees.");
        assertThat(budgetMentioningDesign.toBeConfirmed()).contains("Design reference: To be confirmed");

        ScopeBrief techOnly = briefForClientAnswer(id, "The site must use WordPress.");
        assertThat(techOnly.toBeConfirmed()).contains("Design reference: To be confirmed");

        ScopeBrief reference = briefForClientAnswer(id, "Design reference: www.stripe.com");
        assertThat(reference.toBeConfirmed()).doesNotContain("Design reference: To be confirmed");

        ScopeBrief example = briefForClientAnswer(id, "Example site the client likes: a clean portfolio style.");
        assertThat(example.toBeConfirmed()).doesNotContain("Design reference: To be confirmed");
    }

    private ScopeBrief briefForClientAnswer(String id, String answerText) {
        Requirement constraint = new Requirement("req-1", RequirementCategory.CONSTRAINT, answerText,
                RequirementStatus.CONFIRMED,
                new Evidence(answerText, SourceType.CLIENT_RESPONSE, "response-1", true, "Quotation found."),
                ReviewState.EDITED_BY_FREELANCER, "", null, List.of());
        MissingDecision designMissing = new MissingDecision(
                "md-1", MissingTopic.DESIGN_REFERENCE, "No design reference or style direction is specified.", List.of());
        AnalysisResult analysis = new AnalysisResult("summary", List.of(constraint), List.of(),
                List.of(designMissing), List.of(), "test-model", Instant.now().toString());
        SessionState existing = store.get(id).orElse(null);
        SessionState seeded = existing == null
                ? new SessionState(id, Instant.now(), "Build a website.", analysis)
                : existing.withAnalysis(analysis, Instant.now());
        store.put(seeded);
        return briefService.getBrief(id);
    }

    @Test
    void updateRejectsBlankTitleAndEmptyListItems() {
        BriefUpdateRequest blankTitle = new BriefUpdateRequest("   ", "", List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        assertThatThrownBy(() -> briefService.update(sessionId, blankTitle))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.fields()).containsKey("projectTitle");
                });

        BriefUpdateRequest emptyItem = new BriefUpdateRequest("Title", "", List.of("Good item", "   "),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        assertThatThrownBy(() -> briefService.update(sessionId, emptyItem))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.getMessage()).contains("empty lines");
                    assertThat(api.fields()).containsKey("deliverables");
                });

        assertThatThrownBy(() -> briefService.update(sessionId, null))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void regenerateRebuildsFromAcceptedDataAndDropsEdits() {
        briefService.update(sessionId, new BriefUpdateRequest("Edited title", "Edited objective",
                List.of("My own deliverable"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of()));

        ScopeBrief fresh = briefService.regenerate(sessionId);

        assertThat(fresh.projectTitle()).startsWith("Scope brief: Hi,");
        assertThat(fresh.objective()).isEqualTo("To be confirmed");
        assertThat(fresh.deliverables()).containsExactly("The website must contain five pages.");
        assertThat(briefService.getBrief(sessionId)).isEqualTo(fresh);
    }

    @Test
    void exportMarkdownContainsSectionsChecklistAndDisclaimer() {
        String markdown = briefService.exportMarkdown(sessionId);

        assertThat(markdown).startsWith("# Scope brief: Hi, we need a modern five-page website");
        assertThat(markdown).contains("_This is a project scope clarification record, not a legal contract._");
        assertThat(markdown).contains("## Objective\n\nTo be confirmed");
        assertThat(markdown).contains("## Confirmed deliverables\n\n- The website must contain five pages.");
        assertThat(markdown).contains("## Confirmed-only checklist\n\n- [ ] The website must contain five pages.");
        assertThat(markdown).contains("## Unresolved decisions");
        assertThat(markdown).contains("## To be confirmed\n\n- Pages: To be confirmed\n- Deadline: To be confirmed");
        assertThat(markdown).contains("## Clarification history");
        assertThat(markdown).contains("Exported: ");
        assertThat(briefService.getBrief(sessionId).exportedAt()).isNotNull();
    }

    @Test
    void markdownEscapesPipesInHistoryTable() {
        ScopeBrief brief = new ScopeBrief("T", "", List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new com.scopesignal.model.HistoryEntry("1", "src", "A | B?", "", "UNANSWERED", "n")),
                BriefService.DISCLAIMER, null);

        String markdown = BriefMarkdown.render(brief);

        assertThat(markdown).contains("| A \\| B? |");
        assertThat(markdown).contains("No answer yet");
    }

    @Test
    void unknownSessionIsNotFound() {
        assertNotFound(() -> briefService.getBrief("missing"));
        assertNotFound(() -> briefService.regenerate("missing"));
        assertNotFound(() -> briefService.exportMarkdown("missing"));
        assertNotFound(() -> briefService.update("missing", new BriefUpdateRequest("T", "", null, null, null, null, null, null, null, null, null)));
    }

    private static void assertNotFound(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @SuppressWarnings("unused")
    private static List<String> listOf(String... values) {
        return Arrays.asList(values);
    }
}
