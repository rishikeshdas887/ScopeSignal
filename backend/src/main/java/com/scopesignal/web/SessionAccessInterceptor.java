package com.scopesignal.web;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.SessionState;
import com.scopesignal.service.SessionStore;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Every session-scoped API call must send the access token that was returned
 * once when the session was created. The session id in the URL is not enough.
 * Unknown or malformed session ids return 404; a known id without the right
 * token returns 403.
 */
@Component
public class SessionAccessInterceptor implements HandlerInterceptor {

    public static final String TOKEN_HEADER = "X-Session-Token";
    private static final Logger log = LoggerFactory.getLogger(SessionAccessInterceptor.class);

    private final SessionStore store;

    public SessionAccessInterceptor(SessionStore store) {
        this.store = store;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        String id = sessionId(request);
        if (id == null) {
            // POST /api/analyses creates a session and has no session id yet.
            return true;
        }
        SessionState session = store.get(id).orElseThrow(() -> {
            // Log the event only. Never log the id, the path or any token value.
            log.warn("Session access denied: unknown, expired or malformed session id");
            return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                    "This analysis session was not found. It may have expired.");
        });
        String token = request.getHeader(TOKEN_HEADER);
        if (!session.accessTokenMatches(token)) {
            log.warn("Session access denied: missing or invalid session token");
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "This analysis can only be opened from the browser session that created it.");
        }
        return true;
    }

    /** Session id from the matched route template, or null when the route has none. */
    static String sessionId(HttpServletRequest request) {
        Object attr = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (attr instanceof Map<?, ?> vars) {
            Object id = vars.get("id");
            if (id instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        return null;
    }
}
