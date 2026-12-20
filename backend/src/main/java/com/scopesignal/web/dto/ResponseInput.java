package com.scopesignal.web.dto;

import java.util.List;

/**
 * Raw client response text, plus optional explicit answers keyed by question id.
 * When answers are provided, only those mappings are used.
 */
public record ResponseInput(String responseText, List<ResponseAnswerInput> answers) {
}
