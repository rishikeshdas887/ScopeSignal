package com.scopesignal.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.scopesignal.validation.VagueWords;

import tools.jackson.databind.json.JsonMapper;

/**
 * Local heuristic provider. It uses simple rules, not an AI model, so the
 * workflow can run and be tested without a paid API call. The output has the
 * same JSON shape as the Gemini response and goes through the same checks.
 */
public class MockAiProvider implements AiProvider {

    private static final Pattern PAGE_COUNT = Pattern.compile(
            "(?i)\\b(one|two|three|four|five|six|seven|eight|nine|ten|\\d+)[\\s-]+(?:page|pages)\\b");
    private static final Pattern CONTENT_OWNER = Pattern.compile("(?i)client will provide the content");
    private static final Pattern DEADLINE = Pattern.compile(
            "(?i)\\b(deadline|due|before|within|launch|january|february|march|april|may|june|july|august|september|october|november|december)\\b"
                    + "|\\b\\d+\\s*(day|days|week|weeks|month|months)\\b");
    private static final Pattern FEATURES = Pattern.compile(
            "(?i)\\b(feature|features|form|forms|login|signup|sign-up|booking|payment|gallery|blog|menu|search|dashboard)\\b");

    private static final Pattern DESIGN_TERMS = Pattern.compile(
            "(?i)(?<![a-z])(modern|simple|user-friendly|attractive|professional|clean|nice|intuitive|engaging|minimal|robust|creative|affordable|good-looking|responsive|easy|great|cool|beautiful|sleek|high quality)(?![a-z])");
    private static final Pattern TIME_TERMS = Pattern.compile("(?i)(?<![a-z])(quickly|asap|soon|fast)(?![a-z])");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Override
    public String modelId() {
        return "mock-heuristic-v1";
    }

    @Override
    public String generateExtraction(String requestText) {
        List<Map<String, Object>> requirements = new ArrayList<>();
        List<Map<String, Object>> ambiguities = new ArrayList<>();
        List<Map<String, Object>> missing = new ArrayList<>();
        List<Map<String, Object>> questions = new ArrayList<>();

        Integer pageReqIndex = null;
        Matcher pageMatcher = PAGE_COUNT.matcher(requestText);
        if (pageMatcher.find()) {
            String number = pageMatcher.group(1).toLowerCase(Locale.ROOT);
            requirements.add(requirement("DELIVERABLE",
                    "The website must contain " + number + " pages.", "CONFIRMED", pageMatcher.group()));
            pageReqIndex = requirements.size() - 1;
        }

        Matcher contentMatcher = CONTENT_OWNER.matcher(requestText);
        if (contentMatcher.find()) {
            requirements.add(requirement("RESPONSIBILITY",
                    "The client will provide the content.", "CONFIRMED", contentMatcher.group()));
        }

        Map<String, Integer> termIndex = new LinkedHashMap<>();
        collectVagueTerms(requestText, DESIGN_TERMS, "DELIVERABLE", requirements, ambiguities, termIndex);
        collectVagueTerms(requestText, TIME_TERMS, "DATE_MILESTONE", requirements, ambiguities, termIndex);

        boolean hasDeadline = DEADLINE.matcher(requestText).find();
        boolean hasFeatures = FEATURES.matcher(requestText).find();

        if (pageReqIndex != null) {
            missing.add(missingDecision("PAGES", "The names of the pages are not specified."));
            requirements.add(requirement("PAGE_COMPONENT", "The names of the pages are not specified.", "MISSING", ""));
        } else {
            missing.add(missingDecision("PAGES", "The pages or screens required are not specified."));
            requirements.add(requirement("PAGE_COMPONENT", "The pages or screens required are not specified.", "MISSING", ""));
        }
        if (!hasDeadline) {
            missing.add(missingDecision("DEADLINE", "The expected delivery deadline is not specified."));
            requirements.add(requirement("DATE_MILESTONE", "The expected delivery deadline is not specified.", "MISSING", ""));
        }
        if (!hasFeatures) {
            missing.add(missingDecision("FEATURES", "The required features are not specified."));
            requirements.add(requirement("FEATURE", "The required features are not specified.", "MISSING", ""));
        }

        // Questions for vague terms
        Integer modernIdx = termIndex.get("modern");
        if (modernIdx != null) {
            questions.add(question(
                    "What does 'modern' mean for this project?",
                    "The request asks for a modern website, but the design direction is open to interpretation.",
                    "MEDIUM",
                    "Design direction changes effort, but it does not block the start of development.",
                    "SINGLE_CHOICE",
                    List.of("Minimal and typography-led", "Bold colours and large imagery", "Dark, high-contrast interface"),
                    true, true, modernIdx));
        }
        Integer quickIdx = null;
        for (String timeTerm : List.of("quickly", "asap", "soon", "fast")) {
            if (termIndex.containsKey(timeTerm)) {
                quickIdx = termIndex.get(timeTerm);
                break;
            }
        }
        if (quickIdx != null) {
            questions.add(question(
                    "What is the target delivery date?",
                    "The request asks for quick delivery but gives no date, so the schedule cannot be planned.",
                    "HIGH",
                    "A missing delivery date blocks planning and pricing.",
                    "DATE", List.of(), false, true, quickIdx));
        }
        for (Map.Entry<String, Integer> entry : termIndex.entrySet()) {
            String term = entry.getKey();
            if (term.equals("modern") || term.equals("quickly") || term.equals("asap")
                    || term.equals("soon") || term.equals("fast")) {
                continue;
            }
            questions.add(question(
                    "What does '" + term + "' mean for this project?",
                    VagueWords.reasonFor(term),
                    "LOW",
                    "This improves clarity but does not block the start of development.",
                    "FREE_TEXT", List.of(), false, true, entry.getValue()));
        }
        if (pageReqIndex != null) {
            questions.add(question(
                    "What are the names of the pages?",
                    "The request gives a page count but does not list the pages, so the deliverables are not defined.",
                    "HIGH",
                    "Page names define the deliverables and the effort needed.",
                    "FREE_TEXT", List.of(), false, false, pageReqIndex));
        } else {
            questions.add(question(
                    "Which pages or screens does the project need?",
                    "The request does not say which pages or screens are required.",
                    "HIGH",
                    "The page list is the base of the deliverables.",
                    "FREE_TEXT", List.of(), false, false, -1));
        }
        if (!hasDeadline) {
            questions.add(question(
                    "What is the deadline for the project?",
                    "The request does not state when the work must be delivered.",
                    "HIGH",
                    "Without a deadline the schedule and price cannot be planned.",
                    "DATE", List.of(), false, true, -1));
        }
        if (!hasFeatures) {
            questions.add(question(
                    "Which features must the project include?",
                    "The request does not list features, so the development scope is open.",
                    "HIGH",
                    "Missing features block an accurate effort estimate.",
                    "FREE_TEXT", List.of(), false, false, -1));
        }

        String firstLine = requestText.strip().lines().findFirst().orElse(requestText).strip();
        if (firstLine.length() > 160) {
            firstLine = firstLine.substring(0, 160) + "...";
        }
        String summary = "The client requests the following: " + firstLine
                + " The analysis lists confirmed, unclear and missing items separately.";

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("summary", summary);
        root.put("requirements", requirements);
        root.put("ambiguities", ambiguities);
        root.put("missingDecisions", missing);
        root.put("questions", questions);
        return mapper.writeValueAsString(root);
    }

    private void collectVagueTerms(
            String requestText,
            Pattern pattern,
            String category,
            List<Map<String, Object>> requirements,
            List<Map<String, Object>> ambiguities,
            Map<String, Integer> termIndex) {
        Matcher m = pattern.matcher(requestText);
        while (m.find()) {
            String term = m.group().toLowerCase(Locale.ROOT);
            if (termIndex.containsKey(term)) {
                continue;
            }
            String quote = m.group();
            String text = "The request asks for '" + term + "', but does not define what that means here.";
            requirements.add(requirement(category, text, "UNCLEAR", quote));
            int idx = requirements.size() - 1;
            termIndex.put(term, idx);
            ambiguities.add(ambiguity(term, quote, VagueWords.reasonFor(term)));
        }
    }

    private static Map<String, Object> requirement(String category, String text, String status, String quote) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("category", category);
        r.put("text", text);
        r.put("status", status);
        r.put("quote", quote);
        return r;
    }

    private static Map<String, Object> ambiguity(String term, String quote, String why) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("term", term);
        a.put("quote", quote);
        a.put("whyUnclear", why);
        return a;
    }

    private static Map<String, Object> missingDecision(String topic, String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("topic", topic);
        m.put("description", description);
        return m;
    }

    private static Map<String, Object> question(
            String text, String reason, String priority, String priorityReason,
            String answerType, List<String> options, boolean allowOther, boolean allowNotDecided,
            int relatedRequirementIndex) {
        Map<String, Object> q = new LinkedHashMap<>();
        q.put("text", text);
        q.put("reason", reason);
        q.put("priority", priority);
        q.put("priorityReason", priorityReason);
        q.put("answerType", answerType);
        q.put("options", options);
        q.put("allowOther", allowOther);
        q.put("allowNotDecided", allowNotDecided);
        q.put("relatedRequirementIndex", relatedRequirementIndex);
        return q;
    }
}
