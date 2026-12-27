package com.scopesignal.ai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.ai.AiExceptions.AiTimeoutException;
import com.scopesignal.ai.AiExceptions.AiUnavailableException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the Gemini generateContent REST endpoint with a JSON response schema.
 * The API key stays on the server and is sent only in the request header.
 * Request text, response text and the API key are never logged.
 */
public class GeminiAiProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(GeminiAiProvider.class);
    private static final String BASE_URL = "https://generativelanguage.googleapis.com";
    static final int MAX_ATTEMPTS = 3;
    static final long FIRST_RETRY_DELAY_MS = 400;
    static final long SECOND_RETRY_DELAY_MS = 1200;
    /** Maximum accepted Gemini response size. Larger responses are rejected without being buffered. */
    static final int MAX_RESPONSE_BYTES = 1_000_000;
    /** A request that contains the wrapper tag cannot close the data block early. */
    private static final Pattern CLIENT_REQUEST_CLOSE = Pattern.compile("(?i)</\\s*client_request\\s*>");

    private final RestClient restClient;
    private final String model;
    private final String apiKey;
    private final String systemPrompt;
    private final JsonNode schema;
    private final String reconciliationPrompt;
    private final JsonNode reconciliationSchema;
    private final Sleeper sleeper;
    private final JsonMapper mapper = JsonMapper.builder().build();

    /** Pause between retries. Replaced in tests so they do not wait. */
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public GeminiAiProvider(String model, String apiKey, int connectTimeoutMs, int readTimeoutMs) {
        this(model, apiKey, connectTimeoutMs, readTimeoutMs, BASE_URL, millis -> Thread.sleep(millis));
    }

    GeminiAiProvider(String model, String apiKey, int connectTimeoutMs, int readTimeoutMs,
                     String baseUrl, Sleeper sleeper) {
        this.model = model;
        this.apiKey = apiKey;
        this.sleeper = sleeper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.systemPrompt = readResource("ai/system-prompt.txt");
        this.reconciliationPrompt = readResource("ai/reconciliation-prompt.txt");
        try {
            this.schema = mapper.readTree(readResource("ai/extraction-schema.json"));
            this.reconciliationSchema = mapper.readTree(readResource("ai/reconciliation-schema.json"));
        } catch (JacksonException e) {
            throw new IllegalStateException("The bundled AI extraction schema is not valid JSON.");
        }
    }

    @Override
    public String modelId() {
        return model;
    }

    @Override
    public boolean supportsReconciliation() {
        return true;
    }

    @Override
    public String generateExtraction(String requestText) {
        return generateJson(systemPrompt, schema,
                "<client_request>\n" + escapeWrapperTag(requestText) + "\n</client_request>");
    }

    @Override
    public String generateReconciliation(String payloadJson) {
        String escaped = escapeClosingTag(payloadJson, "reconciliation_input");
        return generateJson(reconciliationPrompt, reconciliationSchema,
                "<reconciliation_input>\n" + escaped + "\n</reconciliation_input>");
    }

    /** Keeps untrusted input inside its data block by escaping a matching closing tag. */
    static String escapeClosingTag(String text, String tag) {
        if (text == null) {
            return "";
        }
        return Pattern.compile("(?i)</\\s*" + Pattern.quote(tag) + "\\s*>")
                .matcher(text)
                .replaceAll("<\\\\/" + tag + ">");
    }

    private String generateJson(String prompt, JsonNode responseSchema, String wrappedUserText) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", prompt))));
        body.put("contents", List.of(Map.of(
                "role", "user",
                "parts", List.of(Map.of("text", wrappedUserText)))));
        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("responseJsonSchema", responseSchema);
        generationConfig.put("temperature", 0.1);
        body.put("generationConfig", generationConfig);

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                RawResponse response = restClient.post()
                        .uri("/v1beta/models/{model}:generateContent", model)
                        .header("x-goog-api-key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .exchange((request, res) -> {
                            byte[] bytes;
                            try (InputStream in = res.getBody()) {
                                try {
                                    bytes = readBounded(in, MAX_RESPONSE_BYTES);
                                } catch (ResponseTooLargeException e) {
                                    return new RawResponse(res.getStatusCode().value(), "", true);
                                }
                            }
                            return new RawResponse(res.getStatusCode().value(),
                                    new String(bytes, StandardCharsets.UTF_8), false);
                        });

                if (response.tooLarge()) {
                    throw new AiInvalidOutputException("The AI response was too large.");
                }
                int status = response.status();
                if (status == 200) {
                    return extractText(response.body());
                }
                boolean retryable = status == 429 || status >= 500;
                if (retryable && attempt < MAX_ATTEMPTS) {
                    sleepQuietly(attempt);
                    continue;
                }
                // Log the status only. Never log the body, the request text or the key.
                log.warn("Gemini request failed with status {}", status);
                if (status == 401 || status == 403 || status == 400) {
                    throw new AiUnavailableException("The AI service rejected the request. Check the server configuration.");
                }
                throw new AiUnavailableException("The AI service is busy or unavailable. Please try again shortly.");
            } catch (ResourceAccessException e) {
                if (isTimeout(e)) {
                    throw new AiTimeoutException("The AI service did not respond in time. Please try again.");
                }
                if (attempt < MAX_ATTEMPTS) {
                    sleepQuietly(attempt);
                    continue;
                }
                log.warn("Gemini connection failed: {}", e.getClass().getSimpleName());
                throw new AiUnavailableException("Could not reach the AI service. Please try again shortly.");
            }
        }
        throw new AiUnavailableException("The AI service is busy or unavailable. Please try again shortly.");
    }

    /** Keeps untrusted request text inside the <client_request> data block. */
    static String escapeWrapperTag(String requestText) {
        if (requestText == null) {
            return "";
        }
        return CLIENT_REQUEST_CLOSE.matcher(requestText).replaceAll("<\\\\/client_request>");
    }

    private String extractText(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            throw new AiInvalidOutputException("The AI response did not contain any text.");
        }
        JsonNode root;
        try {
            root = mapper.readTree(responseBody);
        } catch (JacksonException e) {
            throw new AiInvalidOutputException("The AI service returned a response that could not be read.");
        }
        if (root == null || root.isMissingNode() || root.isNull()) {
            throw new AiInvalidOutputException("The AI response did not contain any text.");
        }
        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.size() == 0) {
            throw new AiUnavailableException("The AI service could not analyse this request.");
        }
        JsonNode parts = candidates.path(0).path("content").path("parts");
        StringBuilder text = new StringBuilder();
        if (parts.isArray()) {
            for (JsonNode part : parts) {
                JsonNode t = part.path("text");
                if (t.isString()) {
                    text.append(t.asString());
                }
            }
        }
        String result = text.toString().trim();
        if (result.isEmpty()) {
            throw new AiInvalidOutputException("The AI response did not contain any text.");
        }
        return result;
    }

    private static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new ResponseTooLargeException();
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static final class ResponseTooLargeException extends IOException {
    }

    private static String readResource(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing bundled AI resource: " + path);
        }
    }

    private static boolean isTimeout(Throwable e) {
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    /** Short pause before a retry. failedAttempt is the attempt that just failed (1 or 2). */
    private void sleepQuietly(int failedAttempt) {
        long delay = failedAttempt <= 1 ? FIRST_RETRY_DELAY_MS : SECOND_RETRY_DELAY_MS;
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record RawResponse(int status, String body, boolean tooLarge) {
    }
}
