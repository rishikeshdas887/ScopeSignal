package com.scopesignal.web;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);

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
        // Strip matrix parameters (;name=value) so path variants cannot move a
        // request into a weaker rate-limit bucket.
        String path = stripMatrixParams(request.getRequestURI());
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
        if (path.startsWith("/api/client/") && !"GET".equalsIgnoreCase(method)
                && !"HEAD".equalsIgnoreCase(method)) {
            enforce("portal:" + client, 30, Duration.ofSeconds(60));
        }
        if ("POST".equalsIgnoreCase(method) && path.startsWith("/api/insights/feedback/")
                && path.endsWith("/moderation")) {
            // Slow down guessing of the moderation key.
            enforce("moderation:" + client, 10, Duration.ofSeconds(60));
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
            // Log the bucket type only (analysis, client, portal, moderation, session).
            int split = key.indexOf(':');
            log.warn("Rate limit reached for {} bucket", split > 0 ? key.substring(0, split) : "api");
            throw new RateLimitedException(decision.retryAfterSeconds());
        }
    }

    static String stripMatrixParams(String path) {
        if (path == null) {
            return null;
        }
        // Decode percent-encoded separators too, so %3b cannot hide a matrix parameter.
        String decoded;
        try {
            decoded = java.net.URLDecoder.decode(path, java.nio.charset.StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            decoded = path;
        }
        if (decoded.indexOf(';') < 0) {
            decoded = path;
        }
        if (decoded.indexOf(';') < 0) {
            return path;
        }
        path = decoded;
        StringBuilder clean = new StringBuilder(path.length());
        boolean inParam = false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (inParam) {
                if (c == '/') {
                    inParam = false;
                    clean.append(c);
                }
            } else if (c == ';') {
                inParam = true;
            } else {
                clean.append(c);
            }
        }
        return clean.toString();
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
