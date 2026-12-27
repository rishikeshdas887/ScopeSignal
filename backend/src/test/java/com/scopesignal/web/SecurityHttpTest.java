package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real HTTP security checks against the full Spring application with the
 * in-memory store and the deterministic mock AI provider. No production data,
 * database or external AI service is touched.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "scopesignal.database.url=",
        "scopesignal.ai.provider=mock",
        "scopesignal.cors.allowed-origins=http://127.0.0.1:5173",
        "scopesignal.feedback.moderation-key=test-moderation-key",
        "scopesignal.rate-limit.analysis-limit=10000",
        "scopesignal.rate-limit.client-limit=10000",
        "scopesignal.rate-limit.session-write-limit=10000"
})
class SecurityHttpTest {

    private static final String SAMPLE_REQUEST = "Build a five-page portfolio website for a design studio with a "
            + "contact form, a project gallery and a clear deadline. It must look attractive and load fast. "
            + "Quokka unique marker.";
    private static final String ALLOWED_ORIGIN = "http://127.0.0.1:5173";
    private static final String MODERATION_KEY = "test-moderation-key";
    private static final String TOKEN_HEADER = "X-Session-Token";

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final JsonMapper mapper = JsonMapper.builder().build();

    private HttpResponse<String> send(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        for (int i = 0; i + 1 < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String json(Object... pairs) {
        JsonMapper mapper = JsonMapper.builder().build();
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return mapper.writeValueAsString(map);
    }

    private JsonNode jsonOf(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    private record Created(String id, String token) {
    }

    private record Invite(String id, String token) {
    }

    private Created createAnalysis() throws Exception {
        HttpResponse<String> response = send("POST", "/api/analyses",
                json("requestText", SAMPLE_REQUEST), "Content-Type", "application/json");
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode body = jsonOf(response);
        return new Created(body.path("session").path("sessionId").asString(), body.path("accessToken").asString());
    }

    private void approveAll(Created created) throws Exception {
        HttpResponse<String> response = send("POST", "/api/analyses/" + created.id() + "/questions/accept-unreviewed",
                null, TOKEN_HEADER, created.token());
        assertThat(response.statusCode()).isEqualTo(200);
    }

    private Invite createInvitation(Created created) throws Exception {
        HttpResponse<String> response = send("POST", "/api/analyses/" + created.id() + "/invitations",
                json("expiresInDays", 7), "Content-Type", "application/json", TOKEN_HEADER, created.token());
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode body = jsonOf(response);
        assertThat(body.has("tokenHash")).isFalse();
        return new Invite(body.path("invitation").path("id").asString(), body.path("token").asString());
    }

    private static void assertSecurityHeaders(HttpResponse<String> response) {
        assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(v -> assertThat(v).contains("no-store"));
        assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
        assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
        assertThat(response.headers().firstValue("Content-Security-Policy"))
                .hasValueSatisfying(v -> assertThat(v).contains("default-src 'none'"));
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    void publicEndpointsExposeOnlyMinimumDataAndErrorsAreGeneric() throws Exception {
        HttpResponse<String> health = send("GET", "/api/health", null);
        assertThat(health.statusCode()).isEqualTo(200);
        JsonNode healthJson = jsonOf(health);
        assertThat(healthJson.size()).isEqualTo(4);
        assertThat(healthJson.has("status")).isTrue();
        assertThat(healthJson.has("service")).isTrue();
        assertThat(healthJson.has("aiMode")).isTrue();
        assertThat(healthJson.has("persistence")).isTrue();
        assertThat(health.body()).doesNotContainIgnoringCase("key").doesNotContainIgnoringCase("secret")
                .doesNotContainIgnoringCase("password");
        assertSecurityHeaders(health);

        HttpResponse<String> satisfaction = send("GET", "/api/insights/satisfaction", null);
        assertThat(satisfaction.statusCode()).isEqualTo(200);
        assertThat(satisfaction.body()).doesNotContain("sessionId").doesNotContain("invitationId")
                .doesNotContain("feedbackId").doesNotContain("token").doesNotContain("tokenHash");
        assertSecurityHeaders(satisfaction);

        HttpResponse<String> missing = send("GET", "/api/does-not-exist", null);
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(jsonOf(missing).path("error").path("code").asString()).isEqualTo("NOT_FOUND");
        assertThat(missing.body()).doesNotContain("Exception").doesNotContain("java.");
        assertSecurityHeaders(missing);
    }

    @Test
    void everyPrivateEndpointRejectsMissingAndWrongSessionTokens() throws Exception {
        Created created = createAnalysis();
        String id = created.id();
        String inv = UUID.randomUUID().toString();
        List<String[]> routes = List.of(
                new String[] {"GET", "/api/analyses/" + id},
                new String[] {"GET", "/api/analyses/" + id + "/brief"},
                new String[] {"PUT", "/api/analyses/" + id + "/brief"},
                new String[] {"POST", "/api/analyses/" + id + "/brief/regenerate"},
                new String[] {"GET", "/api/analyses/" + id + "/export?format=md"},
                new String[] {"GET", "/api/analyses/" + id + "/insights"},
                new String[] {"PUT", "/api/analyses/" + id + "/requirements/req-1"},
                new String[] {"POST", "/api/analyses/" + id + "/requirements/req-1/review"},
                new String[] {"PUT", "/api/analyses/" + id + "/questions"},
                new String[] {"POST", "/api/analyses/" + id + "/questions/accept-unreviewed"},
                new String[] {"POST", "/api/analyses/" + id + "/responses"},
                new String[] {"PUT", "/api/analyses/" + id + "/responses/resp-1/answers/a-1-1"},
                new String[] {"GET", "/api/analyses/" + id + "/invitations"},
                new String[] {"POST", "/api/analyses/" + id + "/invitations"},
                new String[] {"POST", "/api/analyses/" + id + "/invitations/" + inv + "/revoke"},
                new String[] {"POST", "/api/analyses/" + id + "/invitations/" + inv + "/request-feedback"},
                new String[] {"POST", "/api/analyses/" + id + "/invitations/" + inv + "/rounds"},
                new String[] {"GET", "/api/analyses/" + id + "/invitations/" + inv + "/history"},
                new String[] {"GET", "/api/analyses/" + id + "/versions"},
                new String[] {"GET", "/api/analyses/" + id + "/versions/compare"},
                new String[] {"GET", "/api/analyses/" + id + "/versions/v1/signoffs"},
                new String[] {"POST", "/api/analyses/" + id + "/versions/v1/signoffs"},
                new String[] {"GET", "/api/analyses/" + id + "/versions/impact-report"});
        String wrongToken = "wrong-session-token-value";

        for (String[] route : routes) {
            boolean hasBody = route[0].equals("PUT") || route[0].equals("POST");
            String body = hasBody ? "{}" : null;
            String[] contentType = hasBody ? new String[] {"Content-Type", "application/json"} : new String[0];

            // No token header.
            HttpResponse<String> noToken = send(route[0], route[1], body, contentType);
            assertThat(noToken.statusCode()).as(route[0] + " " + route[1]).isEqualTo(403);
            assertThat(jsonOf(noToken).path("error").path("code").asString()).isEqualTo("FORBIDDEN");

            // Wrong token header.
            String[] headers = new String[contentType.length + 2];
            System.arraycopy(contentType, 0, headers, 0, contentType.length);
            headers[contentType.length] = TOKEN_HEADER;
            headers[contentType.length + 1] = wrongToken;
            HttpResponse<String> wrong = send(route[0], route[1], body, headers);
            assertThat(wrong.statusCode()).as(route[0] + " " + route[1]).isEqualTo(403);
            assertThat(wrong.body()).doesNotContain(created.token()).doesNotContain(wrongToken);
        }

        // The valid token still works, and unknown ids fail closed.
        assertThat(send("GET", "/api/analyses/" + id, null, TOKEN_HEADER, created.token()).statusCode()).isEqualTo(200);
        HttpResponse<String> unknown = send("GET", "/api/analyses/" + UUID.randomUUID(), null,
                TOKEN_HEADER, created.token());
        assertThat(unknown.statusCode()).isEqualTo(404);
        assertThat(jsonOf(unknown).path("error").path("code").asString()).isEqualTo("NOT_FOUND");
    }

    @Test
    void crossSessionAndInvitationAccessIsBlockedAndPortalLeaksNoPrivateFields() throws Exception {
        Created a = createAnalysis();
        approveAll(a);
        Invite inviteA = createInvitation(a);
        Created b = createAnalysis();
        approveAll(b);
        Invite inviteB = createInvitation(b);

        // Another session token cannot read or change session A.
        assertThat(send("GET", "/api/analyses/" + a.id(), null, TOKEN_HEADER, b.token()).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/api/analyses/" + b.id() + "/invitations", null, TOKEN_HEADER, a.token())
                .statusCode()).isEqualTo(403);
        // Session A cannot operate on an invitation owned by session B.
        assertThat(send("POST", "/api/analyses/" + a.id() + "/invitations/" + inviteB.id() + "/revoke",
                null, TOKEN_HEADER, a.token()).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/analyses/" + a.id() + "/invitations/" + inviteB.id() + "/history",
                null, TOKEN_HEADER, a.token()).statusCode()).isEqualTo(404);
        String listA = send("GET", "/api/analyses/" + a.id() + "/invitations", null, TOKEN_HEADER, a.token()).body();
        assertThat(listA).contains(inviteA.id()).doesNotContain(inviteB.id());

        // The client portal exposes only allowed fields for its own invitation.
        HttpResponse<String> portalA = send("GET", "/api/client/" + inviteA.token(), null);
        assertThat(portalA.statusCode()).isEqualTo(200);
        assertThat(portalA.body())
                .doesNotContain(a.id()).doesNotContain(b.id())
                .doesNotContain(inviteA.id()).doesNotContain(inviteB.id())
                .doesNotContain(inviteA.token()).doesNotContain(inviteB.token())
                .doesNotContain(a.token()).doesNotContain(b.token())
                .doesNotContain("tokenHash").doesNotContain("accessToken").doesNotContain("sessionId")
                .doesNotContain("originalRequest").doesNotContain("Quokka");
        JsonNode portalJson = jsonOf(portalA);
        String questionId = portalJson.path("questions").path(0).path("id").asString();
        assertThat(questionId).isNotBlank();

        // A client invitation token is not accepted as a session token.
        assertThat(send("GET", "/api/analyses/" + a.id(), null, TOKEN_HEADER, inviteA.token()).statusCode())
                .isEqualTo(403);

        // A draft saved for invitation A is not visible through invitation B.
        HttpResponse<String> draft = send("PUT", "/api/client/" + inviteA.token() + "/draft",
                json("roundNumber", 1,
                        "answers", List.of(Map.of("questionId", questionId, "answerText", "A private draft")),
                        "draftVersion", 0),
                "Content-Type", "application/json");
        assertThat(draft.statusCode()).isEqualTo(200);
        assertThat(jsonOf(draft).path("status").asString()).isEqualTo("saved");
        HttpResponse<String> portalB = send("GET", "/api/client/" + inviteB.token(), null);
        assertThat(portalB.statusCode()).isEqualTo(200);
        assertThat(jsonOf(portalB).path("draftAnswers").isEmpty()).isTrue();

        // Invalid and malformed tokens fail closed with no invitation details.
        assertThat(send("GET", "/api/client/not-a-real-token-xxxxxxxxxxxxxxxx", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/client/short", null).statusCode()).isEqualTo(404);

        // Revocation blocks reads, draft saves and feedback immediately.
        assertThat(send("POST", "/api/analyses/" + a.id() + "/invitations/" + inviteA.id() + "/revoke",
                null, TOKEN_HEADER, a.token()).statusCode()).isEqualTo(200);
        HttpResponse<String> afterRevoke = send("GET", "/api/client/" + inviteA.token(), null);
        assertThat(afterRevoke.statusCode()).isEqualTo(410);
        assertThat(jsonOf(afterRevoke).path("error").path("code").asString()).isEqualTo("INVITATION_REVOKED");
        assertThat(send("PUT", "/api/client/" + inviteA.token() + "/draft",
                json("roundNumber", 1,
                        "answers", List.of(Map.of("questionId", questionId, "answerText", "After revoke")),
                        "draftVersion", 1),
                "Content-Type", "application/json").statusCode()).isEqualTo(410);
        HttpResponse<String> feedbackAfterRevoke = send("POST", "/api/client/" + inviteA.token() + "/feedback",
                json("clarity", 5, "usefulness", 5, "accuracy", 5, "overall", 5, "comment", "test",
                        "consentPublic", false),
                "Content-Type", "application/json");
        assertThat(feedbackAfterRevoke.statusCode()).isEqualTo(410);
    }

    @Test
    void moderationEndpointRequiresTheServerOnlyKey() throws Exception {
        Created created = createAnalysis();
        approveAll(created);
        Invite invite = createInvitation(created);
        String feedbackId = UUID.randomUUID().toString();
        String path = "/api/insights/feedback/" + feedbackId + "/moderation";
        String body = json("moderated", true);

        // Missing key, wrong key, freelancer session token and client invitation token are all denied.
        assertThat(send("POST", path, body, "Content-Type", "application/json").statusCode()).isEqualTo(403);
        assertThat(send("POST", path, body, "Content-Type", "application/json",
                "X-Moderation-Key", "wrong-key").statusCode()).isEqualTo(403);
        assertThat(send("POST", path, body, "Content-Type", "application/json",
                "X-Moderation-Key", created.token()).statusCode()).isEqualTo(403);
        assertThat(send("POST", path, body, "Content-Type", "application/json",
                "X-Moderation-Key", invite.token()).statusCode()).isEqualTo(403);
        assertThat(send("POST", path, body, "Content-Type", "application/json",
                TOKEN_HEADER, created.token()).statusCode()).isEqualTo(403);

        // The correct server-side key is accepted and unknown feedback is simply not found.
        HttpResponse<String> allowed = send("POST", path, body, "Content-Type", "application/json",
                "X-Moderation-Key", MODERATION_KEY);
        assertThat(allowed.statusCode()).isEqualTo(404);
        assertThat(jsonOf(allowed).path("error").path("code").asString()).isEqualTo("NOT_FOUND");
        assertThat(allowed.body()).doesNotContain(MODERATION_KEY);

        // No alternate method reaches moderation.
        assertThat(send("GET", path, null, "X-Moderation-Key", MODERATION_KEY).statusCode()).isEqualTo(405);
    }

    @Test
    void corsAndCsrfCannotForgeOrReadPrivateRequests() throws Exception {
        Created created = createAnalysis();
        String path = "/api/analyses/" + created.id();

        // Hostile origin preflight is rejected without an allow-origin header.
        HttpResponse<String> hostilePreflight = send("OPTIONS", path, null,
                "Origin", "https://evil.example",
                "Access-Control-Request-Method", "GET",
                "Access-Control-Request-Headers", "x-session-token");
        assertThat(hostilePreflight.statusCode()).isEqualTo(403);
        assertThat(hostilePreflight.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();

        // Allowed origin preflight permits only the configured origin and custom header.
        HttpResponse<String> allowedPreflight = send("OPTIONS", path, null,
                "Origin", ALLOWED_ORIGIN,
                "Access-Control-Request-Method", "PUT",
                "Access-Control-Request-Headers", "content-type,x-session-token");
        assertThat(allowedPreflight.statusCode()).isEqualTo(200);
        assertThat(allowedPreflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ALLOWED_ORIGIN);
        assertThat(allowedPreflight.headers().firstValue("Access-Control-Allow-Headers"))
                .hasValueSatisfying(v -> assertThat(v.toLowerCase()).contains("x-session-token"));
        assertThat(allowedPreflight.headers().firstValue("Access-Control-Allow-Methods"))
                .hasValueSatisfying(v -> assertThat(v).contains("PUT"));

        // A hostile origin cannot read a private response, even with a valid token.
        HttpResponse<String> hostileRead = send("GET", path, null, TOKEN_HEADER, created.token(),
                "Origin", "https://evil.example");
        assertThat(hostileRead.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(hostileRead.statusCode()).isEqualTo(403);
        HttpResponse<String> allowedRead = send("GET", path, null, TOKEN_HEADER, created.token(),
                "Origin", ALLOWED_ORIGIN);
        assertThat(allowedRead.statusCode()).isEqualTo(200);
        assertThat(allowedRead.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ALLOWED_ORIGIN);

        // Cross-origin form-style POST with the victim's token cannot change state.
        JsonNode before = mapper.readTree(send("GET", path, null, TOKEN_HEADER, created.token()).body());
        HttpResponse<String> forged = send("POST", path + "/requirements/req-1/review", "decision=ACCEPT",
                "Content-Type", "application/x-www-form-urlencoded",
                "Origin", "https://evil.example",
                TOKEN_HEADER, created.token());
        assertThat(forged.statusCode()).isNotIn(200, 201, 204);
        assertThat(forged.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        JsonNode after = mapper.readTree(send("GET", path, null, TOKEN_HEADER, created.token()).body());
        assertThat(after.path("analysis")).isEqualTo(before.path("analysis"));

        // A cross-origin simple POST with text/plain JSON is refused (no silent analysis or state change).
        HttpResponse<String> simplePost = send("POST", "/api/analyses",
                json("requestText", SAMPLE_REQUEST), "Content-Type", "text/plain",
                "Origin", "https://evil.example");
        assertThat(simplePost.statusCode()).isNotIn(200, 201, 204);
        assertThat(simplePost.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();

        // Cookies are not used or issued by the API.
        assertThat(allowedRead.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    void malformedOversizedAndInjectionInputsAreHandledSafely() throws Exception {
        // Malformed JSON -> 400 with generic error and no internals.
        HttpResponse<String> malformed = send("POST", "/api/analyses", "{not-json",
                "Content-Type", "application/json");
        assertThat(malformed.statusCode()).isEqualTo(400);
        assertThat(jsonOf(malformed).path("error").path("code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(malformed.body()).doesNotContain("Exception").doesNotContain("java.").doesNotContain("at com.");

        // Wrong media type -> 415.
        HttpResponse<String> wrongType = send("POST", "/api/analyses", json("requestText", SAMPLE_REQUEST),
                "Content-Type", "text/plain");
        assertThat(wrongType.statusCode()).isEqualTo(415);

        // Oversized declared body -> 413 with security headers and generic error.
        String large = json("requestText", "a".repeat(70 * 1024));
        HttpResponse<String> tooLarge = send("POST", "/api/analyses", large, "Content-Type", "application/json");
        assertThat(tooLarge.statusCode()).isEqualTo(413);
        assertThat(jsonOf(tooLarge).path("error").path("code").asString()).isEqualTo("PAYLOAD_TOO_LARGE");
        assertSecurityHeaders(tooLarge);

        // Oversized chunked body without Content-Length -> 413.
        HttpRequest chunked = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/analyses"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofInputStream(
                        () -> new ByteArrayInputStream(large.getBytes(StandardCharsets.UTF_8))))
                .build();
        HttpResponse<String> chunkedResponse = client.send(chunked, HttpResponse.BodyHandlers.ofString());
        assertThat(chunkedResponse.statusCode()).isEqualTo(413);

        // SQL/NoSQL style text is stored as data, never executed as SQL.
        String injection = "Build a <script>alert(1)</script> website with ' OR 1=1 -- and \"quotes\" and "
                + "<img src=x onerror=alert(1)> for a small studio. This request is deliberately longer than "
                + "one hundred characters for validation.";
        HttpResponse<String> createdResponse = send("POST", "/api/analyses",
                json("requestText", injection), "Content-Type", "application/json");
        assertThat(createdResponse.statusCode()).isEqualTo(201);
        JsonNode createdJson = jsonOf(createdResponse);
        String id = createdJson.path("session").path("sessionId").asString();
        String token = createdJson.path("accessToken").asString();
        HttpResponse<String> session = send("GET", "/api/analyses/" + id, null, TOKEN_HEADER, token);
        assertThat(session.statusCode()).isEqualTo(200);
        assertThat(session.headers().firstValue("Content-Type")).hasValueSatisfying(
                v -> assertThat(v).startsWith("application/json"));
        assertThat(session.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(jsonOf(session).path("originalRequest").asString()).isEqualTo(injection);

        // SQL metacharacters and path traversal in ids are rejected before any database use.
        HttpResponse<String> sqliId = send("GET",
                "/api/analyses/11111111-1111-4111-8111-111111111111%27%20OR%20%271%27%3D%271",
                null, TOKEN_HEADER, token);
        assertThat(sqliId.statusCode()).isEqualTo(404);
        HttpResponse<String> traversal = send("GET", "/api/analyses/..%2F..%2Fetc%2Fpasswd",
                null, TOKEN_HEADER, token);
        assertThat(traversal.statusCode()).isIn(400, 404);
        assertThat(traversal.body()).doesNotContain("root:");

        // Stored XSS text stays JSON / Markdown text with a download disposition, never HTML.
        HttpResponse<String> brief = send("PUT", "/api/analyses/" + id + "/brief",
                json("projectTitle", "<script>alert(1)</script>",
                        "objective", "", "deliverables", List.of(), "features", List.of(),
                        "constraints", List.of(), "datesAndMilestones", List.of(),
                        "clientResponsibilities", List.of(), "developerResponsibilities", List.of(),
                        "acceptanceCriteria", List.of(), "unresolvedDecisions", List.of(),
                        "toBeConfirmed", List.of()),
                "Content-Type", "application/json", TOKEN_HEADER, token);
        assertThat(brief.statusCode()).isEqualTo(200);
        HttpResponse<String> export = send("GET", "/api/analyses/" + id + "/export?format=md", null,
                TOKEN_HEADER, token);
        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.headers().firstValue("Content-Type"))
                .hasValueSatisfying(v -> assertThat(v).startsWith("text/markdown"));
        assertThat(export.headers().firstValue("Content-Disposition"))
                .hasValueSatisfying(v -> assertThat(v).contains("attachment"));
        assertThat(export.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");

        // Header injection attempt in export query parameters cannot add response headers.
        HttpResponse<String> injectedReport = send("GET",
                "/api/analyses/" + id + "/versions/impact-report?from=v1%0d%0aX-Injected:%20yes&to=v1",
                null, TOKEN_HEADER, token);
        assertThat(injectedReport.statusCode()).isEqualTo(404);
        assertThat(injectedReport.headers().firstValue("X-Injected")).isEmpty();
        assertThat(injectedReport.headers().map().values())
                .allSatisfy(values -> values.forEach(v -> assertThat(v).doesNotContain("\r").doesNotContain("\n")));
        HttpResponse<String> report = send("GET",
                "/api/analyses/" + id + "/versions/impact-report?from=v1&to=v1",
                null, TOKEN_HEADER, token);
        assertThat(report.statusCode()).isEqualTo(200);
        assertThat(report.headers().firstValue("X-Injected")).isEmpty();
        assertThat(report.headers().firstValue("Content-Disposition"))
                .hasValueSatisfying(v -> assertThat(v).contains("attachment")
                        .doesNotContain("\r").doesNotContain("\n"));
    }

    @Test
    void adminDiagnosticAndFrameworkPathsAreNotExposed() throws Exception {
        List<String> paths = List.of(
                "/admin", "/api/admin", "/api/admin/users", "/actuator", "/actuator/env",
                "/actuator/health", "/actuator/heapdump", "/actuator/configprops", "/actuator/mappings",
                "/actuator/metrics", "/swagger-ui", "/swagger-ui/index.html", "/v3/api-docs",
                "/h2-console", "/.env", "/config", "/metrics", "/api/internal");
        for (String path : paths) {
            HttpResponse<String> response = send("GET", path, null);
            assertThat(response.statusCode()).as("GET " + path).isIn(403, 404);
            assertThat(response.body()).as("GET " + path)
                    .doesNotContain("GEMINI_API_KEY").doesNotContain("DATABASE_PASSWORD")
                    .doesNotContain("FEEDBACK_MODERATION_KEY").doesNotContain("\"UP\"").doesNotContain("heap");
        }
        HttpResponse<String> postAdmin = send("POST", "/api/admin", "{}", "Content-Type", "application/json");
        assertThat(postAdmin.statusCode()).isIn(403, 404);
        assertThat(postAdmin.body()).doesNotContain("token").doesNotContain("secret");
    }

    @Test
    void unsupportedMethodsAreRejectedAndHeadIsReadOnly() throws Exception {
        Created created = createAnalysis();
        String path = "/api/analyses/" + created.id();

        HttpResponse<String> delete = send("DELETE", path, null, TOKEN_HEADER, created.token());
        assertThat(delete.statusCode()).isEqualTo(405);
        assertThat(jsonOf(delete).path("error").path("code").asString()).isEqualTo("METHOD_NOT_ALLOWED");

        HttpResponse<String> patch = send("PATCH", path, "{}",
                "Content-Type", "application/json", TOKEN_HEADER, created.token());
        assertThat(patch.statusCode()).isEqualTo(405);

        HttpResponse<String> postBrief = send("POST", path + "/brief", "{}",
                "Content-Type", "application/json", TOKEN_HEADER, created.token());
        assertThat(postBrief.statusCode()).isEqualTo(405);

        HttpResponse<String> getCollection = send("GET", "/api/analyses", null);
        assertThat(getCollection.statusCode()).isEqualTo(405);

        assertThat(send("HEAD", path, null).statusCode()).isEqualTo(403);
        assertThat(send("HEAD", path, null, TOKEN_HEADER, created.token()).statusCode()).isEqualTo(200);
    }
}
