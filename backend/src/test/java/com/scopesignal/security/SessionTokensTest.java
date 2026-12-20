package com.scopesignal.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class SessionTokensTest {

    @Test
    void sessionIdsAreRandomUuidVersion4() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String id = SessionTokens.newSessionId();
            assertThat(id).matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
            seen.add(id);
        }
        assertThat(seen).hasSize(200);
    }

    @Test
    void accessTokensHave256BitsOfRandomnessAndAreUrlSafe() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String token = SessionTokens.newAccessToken();
            assertThat(token).matches("[A-Za-z0-9_-]{43}");
            seen.add(token);
        }
        assertThat(seen).hasSize(200);
    }

    @Test
    void hashIsStableHexAndDoesNotContainTheToken() {
        String token = SessionTokens.newAccessToken();
        String hash = SessionTokens.hashToken(token);

        assertThat(hash).matches("[0-9a-f]{64}").doesNotContain(token);
        assertThat(SessionTokens.hashToken(token)).isEqualTo(hash);
        assertThat(SessionTokens.constantTimeEquals(hash, SessionTokens.hashToken(token))).isTrue();
        assertThat(SessionTokens.constantTimeEquals(hash, SessionTokens.hashToken(token + "x"))).isFalse();
        assertThat(SessionTokens.constantTimeEquals(hash, null)).isFalse();
    }
}
