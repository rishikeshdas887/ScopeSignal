package com.scopesignal.web.dto;

import java.util.List;

public record QuestionUpdateRequest(List<QuestionInput> questions) {
}
