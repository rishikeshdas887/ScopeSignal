package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.scopesignal.ai.AiExtraction.ExtractedQuestion;
import com.scopesignal.model.Ambiguity;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Priority;

class QuestionBuilderTest {

    private final QuestionBuilder builder = new QuestionBuilder();

    @Test
    void fillsRuleQuestionsForAmbiguitiesAndMissingDecisions() {
        List<Ambiguity> ambiguities = List.of(
                new Ambiguity("amb-1", "modern", "modern", "Design direction is a matter of taste.", List.of("req-2"), "AI"));
        List<MissingDecision> missing = List.of(
                new MissingDecision("md-1", MissingTopic.FEATURES, "The required features are not specified.", List.of()));

        List<ClarificationQuestion> result = builder.build(List.of(), ambiguities, missing, 3);

        assertThat(result).anyMatch(q -> q.text().contains("modern") && q.origin().equals("RULE")
                && q.relatedRequirementIds().contains("req-2"));
        assertThat(result).anyMatch(q -> q.text().contains("features") && q.origin().equals("RULE"));
        assertThat(result).allMatch(q -> !q.priorityReason().isBlank());
        // HIGH first: the features question comes before the modern question.
        int featureIdx = indexOf(result, "features");
        int modernIdx = indexOf(result, "modern");
        assertThat(featureIdx).isLessThan(modernIdx);
        assertThat(result.get(featureIdx).priority()).isEqualTo(Priority.HIGH);
        assertThat(result.get(modernIdx).priority()).isEqualTo(Priority.MEDIUM);
    }

    @Test
    void doesNotDuplicateQuestionsTheAiAlreadyAsked() {
        List<ExtractedQuestion> ai = List.of(
                new ExtractedQuestion("What does 'modern' mean to you?", "Design is subjective.",
                        Priority.LOW, "Model reason.", AnswerType.FREE_TEXT, List.of(), false, true, 0),
                new ExtractedQuestion("Which features are required?", "Scope is open.",
                        Priority.LOW, "Model reason.", AnswerType.FREE_TEXT, List.of(), false, true, -1));
        List<Ambiguity> ambiguities = List.of(
                new Ambiguity("amb-1", "modern", "modern", "Design direction is a matter of taste.", List.of(), "AI"));
        List<MissingDecision> missing = List.of(
                new MissingDecision("md-1", MissingTopic.FEATURES, "Features are missing.", List.of()));

        List<ClarificationQuestion> result = builder.build(ai, ambiguities, missing, 1);

        assertThat(result).hasSize(2);
        assertThat(result).allMatch(q -> q.origin().equals("AI"));
        // Priority is normalised by fixed rules even when the model chose LOW.
        assertThat(result.get(0).priority()).isEqualTo(Priority.HIGH);
        assertThat(result.get(1).priority()).isEqualTo(Priority.MEDIUM);
        // The HIGH features question comes first; the modern question keeps its related requirement.
        assertThat(result.get(0).text()).contains("features");
        assertThat(result.get(0).relatedRequirementIds()).isEmpty();
        assertThat(result.get(1).relatedRequirementIds()).containsExactly("req-1");
        assertThat(result.get(1).order()).isEqualTo(1);
        assertThat(result.get(1).id()).isEqualTo("q-2");
    }

    @Test
    void outOfRangeRelatedIndexBecomesEmptyList() {
        List<ExtractedQuestion> ai = List.of(
                new ExtractedQuestion("What is the budget?", "Price matters.",
                        Priority.MEDIUM, "r", AnswerType.FREE_TEXT, List.of(), false, true, 99));

        List<ClarificationQuestion> result = builder.build(ai, List.of(), List.of(), 2);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).relatedRequirementIds()).isEmpty();
    }

    @Test
    void timeTermUsesDateQuestion() {
        List<Ambiguity> ambiguities = List.of(
                new Ambiguity("amb-1", "quickly", "quickly", "Quickly is not a date.", List.of(), "LEXICON"));

        List<ClarificationQuestion> result = builder.build(List.of(), ambiguities, List.of(), 0);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).answerType()).isEqualTo(AnswerType.DATE);
        assertThat(result.get(0).priority()).isEqualTo(Priority.HIGH);
        assertThat(result.get(0).text()).contains("delivery date");
    }

    @Test
    void limitsTheNumberOfQuestions() {
        List<MissingDecision> many = new java.util.ArrayList<>();
        for (MissingTopic t : MissingTopic.values()) {
            many.add(new MissingDecision("md-" + t.ordinal(), t, "Missing " + t, List.of()));
        }
        List<Ambiguity> ambiguities = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            ambiguities.add(new Ambiguity("amb-" + i, "term" + i, "term" + i, "why", List.of(), "AI"));
        }

        List<ClarificationQuestion> result = builder.build(List.of(), ambiguities, many, 0);

        assertThat(result).hasSize(QuestionBuilder.MAX_QUESTIONS);
    }

    @Test
    void priorityRulesDoNotTreatWordsLikeValidateAsADate() {
        assertThat(QuestionBuilder.classify("How should we validate the layout?")).isEqualTo(Priority.LOW);
        assertThat(QuestionBuilder.classify("What date should the site launch?")).isEqualTo(Priority.HIGH);
        assertThat(QuestionBuilder.classify("What is the target delivery date?")).isEqualTo(Priority.HIGH);
    }

    private static int indexOf(List<ClarificationQuestion> list, String part) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).text().toLowerCase().contains(part)) {
                return i;
            }
        }
        throw new AssertionError("No question containing: " + part);
    }
}
