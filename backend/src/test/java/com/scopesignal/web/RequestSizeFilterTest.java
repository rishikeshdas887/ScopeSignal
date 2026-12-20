package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

class RequestSizeFilterTest {

    private final RequestSizeFilter filter = new RequestSizeFilter();
    private static final byte[] BIG =
            ("{\"requestText\":\"" + "a".repeat(70_000) + "\"}").getBytes(StandardCharsets.UTF_8);

    @Test
    void rejectsDeclaredBodyOverTheLimitBeforeReadingIt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/analyses");
        request.setContent(BIG);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] called = {false};
        FilterChain chain = (req, res) -> called[0] = true;

        filter.doFilter(request, response, chain);

        assertThat(called[0]).isFalse();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("PAYLOAD_TOO_LARGE");
    }

    @Test
    void stopsAChunkedBodyWithoutContentLengthAtTheSameLimit() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/analyses") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(BIG);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> req.getInputStream().readAllBytes();

        assertThatThrownBy(() -> filter.doFilter(request, response, chain))
                .isInstanceOf(RequestSizeFilter.PayloadTooLargeException.class);
    }

    @Test
    void letsASmallChunkedBodyThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/analyses") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        byte[] small = "{\"requestText\":\"hi\"}".getBytes(StandardCharsets.UTF_8);
        request.setContent(small);
        MockHttpServletResponse response = new MockHttpServletResponse();
        StringBuilder seen = new StringBuilder();
        FilterChain chain = (req, res) -> seen.append(
                new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        filter.doFilter(request, response, chain);

        assertThat(seen.toString()).isEqualTo("{\"requestText\":\"hi\"}");
    }
}
