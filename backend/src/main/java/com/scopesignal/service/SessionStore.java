package com.scopesignal.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.scopesignal.model.SessionState;

/** In-memory session store with idle expiry and a size cap. */
@Component
public class SessionStore {

    static final Duration DEFAULT_TTL = Duration.ofHours(2);
    static final int DEFAULT_MAX = 100;
    private static final Pattern SESSION_ID =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();
    private final Duration ttl;
    private final int maxSessions;

    @Autowired
    public SessionStore() {
        this(DEFAULT_TTL, DEFAULT_MAX);
    }

    SessionStore(Duration ttl, int maxSessions) {
        this.ttl = ttl;
        this.maxSessions = maxSessions;
    }

    public synchronized void put(SessionState session) {
        evictExpired();
        if (!sessions.containsKey(session.id()) && sessions.size() >= maxSessions) {
            sessions.values().stream()
                    .min(Comparator.comparing(SessionState::createdAt))
                    .ifPresent(oldest -> sessions.remove(oldest.id()));
        }
        sessions.put(session.id(), session);
    }

    public synchronized Optional<SessionState> get(String id) {
        evictExpired();
        if (id == null || !SESSION_ID.matcher(id).matches()) {
            return Optional.empty();
        }
        return Optional.ofNullable(sessions.get(id));
    }

    private void evictExpired() {
        Instant cutoff = Instant.now().minus(ttl);
        sessions.values().removeIf(s -> s.updatedAt().isBefore(cutoff));
    }
}
