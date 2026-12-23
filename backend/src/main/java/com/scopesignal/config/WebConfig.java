package com.scopesignal.config;

import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.scopesignal.web.RateLimitInterceptor;
import com.scopesignal.web.SessionAccessInterceptor;

/** CORS: only the configured frontend origins may call the API from a browser. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebConfig.class);

    private final String[] allowedOrigins;
    private final SessionAccessInterceptor sessionAccessInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;

    public WebConfig(
            @Value("${scopesignal.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173}") String origins,
            SessionAccessInterceptor sessionAccessInterceptor,
            RateLimitInterceptor rateLimitInterceptor) {
        // Wildcards are refused: this API carries private session data and uses a
        // custom auth header, so only explicit origins are allowed. A bad value
        // fails closed (no browser origin is allowed) instead of opening CORS.
        this.allowedOrigins = Arrays.stream(origins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .filter(origin -> {
                    if (origin.contains("*")) {
                        log.warn("Ignoring wildcard CORS origin. Set explicit frontend origins in APP_CORS_ORIGINS.");
                        return false;
                    }
                    return true;
                })
                .toArray(String[]::new);
        this.sessionAccessInterceptor = sessionAccessInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT")
                .allowedHeaders("Content-Type", SessionAccessInterceptor.TOKEN_HEADER, "X-Moderation-Key")
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // Access check first: an unauthorised call must not use a rate limit slot.
        registry.addInterceptor(sessionAccessInterceptor).addPathPatterns("/api/analyses/**");
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
    }
}
