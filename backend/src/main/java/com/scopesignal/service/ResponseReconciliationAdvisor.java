package com.scopesignal.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiProvider;
import com.scopesignal.ai.AiReconciliation;
import com.scopesignal.ai.AiReconciliationParser;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.validation.NormalizedSource;
import com.scopesignal.web.dto.ResponseAnswerInput;

import tools.jackson.databind.json.JsonMapper;

/**
 * Optional AI review of client responses. All suggestions pass the strict parser
 * and deterministic source checks before use. Any AI failure falls back to the
 * rule reconciler, so response submission always works. AI output is never applied
 * to the scope without freelancer review.
 */
@Component
public class ResponseReconciliationAdvisor {

    public static final String AI_ENGINE = "ai-reconciler-v1+rule-reconciler-v2";
    private static final Logger log = LoggerFactory.getLogger(ResponseReconciliationAdvisor.class);
    private static final int MAX_FOLLOW_UP = 500;

    private final AiProvider aiProvider;
    private final AiReconciliationParser parser;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public ResponseReconciliationAdvisor(AiProvider aiProvider, AiReconciliationParser parser) {
        this.aiProvider = aiProvider;
        this.parser = parser;
    }

    /** Advisor with AI disabled. Used by unit tests and when no AI provider is configured. */
    public static ResponseReconciliationAdvisor disabled() {
        return new ResponseReconciliationAdvisor(null, new AiReconciliationParser());
    }

    public boolean available() {
        return aiProvider != null && aiProvider.supportsReconciliation();
    }

    public record FollowUp(String text, String reason) {
    }

    public record Result(List<ResponseAnswer> answers, Map<String, FollowUp> followUps, boolean aiUsed) {
        public static Result rules(List<ResponseAnswer> answers) {
            return new Result(List.copyOf(answers), Map.of(), false);
        }
    }

    /**
     * Calls the AI provider and validates the result. Returns empty on any failure;
     * failures are logged by type only, never with user text or secrets.
     */
    public Optional<AiReconciliation> analyze(String rawResponse, List<ClarificationQuestion> approved,
                                              List<Requirement> requirements, List<ResponseAnswer> ruleAnswers) {
        if (!available()) {
            return Optional.empty();
        }
        try {
            String payload = buildPayload(rawResponse, approved, requirements, ruleAnswers);
            String raw = aiProvider.generateReconciliation(payload);
            return Optional.of(parser.parse(raw, approved, rawResponse, requirements));
        } catch (RuntimeException e) {
            log.warn("AI reconciliation unavailable or rejected; using rule results ({})",
                    e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Converts validated AI evidence quotes into explicit rule mapping inputs. */
    public List<ResponseAnswerInput> mappingInputs(AiReconciliation ai) {
        if (ai == null) {
            return List.of();
        }
        List<ResponseAnswerInput> inputs = new ArrayList<>();
        for (AiReconciliation.AnswerInsight insight : ai.answers()) {
            if (insight.state() == ResponseAnswerState.UNANSWERED) {
                continue;
            }
            if (insight.evidenceQuote() == null || insight.evidenceQuote().isBlank()) {
                continue;
            }
            inputs.add(new ResponseAnswerInput(insight.questionId(), insight.evidenceQuote()));
        }
        return List.copyOf(inputs);
    }

    /** Merges validated AI suggestions into the deterministic rule results. */
    public Result merge(String rawResponse, List<ResponseAnswer> ruleAnswers, AiReconciliation ai) {
        if (ai == null || ai.answers().isEmpty()) {
            return Result.rules(ruleAnswers);
        }
        Map<String, AiReconciliation.AnswerInsight> byQuestion = new LinkedHashMap<>();
        for (AiReconciliation.AnswerInsight insight : ai.answers()) {
            byQuestion.put(insight.questionId(), insight);
        }
        NormalizedSource source = NormalizedSource.of(rawResponse == null ? "" : rawResponse);
        List<ResponseAnswer> merged = new ArrayList<>();
        Map<String, FollowUp> followUps = new LinkedHashMap<>();
        boolean anyApplied = false;

        for (ResponseAnswer rule : ruleAnswers) {
            AiReconciliation.AnswerInsight insight = byQuestion.get(rule.questionId());
            if (insight == null) {
                merged.add(rule);
                continue;
            }
            ResponseAnswerState state = rule.state();
            String answerText = rule.answerText();
            String interpretation = rule.interpretation();
            String note = rule.note();
            boolean applied = false;

            if (insight.state() == ResponseAnswerState.UNANSWERED) {
                // Deterministic guard: never erase an answer the rules found in the response.
                if (rule.answerText() == null || rule.answerText().isBlank()) {
                    state = ResponseAnswerState.UNANSWERED;
                    answerText = "";
                    interpretation = nonBlank(insight.interpretation())
                            ? ResponseReconciler.cap(insight.interpretation(), ResponseReconciler.MAX_INTERPRETATION)
                            : "No answer was found for this question. It is still open.";
                    note = aiNote(insight, "");
                    applied = true;
                }
            } else {
                Optional<String> found = insight.evidenceQuote() == null || insight.evidenceQuote().isBlank()
                        ? Optional.empty()
                        : source.find(insight.evidenceQuote());
                if (found.isPresent()) {
                    // Deterministic conflict rule wins over an AI state that ignores a numeric conflict.
                    boolean ruleFoundConflict = rule.state() == ResponseAnswerState.CONFLICTING
                            && insight.state() != ResponseAnswerState.CONFLICTING;
                    if (!ruleFoundConflict) {
                        state = insight.state();
                        answerText = found.get();
                        interpretation = nonBlank(insight.interpretation())
                                ? ResponseReconciler.cap(insight.interpretation(), ResponseReconciler.MAX_INTERPRETATION)
                                : rule.interpretation();
                        note = aiNote(insight, answerText);
                        applied = true;
                    }
                }
            }
            if (applied) {
                anyApplied = true;
            }
            merged.add(new ResponseAnswer(
                    rule.id(), rule.questionId(), rule.questionText(), answerText,
                    state, state, interpretation, note, rule.relatedRequirementIds(), null));

            if (state != ResponseAnswerState.FULLY_ANSWERED && nonBlank(insight.followUpQuestion())) {
                String reason = nonBlank(insight.followUpReason()) ? insight.followUpReason() : insight.reason();
                followUps.put(rule.id(), new FollowUp(
                        ResponseReconciler.cap(insight.followUpQuestion(), MAX_FOLLOW_UP),
                        ResponseReconciler.cap(nonBlank(reason) ? reason : "Follow-up on the client answer.",
                                MAX_FOLLOW_UP)));
            }
        }
        return new Result(List.copyOf(merged), Map.copyOf(followUps), anyApplied);
    }

    private String buildPayload(String rawResponse, List<ClarificationQuestion> approved,
                                List<Requirement> requirements, List<ResponseAnswer> ruleAnswers) {
        Map<String, Object> root = new LinkedHashMap<>();
        List<Map<String, Object>> questions = new ArrayList<>();
        if (approved != null) {
            for (ClarificationQuestion q : approved) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", q.id());
                m.put("text", q.text());
                m.put("answerType", q.answerType() == null ? "FREE_TEXT" : q.answerType().name());
                m.put("options", q.options() == null ? List.of() : q.options());
                m.put("allowOther", q.allowOther());
                m.put("allowNotDecided", q.allowNotDecided());
                m.put("relatedRequirementIds", q.relatedRequirementIds() == null ? List.of() : q.relatedRequirementIds());
                questions.add(m);
            }
        }
        root.put("questions", questions);
        root.put("clientResponse", rawResponse == null ? "" : rawResponse);
        List<Map<String, Object>> mapped = new ArrayList<>();
        if (ruleAnswers != null) {
            for (ResponseAnswer a : ruleAnswers) {
                if (a.answerText() != null && !a.answerText().isBlank()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("questionId", a.questionId());
                    m.put("answerText", a.answerText());
                    mapped.add(m);
                }
            }
        }
        root.put("mappedAnswers", mapped);
        List<Map<String, Object>> accepted = new ArrayList<>();
        if (requirements != null) {
            for (Requirement r : requirements) {
                if (r.status() == RequirementStatus.CONFIRMED
                        && (r.reviewState() == ReviewState.ACCEPTED
                        || r.reviewState() == ReviewState.EDITED_BY_FREELANCER)) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", r.id());
                    m.put("text", r.text());
                    m.put("category", r.category() == null ? "" : r.category().name());
                    accepted.add(m);
                }
            }
        }
        root.put("acceptedRequirements", accepted);
        return mapper.writeValueAsString(root);
    }

    private static String aiNote(AiReconciliation.AnswerInsight insight, String evidence) {
        StringBuilder sb = new StringBuilder("AI review: ");
        sb.append(nonBlank(insight.reason())
                ? insight.reason() : "The answer was reviewed against the question.");
        if (insight.missingDetails() != null && !insight.missingDetails().isEmpty()) {
            sb.append(" Missing: ").append(String.join("; ", insight.missingDetails())).append(".");
        }
        if (nonBlank(insight.candidateDecision())) {
            sb.append(" Proposed decision: ").append(insight.candidateDecision()).append(".");
        }
        if (evidence != null && !evidence.isBlank()) {
            sb.append(" Evidence: \"").append(ResponseReconciler.excerpt(evidence)).append("\".");
        }
        return ResponseReconciler.cap(sb.toString(), 500);
    }

    private static boolean nonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
