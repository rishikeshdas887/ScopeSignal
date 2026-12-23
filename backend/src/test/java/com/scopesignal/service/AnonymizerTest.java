package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AnonymizerTest {

    @Test
    void removesEmailsUrlsPhonesAndHandles() {
        String input = "Contact me at jane@example.com or https://example.com/u and +1 (555) 123-4567 @jane_doe";
        String cleaned = Anonymizer.clean(input);
        assertThat(cleaned).doesNotContain("jane@example.com");
        assertThat(cleaned).doesNotContain("https://example.com");
        assertThat(cleaned).doesNotContain("555");
        assertThat(cleaned).doesNotContain("@jane_doe");
        assertThat(cleaned).contains("[removed]");
    }

    @Test
    void keepsUnicodeTextThatIsNotPersonalInformation() {
        String input = "Résumé café — 日本語 — emoji 🙂 done";
        String cleaned = Anonymizer.clean(input);
        assertThat(cleaned).isEqualTo(input);
    }

    @Test
    void truncatesVeryLongAdversarialString() {
        String longText = "a".repeat(600);
        String cleaned = Anonymizer.clean(longText);
        assertThat(cleaned).isNotNull();
        assertThat(cleaned.length()).isLessThanOrEqualTo(500);
    }

    @Test
    void handlesRegexReDoSInput() {
        String input = "a".repeat(500) + "(" + "a".repeat(500) + ")";
        String cleaned = Anonymizer.clean(input);
        assertThat(cleaned).isNotNull();
    }

    @Test
    void doesNotRemoveObfuscatedContactInfoBecauseItIsNotRecognised() {
        String input = "Reach me at email at example dot com";
        String cleaned = Anonymizer.clean(input);
        assertThat(cleaned).contains("email at example dot com");
    }

    @Test
    void returnsNullForBlankInput() {
        assertThat(Anonymizer.clean(null)).isNull();
        assertThat(Anonymizer.clean("   ")).isNull();
    }
}
