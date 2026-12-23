package com.scopesignal.persistence;

/** Reports the active storage mode. "memory" means data is not permanent. */
public record PersistenceInfo(String mode) {
    public boolean persistent() {
        return "postgres".equals(mode);
    }
}
