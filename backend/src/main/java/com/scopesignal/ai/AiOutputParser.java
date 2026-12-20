package com.scopesignal.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.ai.RawExtraction.RawAmbiguity;
import com.scopesignal.ai.RawExtraction.RawMissingDecision;
import com.scopesignal.ai.RawExtraction.RawQuestion;
import com.scopesignal.ai.RawExtraction.RawRequirement;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Priority;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Strict schema check for model output. A failure throws AiInvalidOutputException;
 * the response is never patched or guessed.
 */
@Component
public class AiOutputParser {

    static final int MAX_SUMMARY = 1000;
    static final int MAX_REQUIREMENTS = 60;
    static final int MAX_AMBIGUITIES = 40;
    static final int MAX_MISSING = 20;
    static final int MAX_QUESTIONS = 40;
    static final int MAX_TEXT = 500;
    static final int MAX_QUOTE = 1000;
    static final int MAX_OPTIONS = 10;
    static final int MAX_OPTION_LENGTH = 120;

    private final ObjectMapper mapper;

    public AiOutputParser() {
        this.mapper = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
    }

    public AiExtraction parse(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw invalid("The AI response was empty.");
        }
        RawExtraction raw;
        try {
            raw = mapper.readValue(rawJson, RawExtraction.class);
        } catch (JacksonException e) {
            // Do not include the response body in the message: it may echo private text.
            throw invalid("The AI response was not valid JSON for the expected schema.");
        }
        if (raw == null) {
            throw invalid("The AI response was empty.");
        }

        String summary = requireString(raw.summary(), "summary", 0, MAX_SUMMARY, true);

        List<RawRequirement> rawReqs = requireList(raw.requirements(), "requirements", MAX_REQUIREMENTS);
        List<AiExtraction.ExtractedRequirement> requirements = new ArrayList<>();
        for (int i = 0; i < rawReqs.size(); i++) {
            RawRequirement r = rawReqs.get(i);
            if (r == null) {
                throw invalid("Requirement " + i + " is null.");
            }
            String prefix = "requirements[" + i + "]";
            RequirementCategory category = parseEnum(RequirementCategory.class, r.category(), prefix + ".category");
            RequirementStatus status = parseEnum(RequirementStatus.class, r.status(), prefix + ".status");
            String text = requireString(r.text(), prefix + ".text", 3, MAX_TEXT, true);
            String quote = requireString(r.quote(), prefix + ".quote", 0, MAX_QUOTE, true);
            requirements.add(new AiExtraction.ExtractedRequirement(category, text, status, quote));
        }

        List<RawAmbiguity> rawAmbigs = requireList(raw.ambiguities(), "ambiguities", MAX_AMBIGUITIES);
        List<AiExtraction.ExtractedAmbiguity> ambiguities = new ArrayList<>();
        for (int i = 0; i < rawAmbigs.size(); i++) {
            RawAmbiguity a = rawAmbigs.get(i);
            if (a == null) {
                throw invalid("Ambiguity " + i + " is null.");
            }
            String prefix = "ambiguities[" + i + "]";
            String term = requireString(a.term(), prefix + ".term", 1, 120, true);
            String quote = requireString(a.quote(), prefix + ".quote", 0, MAX_QUOTE, true);
            String why = requireString(a.whyUnclear(), prefix + ".whyUnclear", 3, MAX_TEXT, true);
            ambiguities.add(new AiExtraction.ExtractedAmbiguity(term, quote, why));
        }

        List<RawMissingDecision> rawMissing = requireList(raw.missingDecisions(), "missingDecisions", MAX_MISSING);
        List<AiExtraction.ExtractedMissingDecision> missing = new ArrayList<>();
        for (int i = 0; i < rawMissing.size(); i++) {
            RawMissingDecision m = rawMissing.get(i);
            if (m == null) {
                throw invalid("Missing decision " + i + " is null.");
            }
            String prefix = "missingDecisions[" + i + "]";
            MissingTopic topic = parseEnum(MissingTopic.class, m.topic(), prefix + ".topic");
            String description = requireString(m.description(), prefix + ".description", 3, MAX_TEXT, true);
            missing.add(new AiExtraction.ExtractedMissingDecision(topic, description));
        }

        List<RawQuestion> rawQuestions = requireList(raw.questions(), "questions", MAX_QUESTIONS);
        List<AiExtraction.ExtractedQuestion> questions = new ArrayList<>();
        for (int i = 0; i < rawQuestions.size(); i++) {
            RawQuestion q = rawQuestions.get(i);
            if (q == null) {
                throw invalid("Question " + i + " is null.");
            }
            String prefix = "questions[" + i + "]";
            String text = requireString(q.text(), prefix + ".text", 5, MAX_TEXT, true);
            String reason = requireString(q.reason(), prefix + ".reason", 3, MAX_TEXT, true);
            Priority priority = parseEnum(Priority.class, q.priority(), prefix + ".priority");
            String priorityReason = requireString(q.priorityReason(), prefix + ".priorityReason", 3, MAX_TEXT, true);
            AnswerType answerType = parseEnum(AnswerType.class, q.answerType(), prefix + ".answerType");
            if (q.options() == null) {
                throw invalid(prefix + ".options is missing.");
            }
            List<String> options = new ArrayList<>();
            if (q.options().size() > MAX_OPTIONS) {
                throw invalid(prefix + ".options has too many entries.");
            }
            for (String option : q.options()) {
                String clean = requireString(option, prefix + ".options[]", 1, MAX_OPTION_LENGTH, true);
                options.add(clean);
            }
            if (q.allowOther() == null || q.allowNotDecided() == null || q.relatedRequirementIndex() == null) {
                throw invalid(prefix + " is missing a required field.");
            }
            questions.add(new AiExtraction.ExtractedQuestion(
                    text, reason, priority, priorityReason, answerType,
                    List.copyOf(options), q.allowOther(), q.allowNotDecided(), q.relatedRequirementIndex()));
        }

        return new AiExtraction(summary, List.copyOf(requirements), List.copyOf(ambiguities),
                List.copyOf(missing), List.copyOf(questions));
    }

    private static <T> List<T> requireList(List<T> list, String field, int max) {
        if (list == null) {
            throw invalid("Missing required field: " + field + ".");
        }
        if (list.size() > max) {
            throw invalid("Field " + field + " has too many entries.");
        }
        return list;
    }

    private static String requireString(String value, String field, int min, int max, boolean required) {
        if (value == null) {
            if (required) {
                throw invalid("Missing required field: " + field + ".");
            }
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() < min && !(min == 0 && value.isEmpty())) {
            throw invalid("Field " + field + " is too short.");
        }
        if (value.length() > max) {
            throw invalid("Field " + field + " is too long.");
        }
        return trimmed;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        if (value == null) {
            throw invalid("Missing required field: " + field + ".");
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid("Field " + field + " has an unsupported value.");
        }
    }

    private static AiInvalidOutputException invalid(String message) {
        return new AiInvalidOutputException("The AI response failed schema validation. " + message);
    }
}
