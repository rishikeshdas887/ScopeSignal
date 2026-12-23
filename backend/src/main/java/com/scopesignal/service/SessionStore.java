package com.scopesignal.service;

import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.InMemorySessionRepository;
import com.scopesignal.persistence.SessionRepository;

/** Facade used by services for session storage. Backed by PostgreSQL when configured, else memory. */
@Component
public class SessionStore {

    private final SessionRepository repository;

    /** In-memory store for unit tests. */
    public SessionStore() {
        this(new InMemorySessionRepository());
    }

    @Autowired
    public SessionStore(SessionRepository repository) {
        this.repository = repository;
    }

    public void put(SessionState session) {
        repository.saveSession(session);
    }

    public Optional<SessionState> get(String id) {
        return repository.findSession(id);
    }

    public SessionRepository repository() {
        return repository;
    }
}
