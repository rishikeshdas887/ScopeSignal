package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeSignOff;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.ScopeVersionItem;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;
import com.scopesignal.web.dto.ScopeSignOffRequest;
import com.scopesignal.web.dto.ScopeVersionComparison;

class ScopeEvolutionRound3Test {

    private SessionStore store;
    private SessionRepository repo;
    private AnalysisService analysisService;
    private QuestionService questionService;
    private ResponseService responseService;
    private BriefService briefService;
    private InvitationService invitationService;
    private ClientPortalService portalService;
    private FeedbackService feedbackService;
    private InsightsService insightsService;
    private ScopeSignOffService signOffService;
    private String sessionId;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        repo = store.repository();
        analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        questionService = new QuestionService(store);
        responseService = new ResponseService(store, new ResponseReconciler());
        briefService = new BriefService(store);
        invitationService = new InvitationService(store, repo);
        portalService = new ClientPortalService(store, repo, responseService, briefService);
        feedbackService = new FeedbackService(portalService, repo, "moderation-key");
        insightsService = new InsightsService(store, feedbackService, 5);
        signOffService = new ScopeSignOffService(store, repo, insightsService);
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        questionService.approveAll(sessionId);
    }

    private String questionIdByText(String part) {
        return store.get(sessionId).orElseThrow().analysis().questions().stream()
                .filter(q -> q.text().toLowerCase().contains(part.toLowerCase()))
                .findFirst().orElseThrow().id();
    }

    private ClientResponse addPagesResponseAndApprove(String answerText) {
        String pagesQ = questionIdByText("names of the pages");
        ClientResponse response = responseService.addResponse(sessionId, answerText,
                List.of(new ResponseAnswerInput(pagesQ, answerText))).get(0);
        ResponseAnswer pages = response.answers().stream()
                .filter(a -> a.questionId().equals(pagesQ)).findFirst().orElseThrow();
        assertThat(pages.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        List<ClientResponse> reviewed = responseService.updateAnswer(sessionId, response.id(), pages.id(),
                new AnswerUpdateRequest(pages.state(), pages.answerText(), answerText,
                        true, "APPROVE", null));
        ResponseAnswer approved = reviewed.get(0).answers().stream()
                .filter(a -> a.questionId().equals(pagesQ)).findFirst().orElseThrow();
        assertThat(approved.appliedRequirementId()).isNotBlank();
        return reviewed.get(0);
    }

    @Test
    void snapshotsAreHashedImmutableAndDetectTampering() {
        List<ScopeVersion> initial = insightsService.versions(sessionId);
        assertThat(initial).hasSize(1);
        ScopeVersion v1 = initial.get(0);
        assertThat(v1.number()).isEqualTo(1);
        assertThat(v1.snapshotHash()).hasSize(64);
        assertThat(v1.hashValid()).isTrue();
        assertThat(ScopeSnapshots.hash(v1.number(), v1.timestamp(), v1.items(), v1.unresolvedDecisions()))
                .isEqualTo(v1.snapshotHash());
        assertThatThrownBy(() -> v1.items().add(new ScopeVersionItem("x", "Injected")))
                .isInstanceOf(UnsupportedOperationException.class);

        addPagesResponseAndApprove("Home, About, Services, Portfolio and Contact.");

        List<ScopeVersion> after = insightsService.versions(sessionId);
        assertThat(after).hasSize(2);
        ScopeVersion v1Again = after.get(0);
        ScopeVersion v2 = after.get(1);
        assertThat(v1Again.snapshotHash()).isEqualTo(v1.snapshotHash());
        assertThat(v1Again.items()).isEqualTo(v1.items());
        assertThat(v1Again.hashValid()).isTrue();
        assertThat(v2.number()).isEqualTo(2);
        assertThat(v2.origin()).isEqualTo(ScopeVersionService.ORIGIN_CLIENT);
        assertThat(v2.snapshotHash()).hasSize(64).isNotEqualTo(v1.snapshotHash());
        assertThat(v2.hashValid()).isTrue();
        assertThat(v2.changes()).anyMatch(c -> c.type().equals(ScopeChange.ADDED)
                && c.requirementId() != null && c.origin().equals(ScopeVersionService.ORIGIN_CLIENT));

        ScopeVersion tamperedItems = new ScopeVersion(v2.id(), v2.label(), v2.timestamp(),
                List.of(new ScopeVersionItem("req-1", "Changed after the fact")), v2.number(), v2.origin(),
                v2.reason(), v2.sourceId(), v2.changes(), v2.unresolvedDecisions(), v2.snapshotHash());
        assertThat(tamperedItems.hashValid()).isFalse();
        ScopeVersion tamperedTime = new ScopeVersion(v2.id(), v2.label(), "2030-01-01T00:00:00Z",
                v2.items(), v2.number(), v2.origin(), v2.reason(), v2.sourceId(), v2.changes(),
                v2.unresolvedDecisions(), v2.snapshotHash());
        assertThat(tamperedTime.hashValid()).isFalse();
        assertThat(v2.snapshotHash()).isEqualTo(ScopeSnapshots.hash(v2.number(), v2.timestamp(), v2.items(),
                v2.unresolvedDecisions()));
    }

    @Test
    void comparisonShowsStructuredDiffDeliverableImpactAndUnknownBudgetHonestly() {
        addPagesResponseAndApprove("Home, About, Services, Portfolio and Contact.");
        List<ScopeVersion> versions = insightsService.versions(sessionId);
        assertThat(versions).hasSize(2);
        ScopeVersion v1 = versions.get(0);
        ScopeVersion v2 = versions.get(1);

        ScopeVersionComparison comparison = insightsService.compare(sessionId, v1.id(), v2.id());
        assertThat(comparison.from().id()).isEqualTo(v1.id());
        assertThat(comparison.to().id()).isEqualTo(v2.id());
        assertThat(comparison.added()).isEqualTo(1);
        assertThat(comparison.removed()).isZero();
        assertThat(comparison.modified()).isZero();
        assertThat(comparison.fromHashValid()).isTrue();
        assertThat(comparison.toHashValid()).isTrue();
        ScopeChange added = comparison.changes().get(0);
        assertThat(added.type()).isEqualTo(ScopeChange.ADDED);
        assertThat(added.requirementId()).isNotBlank();
        assertThat(added.after()).contains("Home, About, Services, Portfolio and Contact.");
        assertThat(added.explanation()).contains("added requirement");
        assertThat(added.sourceId()).isNotBlank();
        assertThat(added.affectedDeliverable()).isNotBlank();

        assertThat(comparison.impact()).isNotNull();
        assertThat(comparison.impact().affectedDeliverables())
                .anyMatch(d -> d.contains("Home, About, Services, Portfolio and Contact."));
        // Page requirements also feed the confirmed brief checklist.
        assertThat(comparison.impact().checklistChanges()).isNotEmpty();
        assertThat(comparison.impact().budgetCalculable()).isFalse();
        assertThat(comparison.impact().budgetNote()).contains("cannot be calculated");
        assertThat(comparison.impact().dependencyNote()).contains("cannot be calculated");
        assertThat(comparison.impact().priorityNote()).contains("not supported");
        assertThat(comparison.impact().checklistNote()).contains("checklist");
        assertThat(comparison.impact().disclaimer()).contains("not a legal contract");
        assertThat(comparison.impact().affectedDeliverables()).isNotEmpty();
        // Reversing the comparison reports a removal.
        ScopeVersionComparison reverse = insightsService.compare(sessionId, v2.id(), v1.id());
        assertThat(reverse.removed()).isEqualTo(1);
        assertThat(reverse.added()).isZero();
        assertThat(reverse.changes()).anyMatch(c -> c.type().equals(ScopeChange.REMOVED));
    }

    @Test
    void signOffsAreValidatedAppendOnlyIdempotentAndExportable() {
        ClientResponse response = addPagesResponseAndApprove("Home, About, Services, Portfolio and Contact.");
        List<ScopeVersion> versions = insightsService.versions(sessionId);
        ScopeVersion v2 = versions.get(1);
        ResponseAnswer approved = response.answers().stream()
                .filter(a -> a.appliedRequirementId() != null).findFirst().orElseThrow();
        String appliedId = approved.appliedRequirementId();

        String requestId = UUID.randomUUID().toString();
        ScopeSignOffRequest request = new ScopeSignOffRequest(
                requestId, versions.get(0).id(),
                "Add the confirmed page list to the scope.",
                "Rishikesh Das", "APPROVED",
                "The client confirmed the pages in the portal response.",
                "Client portal submission " + response.id(), response.id(),
                List.of(appliedId), List.of("Home page", "Contact page"));
        ScopeSignOff saved = signOffService.create(sessionId, v2.id(), request);
        assertThat(saved.id()).isEqualTo(requestId);
        assertThat(saved.sessionId()).isEqualTo(sessionId);
        assertThat(saved.versionId()).isEqualTo(v2.id());
        assertThat(saved.previousVersionId()).isEqualTo(versions.get(0).id());
        assertThat(saved.decision()).isEqualTo(ScopeSignOff.APPROVED);
        assertThat(saved.affectedRequirements()).containsExactly(appliedId);
        assertThat(saved.affectedDeliverables()).containsExactly("Home page", "Contact page");
        assertThat(saved.createdAt()).isNotNull();

        // Same request id returns the stored record without creating a duplicate.
        ScopeSignOff repeated = signOffService.create(sessionId, v2.id(), request);
        assertThat(repeated.id()).isEqualTo(saved.id());
        assertThat(signOffService.list(sessionId, v2.id())).hasSize(1);

        // A different request id appends another record and preserves history.
        ScopeSignOff second = signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "Add the confirmed page list to the scope.",
                "Second Reviewer", "CHANGES_REQUESTED", "Please add the portfolio page details.",
                "Review comment", null, List.of(appliedId), List.of()));
        assertThat(second.id()).isNotEqualTo(saved.id());
        assertThat(signOffService.list(sessionId, v2.id())).hasSize(2);
        assertThat(signOffService.list(sessionId, v2.id()).get(0).id()).isEqualTo(saved.id());

        // Validation and scoping.
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "tiny", "Reviewer", "APPROVED", "A valid reason",
                null, null, List.of(), List.of())), "proposedChange");
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "A valid proposed change", "R", "APPROVED",
                "A valid reason", null, null, List.of(), List.of())), "reviewer");
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "A valid proposed change", "Reviewer", "MAYBE",
                "A valid reason", null, null, List.of(), List.of())), "decision");
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "A valid proposed change", "Reviewer", "APPROVED",
                "", null, null, List.of(), List.of())), "reason");
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                "not-a-uuid", null, "A valid proposed change", "Reviewer", "APPROVED",
                "A valid reason", null, null, List.of(), List.of())), "requestId");
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "A valid proposed change", "Reviewer", "APPROVED",
                "A valid reason", null, "resp-does-not-exist", List.of(), List.of())), "clientResponseId");
        assertValidation(() -> signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), null, "A valid proposed change", "Reviewer", "APPROVED",
                "A valid reason", null, null, List.of("req-unknown"), List.of())), "affectedRequirements");
        assertApi(() -> signOffService.create(sessionId, "v-does-not-exist", request),
                HttpStatus.NOT_FOUND, "NOT_FOUND");
        String otherSession = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        assertApi(() -> signOffService.list(otherSession, v2.id()), HttpStatus.NOT_FOUND, "NOT_FOUND");

        // The impact report uses the same comparison and notes the latest sign-off.
        String report = signOffService.impactReport(sessionId, versions.get(0).id(), v2.id());
        assertThat(report).contains("# ScopeSignal impact report");
        assertThat(report).contains("Previous version: v1 (v1)");
        assertThat(report).contains("Current version: v2 (v2)");
        assertThat(report).contains("## Added items");
        assertThat(report).contains("## Removed items");
        assertThat(report).contains("## Modified items");
        assertThat(report).contains("## Affected deliverables");
        assertThat(report).contains("Home, About, Services, Portfolio and Contact.");
        assertThat(report).contains("## Unresolved and open decisions");
        assertThat(report).contains("## Approval and sign-off history");
        assertThat(report).contains("Latest decision: **CHANGES_REQUESTED** by Second Reviewer");
        assertThat(report).contains("Add the confirmed page list to the scope.");
        assertThat(report).contains("not a legal acceptance or a signed contract");
        assertThat(report).contains("Snapshot hash check: previous valid, current valid");
        assertThat(report).contains(v2.snapshotHash());
        assertThat(signOffService.impactReport(sessionId, versions.get(0).id(), v2.id()))
                .contains("Home, About, Services, Portfolio and Contact.");

        // A tampered stored history is detectable by everyone who loads it.
        SessionState session = store.get(sessionId).orElseThrow();
        ScopeVersion original = session.scopeVersions().get(1);
        ScopeVersion tampered = new ScopeVersion(original.id(), original.label(), original.timestamp(),
                original.items(), original.number(), original.origin(), original.reason(), original.sourceId(),
                original.changes(), original.unresolvedDecisions(), "0".repeat(64));
        List<ScopeVersion> versionsWithTamper = new java.util.ArrayList<>(session.scopeVersions());
        versionsWithTamper.set(1, tampered);
        store.put(session.withScopeVersions(versionsWithTamper, java.time.Instant.now()));
        ScopeVersionComparison bad = insightsService.compare(sessionId, versions.get(0).id(), v2.id());
        assertThat(bad.toHashValid()).isFalse();
        assertThat(bad.fromHashValid()).isTrue();
        assertThat(signOffService.impactReport(sessionId, versions.get(0).id(), v2.id()))
                .contains("Snapshot hash check: previous valid, current INVALID");
    }

    @Test
    void signOffsAndVersionsSurviveServiceRecreationFromRepository() {
        addPagesResponseAndApprove("Home, About, Services, Portfolio and Contact.");
        List<ScopeVersion> versions = insightsService.versions(sessionId);
        ScopeVersion v2 = versions.get(1);
        ScopeSignOff saved = signOffService.create(sessionId, v2.id(), new ScopeSignOffRequest(
                UUID.randomUUID().toString(), versions.get(0).id(), "Add the confirmed page list.",
                "Rishikesh Das", "APPROVED", "Client confirmed the list.", "Response " + sessionId,
                null, List.of(), List.of("Home page")));

        // A new service instance reading the same persistent repository sees the same records.
        InsightsService newInsights = new InsightsService(store, feedbackService, 5);
        ScopeSignOffService newSignOffs = new ScopeSignOffService(store, repo, newInsights);
        assertThat(newSignOffs.list(sessionId, v2.id())).extracting(ScopeSignOff::id).containsExactly(saved.id());
        assertThat(newInsights.versions(sessionId)).hasSameSizeAs(versions);
        ScopeVersionComparison comparison = newInsights.compare(sessionId, versions.get(0).id(), v2.id());
        assertThat(comparison.added()).isEqualTo(1);
        assertThat(comparison.toHashValid()).isTrue();
        assertThat(comparison.impact().affectedDeliverables()).isNotEmpty();
    }

    private static void assertApi(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                  HttpStatus status, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
        });
    }

    private static void assertValidation(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                         String field) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.code()).isEqualTo("VALIDATION_FAILED");
            assertThat(e.fields()).containsKey(field);
        });
    }
}
