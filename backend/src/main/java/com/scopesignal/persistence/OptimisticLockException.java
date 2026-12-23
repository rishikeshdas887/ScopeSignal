package com.scopesignal.persistence;

/** Thrown when a session save is older than the current database row. */
public class OptimisticLockException extends RuntimeException {
    public OptimisticLockException(String message) {
        super(message);
    }
}
