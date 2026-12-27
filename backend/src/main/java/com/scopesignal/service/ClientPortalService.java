package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationDraft;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.OptimisticLockException;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.web.dto.ClientAnswerInput;
import com.scopesignal.web.dto.ClientBrief;
import com.scopesignal.web.dto.ClientDraftView;
import com.scopesignal.web.dto.ClientPortalView;
import com.scopesignal.web.dto.ClientQuestion;
import com.scopesignal.web.dto.ClientRoundView;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.DraftSaveRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;

/**
 * Public client portal. A portal token can only read the published questions of
 * its own invitation rounds, save its own draft, and submit one response per round.
 * It can never read or change the freelancer's session.
 */
@Service
public class ClientPortalService {

    static final String PRIVACY_NOTICE = "We do not ask for your name, email or phone number. "
            + "Your answers are shared only with the person who sent this link.";
    static final String INTRODUCTION = "You received this link because a project team wants to clarify "
            + "the requirements for your project before work starts. Answer the questions you can. "
            + "You do not need an account.";
    private static final int MAX_ANSWERS = 40;
    private static final int MAX_ANSWER = 2000;
    private static final Pattern CONTROL_CHARS =
            Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");

    private final SessionStore store;
    private final SessionRepository repository;
    private final ResponseService responseService;
    private final BriefService briefService;

    public ClientPortalService(SessionStore store, SessionRepository repository,
                               ResponseService responseService, BriefService briefService) {
        this.store = store;
        this.repository = repository;
        this.responseService = responseService;
        this.briefService = briefService;
    }

    public ClientPortalView getPortal(String token) {
        Invitation invitation = resolve(token);
        denyIfClosed(invitation);
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        SessionState session = requireSession(invitation.sessionId());
        RoundContext ctx = roundContext(invitation, session);
        List<ClientQuestion> questions = ctx.currentQuestions().stream().map(ClientQuestion::of).toList();

        InvitationDraft draft = ctx.openRound() == null ? null
                : repository.findDraft(invitation.id())
                        .filter(d -> d.roundNumber() == ctx.currentRound())
                        .orElse(null);
        Map<String, String> draftAnswers = draft == null ? Map.of() : filterToQuestions(draft.answers(), questions);
        boolean alreadyResponded = ctx.openRound() == null;
        int answeredCount;
        if (ctx.openRound() != null) {
            answeredCount = draftAnswers.size();
        } else {
            answeredCount = latestAnswers(session, ctx.currentRound(), questions).size();
        }

        ClientBrief brief = null;
        String projectTitle = "Project scope clarification";
        if (invitation.briefPublishedAt() != null) {
            ScopeBrief published = briefService.getBrief(session.id());
            brief = ClientBrief.of(published);
            projectTitle = published.projectTitle();
        }
        boolean feedbackRequested = invitation.feedbackRequested() && invitation.briefPublishedAt() != null;
        return new ClientPortalView(
                alreadyResponded && Invitation.ACTIVE.equals(status) ? Invitation.COMPLETED : status,
                invitation.expiresAt(),
                INTRODUCTION,
                projectTitle,
                questions,
                alreadyResponded,
                brief,
                feedbackRequested,
                repository.hasFeedback(invitation.id()),
                PRIVACY_NOTICE,
                ctx.currentRound(),
                ctx.rounds().size(),
                roundViews(invitation, session, ctx, draftAnswers),
                draftAnswers,
                draft == null ? 0 : draft.version(),
                answeredCount,
                questions.size(),
                !draftAnswers.isEmpty());
    }

    /** Autosaves a draft for the open round with optimistic concurrency. */
    public synchronized ClientDraftView saveDraft(String token, DraftSaveRequest request) {
        Invitation invitation = resolveOpenForResponse(token);
        if (request == null) {
            throw invalid("answers", "Send the draft answers.");
        }
        SessionState session = requireSession(invitation.sessionId());
        RoundContext ctx = roundContext(invitation, session);
        if (ctx.openRound() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_COMPLETED",
                    "The answers for this round were already submitted.");
        }
        if (request.roundNumber() != null && request.roundNumber() != ctx.currentRound()) {
            throw new ApiException(HttpStatus.CONFLICT, "ROUND_CHANGED",
                    "A different round is open now. Reload the page to get the current questions.");
        }
        List<ClarificationQuestion> roundQuestions = ctx.currentQuestions();
        Map<String, String> cleaned = validateAnswers(request.answers(), roundQuestions, true);
        long expectedVersion = request.draftVersion() == null ? 0 : request.draftVersion();
        if (expectedVersion < 0) {
            throw invalid("draftVersion", "The draft version is not valid.");
        }
        InvitationDraft existing = repository.findDraft(invitation.id())
                .filter(d -> d.roundNumber() == ctx.currentRound())
                .orElse(null);
        long currentVersion = existing == null ? 0 : existing.version();
        if (expectedVersion != currentVersion) {
            throw draftConflict();
        }
        Instant now = Instant.now();
        if (existing != null && existing.answers().equals(cleaned)) {
            return new ClientDraftView("saved", ctx.currentRound(), existing.answers(), existing.version(),
                    existing.updatedAt());
        }
        InvitationDraft candidate = new InvitationDraft(
                invitation.id(), ctx.currentRound(), cleaned, 0, now);
        InvitationAuditEvent event = audit(
                invitation.id(), existing == null ? InvitationAuditEvent.DRAFT_CREATED
                        : InvitationAuditEvent.DRAFT_UPDATED,
                ctx.currentRound(), "CLIENT",
                "Draft saved with " + cleaned.size() + " answer(s).", now);
        try {
            InvitationDraft saved = repository.saveDraft(candidate, expectedVersion, event);
            return new ClientDraftView("saved", saved.roundNumber(), saved.answers(), saved.version(),
                    saved.updatedAt());
        } catch (OptimisticLockException e) {
            throw draftConflict();
        }
    }

    /** Submits the client's answers for the open round through the existing reconciliation service. */
    public synchronized Map<String, String> submitResponse(String token, ClientSubmissionRequest request) {
        Invitation invitation = resolveOpenForResponse(token);
        SessionState session = requireSession(invitation.sessionId());
        RoundContext ctx = roundContext(invitation, session);
        if (ctx.openRound() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_COMPLETED",
                    "The answers for this invitation were already submitted.");
        }
        if (request != null && request.roundNumber() != null && request.roundNumber() != ctx.currentRound()) {
            throw new ApiException(HttpStatus.CONFLICT, "ROUND_CHANGED",
                    "A different round is open now. Reload the page to get the current questions.");
        }
        List<ClarificationQuestion> roundQuestions = ctx.currentQuestions();
        if (roundQuestions.isEmpty()) {
            throw invalid("questions", "There are no questions available for this invitation.");
        }
        if (request == null || request.answers() == null || request.answers().isEmpty()) {
            throw invalid("answers", "Answer at least one question before you submit.");
        }
        Map<String, String> byQuestion = validateAnswers(request.answers(), roundQuestions, false);
        if (byQuestion.isEmpty()) {
            throw invalid("answers", "Answer at least one question before you submit.");
        }
        List<String> rawParts = new ArrayList<>();
        List<ResponseAnswerInput> inputs = new ArrayList<>();
        for (ClarificationQuestion q : roundQuestions) {
            String answer = byQuestion.get(q.id());
            if (answer != null) {
                rawParts.add(answer);
                inputs.add(new ResponseAnswerInput(q.id(), answer));
            }
        }
        String rawText = String.join("\n\n", rawParts);
        Instant now = Instant.now();
        SessionState updatedSession = responseService.addResponseState(session, rawText, inputs, roundQuestions);
        List<ClientResponse> allResponses = updatedSession.responses();
        if (!allResponses.isEmpty()) {
            updatedSession = responseService.withDeterministicFollowUps(updatedSession,
                    allResponses.get(allResponses.size() - 1).answers());
        }
        updatedSession = markRoundQuestions(updatedSession, roundQuestions, ClarificationQuestion.ANSWERED,
                ctx.currentRound(), now);

        InvitationRound answeredRound = ctx.openRound();
        if (ctx.synthetic() || answeredRound.id().startsWith("legacy-")) {
            answeredRound = new InvitationRound(UUID.randomUUID().toString(), invitation.id(),
                    ctx.currentRound(), roundQuestions.stream().map(ClarificationQuestion::id).toList(),
                    InvitationRound.ANSWERED, invitation.createdAt(), invitation.createdAt(), now);
        } else {
            answeredRound = answeredRound.withStatus(InvitationRound.ANSWERED, now);
        }
        Invitation completed = invitation.withRespondedAt(now);
        InvitationAuditEvent event = audit(invitation.id(), InvitationAuditEvent.SUBMITTED,
                ctx.currentRound(), "CLIENT",
                "Round " + ctx.currentRound() + " submitted with " + inputs.size() + " answer(s).", now);
        try {
            repository.saveSubmission(updatedSession, completed, answeredRound, event);
        } catch (OptimisticLockException e) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_COMPLETED",
                    "The answers for this round were already submitted.");
        }
        return Map.of(
                "status", "received",
                "message", "Thank you. Your answers were sent to the project team for review.",
                "roundNumber", String.valueOf(ctx.currentRound()),
                "submittedAt", now.toString());
    }

    boolean invitationHasFeedback(String invitationId) {
        return repository.hasFeedback(invitationId);
    }

    Invitation resolveOpenForResponse(String token) {
        Invitation invitation = resolve(token);
        denyIfClosed(invitation);
        Instant now = Instant.now();
        if (!Invitation.ACTIVE.equals(invitation.effectiveStatus(now))) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_COMPLETED",
                    "The answers for this invitation were already submitted.");
        }
        return invitation;
    }

    Invitation resolve(String token) {
        if (token == null || token.length() < 20 || token.length() > 200) {
            throw invalidToken();
        }
        return repository.findInvitationByTokenHash(SessionTokens.hashToken(token))
                .orElseThrow(ClientPortalService::invalidToken);
    }

    /** Denies revoked or expired invitations before any draft or question data is read. */
    private void denyIfClosed(Invitation invitation) {
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        if (Invitation.REVOKED.equals(status)) {
            throw closed(HttpStatus.GONE, "INVITATION_REVOKED",
                    "This invitation link was revoked by the project owner.");
        }
        if ("EXPIRED".equals(status)) {
            if (!repository.hasAuditEvent(invitation.id(), InvitationAuditEvent.EXPIRED)) {
                repository.deleteDraft(invitation.id());
                repository.addAuditEvent(audit(invitation.id(), InvitationAuditEvent.EXPIRED,
                        latestRoundNumber(invitation.id()), "SYSTEM",
                        "Invitation expired. Draft answers were removed.", now));
            } else {
                repository.deleteDraft(invitation.id());
            }
            throw closed(HttpStatus.GONE, "INVITATION_EXPIRED", "This invitation link has expired.");
        }
    }

    private SessionState requireSession(String sessionId) {
        return store.get(sessionId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This project is no longer available."));
    }

    private RoundContext roundContext(Invitation invitation, SessionState session) {
        List<InvitationRound> persisted = repository.findRounds(invitation.id());
        List<ClarificationQuestion> all = session.analysis().questions();
        Map<String, ClarificationQuestion> byId = new HashMap<>();
        for (ClarificationQuestion q : all) {
            byId.put(q.id(), q);
        }
        if (persisted.isEmpty()) {
            List<ClarificationQuestion> approved = all.stream()
                    .filter(ClarificationQuestion::approved)
                    .sorted(Comparator.comparingInt(ClarificationQuestion::order))
                    .toList();
            List<String> baseIds = approved.stream()
                    .filter(q -> !InvitationService.isFollowUp(q))
                    .map(ClarificationQuestion::id)
                    .toList();
            if (baseIds.isEmpty()) {
                baseIds = approved.stream().map(ClarificationQuestion::id).toList();
            }
            String status = invitation.respondedAt() != null ? InvitationRound.ANSWERED : InvitationRound.OPEN;
            InvitationRound synthetic = new InvitationRound(
                    "legacy-" + invitation.id(), invitation.id(), 1, baseIds, status,
                    invitation.createdAt(), invitation.createdAt(), invitation.respondedAt());
            List<ClarificationQuestion> questions = questionsFor(synthetic, byId,
                    InvitationRound.OPEN.equals(synthetic.status()));
            return new RoundContext(1, List.of(synthetic), synthetic, questions, true);
        }
        List<InvitationRound> sorted = persisted.stream()
                .sorted(Comparator.comparingInt(InvitationRound::roundNumber))
                .toList();
        InvitationRound latest = sorted.get(sorted.size() - 1);
        InvitationRound open = null;
        for (InvitationRound round : sorted) {
            if (InvitationRound.OPEN.equals(round.status())) {
                open = round;
            }
        }
        InvitationRound current = open != null ? open : latest;
        List<ClarificationQuestion> questions = questionsFor(current, byId,
                InvitationRound.OPEN.equals(current.status()));
        return new RoundContext(current.roundNumber(), sorted, open, questions, false);
    }

    /**
     * Only approved questions are shared in an open round, even after the round was published.
     * Rounds the client already submitted keep their question history for answers they saw.
     */
    private static List<ClarificationQuestion> questionsFor(InvitationRound round,
                                                             Map<String, ClarificationQuestion> byId,
                                                             boolean approvedOnly) {
        List<ClarificationQuestion> out = new ArrayList<>();
        for (String id : round.questionIds()) {
            ClarificationQuestion q = byId.get(id);
            if (q != null && (!approvedOnly || q.approved())) {
                out.add(q);
            }
        }
        out.sort(Comparator.comparingInt(ClarificationQuestion::order));
        return List.copyOf(out);
    }

    private static SessionState markRoundQuestions(SessionState session, List<ClarificationQuestion> roundQuestions,
                                                   String lifecycle, int roundNumber, Instant now) {
        Set<String> ids = new HashSet<>();
        for (ClarificationQuestion q : roundQuestions) {
            ids.add(q.id());
        }
        AnalysisResult old = session.analysis();
        List<ClarificationQuestion> questions = new ArrayList<>();
        for (ClarificationQuestion q : old.questions()) {
            questions.add(ids.contains(q.id()) ? q.withLifecycle(lifecycle, roundNumber) : q);
        }
        AnalysisResult updated = new AnalysisResult(
                old.summary(), old.requirements(), old.ambiguities(), old.missingDecisions(),
                List.copyOf(questions), old.model(), old.generatedAt());
        return session.withAnalysis(updated, now);
    }

    private List<ClientRoundView> roundViews(Invitation invitation, SessionState session, RoundContext ctx,
                                             Map<String, String> openDraft) {
        Map<String, ClarificationQuestion> byId = new HashMap<>();
        for (ClarificationQuestion q : session.analysis().questions()) {
            byId.put(q.id(), q);
        }
        List<ClientRoundView> views = new ArrayList<>();
        for (InvitationRound round : ctx.rounds()) {
            List<ClarificationQuestion> qs = questionsFor(round, byId,
                    InvitationRound.OPEN.equals(round.status()));
            List<ClientQuestion> clientQuestions = qs.stream().map(ClientQuestion::of).toList();
            Map<String, String> answers;
            if (InvitationRound.OPEN.equals(round.status()) && ctx.openRound() != null) {
                answers = filterToQuestions(openDraft, clientQuestions);
            } else {
                answers = latestAnswers(session, round.roundNumber(), clientQuestions);
            }
            views.add(new ClientRoundView(
                    round.roundNumber(), round.status(), answers.size(), clientQuestions.size(),
                    clientQuestions, answers, round.publishedAt(), round.submittedAt()));
        }
        return List.copyOf(views);
    }

    private static Map<String, String> latestAnswers(SessionState session, int roundNumber,
                                                     List<ClientQuestion> questions) {
        Set<String> allowed = new HashSet<>();
        for (ClientQuestion q : questions) {
            allowed.add(q.id());
        }
        ClientResponse chosen = null;
        for (ClientResponse response : session.responses()) {
            if (response.round() == roundNumber) {
                chosen = response;
            }
        }
        if (chosen == null) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (ResponseAnswer answer : chosen.answers()) {
            if (allowed.contains(answer.questionId()) && answer.answerText() != null
                    && !answer.answerText().isBlank()) {
                out.put(answer.questionId(), answer.answerText());
            }
        }
        return Map.copyOf(out);
    }

    private static Map<String, String> filterToQuestions(Map<String, String> values, List<ClientQuestion> questions) {
        Set<String> allowed = new HashSet<>();
        for (ClientQuestion q : questions) {
            allowed.add(q.id());
        }
        Map<String, String> out = new LinkedHashMap<>();
        if (values != null) {
            for (Map.Entry<String, String> entry : values.entrySet()) {
                if (allowed.contains(entry.getKey()) && entry.getValue() != null && !entry.getValue().isBlank()) {
                    out.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return Map.copyOf(out);
    }

    private static Map<String, String> validateAnswers(List<ClientAnswerInput> answers,
                                                       List<ClarificationQuestion> roundQuestions,
                                                       boolean allowEmpty) {
        if (answers == null) {
            return Map.of();
        }
        if (answers.size() > MAX_ANSWERS) {
            throw invalid("answers", "Too many answers were sent.");
        }
        Set<String> validIds = new HashSet<>();
        for (ClarificationQuestion q : roundQuestions) {
            validIds.add(q.id());
        }
        Map<String, String> byQuestion = new LinkedHashMap<>();
        for (ClientAnswerInput input : answers) {
            if (input == null || input.questionId() == null || !validIds.contains(input.questionId())) {
                throw invalid("answers", "One of the answers does not match an approved question.");
            }
            if (byQuestion.containsKey(input.questionId())) {
                throw invalid("answers", "Each question can be answered only once.");
            }
            String text = input.answerText() == null ? "" : input.answerText().trim();
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > MAX_ANSWER) {
                throw invalid("answers", "An answer is too long. The limit is " + MAX_ANSWER + " characters.");
            }
            if (CONTROL_CHARS.matcher(text).find()) {
                throw invalid("answers", "An answer contains unsupported control characters.");
            }
            byQuestion.put(input.questionId(), text);
        }
        if (!allowEmpty && byQuestion.isEmpty()) {
            throw invalid("answers", "Answer at least one question before you submit.");
        }
        return byQuestion;
    }

    private int latestRoundNumber(String invitationId) {
        int max = 1;
        for (InvitationRound round : repository.findRounds(invitationId)) {
            max = Math.max(max, round.roundNumber());
        }
        return max;
    }

    private static InvitationAuditEvent audit(String invitationId, String type, Integer round, String actor,
                                              String detail, Instant now) {
        return new InvitationAuditEvent(UUID.randomUUID().toString(), invitationId, type, round, actor,
                detail, now);
    }

    private static ApiException draftConflict() {
        return new ApiException(HttpStatus.CONFLICT, "DRAFT_CONFLICT",
                "This draft was saved in another tab or on another device. Reload to get the latest draft "
                        + "before you save again.");
    }

    private static ApiException invalidToken() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This invitation link is not valid.");
    }

    private static ApiException closed(HttpStatus status, String code, String message) {
        return new ApiException(status, code, message);
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }

    private record RoundContext(int currentRound, List<InvitationRound> rounds, InvitationRound openRound,
                                List<ClarificationQuestion> currentQuestions, boolean synthetic) {
    }
}
