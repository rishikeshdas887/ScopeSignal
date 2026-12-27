package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Priority;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.web.dto.QuestionInput;

/**
 * Freelancer control over client-facing questions: edit, approve, remove and
 * reorder. The freelancer stays in control of what is sent to a client.
 */
@Service
public class QuestionService {

    static final int MAX_QUESTIONS = 40;
    static final int MAX_OPTIONS = 10;
    static final int MAX_TEXT = 500;
    static final int MAX_OPTION_LENGTH = 120;

    private final SessionStore store;

    public QuestionService(SessionStore store) {
        this.store = store;
    }

    public synchronized List<ClarificationQuestion> replaceQuestions(String sessionId, List<QuestionInput> inputs) {
        SessionState session = require(sessionId);
        if (inputs == null) {
            throw invalid("questions", "Send a questions list.");
        }
        if (inputs.size() > MAX_QUESTIONS) {
            throw invalid("questions", "At most " + MAX_QUESTIONS + " questions are allowed.");
        }

        Set<String> knownRequirementIds = new HashSet<>();
        session.analysis().requirements().forEach(r -> knownRequirementIds.add(r.id()));
        Map<String, ClarificationQuestion> existingById = new java.util.HashMap<>();
        session.analysis().questions().forEach(q -> existingById.put(q.id(), q));

        Set<String> usedIds = new HashSet<>();
        List<ClarificationQuestion> prepared = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            QuestionInput in = inputs.get(i);
            String fieldPrefix = "questions[" + i + "]";
            if (in == null) {
                throw invalid(fieldPrefix, "Question " + (i + 1) + " is empty.");
            }
            String text = require(in.text(), fieldPrefix + ".text", "Question " + (i + 1) + ": add the question text (at least 5 characters).", 5);
            String reason = require(in.reason(), fieldPrefix + ".reason", "Question " + (i + 1) + ": explain why the question matters (at least 3 characters).", 3);
            if (in.priority() == null) {
                throw invalid(fieldPrefix + ".priority", "Question " + (i + 1) + ": choose a priority.");
            }
            String priorityReason = require(in.priorityReason(), fieldPrefix + ".priorityReason",
                    "Question " + (i + 1) + ": explain why the priority was chosen (at least 3 characters).", 3);
            if (in.answerType() == null) {
                throw invalid(fieldPrefix + ".answerType", "Question " + (i + 1) + ": choose an answer type.");
            }

            List<String> options = new ArrayList<>();
            if (in.options() != null) {
                for (String raw : in.options()) {
                    if (raw == null) {
                        continue;
                    }
                    String clean = raw.trim();
                    if (clean.isEmpty()) {
                        continue;
                    }
                    if (clean.length() > MAX_OPTION_LENGTH) {
                        throw invalid(fieldPrefix + ".options", "Question " + (i + 1) + ": an option is longer than " + MAX_OPTION_LENGTH + " characters.");
                    }
                    options.add(clean);
                }
            }
            if (options.size() > MAX_OPTIONS) {
                throw invalid(fieldPrefix + ".options", "Question " + (i + 1) + ": at most " + MAX_OPTIONS + " options are allowed.");
            }
            boolean allowOther = Boolean.TRUE.equals(in.allowOther());
            boolean allowNotDecided = Boolean.TRUE.equals(in.allowNotDecided());
            boolean isChoice = in.answerType() == AnswerType.SINGLE_CHOICE || in.answerType() == AnswerType.MULTI_CHOICE;
            if (isChoice && options.isEmpty() && !allowOther) {
                throw invalid(fieldPrefix + ".options", "Question " + (i + 1) + ": add at least one option or allow an Other answer.");
            }
            if (!isChoice) {
                options = List.of();
                allowOther = false;
            }

            List<String> related = new ArrayList<>();
            if (in.relatedRequirementIds() != null) {
                for (String id : in.relatedRequirementIds()) {
                    if (id != null && knownRequirementIds.contains(id)) {
                        related.add(id);
                    }
                }
            }

            String id = in.id() == null ? "" : in.id().trim();
            if (id.isEmpty() || !usedIds.add(id)) {
                id = "q-" + UUID.randomUUID().toString().substring(0, 8);
                usedIds.add(id);
            }
            String origin = in.origin() == null || in.origin().isBlank() ? "CUSTOM" : in.origin().trim();
            if (!origin.equals("AI") && !origin.equals("RULE") && !origin.equals("FOLLOW_UP")
                    && !origin.equals("AI_FOLLOW_UP")) {
                origin = "CUSTOM";
            }
            int order = in.order() == null ? i : in.order();

            // Lineage and lifecycle metadata survive edits because the client may omit them.
            ClarificationQuestion previous = existingById.get(id);
            String parentQuestionId = previous == null ? null : previous.parentQuestionId();
            String whyAsked = previous == null ? null : previous.whyAsked();
            int roundNumber = previous == null ? 0 : previous.roundNumber();
            String lifecycle = previous == null ? null : previous.lifecycleState();
            boolean approved = Boolean.TRUE.equals(in.approved());
            if (lifecycle == null || ClarificationQuestion.DRAFT.equals(lifecycle)) {
                lifecycle = approved ? ClarificationQuestion.APPROVED : ClarificationQuestion.DRAFT;
            }

            prepared.add(new ClarificationQuestion(
                    id, text, reason, in.priority(), priorityReason, in.answerType(),
                    List.copyOf(options), allowOther, allowNotDecided, List.copyOf(related),
                    approved, origin, order, parentQuestionId, lifecycle, whyAsked, roundNumber));
        }

        prepared.sort(Comparator.comparingInt(ClarificationQuestion::order));
        List<ClarificationQuestion> saved = new ArrayList<>();
        int n = 0;
        for (ClarificationQuestion q : prepared) {
            saved.add(new ClarificationQuestion(
                    q.id(), q.text(), q.reason(), q.priority(), q.priorityReason(), q.answerType(),
                    q.options(), q.allowOther(), q.allowNotDecided(), q.relatedRequirementIds(),
                    q.approved(), q.origin(), n, q.parentQuestionId(), q.lifecycleState(), q.whyAsked(),
                    q.roundNumber()));
            n++;
        }
        long approvedCount = saved.stream().filter(ClarificationQuestion::approved).count();
        ScopeEvent event = ScopeEvents.of(
                approvedCount > 0 ? ScopeEvent.CLARIFICATION_ACCEPTED : ScopeEvent.FREELANCER_EDIT,
                "FREELANCER", null, null, null, null,
                "Question list updated: " + saved.size() + " questions, " + approvedCount + " approved.");
        return storeAnalysis(session, List.copyOf(saved), event);
    }

    public synchronized List<ClarificationQuestion> approveAll(String sessionId) {
        SessionState session = require(sessionId);
        List<ClarificationQuestion> approved = session.analysis().questions().stream()
                .map(q -> q.withApproval(true))
                .toList();
        long approvedCount = approved.stream().filter(ClarificationQuestion::approved).count();
        ScopeEvent event = ScopeEvents.of(ScopeEvent.CLARIFICATION_ACCEPTED, "FREELANCER", null, null, null,
                null, "Questions approved for the client: " + approvedCount + ".");
        return storeAnalysis(session, approved, event);
    }

    private List<ClarificationQuestion> storeAnalysis(SessionState session, List<ClarificationQuestion> questions,
                                                      ScopeEvent event) {
        AnalysisResult old = session.analysis();
        AnalysisResult updated = new AnalysisResult(
                old.summary(), old.requirements(), old.ambiguities(), old.missingDecisions(), questions,
                old.model(), old.generatedAt());
        Instant now = Instant.now();
        store.put(session.withAnalysis(updated, now).withEvent(event, now));
        return questions;
    }

    private SessionState require(String sessionId) {
        return store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
    }

    private static String require(String value, String field, String message, int min) {
        String v = value == null ? "" : value.trim();
        if (v.length() < min) {
            throw invalid(field, message);
        }
        if (v.length() > MAX_TEXT && !field.endsWith(".options")) {
            throw invalid(field, "This field is too long. The limit is " + MAX_TEXT + " characters.");
        }
        return v;
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
