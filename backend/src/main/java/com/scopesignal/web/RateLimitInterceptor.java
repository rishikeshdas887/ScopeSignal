package com.scopesignal.web;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import com.scopesignal.error.RateLimitedException;
import com.scopesignal.service.RateLimiter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rate limits on /api. Limits are in memory and apply per backend process.
 *
 * - POST /api/analyses (the expensive AI call): per client.
 * - Other API calls: per client.
 * - Session changes (non-GET under /api/analyses/{id}): per session.
 *
 * Health checks and CORS preflight requests are not limited. When the backend
 * runs behind a reverse proxy, set trust-forwarded-headers=true and make sure
 * the proxy overwrites X-Forwarded-For.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;
    private final int analysisLimit;
    private final Duration analysisWindow;
    private final int clientLimit;
    private final Duration clientWindow;
    private final int sessionWriteLimit;
    private final Duration sessionWriteWindow;
    private final boolean trustForwardedHeaders;

    @Autowired
    public RateLimitInterceptor(
            @Value("${scopesignal.rate-limit.analysis-limit:5}") int analysisLimit,
            @Value("${scopesignal.rate-limit.analysis-window-seconds:60}") long analysisWindowSeconds,
            @Value("${scopesignal.rate-limit.client-limit:120}") int clientLimit,
            @Value("${scopesignal.rate-limit.client-window-seconds:60}") long clientWindowSeconds,
            @Value("${scopesignal.rate-limit.session-write-limit:40}") int sessionWriteLimit,
            @Value("${scopesignal.rate-limit.session-write-window-seconds:60}") long sessionWriteWindowSeconds,
            @Value("${scopesignal.rate-limit.trust-forwarded-headers:false}") boolean trustForwardedHeaders) {
        this(new RateLimiter(), analysisLimit, Duration.ofSeconds(analysisWindowSeconds),
                clientLimit, Duration.ofSeconds(clientWindowSeconds),
                sessionWriteLimit, Duration.ofSeconds(sessionWriteWindowSeconds),
                trustForwardedHeaders);
    }

    RateLimitInterceptor(RateLimiter limiter, int analysisLimit, Duration analysisWindow,
                         int clientLimit, Duration clientWindow,
                         int sessionWriteLimit, Duration sessionWriteWindow,
                         boolean trustForwardedHeaders) {
        this.limiter = limiter;
        this.analysisLimit = analysisLimit;
        this.analysisWindow = analysisWindow;
        this.clientLimit = clientLimit;
        this.clientWindow = clientWindow;
        this.sessionWriteLimit = sessionWriteLimit;
        this.sessionWriteWindow = sessionWriteWindow;
        this.trustForwardedHeaders = trustForwardedHeaders;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }
        String path = request.getRequestURI();
        if (path == null || !path.startsWith("/api/") || path.equals("/api/health")) {
            return true;
        }
        String client = clientKey(request);
        boolean createAnalysis = "POST".equalsIgnoreCase(method)
                && ("/api/analyses".equals(path) || "/api/analyses/".equals(path));
        if (createAnalysis) {
            enforce("analysis:" + client, analysisLimit, analysisWindow);
        } else {
            enforce("client:" + client, clientLimit, clientWindow);
        }
        String sessionId = SessionAccessInterceptor.sessionId(request);
        boolean sessionWrite = !createAnalysis && sessionId != null
                && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method);
        if (sessionWrite) {
            enforce("session:" + sessionId, sessionWriteLimit, sessionWriteWindow);
        }
        return true;
    }

    private void enforce(String key, int limit, Duration window) {
        RateLimiter.Decision decision = limiter.tryAcquire(key, limit, window);
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds());
        }
    }

    private String clientKey(HttpServletRequest request) {
        if (trustForwardedHeaders) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",")[0].trim();
                if (!first.isEmpty()) {
                    return first;
                }
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }
}
