package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.ai.AiReconciliation;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Priority;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.validation.NormalizedSource;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;

/**
 * Records client responses and saves the freelancer's review of each reconciled
 * answer. Only a reviewed and approved answer can enter the scope brief, and the
 * brief is rebuilt from current accepted data the next time it is opened.
 * Reviewer decisions follow an explicit state machine and are idempotent.
 */
@Service
public class ResponseService {

    static final int MAX_RESPONSE = 20000;
    static final int MAX_INTERPRETATION = ResponseReconciler.MAX_INTERPRETATION;
    static final int MAX_ANSWER = ResponseReconciler.MAX_ANSWER;
    static final String NOTE_VERIFIED_RESPONSE = "Quotation found in the client response.";
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");
    private static final int MAX_REASON = 500;

    private final SessionStore store;
    private final ResponseReconciler reconciler;
    private final ScopeVersionService versionService;
    private final ResponseReconciliationAdvisor advisor;

    public ResponseService(SessionStore store, ResponseReconciler reconciler) {
        this(store, reconciler, new ScopeVersionService(), ResponseReconciliationAdvisor.disabled());
    }

    @Autowired
    public ResponseService(SessionStore store, ResponseReconciler reconciler,
                           ScopeVersionService versionService, ResponseReconciliationAdvisor advisor) {
        this.store = store;
        this.reconciler = reconciler;
        this.versionService = versionService;
        this.advisor = advisor;
    }

    /** Adds one round of client answers and reconciles it against approved questions. */
    public synchronized List<ClientResponse> addResponse(String sessionId, String responseText) {
        return addResponse(sessionId, responseText, null);
    }

    public synchronized List<ClientResponse> addResponse(
            String sessionId, String responseText, List<ResponseAnswerInput> explicitAnswers) {
        SessionState session = require(sessionId);
        SessionState updated = addResponseState(session, responseText, explicitAnswers);
        store.put(updated);
        return List.copyOf(updated.responses());
    }

    /**
     * Builds the updated session for one client/freelancer response round without
     * persisting it. Used when the caller must save the response together with
     * other records in one transaction.
     */
    public synchronized SessionState addResponseState(
            SessionState session, String responseText, List<ResponseAnswerInput> explicitAnswers) {
        return addResponseState(session, responseText, explicitAnswers, null);
    }

    /**
     * Same as above with an explicit list of questions for a portal round. Previous
     * client answers are passed to the reconciler so changed decisions are detected.
     */
    public synchronized SessionState addResponseState(SessionState session, String responseText,
                                                       List<ResponseAnswerInput> explicitAnswers,
                                                       List<ClarificationQuestion> roundQuestions) {
        if (session == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                    "This analysis session was not found. It may have expired.");
        }
        validateResponseText(responseText);
        List<ClarificationQuestion> approved;
        if (roundQuestions != null && !roundQuestions.isEmpty()) {
            Map<String, ClarificationQuestion> byId = new LinkedHashMap<>();
            for (ClarificationQuestion q : session.analysis().questions()) {
                byId.put(q.id(), q);
            }
            List<ClarificationQuestion> scoped = new ArrayList<>();
            for (ClarificationQuestion requested : roundQuestions) {
                ClarificationQuestion current = byId.get(requested.id());
                if (current != null) {
                    scoped.add(current);
                }
            }
            approved = List.copyOf(scoped);
        } else {
            approved = session.analysis().questions().stream()
                    .filter(ClarificationQuestion::approved)
                    .toList();
        }
        if (approved.isEmpty()) {
            throw invalid("questions", "Approve at least one question first. The client can only answer questions you approved.");
        }
        List<ClientResponse> existing = session.responses();
        int round = existing.size() + 1;
        List<ResponseAnswer> previousAnswers = previousAnswers(existing);
        List<ResponseAnswer> reconciled;
        AiReconciliation preParsed = null;
        try {
            reconciled = reconciler.reconcile(
                    responseText, approved, session.analysis().requirements(), round, explicitAnswers,
                    previousAnswers);
        } catch (ResponseReconciler.MappingException e) {
            // AI-assisted mapping is attempted only when no explicit mapping was supplied and AI is available.
            boolean canTryAi = advisor.available() && (explicitAnswers == null || explicitAnswers.isEmpty());
            if (!canTryAi) {
                throw invalid(e.field(), e.getMessage());
            }
            Optional<AiReconciliation> analyzed =
                    advisor.analyze(responseText, approved, session.analysis().requirements(), List.of());
            if (analyzed.isEmpty()) {
                throw invalid(e.field(), e.getMessage());
            }
            List<ResponseAnswerInput> mapped = advisor.mappingInputs(analyzed.get());
            if (mapped.isEmpty()) {
                throw invalid(e.field(), e.getMessage());
            }
            try {
                reconciled = reconciler.reconcile(
                        responseText, approved, session.analysis().requirements(), round, mapped,
                        previousAnswers);
            } catch (ResponseReconciler.MappingException again) {
                throw invalid(e.field(), e.getMessage());
            }
            preParsed = analyzed.get();
        }
        ResponseReconciliationAdvisor.Result refined;
        final List<ResponseAnswer> ruleAnswers = reconciled;
        if (preParsed != null) {
            refined = advisor.merge(responseText, ruleAnswers, preParsed);
        } else {
            Optional<AiReconciliation> analyzed =
                    advisor.analyze(responseText, approved, session.analysis().requirements(), ruleAnswers);
            refined = analyzed.map(ai -> advisor.merge(responseText, ruleAnswers, ai))
                    .orElseGet(() -> ResponseReconciliationAdvisor.Result.rules(ruleAnswers));
        }
        reconciled = refined.answers();
        String engine = refined.aiUsed() ? ResponseReconciliationAdvisor.AI_ENGINE : ResponseReconciler.ENGINE;

        // AI-suggested follow-ups are stored as unapproved draft questions for freelancer review.
        AnalysisResult oldAnalysis = session.analysis();
        List<ClarificationQuestion> questions = new ArrayList<>(oldAnalysis.questions());
        Map<String, ResponseAnswer> answerById = new LinkedHashMap<>();
        for (ResponseAnswer a : reconciled) {
            answerById.put(a.id(), a);
        }
        for (Map.Entry<String, ResponseReconciliationAdvisor.FollowUp> entry : refined.followUps().entrySet()) {
            if (questions.size() >= QuestionService.MAX_QUESTIONS) {
                break;
            }
            String followUpId = followUpIdFor(entry.getKey());
            if (questions.stream().anyMatch(q -> q.id().equals(followUpId))) {
                continue;
            }
            ResponseAnswer answer = answerById.get(entry.getKey());
            if (answer == null) {
                continue;
            }
            ClarificationQuestion source = oldAnalysis.questions().stream()
                    .filter(q -> q.id().equals(answer.questionId())).findFirst().orElse(null);
            questions.add(new ClarificationQuestion(
                    followUpId,
                    entry.getValue().text(),
                    entry.getValue().reason(),
                    source != null ? source.priority() : Priority.HIGH,
                    "AI suggested this follow-up because the answer is not fully settled. Review it before use.",
                    source != null ? source.answerType() : AnswerType.FREE_TEXT,
                    source != null ? source.options() : List.of(),
                    source != null && source.allowOther(),
                    true,
                    answer.relatedRequirementIds() == null ? List.of() : answer.relatedRequirementIds(),
                    false,
                    "AI_FOLLOW_UP",
                    questions.size(),
                    answer.questionId(),
                    ClarificationQuestion.DRAFT,
                    clientSafeWhy(answer.state()),
                    0));
        }
        AnalysisResult updatedAnalysis = questions.size() == oldAnalysis.questions().size()
                ? oldAnalysis
                : new AnalysisResult(oldAnalysis.summary(), oldAnalysis.requirements(), oldAnalysis.ambiguities(),
                        oldAnalysis.missingDecisions(), List.copyOf(questions), oldAnalysis.model(),
                        oldAnalysis.generatedAt());
        ClientResponse created = new ClientResponse(
                "resp-" + round, round, Instant.now().toString(), responseText, engine, reconciled);
        List<ClientResponse> updated = new ArrayList<>(existing);
        updated.add(created);
        Instant now = Instant.now();
        ScopeEvent event = ScopeEvents.of(ScopeEvent.CLIENT_RESPONSE, "CLIENT_ANSWER", null, null, null, null,
                "Client response round " + round + " received with " + reconciled.size() + " answers.");
        return session.withAnalysisAndResponses(updatedAnalysis, List.copyOf(updated), now).withEvent(event, now);
    }

    /**
     * Adds unapproved deterministic follow-up drafts for every answer that is not
     * fully answered. The portal calls this before saving a client submission so a
     * focused follow-up appears immediately. Existing follow-ups are never duplicated.
     */
    public SessionState withDeterministicFollowUps(SessionState session, List<ResponseAnswer> answers) {
        if (session == null || answers == null || answers.isEmpty()) {
            return session;
        }
        AnalysisResult old = session.analysis();
        List<ClarificationQuestion> questions = new ArrayList<>(old.questions());
        boolean changed = false;
        for (ResponseAnswer answer : answers) {
            if (answer == null || answer.state() == null || answer.state() == ResponseAnswerState.FULLY_ANSWERED) {
                continue;
            }
            if (questions.size() >= QuestionService.MAX_QUESTIONS) {
                break;
            }
            String id = followUpIdFor(answer.id());
            boolean exists = questions.stream().anyMatch(q -> q.id().equals(id)
                    || (answer.questionId() != null && answer.questionId().equals(q.parentQuestionId())
                            && !ClarificationQuestion.SETTLED.equals(q.lifecycleState())));
            if (exists) {
                continue;
            }
            ClarificationQuestion source = old.questions().stream()
                    .filter(q -> q.id().equals(answer.questionId())).findFirst().orElse(null);
            String reason = answer.note() == null || answer.note().isBlank()
                    ? "The earlier answer did not fully settle this question." : answer.note();
            questions.add(new ClarificationQuestion(
                    id,
                    followUpText(answer.state(), answer.questionText()),
                    ResponseReconciler.cap(reason, MAX_REASON),
                    source != null ? source.priority() : Priority.HIGH,
                    "This follow-up resolves an answer that is not fully settled.",
                    source != null ? source.answerType() : AnswerType.FREE_TEXT,
                    source != null ? source.options() : List.of(),
                    source != null && source.allowOther(),
                    true,
                    answer.relatedRequirementIds() == null ? List.of() : answer.relatedRequirementIds(),
                    false,
                    "FOLLOW_UP",
                    questions.size(),
                    answer.questionId(),
                    ClarificationQuestion.DRAFT,
                    clientSafeWhy(answer.state()),
                    0));
            changed = true;
        }
        if (!changed) {
            return session;
        }
        AnalysisResult updated = new AnalysisResult(old.summary(), old.requirements(), old.ambiguities(),
                old.missingDecisions(), List.copyOf(questions), old.model(), old.generatedAt());
        return session.withAnalysis(updated, Instant.now());
    }

    /**
     * Saves the freelancer's review of one answer with a valid, idempotent decision
     * transition. Actions: APPROVE, REJECT, REQUEST_CLARIFICATION, SETTLE. Without an
     * action the legacy save-review behaviour is kept.
     */
    public synchronized List<ClientResponse> updateAnswer(
            String sessionId, String responseId, String answerId, AnswerUpdateRequest request) {
        SessionState session = require(sessionId);
        if (request == null) {
            throw invalid("answer", "Send the reviewed answer fields.");
        }
        String action = request.action() == null || request.action().isBlank()
                ? "REVIEW" : request.action().trim().toUpperCase(java.util.Locale.ROOT);
        if (!List.of("REVIEW", "APPROVE", "REJECT", "REQUEST_CLARIFICATION", "SETTLE").contains(action)) {
            throw invalid("action", "Choose a valid review action.");
        }
        if (request.state() == null && "REVIEW".equals(action)) {
            throw invalid("state", "Choose an answer state for this answer.");
        }

        List<ClientResponse> responses = session.responses();
        int responseIndex = indexOfResponse(responses, responseId);
        if (responseIndex < 0) {
            throw notFound("This client response was not found.");
        }
        ClientResponse response = responses.get(responseIndex);
        int answerIndex = indexOfAnswer(response.answers(), answerId);
        if (answerIndex < 0) {
            throw notFound("This answer was not found in the client response.");
        }
        ResponseAnswer current = response.answers().get(answerIndex);
        String currentDecision = current.decisionState() == null ? ResponseAnswer.DRAFT : current.decisionState();

        String targetDecision = switch (action) {
            case "REJECT" -> ResponseAnswer.REJECTED;
            case "REQUEST_CLARIFICATION" -> ResponseAnswer.CLARIFICATION_REQUESTED;
            case "SETTLE" -> ResponseAnswer.SETTLED;
            default -> ResponseAnswer.APPROVED;
        };
        // Idempotent repeated decisions return the stored result without a duplicate event or version.
        if (!"REVIEW".equals(action) && targetDecision.equals(currentDecision)) {
            if (!"REQUEST_CLARIFICATION".equals(action)
                    || oldQuestionExists(session, followUpIdFor(current.id()))) {
                return List.copyOf(responses);
            }
        }
        if (!"REVIEW".equals(action)) {
            validateTransition(action, currentDecision);
        }

        String reason = validateReasonForAction(action, request.reason());
        ResponseAnswerState state = request.state() != null ? request.state() : current.state();
        String rawInterpretation = request.interpretation() != null
                ? request.interpretation() : current.interpretation();
        String interpretation = validateInterpretation(rawInterpretation);
        String answerText = "";
        if (state != ResponseAnswerState.UNANSWERED) {
            String rawAnswer = request.answerText() != null ? request.answerText().trim() : current.answerText();
            if (rawAnswer == null || rawAnswer.isEmpty()) {
                throw invalid("answerText", "Add the client's answer text, copied from the client response.");
            }
            if (rawAnswer.length() > MAX_ANSWER) {
                throw invalid("answerText", "The answer text is too long. The limit is " + MAX_ANSWER + " characters.");
            }
            Optional<String> found = NormalizedSource.of(response.rawText()).find(rawAnswer);
            if (found.isEmpty()) {
                throw invalid("answerText", "The answer text must be copied from the client response.");
            }
            answerText = found.get();
        }
        boolean apply;
        if ("REJECT".equals(action) || "REQUEST_CLARIFICATION".equals(action)) {
            apply = false;
        } else if (request.applyToScope() != null) {
            apply = request.applyToScope();
        } else if ("REVIEW".equals(action)) {
            apply = false;
        } else {
            apply = ("APPROVE".equals(action) || "SETTLE".equals(action))
                    && state != ResponseAnswerState.UNANSWERED;
        }
        if (apply && state == ResponseAnswerState.UNANSWERED) {
            throw invalid("applyToScope", "An unanswered question cannot be added to the scope brief.");
        }

        String note = state == current.suggestedState()
                ? current.note()
                : "State set by the freelancer during review.";

        // Human review gate: only an applied, reviewed answer changes the requirements.
        AnalysisResult old = session.analysis();
        List<Requirement> requirements = new ArrayList<>(old.requirements());
        RequirementCategory category = ResponseReconciler.categoryFor(current.questionText());
        RequirementStatus status = state == ResponseAnswerState.FULLY_ANSWERED
                ? RequirementStatus.CONFIRMED : RequirementStatus.UNCLEAR;
        Evidence evidence = new Evidence(answerText, SourceType.CLIENT_RESPONSE,
                "response-" + response.round(), true, NOTE_VERIFIED_RESPONSE);

        String appliedId = current.appliedRequirementId();
        int appliedIndex = indexOfRequirement(requirements, appliedId);
        Requirement previous = appliedIndex >= 0 ? requirements.get(appliedIndex) : null;

        if (apply) {
            if (appliedIndex >= 0) {
                requirements.set(appliedIndex, new Requirement(
                        appliedId, category, interpretation, status, evidence,
                        ReviewState.EDITED_BY_FREELANCER, "", null, List.of()));
            } else {
                appliedId = nextRequirementId(requirements);
                requirements.add(new Requirement(
                        appliedId, category, interpretation, status, evidence,
                        ReviewState.EDITED_BY_FREELANCER, "", null, List.of()));
            }
        } else if (appliedIndex >= 0) {
            requirements.remove(appliedIndex);
            appliedId = null;
        }

        Instant now = Instant.now();
        ResponseAnswer reviewed = new ResponseAnswer(
                current.id(), current.questionId(), current.questionText(), answerText,
                state, current.suggestedState(), interpretation, note,
                current.relatedRequirementIds(), appliedId,
                targetDecision, reason == null ? current.decisionReason() : reason, now.toString());
        List<ResponseAnswer> answers = new ArrayList<>(response.answers());
        answers.set(answerIndex, reviewed);
        ClientResponse updatedResponse = new ClientResponse(
                response.id(), response.round(), response.receivedAt(), response.rawText(),
                response.engine(), List.copyOf(answers));
        List<ClientResponse> updatedResponses = new ArrayList<>(responses);
        updatedResponses.set(responseIndex, updatedResponse);

        // Adaptive follow-up: an unsettled answer creates one unapproved draft question.
        // It is never sent to the client until the freelancer reviews and approves it.
        List<ClarificationQuestion> questions = new ArrayList<>(old.questions());
        String followUpId = followUpIdFor(current.id());
        boolean wantsFollowUp = "REQUEST_CLARIFICATION".equals(action)
                || (!"REJECT".equals(action) && !"SETTLE".equals(action) && state != ResponseAnswerState.FULLY_ANSWERED);
        if ("REJECT".equals(action)
                || (!wantsFollowUp && state == ResponseAnswerState.FULLY_ANSWERED
                        && !"REQUEST_CLARIFICATION".equals(action))) {
            questions.removeIf(q -> q.id().equals(followUpId) && !q.approved());
        }
        if (wantsFollowUp
                && questions.size() < QuestionService.MAX_QUESTIONS
                && questions.stream().noneMatch(q -> q.id().equals(followUpId))) {
            ClarificationQuestion source = old.questions().stream()
                    .filter(q -> q.id().equals(current.questionId())).findFirst().orElse(null);
            String followReason = "REQUEST_CLARIFICATION".equals(action)
                    ? reason : ResponseReconciler.cap(
                            current.note() == null || current.note().isBlank()
                                    ? "The earlier answer did not fully settle this question." : current.note(),
                            MAX_REASON);
            String questionText = "REQUEST_CLARIFICATION".equals(action)
                    ? ResponseReconciler.cap("Please give more detail: " + current.questionText()
                            + " (" + reason + ")", 500)
                    : followUpText(state, current.questionText());
            questions.add(new ClarificationQuestion(
                    followUpId,
                    questionText,
                    followReason,
                    source != null ? source.priority() : Priority.HIGH,
                    "This follow-up resolves an answer that is not fully settled.",
                    source != null ? source.answerType() : AnswerType.FREE_TEXT,
                    source != null ? source.options() : List.of(),
                    source != null && source.allowOther(),
                    true,
                    appliedId != null ? List.of(appliedId) : current.relatedRequirementIds(),
                    false,
                    "FOLLOW_UP",
                    questions.size(),
                    current.questionId(),
                    ClarificationQuestion.DRAFT,
                    "REQUEST_CLARIFICATION".equals(action)
                            ? ResponseReconciler.cap("The reviewer asked for more detail: " + reason, 500)
                            : clientSafeWhy(state),
                    0));
        }
        if ("SETTLE".equals(action)) {
            for (int i = 0; i < questions.size(); i++) {
                ClarificationQuestion q = questions.get(i);
                if (q.id().equals(current.questionId())) {
                    questions.set(i, q.withLifecycle(ClarificationQuestion.SETTLED, q.roundNumber()));
                }
            }
        }

        AnalysisResult updatedAnalysis = new AnalysisResult(
                old.summary(), List.copyOf(requirements), old.ambiguities(), old.missingDecisions(),
                List.copyOf(questions), old.model(), old.generatedAt());
        ScopeEvent event;
        if (apply && previous == null) {
            event = ScopeEvents.of(ScopeEvent.REQUIREMENT_ADDED, "CLIENT_ANSWER", appliedId,
                    current.questionId(), null, interpretation,
                    "Client answer added requirement " + appliedId + ".");
        } else if (apply && previous != null) {
            event = ScopeEvents.of(ScopeEvent.REQUIREMENT_MODIFIED, "CLIENT_ANSWER", appliedId,
                    current.questionId(), previous.text(), interpretation,
                    "Client answer updated requirement " + appliedId + ".");
        } else if (!apply && previous != null) {
            event = ScopeEvents.of(ScopeEvent.REQUIREMENT_REMOVED, "CLIENT_ANSWER", appliedId,
                    current.questionId(), previous.text(), null,
                    "Client answer removed requirement " + appliedId + " from the scope.");
        } else {
            event = ScopeEvents.of(ScopeEvent.CLIENT_ANSWER, "CLIENT_ANSWER", null, current.questionId(),
                    null, null, "Reviewed client answer for " + current.questionId() + " as " + state + ".");
        }
        SessionState next = session.withAnalysisAndResponses(updatedAnalysis, List.copyOf(updatedResponses), now)
                .withEvent(event, now);
        if (!"REVIEW".equals(action)) {
            ScopeEvent decisionEvent = ScopeEvents.of(ScopeEvent.ANSWER_DECISION, "FREELANCER",
                    appliedId, current.questionId(), currentDecision, targetDecision,
                    "Reviewer " + action.replace('_', ' ').toLowerCase(java.util.Locale.ROOT)
                            + " for " + current.id()
                            + (reason == null ? "" : ": " + reason));
            next = next.withEvent(decisionEvent, now);
        }
        next = versionService.record(next, ScopeVersionService.ORIGIN_CLIENT, event.description(),
                current.questionId(), now);
        store.put(next);
        return List.copyOf(updatedResponses);
    }

    private static void validateTransition(String action, String currentDecision) {
        if (ResponseAnswer.SETTLED.equals(currentDecision)) {
            throw invalidTransition(currentDecision, "change it");
        }
        if (ResponseAnswer.REJECTED.equals(currentDecision)) {
            throw invalidTransition(currentDecision, "change it");
        }
        if ("SETTLE".equals(action) && ResponseAnswer.DRAFT.equals(currentDecision)) {
            throw invalidTransition(currentDecision,
                    "settle it. Approve the answer first, or request clarification");
        }
    }

    private static ApiException invalidTransition(String current, String what) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION",
                "This answer is in state " + current + ". You cannot " + what + " from this state.");
    }

    private static String validateReasonForAction(String action, String rawReason) {
        boolean required = "REJECT".equals(action) || "REQUEST_CLARIFICATION".equals(action)
                || "SETTLE".equals(action);
        String reason = rawReason == null ? "" : rawReason.trim();
        if (required && reason.length() < 3) {
            throw invalid("reason", "Add a reason of at least 3 characters for this decision.");
        }
        if (reason.length() > MAX_REASON) {
            throw invalid("reason", "The reason is too long. The limit is " + MAX_REASON + " characters.");
        }
        return reason.isEmpty() ? null : reason;
    }

    private static boolean oldQuestionExists(SessionState session, String questionId) {
        return session.analysis().questions().stream().anyMatch(q -> q.id().equals(questionId));
    }

    void validateResponseText(String responseText) {
        if (responseText == null || responseText.trim().isEmpty()) {
            throw invalid("responseText", "Paste the client response before reconciling.");
        }
        if (responseText.length() > MAX_RESPONSE) {
            throw invalid("responseText", "The response is too long. The limit is " + MAX_RESPONSE + " characters.");
        }
        if (CONTROL_CHARS.matcher(responseText).find()) {
            throw invalid("responseText", "The response contains unsupported control characters. Paste plain text.");
        }
    }

    private static List<ResponseAnswer> previousAnswers(List<ClientResponse> responses) {
        List<ResponseAnswer> out = new ArrayList<>();
        for (ClientResponse response : responses) {
            out.addAll(response.answers());
        }
        return out;
    }

    static String followUpIdFor(String answerId) {
        return "q-followup-" + answerId;
    }

    private static String clientSafeWhy(ResponseAnswerState state) {
        return switch (state) {
            case UNANSWERED -> "You did not answer this earlier. This follow-up asks for it again.";
            case AMBIGUOUS -> "Your earlier answer was unclear. This follow-up asks for one specific answer.";
            case CONFLICTING -> "Your earlier answer conflicts with the current scope. This follow-up confirms the right answer.";
            case PARTIALLY_ANSWERED -> "Your earlier answer was partial. This follow-up asks for the missing detail.";
            case FULLY_ANSWERED -> "This follow-up asks for one more detail.";
        };
    }

    private static String followUpText(ResponseAnswerState state, String questionText) {
        String q = questionText == null ? "" : questionText.trim();
        String lead = switch (state) {
            case UNANSWERED -> "You did not answer this earlier: ";
            case AMBIGUOUS -> "Your earlier answer was unclear. ";
            case CONFLICTING -> "Your earlier answer conflicts with the current scope. ";
            case PARTIALLY_ANSWERED -> "Your earlier answer was partial. ";
            case FULLY_ANSWERED -> "";
        };
        String ask = switch (state) {
            case UNANSWERED -> " Please answer it now.";
            case AMBIGUOUS -> " Please give one specific answer.";
            case CONFLICTING -> " Please confirm the correct answer.";
            case PARTIALLY_ANSWERED -> " Please add the missing detail.";
            case FULLY_ANSWERED -> "";
        };
        return ResponseReconciler.cap(lead + q + ask, 500);
    }

    private static String validateInterpretation(String value) {
        String v = value == null ? "" : value.trim();
        if (v.length() < 3) {
            throw invalid("interpretation", "Add a short interpretation of the answer (at least 3 characters).");
        }
        if (v.length() > MAX_INTERPRETATION) {
            throw invalid("interpretation", "The interpretation is too long. The limit is " + MAX_INTERPRETATION + " characters.");
        }
        return v;
    }

    private SessionState require(String sessionId) {
        return store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
    }

    private static int indexOfResponse(List<ClientResponse> responses, String responseId) {
        for (int i = 0; i < responses.size(); i++) {
            if (responses.get(i).id().equals(responseId)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfAnswer(List<ResponseAnswer> answers, String answerId) {
        for (int i = 0; i < answers.size(); i++) {
            if (answers.get(i).id().equals(answerId)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfRequirement(List<Requirement> requirements, String requirementId) {
        if (requirementId == null) {
            return -1;
        }
        for (int i = 0; i < requirements.size(); i++) {
            if (requirements.get(i).id().equals(requirementId)) {
                return i;
            }
        }
        return -1;
    }

    private static String nextRequirementId(List<Requirement> requirements) {
        int max = 0;
        for (Requirement requirement : requirements) {
            String id = requirement.id();
            if (id != null && id.startsWith("req-")) {
                try {
                    max = Math.max(max, Integer.parseInt(id.substring(4)));
                } catch (NumberFormatException ignored) {
                    // Non-numeric requirement ids do not affect the next number.
                }
            }
        }
        return "req-" + (max + 1);
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }

    private static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }
}
