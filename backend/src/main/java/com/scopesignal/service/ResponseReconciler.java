package com.scopesignal.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.validation.NormalizedSource;
import com.scopesignal.validation.NumberWords;
import com.scopesignal.validation.VagueWords;
import com.scopesignal.web.dto.ResponseAnswerInput;

/**
 * Matches a client response to approved questions with fixed rules. No AI call.
 * Answers are mapped either explicitly by stable question id or from a strict
 * numbered list (1., 2., ...). A response that does not map with confidence is
 * rejected, not guessed. Every answer keeps the exact text from the response
 * and a suggested state. The freelancer reviews each suggestion before use.
 */
@Component
public class ResponseReconciler {

    public static final String ENGINE = "rule-reconciler-v3";
    static final int MAX_ANSWER = 2000;
    static final int MAX_INTERPRETATION = 500;
    static final int MIN_FREE_TEXT = 15;
    private static final int EXCERPT = 240;

    /** A line that starts a numbered answer: "1.", "2)", "Q3:", "Answer 4 -", "#5:". */
    private static final Pattern NUMBERED_LINE = Pattern.compile(
            "^\\s*(?:(?:q(?:uestion)?|answer)\\s*#?\\s*|#\\s*)?(\\d+)\\s*[\\).:\\-]\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_AN_ANSWER = Pattern.compile(
            "(?i)^(n/?a|none|nothing|no answer|not applicable|skip|[-\\u2013\\u2014.]+)$");
    private static final Pattern NOT_DECIDED = Pattern.compile(
            "(?i)\\b(not (yet )?decided|haven'?t decided|have not decided|no decision|still deciding"
                    + "|undecided|not sure|don'?t know|do not know|no idea|tbd|to be (decided|confirmed|determined)"
                    + "|we'?ll see|maybe later)\\b");
    private static final Pattern HEDGE = Pattern.compile(
            "(?i)\\b(maybe|perhaps|probably|roughly|approximately|or so|i think|we think|not certain|whatever"
                    + "|you decide|you choose|it depends|depends on|kind of|sort of|a few|a couple)\\b");
    private static final Pattern YES_NO = Pattern.compile(
            "(?i)^(yes|no|yeah|yep|nope|nah|sure|definitely|absolutely|of course|not really)\\b");
    private static final Pattern YES_START = Pattern.compile(
            "(?i)^(yes|yeah|yep|sure|definitely|absolutely|of course)\\b");
    private static final Pattern NO_START = Pattern.compile(
            "(?i)^(no|nope|nah|not really)\\b");
    private static final Pattern NEGATIVE_WORD = Pattern.compile(
            "(?i)\\b(no|nope|nah|not|never|none)\\b");
    private static final Pattern AFFIRMATIVE_WORD = Pattern.compile(
            "(?i)\\b(yes|yeah|yep|sure|definitely|absolutely)\\b");
    private static final Pattern DATE_HINT = Pattern.compile(
            "(?i)(\\b(january|february|march|april|may|june|july|august|september|october|november|december"
                    + "|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\\b"
                    + "|\\b20\\d{2}\\b"
                    + "|\\b\\d{1,2}[/\\-.]\\d{1,2}([/\\-.]\\d{2,4})?\\b"
                    + "|\\b(next|this|end of|beginning of|start of)\\s+(week|month|year|quarter|spring|summer|autumn|fall|winter)\\b"
                    + "|\\b(within|in)\\s+(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|a few|a couple( of)?)\\s+"
                    + "(day|days|week|weeks|month|months|year|years)\\b"
                    + "|\\b(tomorrow|today|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|weekend)\\b"
                    + "|\\bq[1-4]\\b)");

    /** A response that cannot be mapped to questions with confidence. */
    public static class MappingException extends RuntimeException {
        private final String field;

        public MappingException(String field, String message) {
            super(message);
            this.field = field;
        }

        public String field() {
            return field;
        }
    }

    /**
     * Reconciles the raw client response against the approved questions in their
     * current order. Returns one answer per approved question.
     *
     * When explicitAnswers is non-empty, answers are mapped by questionId only.
     * Otherwise a strict numbered list (1..N, once each, in range) is required.
     */
    public List<ResponseAnswer> reconcile(String rawText, List<ClarificationQuestion> approvedQuestions,
                                          List<Requirement> requirements, int round,
                                          List<ResponseAnswerInput> explicitAnswers) {
        return reconcile(rawText, approvedQuestions, requirements, round, explicitAnswers, List.of());
    }

    /**
     * Reconciles with previous client answers so changed decisions across rounds are detected.
     */
    public List<ResponseAnswer> reconcile(String rawText, List<ClarificationQuestion> approvedQuestions,
                                          List<Requirement> requirements, int round,
                                          List<ResponseAnswerInput> explicitAnswers,
                                          List<ResponseAnswer> previousAnswers) {
        String raw = rawText == null ? "" : rawText;
        List<String> segments = explicitAnswers != null && !explicitAnswers.isEmpty()
                ? explicitSegments(raw, approvedQuestions, explicitAnswers)
                : autoSegments(raw, approvedQuestions.size());
        List<ResponseAnswer> answers = new ArrayList<>();
        int n = 0;
        for (ClarificationQuestion q : approvedQuestions) {
            n++;
            String segment = n - 1 < segments.size() ? segments.get(n - 1) : "";
            answers.add(evaluate("a-" + round + "-" + n, q, segment, raw, requirements,
                    previousAnswers == null ? List.of() : previousAnswers));
        }
        return List.copyOf(answers);
    }

    /** Reconciliation from the numbered list only (no explicit mapping). */
    public List<ResponseAnswer> reconcile(String rawText, List<ClarificationQuestion> approvedQuestions,
                                          List<Requirement> requirements, int round) {
        return reconcile(rawText, approvedQuestions, requirements, round, null, List.of());
    }

    /** Maps explicit answers by stable question id. Text must exist in the raw response. */
    private static List<String> explicitSegments(String raw, List<ClarificationQuestion> questions,
                                                 List<ResponseAnswerInput> inputs) {
        Set<String> known = new HashSet<>();
        for (ClarificationQuestion q : questions) {
            known.add(q.id());
        }
        Map<String, String> byQuestion = new HashMap<>();
        for (ResponseAnswerInput in : inputs) {
            if (in == null) {
                throw new MappingException("answers", "One of the answers is empty.");
            }
            String questionId = in.questionId() == null ? "" : in.questionId().trim();
            if (!known.contains(questionId)) {
                throw new MappingException("answers",
                        "An answer is linked to a question that is not approved. Reload the page and try again.");
            }
            if (byQuestion.containsKey(questionId)) {
                throw new MappingException("answers", "Each question can have only one answer.");
            }
            byQuestion.put(questionId, in.answerText() == null ? "" : in.answerText().trim());
        }
        NormalizedSource source = NormalizedSource.of(raw);
        List<String> segments = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            String text = byQuestion.getOrDefault(questions.get(i).id(), "");
            if (text.isEmpty()) {
                segments.add("");
                continue;
            }
            String candidate = text.length() > MAX_ANSWER ? cutToWord(text, MAX_ANSWER) : text;
            Optional<String> found = source.find(candidate);
            if (found.isEmpty()) {
                throw new MappingException("answers",
                        "The answer for question " + (i + 1) + " must be copied from the client response text.");
            }
            segments.add(found.get());
        }
        return segments;
    }

    /**
     * Splits a numbered response into answers in question order. Throws when the
     * text has no numbered list, starts at a number other than 1, repeats a
     * number, or uses a number outside 1..questionCount. Missing numbers stay
     * unanswered. Plain paragraphs are never mapped by position.
     */
    static List<String> autoSegments(String rawText, int questionCount) {
        String raw = rawText == null ? "" : rawText;
        Map<Integer, StringBuilder> numbered = new HashMap<>();
        Integer current = null;
        boolean numberedList = false;
        for (String line : raw.split("\\R", -1)) {
            Matcher m = NUMBERED_LINE.matcher(line);
            if (m.matches()) {
                int num;
                try {
                    num = Integer.parseInt(m.group(1));
                } catch (NumberFormatException e) {
                    throw unsafeMapping();
                }
                if (!numberedList && num != 1) {
                    throw unsafeMapping();
                }
                if (num < 1 || num > questionCount || numbered.containsKey(num)) {
                    throw unsafeMapping();
                }
                numberedList = true;
                numbered.put(num, new StringBuilder());
                current = num;
                appendLine(numbered.get(num), m.group(2));
            } else if (current != null) {
                appendLine(numbered.get(current), line);
            }
            // Lines before the first numbered block are intro text and are ignored.
        }
        if (!numberedList) {
            throw unsafeMapping();
        }
        List<String> result = new ArrayList<>();
        for (int i = 1; i <= questionCount; i++) {
            result.add(numbered.containsKey(i) ? numbered.get(i).toString().trim() : "");
        }
        return result;
    }

    private static MappingException unsafeMapping() {
        return new MappingException("responseText",
                "Could not match the answers to the questions with confidence. "
                        + "Number each answer once from 1. up to the number of approved questions, "
                        + "or enter each answer under its question.");
    }

    private static void appendLine(StringBuilder sb, String line) {
        String clean = line == null ? "" : line.strip();
        if (clean.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(' ');
        }
        sb.append(clean);
    }

    private ResponseAnswer evaluate(String answerId, ClarificationQuestion q, String segment,
                                    String rawText, List<Requirement> requirements,
                                    List<ResponseAnswer> previousAnswers) {
        String trimmed = segment == null ? "" : segment.strip();
        boolean hasAnswer = !trimmed.isEmpty() && !NOT_AN_ANSWER.matcher(trimmed).matches();

        String answerText = "";
        if (hasAnswer) {
            String candidate = trimmed.length() > MAX_ANSWER ? cutToWord(trimmed, MAX_ANSWER) : trimmed;
            Optional<String> found = NormalizedSource.of(rawText).find(candidate);
            answerText = found.orElse(candidate);
        }

        ResponseAnswerState state;
        String note;
        if (!hasAnswer) {
            state = ResponseAnswerState.UNANSWERED;
            note = "No answer was found for this question in the client response.";
            answerText = "";
        } else if (NOT_DECIDED.matcher(answerText).find()) {
            state = ResponseAnswerState.PARTIALLY_ANSWERED;
            note = "The client has not decided yet. Keep this item open.";
        } else {
            String requirementConflict = ResponseConflictAnalyzer.requirementConflict(q, answerText, requirements);
            String previousConflict = requirementConflict == null
                    ? ResponseConflictAnalyzer.previousConflict(q, answerText, previousAnswers) : null;
            List<String> matchedOptions = matchOptions(q, answerText);
            List<String> vague = VagueWords.findTerms(answerText);
            if (requirementConflict != null) {
                state = ResponseAnswerState.CONFLICTING;
                note = requirementConflict;
            } else if (previousConflict != null) {
                state = ResponseAnswerState.CONFLICTING;
                note = previousConflict;
            } else if (ResponseConflictAnalyzer.internalContradiction(answerText)) {
                state = ResponseAnswerState.CONFLICTING;
                note = "The answer contradicts itself. Ask the client to confirm one clear answer.";
            } else if (!matchedOptions.isEmpty()) {
                if (q.answerType() == AnswerType.SINGLE_CHOICE && matchedOptions.size() > 1) {
                    state = ResponseAnswerState.AMBIGUOUS;
                    note = "The answer matches more than one listed option. Ask the client to pick one.";
                } else {
                    // A listed option is a defined choice, even when its wording contains a vague word.
                    state = ResponseAnswerState.FULLY_ANSWERED;
                    note = matchedOptions.size() == 1
                            ? "The answer matches the option: " + oneLine(matchedOptions.get(0))
                            : "The answer matches the options: " + String.join(", ", matchedOptions);
                }
            } else if (ResponseConflictAnalyzer.incomplete(answerText)) {
                state = ResponseAnswerState.PARTIALLY_ANSWERED;
                note = "The answer is incomplete (it says more is still coming). Ask for the missing details.";
            } else if (!vague.isEmpty() || HEDGE.matcher(answerText).find()) {
                state = ResponseAnswerState.AMBIGUOUS;
                note = vague.isEmpty()
                        ? "The answer uses vague or unsure wording. Ask for a specific answer."
                        : "The answer contains vague wording (\"" + String.join("\", \"", vague)
                                + "\"). Ask for a specific answer.";
            } else {
                Verdict verdict = checkType(q, answerText);
                state = verdict.state();
                note = verdict.note();
            }
        }

        String interpretation = interpret(state, answerText);
        return new ResponseAnswer(answerId, q.id(), q.text(), answerText, state, state,
                interpretation, note, q.relatedRequirementIds(), null);
    }

    private record Verdict(ResponseAnswerState state, String note) {
    }

    private Verdict checkType(ClarificationQuestion q, String answer) {
        AnswerType type = q.answerType() == null ? AnswerType.FREE_TEXT : q.answerType();
        return switch (type) {
            case YES_NO -> {
                boolean startsYes = YES_START.matcher(answer).find();
                boolean startsNo = NO_START.matcher(answer).find();
                boolean hasNegative = NEGATIVE_WORD.matcher(answer).find();
                boolean hasAffirmative = AFFIRMATIVE_WORD.matcher(answer).find();
                if ((startsYes && hasNegative) || (startsNo && hasAffirmative)) {
                    yield new Verdict(ResponseAnswerState.AMBIGUOUS,
                            "The answer mixes yes and no. Ask the client to choose one.");
                }
                if (YES_NO.matcher(answer).find()) {
                    yield new Verdict(ResponseAnswerState.FULLY_ANSWERED, "The client gave a clear yes or no.");
                }
                yield new Verdict(ResponseAnswerState.PARTIALLY_ANSWERED, "The answer is not a clear yes or no.");
            }
            case DATE -> {
                if (DATE_HINT.matcher(answer).find()) {
                    yield new Verdict(ResponseAnswerState.FULLY_ANSWERED, "The answer gives a date or time frame.");
                }
                yield new Verdict(ResponseAnswerState.PARTIALLY_ANSWERED, "The answer does not give a clear date.");
            }
            case NUMBER -> {
                if (!NumberWords.numbersIn(answer).isEmpty()) {
                    yield new Verdict(ResponseAnswerState.FULLY_ANSWERED, "The answer gives a number.");
                }
                yield new Verdict(ResponseAnswerState.PARTIALLY_ANSWERED, "The answer does not give a number.");
            }
            case SINGLE_CHOICE, MULTI_CHOICE -> {
                if (q.allowOther()) {
                    yield new Verdict(ResponseAnswerState.FULLY_ANSWERED,
                            "The client chose an answer outside the listed options.");
                }
                yield new Verdict(ResponseAnswerState.AMBIGUOUS,
                        "The answer does not match any listed option. Ask the client to pick one.");
            }
            case FREE_TEXT -> {
                if (answer.length() >= MIN_FREE_TEXT) {
                    yield new Verdict(ResponseAnswerState.FULLY_ANSWERED, "The answer gives details for the question.");
                }
                yield new Verdict(ResponseAnswerState.PARTIALLY_ANSWERED,
                        "The answer is short. Check that it fully answers the question.");
            }
        };
    }

    /** Returns every listed option that the answer contains. Empty for non-choice questions. */
    private static List<String> matchOptions(ClarificationQuestion q, String answer) {
        if (q.answerType() != AnswerType.SINGLE_CHOICE && q.answerType() != AnswerType.MULTI_CHOICE) {
            return List.of();
        }
        List<String> matched = new ArrayList<>();
        for (String option : q.options()) {
            if (option != null && !option.isBlank() && containsPhrase(answer, option) && !matched.contains(option)) {
                matched.add(option);
            }
        }
        return matched;
    }

    /**
     * Conflicts only against accepted CONFIRMED requirements linked to the question
     * that state a number themselves. A linked requirement without numbers (for
     * example a general objective) cannot conflict with a numeric answer.
     */
    private Requirement findConflict(ClarificationQuestion q, String answer, List<Requirement> requirements) {
        if (NumberWords.numbersIn(answer).isEmpty()) {
            return null;
        }
        Set<String> related = new LinkedHashSet<>(q.relatedRequirementIds());
        for (Requirement r : requirements) {
            if (!related.contains(r.id())) {
                continue;
            }
            if (r.status() != RequirementStatus.CONFIRMED) {
                continue;
            }
            if (r.reviewState() != ReviewState.ACCEPTED && r.reviewState() != ReviewState.EDITED_BY_FREELANCER) {
                continue;
            }
            String allowed = (r.evidence().quote() == null ? "" : r.evidence().quote()) + " " + r.text();
            if (NumberWords.numbersIn(allowed).isEmpty()) {
                continue;
            }
            if (!NumberWords.numbersNotSupportedBy(answer, allowed).isEmpty()) {
                return r;
            }
        }
        return null;
    }

    static String interpret(ResponseAnswerState state, String answerText) {
        String excerpt = excerpt(answerText);
        String text = switch (state) {
            case FULLY_ANSWERED -> "Client answered: " + excerpt;
            case PARTIALLY_ANSWERED -> "Partial answer: " + excerpt + " Confirm what is still missing.";
            case AMBIGUOUS -> "Unclear answer: " + excerpt + " Ask a more specific follow-up.";
            case CONFLICTING -> "Conflicts with an earlier requirement. Client said: " + excerpt + " Check before use.";
            case UNANSWERED -> "No answer was found for this question. It is still open.";
        };
        return cap(text, MAX_INTERPRETATION);
    }

    /** Maps a question to the requirement category its answer belongs to. */
    public static RequirementCategory categoryFor(String questionText) {
        String t = questionText == null ? "" : questionText.toLowerCase(Locale.ROOT);
        if (containsAny(t, "deadline", "delivery date", "target date", "timeline", "how soon",
                "when do", "when will", "when should", "when can", "what date", "which date", "launch")) {
            return RequirementCategory.DATE_MILESTONE;
        }
        if (containsAny(t, "page", "screen")) {
            return RequirementCategory.PAGE_COMPONENT;
        }
        if (containsAny(t, "feature", "form", "login", "signup", "sign-up", "booking", "payment",
                "dashboard", "search", "gallery", "blog", "menu")) {
            return RequirementCategory.FEATURE;
        }
        if (containsAny(t, "who will", "who supplies", "who provides", "supply", "provide", "handle",
                "responsible", "content", "images")) {
            return RequirementCategory.RESPONSIBILITY;
        }
        if (containsAny(t, "accept", "approv", "done", "finished")) {
            return RequirementCategory.ACCEPTANCE_CRITERIA;
        }
        if (containsAny(t, "budget", "price", "cost", "must use", "technology", "constraint", "limit",
                "design", "reference", "style", "look", "brand", "modern", "attractive", "professional",
                "simple", "user-friendly", "mean")) {
            return RequirementCategory.CONSTRAINT;
        }
        return RequirementCategory.DELIVERABLE;
    }

    private static boolean containsAny(String lower, String... words) {
        for (String w : words) {
            if (lower.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsPhrase(String answer, String option) {
        String a = answer.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        String o = option.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        if (o.length() < 2) {
            return false;
        }
        // Whole-word match: option "No" must not match "not" or "nothing".
        String start = Character.isLetterOrDigit(o.charAt(0)) ? "(?<![a-z0-9])" : "";
        String end = Character.isLetterOrDigit(o.charAt(o.length() - 1)) ? "(?![a-z0-9])" : "";
        return Pattern.compile(start + Pattern.quote(o) + end).matcher(a).find();
    }

    private static String cutToWord(String text, int max) {
        String cut = text.substring(0, max);
        int lastSpace = cut.lastIndexOf(' ');
        if (lastSpace > max / 2) {
            cut = cut.substring(0, lastSpace);
        }
        return cut.strip();
    }

    static String excerpt(String answerText) {
        String one = oneLine(answerText);
        if (one.length() <= EXCERPT) {
            return one;
        }
        return one.substring(0, EXCERPT - 3).strip() + "...";
    }

    static String cap(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max - 3).strip() + "..." : value;
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.trim().replaceAll("\\s+", " ");
    }
}
