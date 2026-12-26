package com.scopesignal.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.validation.NormalizedSource;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Strict check for AI reconciliation output. Unknown fields, unknown question ids,
 * fabricated evidence quotes and invalid conflict references are rejected, never patched.
 */
@Component
public class AiReconciliationParser {

    static final int MAX_ANSWERS = 40;
    static final int MAX_TEXT = 500;
    static final int MAX_QUOTE = 2000;
    static final int MAX_LIST = 10;
    static final int MAX_LIST_ITEM = 300;

    private final ObjectMapper mapper;

    public AiReconciliationParser() {
        this.mapper = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
    }

    public AiReconciliation parse(String rawJson, List<ClarificationQuestion> approvedQuestions,
                                  String rawResponse, List<Requirement> requirements) {
        if (rawJson == null || rawJson.isBlank()) {
            throw invalid("The AI reconciliation response was empty.");
        }
        RawReconciliation raw;
        try {
            raw = mapper.readValue(rawJson, RawReconciliation.class);
        } catch (JacksonException e) {
            throw invalid("The AI reconciliation response did not match the expected schema.");
        }
        if (raw == null || raw.answers() == null) {
            throw invalid("The AI reconciliation response did not contain answers.");
        }
        if (raw.answers().size() > MAX_ANSWERS) {
            throw invalid("The AI reconciliation response contained too many answers.");
        }

        Set<String> approvedIds = new HashSet<>();
        if (approvedQuestions != null) {
            for (ClarificationQuestion q : approvedQuestions) {
                approvedIds.add(q.id());
            }
        }
        Set<String> acceptedIds = new HashSet<>();
        if (requirements != null) {
            for (Requirement r : requirements) {
                if (r.status() == RequirementStatus.CONFIRMED
                        && (r.reviewState() == ReviewState.ACCEPTED
                        || r.reviewState() == ReviewState.EDITED_BY_FREELANCER)) {
                    acceptedIds.add(r.id());
                }
            }
        }
        NormalizedSource source = NormalizedSource.of(rawResponse == null ? "" : rawResponse);
        Set<String> seen = new HashSet<>();
        List<AiReconciliation.AnswerInsight> insights = new ArrayList<>();
        for (RawInsight entry : raw.answers()) {
            if (entry == null) {
                throw invalid("One AI reconciliation answer was empty.");
            }
            String questionId = entry.questionId() == null ? "" : entry.questionId().trim();
            if (questionId.isEmpty() || !approvedIds.contains(questionId)) {
                throw invalid("The AI response mapped an answer to an unknown question.");
            }
            if (!seen.add(questionId)) {
                throw invalid("The AI response answered the same question twice.");
            }
            if (entry.state() == null) {
                throw invalid("The AI response left an answer state empty.");
            }
            ResponseAnswerState state;
            try {
                state = ResponseAnswerState.valueOf(entry.state().trim());
            } catch (IllegalArgumentException e) {
                throw invalid("The AI response used an unknown answer state.");
            }
            String quote = entry.evidenceQuote() == null ? "" : entry.evidenceQuote().trim();
            if (quote.length() > MAX_QUOTE) {
                throw invalid("The AI evidence quote is too long.");
            }
            String exactQuote = "";
            if (state == ResponseAnswerState.UNANSWERED) {
                if (!quote.isEmpty()) {
                    throw invalid("The AI response gave evidence for an unanswered question.");
                }
            } else {
                if (quote.isEmpty()) {
                    throw invalid("The AI response did not provide evidence for an answer.");
                }
                Optional<String> found = source.find(quote);
                if (found.isEmpty()) {
                    throw invalid("The AI response quoted text that is not in the client response.");
                }
                exactQuote = found.get();
            }
            String interpretation = text(entry.interpretation(), "interpretation");
            String reason = text(entry.reason(), "reason");
            String candidate = text(entry.candidateDecision(), "candidateDecision");
            List<String> missing = list(entry.missingDetails(), "missingDetails");
            List<String> conflicts = list(entry.conflictsWith(), "conflictsWith");
            for (String id : conflicts) {
                if (!acceptedIds.contains(id)) {
                    throw invalid("The AI response cited a conflict that is not in the accepted scope.");
                }
            }
            if (state == ResponseAnswerState.CONFLICTING && conflicts.isEmpty()) {
                throw invalid("The AI response marked a conflict without an accepted requirement.");
            }
            String followUp = text(entry.followUpQuestion(), "followUpQuestion");
            String followUpReason = text(entry.followUpReason(), "followUpReason");
            insights.add(new AiReconciliation.AnswerInsight(
                    questionId, state, exactQuote, interpretation, reason, candidate,
                    missing, conflicts, followUp, followUpReason));
        }
        return new AiReconciliation(insights);
    }

    private static String text(String value, String field) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() > MAX_TEXT) {
            throw invalid("The AI " + field + " field is too long.");
        }
        return clean;
    }

    private static List<String> list(List<String> values, String field) {
        if (values == null) {
            return List.of();
        }
        if (values.size() > MAX_LIST) {
            throw invalid("The AI " + field + " list is too long.");
        }
        List<String> out = new ArrayList<>();
        for (String value : values) {
            String clean = value == null ? "" : value.trim();
            if (clean.isEmpty()) {
                continue;
            }
            if (clean.length() > MAX_LIST_ITEM) {
                throw invalid("An item in the AI " + field + " list is too long.");
            }
            out.add(clean);
        }
        return List.copyOf(out);
    }

    private static AiInvalidOutputException invalid(String message) {
        return new AiInvalidOutputException(message);
    }

    record RawReconciliation(List<RawInsight> answers) {
    }

    record RawInsight(
            String questionId,
            String state,
            String evidenceQuote,
            String interpretation,
            String reason,
            String candidateDecision,
            List<String> missingDetails,
            List<String> conflictsWith,
            String followUpQuestion,
            String followUpReason) {
    }
}
