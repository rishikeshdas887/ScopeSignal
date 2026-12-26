package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.OptimisticLockException;
import com.scopesignal.persistence.SessionSnapshot;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.BriefUpdateRequest;
import com.scopesignal.web.dto.ScopeVersionComparison;
import com.scopesignal.web.dto.RequirementUpdateRequest;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class ScopeVersionTest {

    private SessionStore store;
    private AnalysisService analysisService;
    private QuestionService questionService;
    private RequirementService requirementService;
    private ResponseService responseService;
    private BriefService briefService;
    private InsightsService insightsService;
    private String sessionId;

    private void setUp() {
        store = new SessionStore();
        analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        questionService = new QuestionService(store);
        requirementService = new RequirementService(store);
        responseService = new ResponseService(store, new ResponseReconciler());
        briefService = new BriefService(store);
        insightsService = new InsightsService(store, null, 5);
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
    }

    private SessionState session() {
        return store.get(sessionId).orElseThrow();
    }

    @Test
    void analysisCreatesVersion1WithRequirementMetadataAndItSurvivesSnapshotRoundTrip() {
        setUp();
        SessionState state = session();
        assertThat(state.scopeVersions()).hasSize(1);
        ScopeVersion v1 = state.scopeVersions().get(0);
        assertThat(v1.number()).isEqualTo(1);
        assertThat(v1.label()).isEqualTo("Original scope");
        assertThat(v1.origin()).isEqualTo(ScopeVersionService.ORIGIN_ORIGINAL);
        assertThat(v1.items()).isNotEmpty();
        assertThat(v1.items()).allSatisfy(item -> {
            assertThat(item.id()).isNotBlank();
            assertThat(item.text()).isNotBlank();
            assertThat(item.status()).isNotBlank();
            assertThat(item.category()).isNotBlank();
            assertThat(item.reviewState()).isNotBlank();
        });

        JsonMapper mapper = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        String json = mapper.writeValueAsString(SessionSnapshot.of(state));
        SessionState restored = mapper.readValue(json, SessionSnapshot.class).toSessionState();
        assertThat(restored.scopeVersions()).hasSize(1);
        assertThat(restored.scopeVersions().get(0).number()).isEqualTo(1);
        assertThat(restored.scopeVersions().get(0).items()).hasSameSizeAs(v1.items());
    }

    @Test
    void requirementEditCreatesNumberedVersionWithExplainedChangeAndNoDuplicateOnSameSave() {
        setUp();
        Requirement target = session().analysis().requirements().stream()
                .filter(r -> r.category() == RequirementCategory.DELIVERABLE)
                .findFirst().orElse(session().analysis().requirements().get(0));
        String editedText = target.text() + " (edited)";

        requirementService.update(sessionId, target.id(), new RequirementUpdateRequest(
                editedText, target.status(), target.category()));
        SessionState afterEdit = session();
        assertThat(afterEdit.scopeVersions()).hasSize(2);
        ScopeVersion v2 = afterEdit.scopeVersions().get(1);
        assertThat(v2.number()).isEqualTo(2);
        assertThat(v2.id()).isEqualTo("v2");
        assertThat(v2.origin()).isEqualTo(ScopeVersionService.ORIGIN_FREELANCER);
        assertThat(v2.reason()).contains("Requirement edited");
        assertThat(v2.changes()).anySatisfy(c -> {
            assertThat(c.type()).isIn(ScopeChange.DELIVERABLE_UPDATED, ScopeChange.MODIFIED);
            assertThat(c.requirementId()).isEqualTo(target.id());
            assertThat(c.before()).isEqualTo(target.text());
            assertThat(c.after()).isEqualTo(editedText);
            assertThat(c.explanation()).contains("Requirement edited");
            assertThat(c.origin()).isEqualTo(ScopeVersionService.ORIGIN_FREELANCER);
        });
        assertThat(v2.items()).anySatisfy(i -> {
            assertThat(i.id()).isEqualTo(target.id());
            assertThat(i.text()).isEqualTo(editedText);
            assertThat(i.status()).isNotBlank();
        });

        // Saving the exact same value again must not create a new version.
        Requirement current = session().analysis().requirements().stream()
                .filter(r -> r.id().equals(target.id())).findFirst().orElseThrow();
        requirementService.update(sessionId, target.id(), new RequirementUpdateRequest(
                current.text(), current.status(), current.category()));
        assertThat(session().scopeVersions()).hasSize(2);
    }

    @Test
    void applyingAClientAnswerCreatesClientOriginVersionAndCompareExplainsChanges() {
        setUp();
        questionService.approveAll(sessionId);
        responseService.addResponse(sessionId, "1. The launch date is 15 March 2027.");
        int beforeApply = session().scopeVersions().size();
        int requirementsBefore = session().analysis().requirements().size();

        responseService.updateAnswer(sessionId, "resp-1", "a-1-1", new AnswerUpdateRequest(
                ResponseAnswerState.FULLY_ANSWERED, "The launch date is 15 March 2027.",
                "The launch date is 15 March 2027.", true));

        SessionState after = session();
        assertThat(after.scopeVersions()).hasSize(beforeApply + 1);
        ScopeVersion latest = after.scopeVersions().get(after.scopeVersions().size() - 1);
        assertThat(latest.number()).isEqualTo(beforeApply + 1);
        assertThat(latest.origin()).isEqualTo(ScopeVersionService.ORIGIN_CLIENT);
        assertThat(latest.sourceId()).isEqualTo("q-1");
        assertThat(after.analysis().requirements()).hasSize(requirementsBefore + 1);
        assertThat(latest.changes()).anySatisfy(c -> {
            assertThat(c.origin()).isEqualTo(ScopeVersionService.ORIGIN_CLIENT);
            assertThat(c.sourceId()).isEqualTo("q-1");
            assertThat(c.type()).isEqualTo(ScopeChange.ADDED);
            assertThat(c.after()).isNotBlank();
            assertThat(c.explanation()).contains("Client answer");
            assertThat(c.affectedDeliverable()).isNotBlank();
        });

        // The same reviewed answer saved again creates no new version.
        responseService.updateAnswer(sessionId, "resp-1", "a-1-1", new AnswerUpdateRequest(
                ResponseAnswerState.FULLY_ANSWERED, "The launch date is 15 March 2027.",
                "The launch date is 15 March 2027.", true));
        assertThat(session().scopeVersions()).hasSize(beforeApply + 1);

        ScopeVersionComparison comparison = insightsService.compare(sessionId, "v1", latest.id());
        assertThat(comparison.from().id()).isEqualTo("v1");
        assertThat(comparison.to().id()).isEqualTo(latest.id());
        assertThat(comparison.added()).isGreaterThanOrEqualTo(1);
        assertThat(comparison.changes()).anySatisfy(c -> {
            assertThat(c.type()).isEqualTo(ScopeChange.ADDED);
            assertThat(c.origin()).isEqualTo(ScopeVersionService.ORIGIN_CLIENT);
            assertThat(c.sourceId()).isEqualTo("q-1");
            assertThat(c.explanation()).contains("Client answer");
            assertThat(c.affectedDeliverable()).isNotBlank();
        });

        ScopeVersionComparison defaults = insightsService.compare(sessionId, null, null);
        assertThat(defaults.from().number()).isEqualTo(1);
        assertThat(defaults.to().id()).isEqualTo(latest.id());

        assertThatThrownBy(() -> insightsService.compare(sessionId, "v1", "v999"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.code()).isEqualTo("NOT_FOUND");
                });
    }

    @Test
    void manualBriefEditCreatesVersionWithEditedSection() {
        setUp();
        ScopeBrief brief = briefService.getBrief(sessionId);
        List<String> deliverables = new ArrayList<>(brief.deliverables());
        deliverables.add("A manual extra deliverable.");
        BriefUpdateRequest request = new BriefUpdateRequest(
                brief.projectTitle(), brief.objective(), deliverables, brief.features(), brief.constraints(),
                brief.datesAndMilestones(), brief.clientResponsibilities(), brief.developerResponsibilities(),
                brief.acceptanceCriteria(), brief.unresolvedDecisions(), brief.toBeConfirmed());

        briefService.update(sessionId, request);

        SessionState after = session();
        assertThat(after.scopeVersions()).hasSize(2);
        ScopeVersion latest = after.scopeVersions().get(1);
        assertThat(latest.origin()).isEqualTo(ScopeVersionService.ORIGIN_BRIEF);
        assertThat(latest.changes()).anySatisfy(c -> {
            assertThat(c.type()).isEqualTo(ScopeChange.BRIEF_EDITED);
            assertThat(c.after()).isEqualTo("deliverables");
            assertThat(c.explanation()).contains("deliverables");
        });
        assertThat(after.briefEdits()).isNotNull();
    }

    @Test
    void concurrentWritersCannotRewriteHistory() {
        setUp();
        SessionState base = session();
        String reqId = base.analysis().requirements().get(0).id();
        ScopeVersionService versions = new ScopeVersionService();

        SessionState editA = withFirstRequirementText(base, "Edited by writer A.");
        editA = versions.record(editA, ScopeVersionService.ORIGIN_FREELANCER,
                "Requirement edited by the freelancer.", reqId, Instant.now());
        SessionState editB = withFirstRequirementText(base, "Edited by writer B.");
        editB = versions.record(editB, ScopeVersionService.ORIGIN_FREELANCER,
                "Requirement edited by the freelancer.", reqId, Instant.now());
        assertThat(editA.scopeVersions()).hasSize(2);
        assertThat(editB.scopeVersions()).hasSize(2);

        store.put(editA);
        SessionState staleEdit = editB;

        assertThatThrownBy(() -> store.put(staleEdit)).isInstanceOf(OptimisticLockException.class);
        SessionState stored = session();
        assertThat(stored.scopeVersions()).hasSize(2);
        assertThat(stored.scopeVersions().get(1).changes())
                .anySatisfy(c -> assertThat(c.after()).isEqualTo("Edited by writer A."));
        assertThat(stored.analysis().requirements().get(0).text()).isEqualTo("Edited by writer A.");
    }

    private static SessionState withFirstRequirementText(SessionState base, String newText) {
        List<Requirement> requirements = new ArrayList<>(base.analysis().requirements());
        Requirement first = requirements.get(0);
        requirements.set(0, new Requirement(first.id(), first.category(), newText, first.status(),
                first.evidence(), ReviewState.EDITED_BY_FREELANCER, first.reviewNote(), null, List.of()));
        AnalysisResult analysis = new AnalysisResult(base.analysis().summary(), List.copyOf(requirements),
                base.analysis().ambiguities(), base.analysis().missingDecisions(), base.analysis().questions(),
                base.analysis().model(), base.analysis().generatedAt());
        return base.withAnalysis(analysis, Instant.now());
    }
}
