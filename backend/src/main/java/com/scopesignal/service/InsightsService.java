package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.ScopeVersionItem;
import com.scopesignal.model.SessionState;
import com.scopesignal.web.dto.ReviewSummary;
import com.scopesignal.web.dto.ScopeImpact;
import com.scopesignal.web.dto.ScopeVersionComparison;
import com.scopesignal.web.dto.SatisfactionSummary;
import com.scopesignal.web.dto.SessionInsights;
import com.scopesignal.web.dto.TrendPoint;

/** Computes clarity progress and anonymous satisfaction statistics from real stored data only. */
@Service
public class InsightsService {

    static final String INSUFFICIENT_MESSAGE =
            "Client insights are being collected. Aggregate results will appear when sufficient feedback is available.";

    private final SessionStore store;
    private final FeedbackService feedbackService;
    private final int threshold;

    public InsightsService(SessionStore store, FeedbackService feedbackService,
                           @Value("${scopesignal.feedback.public-threshold:5}") int threshold) {
        this.store = store;
        this.feedbackService = feedbackService;
        this.threshold = Math.max(1, threshold);
    }

    public SatisfactionSummary satisfaction() {
        List<Feedback> feedback = feedbackService.allFeedback();
        int count = feedback.size();
        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int i = 1; i <= 5; i++) {
            distribution.put(String.valueOf(i), 0L);
        }
        List<ReviewSummary> reviews = publicReviews(feedback);
        if (count < threshold) {
            return new SatisfactionSummary(false, count, threshold, INSUFFICIENT_MESSAGE,
                    "No public statistics yet.", null, Map.of(), distribution, List.of(), List.of(), reviews);
        }
        long totalClarity = 0;
        long totalUsefulness = 0;
        long totalAccuracy = 0;
        long totalOverall = 0;
        Map<String, List<Integer>> byDay = new TreeMap<>();
        List<String> comments = new ArrayList<>();
        for (Feedback f : feedback) {
            totalClarity += f.clarityRating();
            totalUsefulness += f.usefulnessRating();
            totalAccuracy += f.accuracyRating();
            totalOverall += f.overallRating();
            distribution.merge(String.valueOf(f.overallRating()), 1L, Long::sum);
            String day = f.createdAt() != null && f.createdAt().length() >= 10
                    ? f.createdAt().substring(0, 10) : "unknown";
            byDay.computeIfAbsent(day, k -> new ArrayList<>()).add(f.overallRating());
            if (f.consentPublic() && f.moderated() && f.comment() != null && !f.comment().isBlank()) {
                String clean = Anonymizer.clean(f.comment());
                if (clean != null) {
                    comments.add(clean);
                }
            }
        }
        Map<String, Double> averages = new LinkedHashMap<>();
        averages.put("clarity", round1((double) totalClarity / count));
        averages.put("usefulness", round1((double) totalUsefulness / count));
        averages.put("accuracy", round1((double) totalAccuracy / count));
        averages.put("overall", round1((double) totalOverall / count));
        List<TrendPoint> trend = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> entry : byDay.entrySet()) {
            double avg = entry.getValue().stream().mapToInt(Integer::intValue).average().orElse(0);
            trend.add(new TrendPoint(entry.getKey(), round1(avg), entry.getValue().size()));
        }
        return new SatisfactionSummary(
                true, count, threshold,
                "Aggregate results are ready.",
                "Based on " + count + " anonymous feedback submissions.",
                round1((double) totalOverall / count),
                averages, distribution, trend, List.copyOf(comments), reviews);
    }

    /**
     * Reviews that clients explicitly agreed to share publicly. They are anonymous,
     * cleaned of personal details and shown without waiting for the statistics threshold.
     */
    private static List<ReviewSummary> publicReviews(List<Feedback> feedback) {
        List<ReviewSummary> reviews = new ArrayList<>();
        for (int i = feedback.size() - 1; i >= 0; i--) {
            Feedback f = feedback.get(i);
            if (!f.consentPublic() || f.comment() == null || f.comment().isBlank()) {
                continue;
            }
            String clean = Anonymizer.clean(f.comment());
            if (clean != null) {
                reviews.add(new ReviewSummary(clean, f.overallRating(), f.createdAt()));
            }
        }
        return List.copyOf(reviews);
    }

    public SessionInsights sessionInsights(String sessionId) {
        SessionState session = store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
        List<ClarificationQuestion> approved = session.analysis().questions().stream()
                .filter(ClarificationQuestion::approved)
                .toList();
        Map<String, ResponseAnswerState> latest = new LinkedHashMap<>();
        for (ClientResponse response : session.responses()) {
            for (ResponseAnswer answer : response.answers()) {
                latest.put(answer.questionId(), answer.state());
            }
        }
        int fully = 0;
        int partial = 0;
        int ambiguous = 0;
        int conflicting = 0;
        int unanswered = 0;
        List<String> remaining = new ArrayList<>();
        session.analysis().missingDecisions().forEach(m -> remaining.add(m.description()));
        for (ClarificationQuestion q : approved) {
            ResponseAnswerState state = latest.get(q.id());
            if (state == null) {
                unanswered++;
                remaining.add("Open question: " + q.text());
            } else {
                switch (state) {
                    case FULLY_ANSWERED -> fully++;
                    case PARTIALLY_ANSWERED -> {
                        partial++;
                        remaining.add("Partially answered: " + q.text());
                    }
                    case AMBIGUOUS -> {
                        ambiguous++;
                        remaining.add("Ambiguous answer: " + q.text());
                    }
                    case CONFLICTING -> {
                        conflicting++;
                        remaining.add("Conflicting answer: " + q.text());
                    }
                    case UNANSWERED -> {
                        unanswered++;
                        remaining.add("Unanswered: " + q.text());
                    }
                }
            }
        }
        int total = approved.size();
        double rate = total == 0 ? 0.0 : round1((double) fully * 100.0 / total);
        List<String> remainingCopy = remaining.size() > 60
                ? List.copyOf(remaining.subList(0, 60)) : List.copyOf(remaining);
        return new SessionInsights(
                total, fully, partial, ambiguous, conflicting, unanswered,
                remainingCopy.size(), rate,
                total == 0 ? "Approve questions to start tracking clarity."
                        : "Resolution rate: " + rate + "% of approved questions are fully answered.",
                remainingCopy,
                session.events(),
                buildVersions(session));
    }

    public List<ScopeVersion> versions(String sessionId) {
        SessionState session = store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
        return buildVersions(session);
    }

    /** Compares any two stored versions. Defaults to the first and latest versions. */
    public ScopeVersionComparison compare(String sessionId, String fromId, String toId) {
        SessionState session = store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
        List<ScopeVersion> all = buildVersions(session);
        if (all.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No scope versions exist for this analysis yet.");
        }
        ScopeVersion from = findVersion(all, fromId);
        ScopeVersion to = findVersion(all, toId);
        if (from == null) {
            from = all.get(0);
        }
        if (to == null) {
            to = all.get(all.size() - 1);
        }
        if (fromId != null && !fromId.isBlank() && findVersion(all, fromId) == null) {
            throw versionNotFound();
        }
        if (toId != null && !toId.isBlank() && findVersion(all, toId) == null) {
            throw versionNotFound();
        }
        List<ScopeChange> changes = ScopeVersionService.diff(from.items(), from.unresolvedDecisions(),
                to.items(), to.unresolvedDecisions(), "COMPARE",
                "Comparing " + from.label() + " with " + to.label() + ".", null);
        changes = attributeChanges(changes, all, all.indexOf(from), all.indexOf(to));
        int added = 0;
        int removed = 0;
        int modified = 0;
        for (ScopeChange c : changes) {
            switch (c.type()) {
                case ScopeChange.ADDED -> added++;
                case ScopeChange.REMOVED -> removed++;
                case ScopeChange.MODIFIED, ScopeChange.CLASSIFICATION_CHANGED,
                        ScopeChange.ACCEPTANCE_CRITERIA_UPDATED, ScopeChange.DEADLINE_UPDATED,
                        ScopeChange.DELIVERABLE_UPDATED -> modified++;
                default -> { }
            }
        }
        ScopeImpact impact = impact(from, to, changes);
        return new ScopeVersionComparison(from, to, changes, added, removed, modified, impact,
                from.hashValid(), to.hashValid());
    }

    /** Computes structured impact only from stored snapshot data. Unknown fields are stated, not guessed. */
    static ScopeImpact impact(ScopeVersion from, ScopeVersion to, List<ScopeChange> changes) {
        Map<String, ScopeVersionItem> before = new LinkedHashMap<>();
        for (ScopeVersionItem item : from.items()) {
            before.put(item.id(), item);
        }
        Map<String, ScopeVersionItem> after = new LinkedHashMap<>();
        for (ScopeVersionItem item : to.items()) {
            after.put(item.id(), item);
        }
        LinkedHashMap<String, String> deliverables = new LinkedHashMap<>();
        List<String> checklist = new ArrayList<>();
        List<String> deadlines = new ArrayList<>();
        java.util.LinkedHashSet<String> sections = new java.util.LinkedHashSet<>();
        List<String> resolved = new ArrayList<>();
        for (ScopeChange change : changes) {
            if (ScopeChange.RESOLVED_DECISION.equals(change.type())) {
                if (change.before() != null) {
                    resolved.add(change.before());
                }
                sections.add("Unresolved decisions");
                continue;
            }
            if (ScopeChange.UNRESOLVED_DECISION.equals(change.type())) {
                sections.add("Unresolved decisions");
                continue;
            }
            if (ScopeChange.BRIEF_EDITED.equals(change.type())) {
                sections.add(briefSection(change.after()));
                continue;
            }
            String id = change.requirementId();
            if (id == null) {
                continue;
            }
            ScopeVersionItem oldItem = before.get(id);
            ScopeVersionItem newItem = after.get(id);
            ScopeVersionItem item = newItem != null ? newItem : oldItem;
            if (item == null) {
                continue;
            }
            String category = newItem != null && newItem.category() != null
                    ? newItem.category() : oldItem == null ? null : oldItem.category();
            String text = newItem != null ? newItem.text() : oldItem.text();
            String oldText = oldItem == null ? null : oldItem.text();
            if (isDeliverable(category)) {
                if (text != null && !text.isBlank()) {
                    deliverables.putIfAbsent(text, text);
                }
                sections.add("Deliverables");
                boolean wasChecklist = isChecklist(oldItem);
                boolean isChecklist = isChecklist(newItem);
                if (oldItem == null && isChecklist) {
                    checklist.add("Added: " + newItem.text());
                } else if (newItem == null && wasChecklist) {
                    checklist.add("Removed: " + oldItem.text());
                } else if (wasChecklist || isChecklist) {
                    if (!Objects.equals(oldText, text)) {
                        checklist.add("Updated: " + (oldText == null ? "" : oldText) + " -> "
                                + (text == null ? "" : text));
                    }
                }
            }
            if (RequirementCategory.FEATURE.name().equals(category)) {
                sections.add("Features");
            } else if (RequirementCategory.CONSTRAINT.name().equals(category)) {
                sections.add("Constraints");
            } else if (RequirementCategory.DATE_MILESTONE.name().equals(category)
                    || ScopeChange.DEADLINE_UPDATED.equals(change.type())) {
                sections.add("Dates and milestones");
                if (oldItem == null) {
                    deadlines.add("Added: " + text);
                } else if (newItem == null) {
                    deadlines.add("Removed: " + oldText);
                } else if (!Objects.equals(oldText, text)) {
                    deadlines.add(oldText + " -> " + text);
                }
            } else if (RequirementCategory.RESPONSIBILITY.name().equals(category)) {
                String lower = text == null ? "" : text.toLowerCase(java.util.Locale.ROOT);
                sections.add(lower.contains("client") || lower.contains("customer")
                        ? "Client responsibilities" : "Developer responsibilities");
            } else if (RequirementCategory.ACCEPTANCE_CRITERIA.name().equals(category)) {
                sections.add("Acceptance criteria");
            } else if (RequirementCategory.OBJECTIVE.name().equals(category)) {
                sections.add("Objective");
            }
        }
        List<String> open = new ArrayList<>(to.unresolvedDecisions());
        if (!open.isEmpty() || changes.stream().anyMatch(c -> ScopeChange.UNRESOLVED_DECISION.equals(c.type()))) {
            sections.add("Unresolved decisions");
        }
        return new ScopeImpact(
                List.copyOf(deliverables.values()), checklist, deadlines, List.copyOf(sections),
                resolved, open, List.of(), List.of(),
                false,
                "Budget impact cannot be calculated: ScopeSignal does not store structured budget data. "
                        + "No budget change is inferred from text.",
                "Checklist changes use the same confirmed deliverable, page and content items as the brief checklist.",
                "Dependency impact cannot be calculated: ScopeSignal does not store structured dependency data yet.",
                "Priority impact is not supported: requirements do not store a priority field.",
                "This is a scope decision record, not a legal contract or a signed acceptance.");
    }

    private static boolean isDeliverable(String category) {
        return RequirementCategory.DELIVERABLE.name().equals(category)
                || RequirementCategory.PAGE_COMPONENT.name().equals(category)
                || RequirementCategory.CONTENT_ASSET.name().equals(category)
                || RequirementCategory.FEATURE.name().equals(category);
    }

    private static boolean isChecklist(ScopeVersionItem item) {
        if (item == null || item.category() == null || !"CONFIRMED".equals(item.status())) {
            return false;
        }
        return RequirementCategory.DELIVERABLE.name().equals(item.category())
                || RequirementCategory.PAGE_COMPONENT.name().equals(item.category())
                || RequirementCategory.CONTENT_ASSET.name().equals(item.category());
    }

    private static String briefSection(String field) {
        if (field == null) {
            return "Brief";
        }
        return switch (field) {
            case "projectTitle" -> "Project title";
            case "objective" -> "Objective";
            case "deliverables" -> "Deliverables";
            case "features" -> "Features";
            case "constraints" -> "Constraints";
            case "datesAndMilestones" -> "Dates and milestones";
            case "clientResponsibilities" -> "Client responsibilities";
            case "developerResponsibilities" -> "Developer responsibilities";
            case "acceptanceCriteria" -> "Acceptance criteria";
            case "unresolvedDecisions" -> "Unresolved decisions";
            case "toBeConfirmed" -> "To be confirmed";
            default -> field;
        };
    }

    /**
     * Replaces generic comparison wording with the stored explanation, origin and source of the
     * version that actually produced each change. This keeps client answers and freelancer actions
     * traceable when two non-adjacent versions are compared.
     */
    private static List<ScopeChange> attributeChanges(List<ScopeChange> changes, List<ScopeVersion> all,
                                                       int fromIndex, int toIndex) {
        if (fromIndex < 0 || toIndex <= fromIndex) {
            return changes;
        }
        List<ScopeChange> recorded = new ArrayList<>();
        for (int i = fromIndex + 1; i <= toIndex && i < all.size(); i++) {
            recorded.addAll(all.get(i).changes());
        }
        List<ScopeChange> result = new ArrayList<>();
        for (ScopeChange change : changes) {
            ScopeChange source = null;
            for (int i = recorded.size() - 1; i >= 0; i--) {
                ScopeChange candidate = recorded.get(i);
                if (matches(change, candidate)) {
                    source = candidate;
                    break;
                }
            }
            if (source == null) {
                result.add(change);
            } else {
                result.add(new ScopeChange(
                        change.type(), change.requirementId(), change.before(), change.after(),
                        source.explanation(), source.origin(), source.sourceId(),
                        source.affectedDeliverable() != null ? source.affectedDeliverable() : change.affectedDeliverable()));
            }
        }
        return List.copyOf(result);
    }

    private static boolean matches(ScopeChange change, ScopeChange recorded) {
        if (change.requirementId() != null) {
            if (!change.requirementId().equals(recorded.requirementId())) {
                return false;
            }
            if (ScopeChange.ADDED.equals(change.type())) {
                return ScopeChange.ADDED.equals(recorded.type());
            }
            if (ScopeChange.REMOVED.equals(change.type())) {
                return ScopeChange.REMOVED.equals(recorded.type());
            }
            return ScopeChange.MODIFIED.equals(recorded.type())
                    || ScopeChange.CLASSIFICATION_CHANGED.equals(recorded.type())
                    || ScopeChange.ACCEPTANCE_CRITERIA_UPDATED.equals(recorded.type())
                    || ScopeChange.DEADLINE_UPDATED.equals(recorded.type())
                    || ScopeChange.DELIVERABLE_UPDATED.equals(recorded.type());
        }
        if (ScopeChange.UNRESOLVED_DECISION.equals(change.type())) {
            return ScopeChange.UNRESOLVED_DECISION.equals(recorded.type())
                    && Objects.equals(change.after(), recorded.after());
        }
        if (ScopeChange.RESOLVED_DECISION.equals(change.type())) {
            return ScopeChange.RESOLVED_DECISION.equals(recorded.type())
                    && Objects.equals(change.before(), recorded.before());
        }
        return false;
    }

    private static ScopeVersion findVersion(List<ScopeVersion> versions, String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        for (ScopeVersion v : versions) {
            if (v.id().equals(id)) {
                return v;
            }
        }
        return null;
    }

    private static ApiException versionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This scope version was not found.");
    }

    /** Returns the persisted immutable versions, or reconstructs versions for older event-only sessions. */
    List<ScopeVersion> buildVersions(SessionState session) {
        if (session.scopeVersions() != null && !session.scopeVersions().isEmpty()) {
            return session.scopeVersions();
        }
        List<ScopeEvent> events = session.events();
        LinkedHashMap<String, String> current = new LinkedHashMap<>();
        for (Requirement r : session.analysis().requirements()) {
            current.put(r.id(), r.text());
        }
        LinkedHashMap<String, String> initial = new LinkedHashMap<>(current);
        for (int i = events.size() - 1; i >= 0; i--) {
            ScopeEvent e = events.get(i);
            if (e.requirementId() == null) {
                continue;
            }
            if (ScopeEvent.REQUIREMENT_ADDED.equals(e.type())) {
                initial.remove(e.requirementId());
            } else if (ScopeEvent.REQUIREMENT_MODIFIED.equals(e.type())
                    || ScopeEvent.REQUIREMENT_REMOVED.equals(e.type())) {
                if (e.previousValue() != null) {
                    initial.put(e.requirementId(), e.previousValue());
                }
            }
        }
        List<ScopeVersion> versions = new ArrayList<>();
        versions.add(new ScopeVersion("original", "Original scope", session.createdAt().toString(),
                items(initial)));
        LinkedHashMap<String, String> state = new LinkedHashMap<>(initial);
        int n = 1;
        for (ScopeEvent e : events) {
            if (e.requirementId() == null) {
                continue;
            }
            boolean changed = false;
            if (ScopeEvent.REQUIREMENT_ADDED.equals(e.type()) && e.newValue() != null) {
                state.put(e.requirementId(), e.newValue());
                changed = true;
            } else if (ScopeEvent.REQUIREMENT_MODIFIED.equals(e.type()) && e.newValue() != null) {
                state.put(e.requirementId(), e.newValue());
                changed = true;
            } else if (ScopeEvent.REQUIREMENT_REMOVED.equals(e.type())) {
                state.remove(e.requirementId());
                changed = true;
            }
            if (changed) {
                versions.add(new ScopeVersion("v" + n++, e.description(), e.timestamp(), items(state)));
            }
        }
        List<ScopeVersionItem> currentItems = items(current);
        List<ScopeVersionItem> lastItems = versions.get(versions.size() - 1).items();
        if (!lastItems.equals(currentItems) || versions.size() == 1) {
            versions.add(new ScopeVersion("current", "Current scope", Instant.now().toString(), currentItems));
        }
        return List.copyOf(versions);
    }

    private static List<ScopeVersionItem> items(Map<String, String> map) {
        List<ScopeVersionItem> list = new ArrayList<>();
        for (Map.Entry<String, String> entry : map.entrySet()) {
            list.add(new ScopeVersionItem(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(list);
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
