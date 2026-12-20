package com.scopesignal.web.dto;

/** One client answer mapped to a stable approved question id. */
public record ResponseAnswerInput(String questionId, String answerText) {
}
