package com.scopesignal.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** One round in the client's timeline. Answers are the client's own submitted answers only. */
public record ClientRoundView(
        int roundNumber,
        String status,
        int answeredCount,
        int questionCount,
        List<ClientQuestion> questions,
        Map<String, String> answers,
        Instant publishedAt,
        Instant submittedAt) {

    public ClientRoundView {
        questions = questions == null ? List.of() : List.copyOf(questions);
        answers = answers == null ? Map.of() : Map.copyOf(answers);
    }
}
