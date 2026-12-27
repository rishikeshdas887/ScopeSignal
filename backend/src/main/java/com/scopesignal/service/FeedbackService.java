package com.scopesignal.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.web.dto.FeedbackSubmitRequest;

/** Anonymous client satisfaction feedback. One submission per invitation, enforced by storage. */
@Service
public class FeedbackService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackService.class);
    static final int MAX_COMMENT = 1000;
    private static final Pattern CONTROL_CHARS =
            Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");
    private static final String MODERATED_MESSAGE =
            "Thank you for your feedback. It helps improve ScopeSignal.";

    private final ClientPortalService portalService;
    private final SessionRepository repository;
    private final String moderationKey;

    public FeedbackService(ClientPortalService portalService, SessionRepository repository,
                           @Value("${scopesignal.feedback.moderation-key:}") String moderationKey) {
        this.portalService = portalService;
        this.repository = repository;
        this.moderationKey = moderationKey == null ? "" : moderationKey;
    }

    public synchronized Map<String, String> submit(String token, FeedbackSubmitRequest request) {
        Invitation invitation = portalService.resolve(token);
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        if (Invitation.REVOKED.equals(status) || "EXPIRED".equals(status)) {
            throw new ApiException(HttpStatus.GONE, "INVITATION_CLOSED", "This invitation link is no longer active.");
        }
        if (!invitation.feedbackRequested() || invitation.briefPublishedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "FEEDBACK_NOT_REQUESTED",
                    "Feedback has not been requested for this project yet.");
        }
        if (repository.hasFeedback(invitation.id()) || invitation.feedbackSubmittedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_FEEDBACK",
                    "Feedback was already submitted for this invitation.");
        }
        if (request == null) {
            throw invalid("ratings", "Send your ratings.");
        }
        int clarity = rating(request.clarity(), "clarity");
        int usefulness = rating(request.usefulness(), "usefulness");
        int accuracy = rating(request.accuracy(), "accuracy");
        int overall = rating(request.overall(), "overall");
        String comment = request.comment() == null ? "" : request.comment().trim();
        if (comment.length() > MAX_COMMENT) {
            throw invalid("comment", "The comment is too long. The limit is " + MAX_COMMENT + " characters.");
        }
        if (CONTROL_CHARS.matcher(comment).find()) {
            throw invalid("comment", "The comment contains unsupported control characters.");
        }
        boolean consentPublic = Boolean.TRUE.equals(request.consentPublic()) && !comment.isEmpty();
        Feedback feedback = new Feedback(
                UUID.randomUUID().toString(), invitation.id(), invitation.sessionId(),
                clarity, usefulness, accuracy, overall,
                comment.isEmpty() ? null : comment, consentPublic, false, now.toString());
        Invitation completed = invitation.withFeedbackSubmittedAt(now);
        boolean saved = repository.saveFeedbackAndCompleteInvitation(completed, feedback);
        if (!saved) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_FEEDBACK",
                    "Feedback was already submitted for this invitation.");
        }
        return Map.of("status", "received", "message", MODERATED_MESSAGE);
    }

    /** Moderates a consented comment so it can appear anonymously in public insights. */
    public Map<String, String> moderate(String feedbackId, String key, boolean moderated) {
        if (moderationKey.isBlank() || key == null
                || !SessionTokens.constantTimeEquals(moderationKey, key)) {
            // Log the event only. Never log the supplied key or the feedback id.
            log.warn("Moderation access denied: missing or invalid moderation key");
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Moderation access was denied.");
        }
        Feedback feedback = repository.findFeedbackById(feedbackId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This feedback was not found."));
        if (moderated && (!feedback.consentPublic() || feedback.comment() == null || feedback.comment().isBlank())) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_PUBLIC_CONSENT",
                    "This comment did not consent to public display.");
        }
        repository.saveFeedback(feedback.withModerated(moderated));
        return Map.of("status", moderated ? "PUBLISHED" : "HIDDEN");
    }

    public List<Feedback> allFeedback() {
        return repository.listFeedback();
    }

    private static int rating(Integer value, String field) {
        if (value == null || value < 1 || value > 5) {
            throw invalid(field, "Choose a rating from 1 to 5.");
        }
        return value;
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
