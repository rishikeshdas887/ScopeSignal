package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.scopesignal.error.RateLimitedException;
import com.scopesignal.web.dto.ApiError;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private MockMvc mvc() {
        return MockMvcBuilders.standaloneSetup(new AnalysisController(null, null, null))
                .setControllerAdvice(handler)
                .build();
    }

    @Test
    void unknownApiPathReturnsNotFoundInsteadOfServerError() throws Exception {
        mvc().perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void unsupportedMethodReturnsMethodNotAllowed() throws Exception {
        mvc().perform(delete("/api/analyses"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void bodyTooLargeCauseIsReportedAsPayloadTooLarge() {
        ResponseEntity<Map<String, ApiError>> fromReadable =
                handler.handleUnreadable(new HttpMessageNotReadableException(
                        "body unreadable", new RequestSizeFilter.PayloadTooLargeException(), null));
        assertError(fromReadable, 413, "PAYLOAD_TOO_LARGE");

        ResponseEntity<Map<String, ApiError>> fromUnexpected =
                handler.handleUnexpected(new RuntimeException(new RequestSizeFilter.PayloadTooLargeException()));
        assertError(fromUnexpected, 413, "PAYLOAD_TOO_LARGE");
    }

    @Test
    void rateLimitedErrorHasRetryAfterHeaderAndWaitMessage() {
        ResponseEntity<Map<String, ApiError>> response = handler.handleRateLimited(new RateLimitedException(7));

        assertError(response, 429, "RATE_LIMITED");
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("7");
        assertThat(response.getHeaders().getFirst("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getBody().get("error").message())
                .isEqualTo("Too many requests. Please wait 7 seconds and try again.");

        RateLimitedException minimum = new RateLimitedException(0);
        assertThat(minimum.retryAfterSeconds()).isEqualTo(1);
        assertThat(minimum.getMessage()).contains("1 second and");
    }

    private static void assertError(ResponseEntity<Map<String, ApiError>> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("error").code()).isEqualTo(code);
    }
}
