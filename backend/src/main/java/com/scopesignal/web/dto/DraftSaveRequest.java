package com.scopesignal.web.dto;

import java.util.List;

/** Autosave request for the current invitation round. draftVersion 0 starts a new draft. */
public record DraftSaveRequest(Integer roundNumber, List<ClientAnswerInput> answers, Long draftVersion) {
}
