package com.scopesignal.web;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.ai.AiExceptions.AiTimeoutException;
import com.scopesignal.ai.AiExceptions.AiUnavailableException;
import com.scopesignal.error.ApiException;
import com.scopesignal.error.RateLimitedException;
import com.scopesignal.persistence.OptimisticLockException;
import com.scopesignal.web.dto.ApiError;

/** Maps every error to the public error shape. Never logs request content. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(RateLimitedException.class)
    public ResponseEntity<Map<String, ApiError>> handleRateLimited(RateLimitedException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(e.retryAfterSeconds()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of("error", new ApiError(e.code(), e.getMessage(), e.fields())));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, ApiError>> handleApi(ApiException e) {
        return body(e.status(), e.code(), e.getMessage(), e.fields());
    }

    @ExceptionHandler(OptimisticLockException.class)
    public ResponseEntity<Map<String, ApiError>> handleConcurrentUpdate(OptimisticLockException e) {
        log.warn("Concurrent session update rejected");
        return body(HttpStatus.CONFLICT, "CONCURRENT_UPDATE",
                "This session changed in another request. Reload the session and try again.", Map.of());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<Map<String, ApiError>> handleNotFound(Exception e) {
        return body(HttpStatus.NOT_FOUND, "NOT_FOUND", "This API path was not found.", Map.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, ApiError>> handleUnreadable(HttpMessageNotReadableException e) {
        if (causedByPayloadTooLarge(e)) {
            return payloadTooLarge();
        }
        return body(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                "The request body is not valid JSON for this endpoint.", Map.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, ApiError>> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "VALIDATION_FAILED",
                "Send the request as application/json.", Map.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, ApiError>> handleMethod(HttpRequestMethodNotSupportedException e) {
        return body(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED",
                "This method is not supported for this path.", Map.of());
    }

    @ExceptionHandler(AiTimeoutException.class)
    public ResponseEntity<Map<String, ApiError>> handleAiTimeout(AiTimeoutException e) {
        log.warn("AI call timed out");
        return body(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT", e.getMessage(), Map.of());
    }

    @ExceptionHandler(AiUnavailableException.class)
    public ResponseEntity<Map<String, ApiError>> handleAiUnavailable(AiUnavailableException e) {
        log.warn("AI service unavailable");
        return body(HttpStatus.BAD_GATEWAY, "AI_UNAVAILABLE", e.getMessage(), Map.of());
    }

    @ExceptionHandler(AiInvalidOutputException.class)
    public ResponseEntity<Map<String, ApiError>> handleAiInvalid(AiInvalidOutputException e) {
        log.warn("AI output rejected by schema check");
        return body(HttpStatus.BAD_GATEWAY, "AI_INVALID_OUTPUT", e.getMessage(), Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, ApiError>> handleUnexpected(Exception e) {
        if (causedByPayloadTooLarge(e)) {
            return payloadTooLarge();
        }
        // Log the type only. Messages can contain user text.
        log.error("Unexpected error: {}", e.getClass().getName());
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL",
                "Something went wrong on the server. Please try again.", Map.of());
    }

    private static boolean causedByPayloadTooLarge(Throwable error) {
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof RequestSizeFilter.PayloadTooLargeException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static ResponseEntity<Map<String, ApiError>> payloadTooLarge() {
        return body(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE",
                "The request body is too large. The limit is 64 KB.", Map.of());
    }

    private static ResponseEntity<Map<String, ApiError>> body(
            HttpStatus status, String code, String message, Map<String, String> fields) {
        return ResponseEntity.status(status).body(Map.of("error", new ApiError(code, message, fields)));
    }
}
