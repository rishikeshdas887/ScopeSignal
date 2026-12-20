package com.scopesignal.config;

import java.util.Arrays;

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

    private final String[] allowedOrigins;
    private final SessionAccessInterceptor sessionAccessInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;

    public WebConfig(
            @Value("${scopesignal.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173}") String origins,
            SessionAccessInterceptor sessionAccessInterceptor,
            RateLimitInterceptor rateLimitInterceptor) {
        this.allowedOrigins = Arrays.stream(origins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        this.sessionAccessInterceptor = sessionAccessInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT")
                .allowedHeaders("Content-Type", SessionAccessInterceptor.TOKEN_HEADER)
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // Access check first: an unauthorised call must not use a rate limit slot.
        registry.addInterceptor(sessionAccessInterceptor).addPathPatterns("/api/analyses/**");
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
    }
}
