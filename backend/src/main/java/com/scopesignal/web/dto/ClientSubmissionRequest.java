package com.scopesignal.web.dto;

import java.util.List;

/** Answers for one invitation round. roundNumber is optional for older clients. */
public record ClientSubmissionRequest(List<ClientAnswerInput> answers, Integer roundNumber) {

    public ClientSubmissionRequest(List<ClientAnswerInput> answers) {
        this(answers, null);
    }
}
