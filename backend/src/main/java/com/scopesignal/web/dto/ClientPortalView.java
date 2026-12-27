package com.scopesignal.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ClientPortalView(
        String status,
        Instant expiresAt,
        String introduction,
        String projectTitle,
        List<ClientQuestion> questions,
        boolean alreadyResponded,
        ClientBrief brief,
        boolean feedbackRequested,
        boolean feedbackSubmitted,
        String privacyNotice,
        int currentRound,
        int totalRounds,
        List<ClientRoundView> rounds,
        Map<String, String> draftAnswers,
        long draftVersion,
        int answeredCount,
        int totalQuestions,
        boolean draftRestored) {

    public ClientPortalView {
        questions = questions == null ? List.of() : List.copyOf(questions);
        rounds = rounds == null ? List.of() : List.copyOf(rounds);
        draftAnswers = draftAnswers == null ? Map.of() : Map.copyOf(draftAnswers);
    }
}
