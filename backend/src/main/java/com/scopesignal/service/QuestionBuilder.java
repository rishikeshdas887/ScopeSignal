package com.scopesignal.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiExtraction.ExtractedQuestion;
import com.scopesignal.model.Ambiguity;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Priority;

/**
 * Builds the clarification question list: valid AI questions plus rule-based
 * questions for anything the AI missed. Priorities come from fixed rules with
 * a written reason, and questions are ordered HIGH first.
 */
@Component
public class QuestionBuilder {

    static final int MAX_QUESTIONS = 40;
    private static final int MAX_TEXT = 500;

    private static final Set<String> TIME_TERMS = Set.of("quickly", "asap", "soon", "fast");
    private static final java.util.regex.Pattern DATE_WORD =
            java.util.regex.Pattern.compile("\\bdate\\b");

    private static final Map<Priority, String> PRIORITY_REASONS = Map.of(
            Priority.HIGH, "An answer here blocks planning, pricing or the start of work.",
            Priority.MEDIUM, "This affects effort and expectations, but does not block the start of work.",
            Priority.LOW, "This improves clarity, but does not block the start of work.");

    private static final Map<MissingTopic, String[]> TOPIC_QUESTIONS = Map.ofEntries(
            Map.entry(MissingTopic.PAGES, new String[] {
                    "What are the names of the pages?",
                    "Page names define the deliverables and the effort needed." }),
            Map.entry(MissingTopic.FEATURES, new String[] {
                    "Which features must the project include?",
                    "Missing features leave the development scope open." }),
            Map.entry(MissingTopic.CONTENT_ASSETS, new String[] {
                    "Who will supply the images and other content?",
                    "Content ownership changes the timeline and the price." }),
            Map.entry(MissingTopic.DEADLINE, new String[] {
                    "What is the deadline for the project?",
                    "Without a deadline the schedule and price cannot be planned." }),
            Map.entry(MissingTopic.DESIGN_REFERENCE, new String[] {
                    "Do you have a design reference or an example site you like?",
                    "A reference turns subjective style words into a shared target." }),
            Map.entry(MissingTopic.ACCEPTANCE_CRITERIA, new String[] {
                    "What must be true for you to accept the finished work?",
                    "Clear acceptance conditions prevent disputes at handover." }),
            Map.entry(MissingTopic.CLIENT_RESPONSIBILITIES, new String[] {
                    "Which tasks will the client handle?",
                    "Unclear responsibilities cause delays during the project." }),
            Map.entry(MissingTopic.DEVELOPER_RESPONSIBILITIES, new String[] {
                    "Which tasks will the developer handle?",
                    "Unclear responsibilities cause delays during the project." }));

    private static final Map<MissingTopic, List<String>> TOPIC_KEYWORDS = Map.ofEntries(
            Map.entry(MissingTopic.PAGES, List.of("page")),
            Map.entry(MissingTopic.FEATURES, List.of("feature")),
            Map.entry(MissingTopic.CONTENT_ASSETS, List.of("content", "image", "supply")),
            Map.entry(MissingTopic.DEADLINE, List.of("deadline", "delivery date", "target date", "timeline")),
            Map.entry(MissingTopic.DESIGN_REFERENCE, List.of("design reference", "reference", "style")),
            Map.entry(MissingTopic.ACCEPTANCE_CRITERIA, List.of("accept", "approv")),
            Map.entry(MissingTopic.CLIENT_RESPONSIBILITIES, List.of("client handle", "client provide", "client supply")),
            Map.entry(MissingTopic.DEVELOPER_RESPONSIBILITIES, List.of("developer handle", "developer provide", "developer supply")));

    public List<ClarificationQuestion> build(
            List<ExtractedQuestion> aiQuestions,
            List<Ambiguity> ambiguities,
            List<MissingDecision> missingDecisions,
            int requirementCount) {

        List<Draft> drafts = new ArrayList<>();
        Set<String> seenTexts = new HashSet<>();

        for (ExtractedQuestion q : aiQuestions) {
            addDraft(drafts, seenTexts, new Draft(
                    q.text(), q.reason(), q.answerType(), q.options(), q.allowOther(), q.allowNotDecided(),
                    relatedFromIndex(q.relatedRequirementIndex(), requirementCount), "AI"));
        }

        for (Ambiguity a : ambiguities) {
            String termLower = a.term().toLowerCase(Locale.ROOT);
            boolean covered = drafts.stream()
                    .anyMatch(d -> d.text.toLowerCase(Locale.ROOT).contains(termLower));
            if (covered) {
                continue;
            }
            if (TIME_TERMS.contains(termLower)) {
                addDraft(drafts, seenTexts, new Draft(
                        "What is the target delivery date?",
                        "The request says '" + a.term() + "' but gives no date, so the schedule cannot be planned.",
                        AnswerType.DATE, List.of(), false, true, a.relatedRequirementIds(), "RULE"));
            } else {
                addDraft(drafts, seenTexts, new Draft(
                        "What does '" + a.term() + "' mean for this project?",
                        a.whyUnclear(), AnswerType.FREE_TEXT, List.of(), false, true,
                        a.relatedRequirementIds(), "RULE"));
            }
        }

        for (MissingDecision m : missingDecisions) {
            List<String> keywords = TOPIC_KEYWORDS.getOrDefault(m.topic(), List.of());
            boolean covered = drafts.stream().anyMatch(d -> {
                String lower = d.text.toLowerCase(Locale.ROOT);
                return keywords.stream().anyMatch(lower::contains);
            });
            if (covered) {
                continue;
            }
            String[] qa = TOPIC_QUESTIONS.getOrDefault(m.topic(),
                    new String[] { "Please clarify: " + m.description(), m.description() });
            AnswerType type = switch (m.topic()) {
                case DEADLINE -> AnswerType.DATE;
                case CONTENT_ASSETS -> AnswerType.FREE_TEXT;
                default -> AnswerType.FREE_TEXT;
            };
            addDraft(drafts, seenTexts, new Draft(
                    qa[0], qa[1], type, List.of(), false, true, List.of(), "RULE"));
        }

        // Fixed priority rules for every question, then HIGH first.
        List<Draft> prioritised = new ArrayList<>();
        for (Draft d : drafts) {
            Priority priority = classify(d.text);
            prioritised.add(d.withPriority(priority, PRIORITY_REASONS.get(priority)));
        }
        prioritised.sort(Comparator.comparingInt(d -> rank(d.priority)));

        List<Draft> limited = prioritised.size() > MAX_QUESTIONS ? prioritised.subList(0, MAX_QUESTIONS) : prioritised;
        List<ClarificationQuestion> result = new ArrayList<>();
        int n = 0;
        for (Draft d : limited) {
            n++;
            result.add(new ClarificationQuestion(
                    "q-" + n,
                    trimTo(d.text, MAX_TEXT),
                    trimTo(d.reason, MAX_TEXT),
                    d.priority,
                    d.priorityReason,
                    d.answerType,
                    d.options,
                    d.allowOther,
                    d.allowNotDecided,
                    d.relatedRequirementIds,
                    false,
                    d.origin,
                    n - 1));
        }
        return List.copyOf(result);
    }

    static Priority classify(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "deadline", "delivery date", "target date", "timeline", "how soon", "when must")
                || DATE_WORD.matcher(lower).find()) {
            return Priority.HIGH;
        }
        if (containsAny(lower, "page", "screen", "feature", "include", "deliverable", "supply", "who will",
                "content", "budget", "price", "scope")) {
            return Priority.HIGH;
        }
        if (containsAny(lower, "design", "reference", "style", "modern", "look", "brand", "accept", "approv",
                "done", "quality", "attractive", "professional", "simple", "user-friendly")) {
            return Priority.MEDIUM;
        }
        return Priority.LOW;
    }

    private static boolean containsAny(String lower, String... words) {
        for (String w : words) {
            if (lower.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static int rank(Priority p) {
        return switch (p) {
            case HIGH -> 0;
            case MEDIUM -> 1;
            case LOW -> 2;
        };
    }

    private static List<String> relatedFromIndex(int index, int requirementCount) {
        if (index < 0 || index >= requirementCount) {
            return List.of();
        }
        return List.of("req-" + (index + 1));
    }

    private static void addDraft(List<Draft> drafts, Set<String> seenTexts, Draft draft) {
        String key = normalize(draft.text);
        if (key.isEmpty() || !seenTexts.add(key)) {
            return;
        }
        drafts.add(draft);
    }

    private static String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String trimTo(String value, int max) {
        String v = value == null ? "" : value.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private record Draft(
            String text,
            String reason,
            AnswerType answerType,
            List<String> options,
            boolean allowOther,
            boolean allowNotDecided,
            List<String> relatedRequirementIds,
            String origin,
            Priority priority,
            String priorityReason) {

        Draft(String text, String reason, AnswerType answerType, List<String> options,
                boolean allowOther, boolean allowNotDecided, List<String> relatedRequirementIds, String origin) {
            this(text, reason, answerType, options, allowOther, allowNotDecided, relatedRequirementIds, origin,
                    Priority.LOW, "");
        }

        Draft withPriority(Priority p, String reason) {
            return new Draft(text, reason, answerType, options, allowOther, allowNotDecided,
                    relatedRequirementIds, origin, p, reason);
        }
    }
}
