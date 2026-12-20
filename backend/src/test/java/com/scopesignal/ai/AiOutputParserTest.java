package com.scopesignal.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.Priority;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;

class AiOutputParserTest {

    private final AiOutputParser parser = new AiOutputParser();

    static final String VALID = """
            {
              "summary": "The client wants a five-page website and will supply the content.",
              "requirements": [
                { "category": "DELIVERABLE", "text": "The website must contain five pages.", "status": "CONFIRMED", "quote": "five-page website" },
                { "category": "PAGE_COMPONENT", "text": "The names of the pages are not specified.", "status": "MISSING", "quote": "" }
              ],
              "ambiguities": [
                { "term": "modern", "quote": "modern", "whyUnclear": "Design direction is a matter of taste." }
              ],
              "missingDecisions": [
                { "topic": "DEADLINE", "description": "The delivery deadline is not specified." }
              ],
              "questions": [
                {
                  "text": "What is the target delivery date?",
                  "reason": "No date is given.",
                  "priority": "HIGH",
                  "priorityReason": "A missing date blocks planning.",
                  "answerType": "DATE",
                  "options": [],
                  "allowOther": false,
                  "allowNotDecided": true,
                  "relatedRequirementIndex": -1
                }
              ]
            }
            """;

    @Test
    void parsesValidOutput() {
        AiExtraction result = parser.parse(VALID);

        assertThat(result.summary()).startsWith("The client wants");
        assertThat(result.requirements()).hasSize(2);
        assertThat(result.requirements().get(0).category()).isEqualTo(RequirementCategory.DELIVERABLE);
        assertThat(result.requirements().get(0).status()).isEqualTo(RequirementStatus.CONFIRMED);
        assertThat(result.requirements().get(1).quote()).isEmpty();
        assertThat(result.ambiguities()).hasSize(1);
        assertThat(result.missingDecisions().get(0).topic().name()).isEqualTo("DEADLINE");
        assertThat(result.questions()).hasSize(1);
        assertThat(result.questions().get(0).priority()).isEqualTo(Priority.HIGH);
        assertThat(result.questions().get(0).answerType()).isEqualTo(AnswerType.DATE);
        assertThat(result.questions().get(0).relatedRequirementIndex()).isEqualTo(-1);
    }

    @Test
    void rejectsMissingRequiredField() {
        String json = VALID.replace("\"summary\": \"The client wants a five-page website and will supply the content.\",", "");
        assertThatThrownBy(() -> parser.parse(json))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("summary");
    }

    @Test
    void rejectsUnknownField() {
        String json = VALID.replace("\"summary\":", "\"confidence\": 0.97, \"summary\":");
        assertThatThrownBy(() -> parser.parse(json))
                .isInstanceOf(AiInvalidOutputException.class);
    }

    @Test
    void rejectsUnsupportedEnumValue() {
        String json = VALID.replace("\"status\": \"CONFIRMED\"", "\"status\": \"MAYBE\"");
        assertThatThrownBy(() -> parser.parse(json))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("status");
    }

    @Test
    void rejectsOverlongText() {
        String longText = "a".repeat(501);
        String json = VALID.replace("The website must contain five pages.", longText);
        assertThatThrownBy(() -> parser.parse(json))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("too long");
    }

    @Test
    void rejectsQuestionWithoutOptionsField() {
        String json = VALID.replace("\"options\": [],", "");
        assertThatThrownBy(() -> parser.parse(json))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("options");
    }

    @Test
    void rejectsMalformedJson() {
        assertThatThrownBy(() -> parser.parse("{\"summary\": "))
                .isInstanceOf(AiInvalidOutputException.class);
    }

    @Test
    void rejectsBlankOutput() {
        assertThatThrownBy(() -> parser.parse("   "))
                .isInstanceOf(AiInvalidOutputException.class);
    }
}
