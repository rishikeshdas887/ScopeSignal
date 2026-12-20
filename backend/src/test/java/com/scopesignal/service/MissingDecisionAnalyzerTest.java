package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.scopesignal.ai.AiExtraction.ExtractedMissingDecision;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SourceType;

class MissingDecisionAnalyzerTest {

    private final MissingDecisionAnalyzer analyzer = new MissingDecisionAnalyzer();

    private static Requirement req(String id, RequirementCategory category, String text,
                                   RequirementStatus status, ReviewState reviewState) {
        return new Requirement(id, category, text, status,
                new Evidence("", SourceType.AI_SUGGESTION, "src", false, ""),
                reviewState, "", null, List.of());
    }

    @Test
    void addsMissingDecisionsForUncoveredTopics() {
        List<MissingDecision> result = analyzer.merge(
                "Build a modern five-page website.", List.of(), List.of());

        assertThat(result).extracting(MissingDecision::topic)
                .contains(MissingTopic.DEADLINE, MissingTopic.FEATURES, MissingTopic.PAGES);
        assertThat(result).allMatch(m -> !m.description().isBlank());
    }

    @Test
    void coveredTopicsAreNotAdded() {
        List<Requirement> requirements = List.of(
                req("req-1", RequirementCategory.PAGE_COMPONENT, "The site has a contact page.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-2", RequirementCategory.FEATURE, "A contact form is required.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-3", RequirementCategory.DATE_MILESTONE, "Delivery is due on 1 March.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-4", RequirementCategory.RESPONSIBILITY, "The client will provide the content.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-5", RequirementCategory.RESPONSIBILITY, "The developer will set up hosting.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-6", RequirementCategory.ACCEPTANCE_CRITERIA, "All links must work.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED));
        List<ExtractedMissingDecision> ai = List.of(
                new ExtractedMissingDecision(MissingTopic.DESIGN_REFERENCE, "No design reference is given."));

        List<MissingDecision> result = analyzer.merge("Build a site. Style guide attached.", requirements, ai);

        assertThat(result).extracting(MissingDecision::topic)
                .containsExactly(MissingTopic.DESIGN_REFERENCE);
        assertThat(result.get(0).description()).isEqualTo("No design reference is given.");
    }

    @Test
    void reviewFlaggedOrMissingRequirementsDoNotCountAsCoverage() {
        List<Requirement> requirements = List.of(
                req("req-1", RequirementCategory.PAGE_COMPONENT, "Five pages are needed.",
                        RequirementStatus.CONFIRMED, ReviewState.NEEDS_REVIEW),
                req("req-2", RequirementCategory.DATE_MILESTONE, "The deadline is not specified.",
                        RequirementStatus.MISSING, ReviewState.ACCEPTED));

        List<MissingDecision> result = analyzer.merge("Build a website.", requirements, List.of());

        assertThat(result).extracting(MissingDecision::topic)
                .contains(MissingTopic.PAGES, MissingTopic.DEADLINE);
    }

    @Test
    void aiDecisionIsDroppedWhenAnAcceptedRequirementAlreadyCoversTheTopic() {
        List<Requirement> requirements = List.of(
                req("req-1", RequirementCategory.DATE_MILESTONE, "Delivery is due on 1 March.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED));
        List<ExtractedMissingDecision> ai = List.of(
                new ExtractedMissingDecision(MissingTopic.DEADLINE, "The deadline is not stated."),
                new ExtractedMissingDecision(MissingTopic.FEATURES, "The features are not stated."));

        List<MissingDecision> result = analyzer.merge("Delivery is due on 1 March.", requirements, ai);

        assertThat(result).extracting(MissingDecision::topic)
                .doesNotContain(MissingTopic.DEADLINE)
                .contains(MissingTopic.FEATURES);
    }

    @Test
    void unrelatedConstraintsDoNotCoverDesignReference() {
        List<Requirement> requirements = List.of(
                req("req-1", RequirementCategory.CONSTRAINT, "Budget is 50,000 rupees.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-2", RequirementCategory.CONSTRAINT, "Design budget is 50,000 rupees.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED),
                req("req-3", RequirementCategory.CONSTRAINT, "The site must use WordPress.",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED));

        List<MissingDecision> result = analyzer.merge("Build a website.", requirements, List.of());

        assertThat(result).extracting(MissingDecision::topic).contains(MissingTopic.DESIGN_REFERENCE);
    }

    @Test
    void actualDesignGuidanceCoversDesignReference() {
        List<Requirement> requirements = List.of(
                req("req-1", RequirementCategory.CONSTRAINT, "Design reference: www.stripe.com",
                        RequirementStatus.CONFIRMED, ReviewState.ACCEPTED));

        List<MissingDecision> result = analyzer.merge("Build a website.", requirements, List.of());

        assertThat(result).extracting(MissingDecision::topic).doesNotContain(MissingTopic.DESIGN_REFERENCE);
    }

    @Test
    void aiDecisionIsKeptOnceEvenIfRuleWouldAlsoAddIt() {
        List<ExtractedMissingDecision> ai = List.of(
                new ExtractedMissingDecision(MissingTopic.DEADLINE, "Please state the launch date."));

        List<MissingDecision> result = analyzer.merge("Build a website.", List.of(), ai);

        long deadlineCount = result.stream().filter(m -> m.topic() == MissingTopic.DEADLINE).count();
        assertThat(deadlineCount).isEqualTo(1);
        assertThat(result.stream().filter(m -> m.topic() == MissingTopic.DEADLINE).findFirst().orElseThrow()
                .description()).isEqualTo("Please state the launch date.");
    }
}
