package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HealthControllerTest {

    @Test
    void reportsMockModeWhenNoKeyIsPresent() {
        HealthController controller = new HealthController("auto", "");
        var body = controller.health();

        assertThat(body).containsEntry("status", "UP");
        assertThat(body).containsEntry("aiMode", "mock");
    }

    @Test
    void reportsGeminiModeWhenKeyIsPresentInAutoMode() {
        HealthController controller = new HealthController("auto", "test-key-value");
        assertThat(controller.health()).containsEntry("aiMode", "gemini");
    }

    @Test
    void mockProviderOverridesKey() {
        HealthController controller = new HealthController("mock", "test-key-value");
        assertThat(controller.health()).containsEntry("aiMode", "mock");
    }
}
