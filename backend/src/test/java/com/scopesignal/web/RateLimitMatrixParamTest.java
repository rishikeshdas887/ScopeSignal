package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RateLimitMatrixParamTest {

    @Test
    void stripsMatrixParametersFromPath() {
        assertThat(RateLimitInterceptor.stripMatrixParams("/api/analyses/123;foo=bar")).isEqualTo("/api/analyses/123");
        assertThat(RateLimitInterceptor.stripMatrixParams("/api/analyses/123;x=1/y;z=2")).isEqualTo("/api/analyses/123/y");
        assertThat(RateLimitInterceptor.stripMatrixParams("/api/health")).isEqualTo("/api/health");
        assertThat(RateLimitInterceptor.stripMatrixParams(null)).isNull();
    }
}
