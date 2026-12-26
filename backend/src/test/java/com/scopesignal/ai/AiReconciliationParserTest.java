package com.scopesignal.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Priority;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SourceType;

class AiReconciliationParserTest {

    private final AiReconciliationParser parser = new AiReconciliationParser();
    private final List<ClarificationQuestion> questions = List.of(
            question("q-1", "What is the target delivery date?", AnswerType.DATE),
            question("q-2", "What are the page names?", AnswerType.FREE_TEXT));
    private final List<Requirement> requirements = List.of(
            new Requirement("req-1", RequirementCategory.DELIVERABLE, "The website must contain five pages.",
                    RequirementStatus.CONFIRMED,
                    new Evidence("five-page website", SourceType.ORIGINAL_REQUEST, "original", true, ""),
                    ReviewState.ACCEPTED, "", null, List.of()));
    private static final String RAW = "1. The launch date is 15 March 2027.\n2. Home, About and Contact.";

    private static ClarificationQuestion question(String id, String text, AnswerType type) {
        return new ClarificationQuestion(id, text, "reason", Priority.HIGH, "priority", type,
                List.of(), false, true, List.of("req-1"), true, "AI", 0);
    }

    private static String insight(String questionId, String state, String quote) {
        return "{\"questionId\":\"" + questionId + "\",\"state\":\"" + state + "\","
                + "\"evidenceQuote\":\"" + quote + "\",\"interpretation\":\"The client gave a date.\","
                + "\"reason\":\"The answer is clear.\",\"candidateDecision\":\"Launch on 15 March 2027.\","
                + "\"missingDetails\":[],\"conflictsWith\":[],\"followUpQuestion\":\"\",\"followUpReason\":\"\"}";
    }

    private String json(String... insights) {
        return "{\"answers\":[" + String.join(",", insights) + "]}";
    }

    @Test
    void validOutputKeepsExactEvidenceQuoteAndState() {
        AiReconciliation parsed = parser.parse(json(insight("q-1", "FULLY_ANSWERED", "15 March 2027")),
                questions, RAW, requirements);

        assertThat(parsed.answers()).hasSize(1);
        AiReconciliation.AnswerInsight a = parsed.answers().get(0);
        assertThat(a.questionId()).isEqualTo("q-1");
        assertThat(a.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(a.evidenceQuote()).isEqualTo("15 March 2027");
        assertThat(a.interpretation()).isNotBlank();
        assertThat(RAW).contains(a.evidenceQuote());
    }

    @Test
    void rejectsUnknownQuestionIdFabricatedMapping() {
        assertThatThrownBy(() -> parser.parse(json(insight("q-999", "FULLY_ANSWERED", "15 March 2027")),
                questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("unknown question");
    }

    @Test
    void rejectsQuoteThatIsNotInTheClientResponse() {
        assertThatThrownBy(() -> parser.parse(json(insight("q-1", "FULLY_ANSWERED", "Launch on 30 June 2028")),
                questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("not in the client response");
    }

    @Test
    void rejectsMissingEvidenceForAnAnsweredQuestion() {
        assertThatThrownBy(() -> parser.parse(json(insight("q-1", "FULLY_ANSWERED", "")),
                questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("did not provide evidence");
    }

    @Test
    void rejectsUnknownFieldsAndUnknownState() {
        String withExtra = "{\"answers\":[],\"extra\":\"value\"}";
        assertThatThrownBy(() -> parser.parse(withExtra, questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("expected schema");

        String badState = json(insight("q-1", "MAYBE", "15 March 2027"));
        assertThatThrownBy(() -> parser.parse(badState, questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("unknown answer state");
    }

    @Test
    void rejectsConflictWithoutAnAcceptedRequirement() {
        String conflictNoId = "{\"answers\":[{\"questionId\":\"q-1\",\"state\":\"CONFLICTING\","
                + "\"evidenceQuote\":\"15 March 2027\",\"interpretation\":\"Conflicts.\",\"reason\":\"Changed date.\","
                + "\"candidateDecision\":\"\",\"missingDetails\":[],\"conflictsWith\":[],"
                + "\"followUpQuestion\":\"\",\"followUpReason\":\"\"}]}";
        assertThatThrownBy(() -> parser.parse(conflictNoId, questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("without an accepted requirement");

        String unknownConflict = "{\"answers\":[{\"questionId\":\"q-1\",\"state\":\"CONFLICTING\","
                + "\"evidenceQuote\":\"15 March 2027\",\"interpretation\":\"Conflicts.\",\"reason\":\"Changed date.\","
                + "\"candidateDecision\":\"\",\"missingDetails\":[],\"conflictsWith\":[\"req-999\"],"
                + "\"followUpQuestion\":\"\",\"followUpReason\":\"\"}]}";
        assertThatThrownBy(() -> parser.parse(unknownConflict, questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("accepted scope");
    }

    @Test
    void rejectsDuplicateQuestionEntries() {
        assertThatThrownBy(() -> parser.parse(json(
                insight("q-1", "FULLY_ANSWERED", "15 March 2027"),
                insight("q-1", "PARTIALLY_ANSWERED", "15 March 2027")),
                questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("same question twice");
    }

    @Test
    void rejectsEvidenceForAnUnansweredQuestion() {
        assertThatThrownBy(() -> parser.parse(json(insight("q-1", "UNANSWERED", "15 March 2027")),
                questions, RAW, requirements))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("evidence for an unanswered question");
    }
}
