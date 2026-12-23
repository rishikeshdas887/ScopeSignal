package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

class SecurityHeadersFilterTest {

    private final SecurityHeadersFilter filter = new SecurityHeadersFilter();

    @Test
    void apiResponsesCarrySecurityHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
        };
        filter.doFilter(request, response, chain);

        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo("default-src 'none'; frame-ancestors 'none'");
        assertThat(response.getHeader("Permissions-Policy")).contains("camera=()");
    }

    @Test
    void hstsIsOnlyAddedForHttpsRequests() throws Exception {
        MockHttpServletRequest http = new MockHttpServletRequest("GET", "/api/health");
        MockHttpServletResponse httpResp = new MockHttpServletResponse();
        filter.doFilter(http, httpResp, (req, res) -> {
        });
        assertThat(httpResp.getHeader("Strict-Transport-Security")).isNull();

        MockHttpServletRequest https = new MockHttpServletRequest("GET", "/api/health");
        https.setSecure(true);
        MockHttpServletResponse httpsResp = new MockHttpServletResponse();
        filter.doFilter(https, httpsResp, (req, res) -> {
        });
        assertThat(httpsResp.getHeader("Strict-Transport-Security")).contains("max-age=31536000");

        MockHttpServletRequest proxied = new MockHttpServletRequest("GET", "/api/health");
        proxied.setRemoteAddr("10.12.0.5");
        proxied.addHeader("X-Forwarded-Proto", "https");
        MockHttpServletResponse proxiedResp = new MockHttpServletResponse();
        filter.doFilter(proxied, proxiedResp, (req, res) -> {
        });
        assertThat(proxiedResp.getHeader("Strict-Transport-Security")).contains("max-age=31536000");

        MockHttpServletRequest spoofed = new MockHttpServletRequest("GET", "/api/health");
        spoofed.setRemoteAddr("203.0.113.10");
        spoofed.addHeader("X-Forwarded-Proto", "https");
        MockHttpServletResponse spoofedResp = new MockHttpServletResponse();
        filter.doFilter(spoofed, spoofedResp, (req, res) -> {
        });
        assertThat(spoofedResp.getHeader("Strict-Transport-Security")).isNull();
    }

    @Test
    void nonApiPathsDoNotReceiveApiHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/index.html");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
        });
        assertThat(response.getHeader("X-Frame-Options")).isNull();
    }
}
