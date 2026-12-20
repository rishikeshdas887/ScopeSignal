package com.scopesignal.ai;

/** AI failure types. Messages are safe to show to users and never contain request text. */
public final class AiExceptions {

    private AiExceptions() {
    }

    /** Upstream AI service is unreachable or returned an error status. */
    public static class AiUnavailableException extends RuntimeException {
        public AiUnavailableException(String message) {
            super(message);
        }
    }

    /** Upstream AI service did not answer within the timeout, or was busy. */
    public static class AiTimeoutException extends RuntimeException {
        public AiTimeoutException(String message) {
            super(message);
        }
    }

    /** The model output was not JSON, or did not match the required schema. */
    public static class AiInvalidOutputException extends RuntimeException {
        public AiInvalidOutputException(String message) {
            super(message);
        }
    }
}
