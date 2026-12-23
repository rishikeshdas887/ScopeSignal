package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.web.dto.ClientAnswerInput;
import com.scopesignal.web.dto.ClientBrief;
import com.scopesignal.web.dto.ClientPortalView;
import com.scopesignal.web.dto.ClientQuestion;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;

/**
 * Public client portal. A portal token can only read approved questions, the
 * published brief and submit one response for its own invitation. It can never
 * read or change the freelancer's session.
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
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        if (Invitation.REVOKED.equals(status)) {
            throw closed(HttpStatus.GONE, "INVITATION_REVOKED",
                    "This invitation link was revoked by the project owner.");
        }
        if ("EXPIRED".equals(status)) {
            throw closed(HttpStatus.GONE, "INVITATION_EXPIRED", "This invitation link has expired.");
        }
        SessionState session = store.get(invitation.sessionId()).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This project is no longer available."));
        List<ClientQuestion> questions = session.analysis().questions().stream()
                .filter(ClarificationQuestion::approved)
                .map(ClientQuestion::of)
                .toList();
        ClientBrief brief = null;
        String projectTitle = "Project scope clarification";
        if (invitation.briefPublishedAt() != null) {
            ScopeBrief published = briefService.getBrief(session.id());
            brief = ClientBrief.of(published);
            projectTitle = published.projectTitle();
        }
        boolean feedbackRequested = invitation.feedbackRequested() && invitation.briefPublishedAt() != null;
        return new ClientPortalView(
                status,
                invitation.expiresAt(),
                INTRODUCTION,
                projectTitle,
                questions,
                invitation.respondedAt() != null,
                brief,
                feedbackRequested,
                repository.hasFeedback(invitation.id()),
                PRIVACY_NOTICE);
    }

    /** Submits the client's answers through the existing reconciliation service. */
    public synchronized Map<String, String> submitResponse(String token, ClientSubmissionRequest request) {
        Invitation invitation = resolveOpenForResponse(token);
        SessionState session = store.get(invitation.sessionId()).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This project is no longer available."));
        List<ClarificationQuestion> approved = session.analysis().questions().stream()
                .filter(ClarificationQuestion::approved)
                .toList();
        if (approved.isEmpty()) {
            throw invalid("questions", "There are no questions available for this invitation.");
        }
        if (request == null || request.answers() == null || request.answers().isEmpty()) {
            throw invalid("answers", "Answer at least one question before you submit.");
        }
        if (request.answers().size() > MAX_ANSWERS) {
            throw invalid("answers", "Too many answers were sent.");
        }
        Map<String, String> byQuestion = new java.util.LinkedHashMap<>();
        Set<String> approvedIds = new HashSet<>();
        for (ClarificationQuestion q : approved) {
            approvedIds.add(q.id());
        }
        for (ClientAnswerInput input : request.answers()) {
            if (input == null || input.questionId() == null || !approvedIds.contains(input.questionId())) {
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
        if (byQuestion.isEmpty()) {
            throw invalid("answers", "Answer at least one question before you submit.");
        }
        List<String> rawParts = new ArrayList<>();
        List<ResponseAnswerInput> inputs = new ArrayList<>();
        for (ClarificationQuestion q : approved) {
            String answer = byQuestion.get(q.id());
            if (answer != null) {
                rawParts.add(answer);
                inputs.add(new ResponseAnswerInput(q.id(), answer));
            }
        }
        String rawText = String.join("\n\n", rawParts);
        SessionState updatedSession = responseService.addResponseState(session, rawText, inputs);
        Instant now = Instant.now();
        Invitation completed = invitation.withRespondedAt(now);
        repository.saveSessionAndInvitation(updatedSession, completed);
        return Map.of(
                "status", "received",
                "message", "Thank you. Your answers were sent to the project team for review.",
                "submittedAt", now.toString());
    }

    boolean invitationHasFeedback(String invitationId) {
        return repository.hasFeedback(invitationId);
    }

    Invitation resolveOpenForResponse(String token) {
        Invitation invitation = resolve(token);
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        if (Invitation.REVOKED.equals(status)) {
            throw closed(HttpStatus.GONE, "INVITATION_REVOKED",
                    "This invitation link was revoked by the project owner.");
        }
        if ("EXPIRED".equals(status)) {
            throw closed(HttpStatus.GONE, "INVITATION_EXPIRED", "This invitation link has expired.");
        }
        if (Invitation.COMPLETED.equals(status)) {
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

    private static ApiException invalidToken() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This invitation link is not valid.");
    }

    private static ApiException closed(HttpStatus status, String code, String message) {
        return new ApiException(status, code, message);
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
