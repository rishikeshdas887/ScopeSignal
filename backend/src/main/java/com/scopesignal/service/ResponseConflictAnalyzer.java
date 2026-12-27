package com.scopesignal.service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ReviewState;
import com.scopesignal.validation.NumberWords;

/**
 * Deterministic conflict checks for numbers, dates and date ranges, lists,
 * yes/no decisions, choice answers, changed earlier decisions and internal
 * contradictions. No AI call and no guesses when the data has no comparable value.
 */
final class ResponseConflictAnalyzer {

    private static final String MONTHS =
            "january|february|march|april|may|june|july|august|september|october|november|december"
                    + "|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec";
    private static final Pattern RANGE_DAY_MONTH_YEAR = Pattern.compile(
            "(?i)\\b(\\d{1,2})(?:st|nd|rd|th)?\\s*(?:-|to|until|\\u2013|\\u2014)\\s*(\\d{1,2})(?:st|nd|rd|th)?\\s+"
                    + "(" + MONTHS + ")\\s+(\\d{4})\\b");
    private static final Pattern RANGE_MONTH_DAY = Pattern.compile(
            "(?i)\\b(" + MONTHS + ")\\s+(\\d{1,2})(?:st|nd|rd|th)?\\s*(?:-|to|until|\\u2013|\\u2014)\\s*"
                    + "(?:(" + MONTHS + ")\\s+)?(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})\\b");
    private static final Pattern BETWEEN_RANGE = Pattern.compile(
            "(?i)\\bbetween\\s+(\\d{1,2})(?:st|nd|rd|th)?\\s+(" + MONTHS + ")\\.?,?\\s+(\\d{4})\\s+and\\s+"
                    + "(\\d{1,2})(?:st|nd|rd|th)?\\s+(" + MONTHS + ")\\.?,?\\s+(\\d{4})\\b");
    private static final Pattern DAY_MONTH_YEAR = Pattern.compile(
            "(?i)\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(" + MONTHS + ")\\.?,?\\s+(\\d{4})\\b");
    private static final Pattern MONTH_DAY_YEAR = Pattern.compile(
            "(?i)\\b(" + MONTHS + ")\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})\\b");
    private static final Pattern MONTH_YEAR = Pattern.compile(
            "(?i)\\b(" + MONTHS + ")\\.?,?\\s+(\\d{4})\\b");
    private static final Pattern QUARTER = Pattern.compile("(?i)\\bq([1-4])\\s+(\\d{4})\\b");
    private static final Pattern NUMERIC_DATE = Pattern.compile(
            "(?i)(?<![\\d/.-])(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}|\\d{2})(?![\\d/.-])");
    private static final Pattern ISO_DATE = Pattern.compile(
            "(?i)\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b");
    private static final Pattern DURATION = Pattern.compile(
            "(?i)\\b(?:within|in|up to|no more than|not more than|take|takes|taking|need|needs|require|requires)\\s+"
                    + "(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|a few|a couple(?: of)?)"
                    + "\\s+(day|days|week|weeks|month|months|year|years)\\b");
    private static final Pattern YES = Pattern.compile(
            "(?i)^(yes|yeah|yep|sure|definitely|absolutely|of course)\\b");
    private static final Pattern NO = Pattern.compile(
            "(?i)^(no|nope|nah|not really)\\b");
    private static final Pattern CONTRADICTION = Pattern.compile(
            "(?is)\\b(?:include|includes|including|with|add)\\s+([a-z0-9][a-z0-9 -]{1,30}?)\\b"
                    + "[^.]{0,80}?\\b(?:do not include|does not include|don't include|exclude|excludes|without|no)\\s+"
                    + "\\1\\b");
    private static final Pattern COMPLETE_HINT = Pattern.compile(
            "(?i)\\b(etc\\.?|and so on|and more|more to come|not finished|among others|more later)\\b");
    private static final Pattern LIST_SUBJECT = Pattern.compile(
            "(?i)\\b(page|pages|screen|screens|deliverable|deliverables|feature|features|include|includes"
                    + "|including|template|templates|item|items|list|lists|assets|blog|shop)\\b");

    private ResponseConflictAnalyzer() {
    }

    /** Returns a conflict note against linked accepted scope requirements, or null. */
    static String requirementConflict(ClarificationQuestion q, String answer, List<Requirement> requirements) {
        if (q == null || answer == null || requirements == null) {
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
            String allowed = (r.evidence() == null || r.evidence().quote() == null ? "" : r.evidence().quote())
                    + " " + r.text();
            if (!NumberWords.numbersIn(answer).isEmpty() && !NumberWords.numbersIn(allowed).isEmpty()
                    && !NumberWords.numbersNotSupportedBy(answer, allowed).isEmpty()) {
                return "The answer differs from " + r.id() + ": " + ResponseReconciler.excerpt(r.text())
                        + " (client said: " + ResponseReconciler.excerpt(answer) + ")";
            }
            String date = dateConflict(allowed, answer);
            if (date != null) {
                return "The answer differs from " + r.id() + ": " + date
                        + " (requirement: " + ResponseReconciler.excerpt(r.text()) + ")";
            }
            String list = listConflict(allowed, answer, q.text());
            if (list != null) {
                return "The answer differs from " + r.id() + ": " + list
                        + " (requirement: " + ResponseReconciler.excerpt(r.text()) + ")";
            }
        }
        return null;
    }

    /** Returns a conflict note when the new answer changes the client's earlier answer, or null. */
    static String previousConflict(ClarificationQuestion q, String answer, List<ResponseAnswer> previousAnswers) {
        if (q == null || answer == null || previousAnswers == null || previousAnswers.isEmpty()) {
            return null;
        }
        ResponseAnswer previous = findPrevious(q, previousAnswers);
        if (previous == null || previous.answerText() == null || previous.answerText().isBlank()) {
            return null;
        }
        String oldText = previous.answerText();
        Boolean oldYesNo = yesNo(oldText);
        Boolean newYesNo = yesNo(answer);
        if (oldYesNo != null && newYesNo != null && !oldYesNo.equals(newYesNo)) {
            return changed("yes/no decision", oldText, answer);
        }
        List<String> oldChoices = matchedOptions(q, oldText);
        List<String> newChoices = matchedOptions(q, answer);
        if (!oldChoices.isEmpty() && !newChoices.isEmpty()
                && !new HashSet<>(oldChoices).equals(new HashSet<>(newChoices))) {
            return changed("choice", oldText, answer);
        }
        List<DateRange> oldDates = ranges(oldText);
        List<DateRange> newDates = ranges(answer);
        if (!oldDates.isEmpty() && !newDates.isEmpty() && !overlapsAny(oldDates, newDates)) {
            return changed("date", oldText, answer);
        }
        Integer oldDuration = durationDays(oldText);
        Integer newDuration = durationDays(answer);
        if (oldDuration != null && newDuration != null && !oldDuration.equals(newDuration)) {
            return changed("time frame", oldText, answer);
        }
        if (isNumericQuestion(q)) {
            Set<String> oldNumbers = NumberWords.numbersIn(oldText);
            Set<String> newNumbers = NumberWords.numbersIn(answer);
            if (!oldNumbers.isEmpty() && !newNumbers.isEmpty() && !oldNumbers.equals(newNumbers)) {
                return changed("number", oldText, answer);
            }
        }
        if (LIST_SUBJECT.matcher(q.text() == null ? "" : q.text()).find()) {
            List<String> oldItems = extractItems(oldText);
            List<String> newItems = extractItems(answer);
            if (oldItems.size() >= 2 && newItems.size() >= 2 && !itemsAgree(oldItems, newItems)) {
                return changed("list", oldText, answer);
            }
        }
        return null;
    }

    static boolean internalContradiction(String answer) {
        return answer != null && !answer.isBlank() && CONTRADICTION.matcher(answer).find();
    }

    static boolean incomplete(String answer) {
        return answer != null && COMPLETE_HINT.matcher(answer).find();
    }

    private static ResponseAnswer findPrevious(ClarificationQuestion q, List<ResponseAnswer> previousAnswers) {
        ResponseAnswer found = null;
        for (ResponseAnswer answer : previousAnswers) {
            if (answer == null || answer.questionId() == null) {
                continue;
            }
            boolean sameQuestion = answer.questionId().equals(q.id());
            boolean parentQuestion = q.parentQuestionId() != null
                    && answer.questionId().equals(q.parentQuestionId());
            if (sameQuestion || parentQuestion) {
                found = answer;
            }
        }
        return found;
    }

    private static Boolean yesNo(String text) {
        if (text == null) {
            return null;
        }
        String clean = text.trim();
        if (YES.matcher(clean).find()) {
            return Boolean.TRUE;
        }
        if (NO.matcher(clean).find()) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static List<String> matchedOptions(ClarificationQuestion q, String answer) {
        List<String> matched = new ArrayList<>();
        if (q.options() == null) {
            return matched;
        }
        String lower = answer == null ? "" : answer.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        for (String option : q.options()) {
            if (option == null || option.isBlank()) {
                continue;
            }
            String o = option.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
            if (o.length() < 2) {
                continue;
            }
            String start = Character.isLetterOrDigit(o.charAt(0)) ? "(?<![a-z0-9])" : "";
            String end = Character.isLetterOrDigit(o.charAt(o.length() - 1)) ? "(?![a-z0-9])" : "";
            if (Pattern.compile(start + Pattern.quote(o) + end).matcher(lower).find() && !matched.contains(option)) {
                matched.add(option);
            }
        }
        return matched;
    }

    private static boolean isNumericQuestion(ClarificationQuestion q) {
        if (q.answerType() != null && q.answerType().name().equals("NUMBER")) {
            return true;
        }
        String text = q.text() == null ? "" : q.text().toLowerCase(Locale.ROOT);
        return Pattern.compile("\\b(how many|how much|how long|number of|pages?|budget|price|cost|weeks?|days?|months?)\\b")
                .matcher(text).find();
    }

    private static String changed(String kind, String oldText, String answer) {
        return "The client changed an earlier " + kind + " from \"" + ResponseReconciler.excerpt(oldText)
                + "\" to \"" + ResponseReconciler.excerpt(answer) + "\". Confirm the correct decision.";
    }

    /** Date conflict between a requirement and an answer. Returns detail or null. */
    static String dateConflict(String requirement, String answer) {
        List<DateRange> required = ranges(requirement);
        List<DateRange> given = ranges(answer);
        if (!required.isEmpty() && !given.isEmpty()) {
            for (DateRange candidate : given) {
                boolean allowed = false;
                for (DateRange limit : required) {
                    if (allows(requirement, limit, candidate)) {
                        allowed = true;
                        break;
                    }
                }
                if (!allowed) {
                    return "the date " + candidate.describe() + " does not fit the required date "
                            + required.get(0).describe();
                }
            }
        }
        Integer requiredDuration = durationDays(requirement);
        Integer givenDuration = durationDays(answer);
        if (requiredDuration != null && givenDuration != null && givenDuration > requiredDuration) {
            return "the time frame of " + givenDuration + " days is longer than the required "
                    + requiredDuration + " days";
        }
        return null;
    }

    private static boolean allows(String requirement, DateRange limit, DateRange answer) {
        String lower = requirement.toLowerCase(Locale.ROOT);
        boolean latest = Pattern.compile("\\b(by|before|no later than|deadline|due|until|end of)\\b").matcher(lower).find();
        boolean earliest = Pattern.compile("\\b(after|from|starting|no earlier than|not before|beginning of)\\b")
                .matcher(lower).find();
        if (latest && !earliest) {
            return !answer.end().isAfter(limit.end());
        }
        if (earliest && !latest) {
            return !answer.start().isBefore(limit.start());
        }
        return !answer.start().isAfter(limit.end()) && !answer.end().isBefore(limit.start());
    }

    private static boolean overlapsAny(List<DateRange> a, List<DateRange> b) {
        for (DateRange x : a) {
            for (DateRange y : b) {
                if (!x.start().isAfter(y.end()) && !x.end().isBefore(y.start())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Extracts explicit dates, month ranges and quarters. Empty when no date exists. */
    static List<DateRange> ranges(String text) {
        List<DateRange> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        // Full dates are recorded first so a month-year pattern cannot add the
        // whole month for the same words (for example "15 March 2027").
        List<int[]> consumed = new ArrayList<>();
        Matcher m = BETWEEN_RANGE.matcher(text);
        while (m.find()) {
            consumed.add(new int[] {m.start(), m.end()});
            add(out, date(Integer.parseInt(m.group(1)), month(m.group(2)), Integer.parseInt(m.group(3))),
                    date(Integer.parseInt(m.group(4)), month(m.group(5)), Integer.parseInt(m.group(6))));
        }
        m = RANGE_DAY_MONTH_YEAR.matcher(text);
        while (m.find()) {
            if (overlaps(consumed, m.start(), m.end())) {
                continue;
            }
            consumed.add(new int[] {m.start(), m.end()});
            int month = month(m.group(3));
            int year = Integer.parseInt(m.group(4));
            add(out, date(Integer.parseInt(m.group(1)), month, year),
                    date(Integer.parseInt(m.group(2)), month, year));
        }
        m = RANGE_MONTH_DAY.matcher(text);
        while (m.find()) {
            if (overlaps(consumed, m.start(), m.end())) {
                continue;
            }
            consumed.add(new int[] {m.start(), m.end()});
            int startMonth = month(m.group(1));
            int endMonth = m.group(3) == null ? startMonth : month(m.group(3));
            int year = Integer.parseInt(m.group(5));
            add(out, date(Integer.parseInt(m.group(2)), startMonth, year),
                    date(Integer.parseInt(m.group(4)), endMonth, year));
        }
        m = DAY_MONTH_YEAR.matcher(text);
        while (m.find()) {
            if (overlaps(consumed, m.start(), m.end())) {
                continue;
            }
            consumed.add(new int[] {m.start(), m.end()});
            LocalDate d = date(Integer.parseInt(m.group(1)), month(m.group(2)), Integer.parseInt(m.group(3)));
            if (d != null) {
                add(out, d, d);
            }
        }
        m = MONTH_DAY_YEAR.matcher(text);
        while (m.find()) {
            if (overlaps(consumed, m.start(), m.end())) {
                continue;
            }
            consumed.add(new int[] {m.start(), m.end()});
            LocalDate d = date(Integer.parseInt(m.group(2)), month(m.group(1)), Integer.parseInt(m.group(3)));
            if (d != null) {
                add(out, d, d);
            }
        }
        m = MONTH_YEAR.matcher(text);
        while (m.find()) {
            if (overlaps(consumed, m.start(), m.end())) {
                continue;
            }
            YearMonth ym = yearMonth(Integer.parseInt(m.group(2)), month(m.group(1)));
            if (ym != null) {
                add(out, ym.atDay(1), ym.atEndOfMonth());
            }
        }
        m = QUARTER.matcher(text);
        while (m.find()) {
            int q = Integer.parseInt(m.group(1));
            int year = Integer.parseInt(m.group(2));
            YearMonth start = YearMonth.of(year, (q - 1) * 3 + 1);
            add(out, start.atDay(1), start.plusMonths(2).atEndOfMonth());
        }
        m = ISO_DATE.matcher(text);
        while (m.find()) {
            LocalDate d = date(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
            if (d != null) {
                add(out, d, d);
            }
        }
        m = NUMERIC_DATE.matcher(text);
        while (m.find()) {
            int year = Integer.parseInt(m.group(3));
            if (year < 100) {
                year += 2000;
            }
            LocalDate d = date(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), year);
            if (d != null) {
                add(out, d, d);
            }
        }
        return out;
    }

    private static boolean overlaps(List<int[]> spans, int start, int end) {
        for (int[] span : spans) {
            if (start < span[1] && end > span[0]) {
                return true;
            }
        }
        return false;
    }

    private static void add(List<DateRange> out, LocalDate start, LocalDate end) {
        if (start != null && end != null) {
            DateRange range = new DateRange(start, end);
            if (!out.contains(range)) {
                out.add(range);
            }
        }
    }

    private static LocalDate date(int day, int month, int year) {
        if (month < 1 || month > 12) {
            return null;
        }
        try {
            return LocalDate.of(year, month, day);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static YearMonth yearMonth(int year, int month) {
        if (month < 1 || month > 12) {
            return null;
        }
        try {
            return YearMonth.of(year, month);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static int month(String token) {
        String t = token.toLowerCase(Locale.ROOT);
        if (t.length() >= 3) {
            t = t.substring(0, 3);
        }
        return switch (t) {
            case "jan" -> 1;
            case "feb" -> 2;
            case "mar" -> 3;
            case "apr" -> 4;
            case "may" -> 5;
            case "jun" -> 6;
            case "jul" -> 7;
            case "aug" -> 8;
            case "sep" -> 9;
            case "oct" -> 10;
            case "nov" -> 11;
            case "dec" -> 12;
            default -> 0;
        };
    }

    /** Duration in days for "within N days/weeks/months/years", or null. */
    static Integer durationDays(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = DURATION.matcher(text);
        if (!m.find()) {
            return null;
        }
        Integer value = number(m.group(1));
        if (value == null) {
            return null;
        }
        String unit = m.group(2).toLowerCase(Locale.ROOT);
        if (unit.startsWith("day")) {
            return value;
        }
        if (unit.startsWith("week")) {
            return value * 7;
        }
        if (unit.startsWith("month")) {
            return value * 30;
        }
        return value * 365;
    }

    private static Integer number(String token) {
        String t = token.toLowerCase(Locale.ROOT);
        if (t.matches("\\d+")) {
            try {
                return Integer.parseInt(t);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return switch (t) {
            case "one" -> 1;
            case "two" -> 2;
            case "three" -> 3;
            case "four" -> 4;
            case "five" -> 5;
            case "six" -> 6;
            case "seven" -> 7;
            case "eight" -> 8;
            case "nine" -> 9;
            case "ten" -> 10;
            case "eleven" -> 11;
            case "twelve" -> 12;
            case "a few" -> 3;
            case "a couple", "a couple of" -> 2;
            default -> null;
        };
    }

    /** List conflict between a requirement and answer. Returns detail or null. */
    static String listConflict(String requirement, String answer, String questionText) {
        String subject = (requirement == null ? "" : requirement) + " " + (questionText == null ? "" : questionText);
        if (!LIST_SUBJECT.matcher(subject).find()) {
            return null;
        }
        List<String> requiredItems = extractItems(requirement);
        List<String> answerItems = extractItems(answer);
        if (requiredItems.size() < 2 || answerItems.size() < 2) {
            return null;
        }
        List<String> missing = new ArrayList<>();
        for (String required : requiredItems) {
            if (answerItems.stream().noneMatch(a -> itemMatches(required, a))) {
                missing.add(required);
            }
        }
        List<String> extra = new ArrayList<>();
        for (String given : answerItems) {
            if (requiredItems.stream().noneMatch(r -> itemMatches(r, given))) {
                extra.add(given);
            }
        }
        if (missing.isEmpty() && extra.isEmpty()) {
            return null;
        }
        // Only report a list conflict when the two lists clearly talk about the same items.
        if (missing.size() == requiredItems.size() && extra.size() == answerItems.size()) {
            return null;
        }
        StringBuilder detail = new StringBuilder("the list does not match the current scope");
        if (!missing.isEmpty()) {
            detail.append("; missing: ").append(String.join(", ", missing));
        }
        if (!extra.isEmpty()) {
            detail.append("; added: ").append(String.join(", ", extra));
        }
        return detail.toString();
    }

    static List<String> extractItems(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        String candidate = text.trim();
        int colon = candidate.lastIndexOf(':');
        if (colon >= 0 && colon < candidate.length() - 1) {
            candidate = candidate.substring(colon + 1);
        } else {
            Matcher hint = Pattern.compile("(?i)\\b(?:including|such as|contains|must have|needs? to have)\\b")
                    .matcher(candidate);
            if (hint.find()) {
                candidate = candidate.substring(hint.end());
            } else if (!candidate.contains(",") && !candidate.contains(";") && !candidate.contains("\n")) {
                return out;
            }
        }
        String[] parts = candidate.split("(?i)\\s*[,;\\n]\\s*|\\s+and\\s+");
        for (String part : parts) {
            String clean = part.trim()
                    .replaceAll("^[\\-*\\u2022\\d.)\\s]+", "")
                    .replaceAll("[,.;]+$", "")
                    .trim();
            if (clean.length() >= 2 && clean.length() <= 60) {
                out.add(clean);
            }
        }
        return out;
    }

    private static boolean itemsAgree(List<String> a, List<String> b) {
        List<String> missing = new ArrayList<>();
        for (String item : a) {
            if (b.stream().noneMatch(other -> itemMatches(item, other))) {
                missing.add(item);
            }
        }
        List<String> extra = new ArrayList<>();
        for (String item : b) {
            if (a.stream().noneMatch(other -> itemMatches(item, other))) {
                extra.add(item);
            }
        }
        return missing.isEmpty() && extra.isEmpty();
    }

    private static boolean itemMatches(String a, String b) {
        String x = normalizeItem(a);
        String y = normalizeItem(b);
        if (x.isEmpty() || y.isEmpty()) {
            return false;
        }
        return x.equals(y) || x.contains(y) || y.contains(x);
    }

    private static String normalizeItem(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("\\b(the|a|an|our|my|your)\\b", " ")
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    record DateRange(LocalDate start, LocalDate end) {
        String describe() {
            if (start.equals(end)) {
                return start.toString();
            }
            return start + " to " + end;
        }
    }
}
