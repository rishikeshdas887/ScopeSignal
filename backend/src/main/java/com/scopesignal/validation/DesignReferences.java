package com.scopesignal.validation;

import java.util.regex.Pattern;

/**
 * Decides whether text is an actual design reference, example or visual
 * guidance. Budget, price and other money constraints are never design
 * references, even when they mention the word "design".
 */
public final class DesignReferences {

    private static final Pattern DESIGN_REFERENCE = Pattern.compile(
            "(?i)\\b(design|designs|reference|references|example|examples|inspiration|style|styles"
                    + "|visual|visuals|brand|branding|mockup|mockups|mock-up|wireframe|wireframes"
                    + "|figma|template|templates|theme|themes|colour|colours|color|colors|font|fonts"
                    + "|logo|logos|screenshot|screenshots|portfolio|guidelines|look and feel)\\b"
                    + "|https?://|\\bwww\\.");

    private static final Pattern MONEY = Pattern.compile(
            "(?i)\\b(budget|price|pricing|cost|costs|rupees?|inr|usd|dollars?|euros?|payment|payments"
                    + "|salary|fee|fees|quote)\\b|\\u20B9|\\$|\\u20AC");

    private DesignReferences() {
    }

    public static boolean looksLike(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return DESIGN_REFERENCE.matcher(text).find() && !MONEY.matcher(text).find();
    }
}
