package com.scopesignal.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Server-persisted client answer draft for one invitation round. Only question ids and answer text are stored. */
public record InvitationDraft(
        String invitationId,
        int roundNumber,
        Map<String, String> answers,
        long version,
        Instant updatedAt) {

    public InvitationDraft {
        answers = answers == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(answers));
    }
}
