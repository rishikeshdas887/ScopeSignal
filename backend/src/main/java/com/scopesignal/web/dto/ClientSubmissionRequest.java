package com.scopesignal.web.dto;

import java.util.List;

public record ClientSubmissionRequest(List<ClientAnswerInput> answers) {
}
