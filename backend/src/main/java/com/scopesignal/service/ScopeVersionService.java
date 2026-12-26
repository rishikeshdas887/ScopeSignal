package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.ScopeVersionItem;
import com.scopesignal.model.SessionState;

/**
 * Creates immutable, numbered scope versions from meaningful scope changes.
 * Version numbers increase by one and existing snapshots are never edited.
 * A version is only added when requirements or unresolved decisions actually change.
 */
@Component
public class ScopeVersionService {

    public static final String ORIGIN_ORIGINAL = "ORIGINAL_REQUEST";
    public static final String ORIGIN_FREELANCER = "FREELANCER_EDIT";
    public static final String ORIGIN_CLIENT = "CLIENT_ANSWER";
    public static final String ORIGIN_BRIEF = "BRIEF_EDIT";

    /** Records the initial scope snapshot as version 1. */
    public SessionState recordInitial(SessionState state, Instant now) {
        if (state == null || state.analysis() == null || !state.scopeVersions().isEmpty()) {
            return state;
        }
        List<ScopeVersionItem> items = items(state);
        List<String> unresolved = unresolved(state);
        ScopeVersion first = new ScopeVersion(
                "v1", "Original scope", now.toString(), items, 1, ORIGIN_ORIGINAL,
                "Initial analysis from the original client request.", null, List.of(), unresolved);
        return state.withScopeVersions(List.of(first), now);
    }

    /**
     * Appends a new numbered snapshot when the scope state changed.
     * Returns the same state when nothing meaningful changed, so repeated saves do not create noise.
     */
    public SessionState record(SessionState state, String origin, String reason, String sourceId, Instant now) {
        if (state == null || state.analysis() == null) {
            return state;
        }
        if (state.scopeVersions().isEmpty()) {
            return recordInitial(state, now);
        }
        List<ScopeVersionItem> items = items(state);
        List<String> unresolved = unresolved(state);
        ScopeVersion last = state.scopeVersions().get(state.scopeVersions().size() - 1);
        List<ScopeChange> changes = diff(last.items(), last.unresolvedDecisions(), items, unresolved,
                origin, reason, sourceId);
        if (changes.isEmpty()) {
            return state;
        }
        int number = last.number() > 0 ? last.number() + 1 : state.scopeVersions().size() + 1;
        String label = buildLabel(number, reason);
        ScopeVersion next = new ScopeVersion(
                "v" + number, label, now.toString(), items, number, origin, reason, sourceId,
                changes, unresolved);
        List<ScopeVersion> updated = new ArrayList<>(state.scopeVersions());
        updated.add(next);
        return state.withScopeVersions(updated, now);
    }

    /** Records a manual brief edit as a version even when requirements did not change. */
    public SessionState recordBriefEdit(SessionState state, Set<String> editedSections, Instant now) {
        if (state == null || state.analysis() == null || editedSections == null || editedSections.isEmpty()) {
            return state;
        }
        List<ScopeVersionItem> items = items(state);
        List<String> unresolved = unresolved(state);
        int number;
        if (state.scopeVersions().isEmpty()) {
            state = recordInitial(state, now);
        }
        ScopeVersion last = state.scopeVersions().get(state.scopeVersions().size() - 1);
        number = last.number() > 0 ? last.number() + 1 : state.scopeVersions().size() + 1;
        String sections = String.join(", ", editedSections);
        String reason = "Brief sections edited by the freelancer: " + sections + ".";
        List<ScopeChange> changes = new ArrayList<>();
        for (String section : editedSections) {
            changes.add(new ScopeChange(ScopeChange.BRIEF_EDITED, null, null, section, reason,
                    ORIGIN_BRIEF, "brief", null));
        }
        // Requirement or decision changes are recorded too, if the brief edit coincided with them.
        changes.addAll(diff(last.items(), last.unresolvedDecisions(), items, unresolved,
                ORIGIN_BRIEF, reason, "brief"));
        ScopeVersion next = new ScopeVersion(
                "v" + number, buildLabel(number, reason), now.toString(), items, number,
                ORIGIN_BRIEF, reason, "brief", changes, unresolved);
        List<ScopeVersion> updated = new ArrayList<>(state.scopeVersions());
        updated.add(next);
        return state.withScopeVersions(updated, now);
    }

    private static String buildLabel(int number, String reason) {
        String clean = reason == null ? "" : reason.trim().replaceAll("\\s+", " ");
        if (clean.length() > 110) {
            clean = clean.substring(0, 107) + "...";
        }
        return clean.isEmpty() ? "Version " + number : clean;
    }

    static List<ScopeVersionItem> items(SessionState state) {
        List<ScopeVersionItem> list = new ArrayList<>();
        for (Requirement r : state.analysis().requirements()) {
            list.add(new ScopeVersionItem(
                    r.id(), r.text(),
                    r.status() == null ? null : r.status().name(),
                    r.category() == null ? null : r.category().name(),
                    r.reviewState() == null ? null : r.reviewState().name()));
        }
        return List.copyOf(list);
    }

    static List<String> unresolved(SessionState state) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (state.analysis().missingDecisions() != null) {
            state.analysis().missingDecisions().forEach(m -> out.add(m.description()));
        }
        Map<String, ResponseAnswerState> latest = new LinkedHashMap<>();
        for (ClientResponse response : state.responses()) {
            for (ResponseAnswer answer : response.answers()) {
                latest.put(answer.questionId(), answer.state());
            }
        }
        for (ClarificationQuestion q : state.analysis().questions()) {
            if (!q.approved()) {
                continue;
            }
            ResponseAnswerState st = latest.get(q.id());
            if (st == null) {
                out.add("Open question: " + q.text());
            } else {
                switch (st) {
                    case FULLY_ANSWERED -> { }
                    case PARTIALLY_ANSWERED -> out.add("Partially answered: " + q.text());
                    case AMBIGUOUS -> out.add("Ambiguous answer: " + q.text());
                    case CONFLICTING -> out.add("Conflicting answer: " + q.text());
                    case UNANSWERED -> out.add("Unanswered: " + q.text());
                }
            }
        }
        List<String> list = new ArrayList<>(out);
        return list.size() > 80 ? List.copyOf(list.subList(0, 80)) : List.copyOf(list);
    }

    /** Computes explained changes between two item snapshots. Used for stored versions and arbitrary comparison. */
    public static List<ScopeChange> diff(List<ScopeVersionItem> beforeItems, List<String> beforeUnresolved,
                                         List<ScopeVersionItem> afterItems, List<String> afterUnresolved,
                                         String origin, String reason, String sourceId) {
        Map<String, ScopeVersionItem> before = new LinkedHashMap<>();
        if (beforeItems != null) {
            for (ScopeVersionItem item : beforeItems) {
                before.put(item.id(), item);
            }
        }
        Map<String, ScopeVersionItem> after = new LinkedHashMap<>();
        if (afterItems != null) {
            for (ScopeVersionItem item : afterItems) {
                after.put(item.id(), item);
            }
        }
        List<ScopeChange> changes = new ArrayList<>();
        String why = reason == null || reason.isBlank() ? "Scope updated." : reason;

        for (Map.Entry<String, ScopeVersionItem> entry : after.entrySet()) {
            String id = entry.getKey();
            ScopeVersionItem now = entry.getValue();
            ScopeVersionItem prev = before.get(id);
            if (prev == null) {
                changes.add(new ScopeChange(ScopeChange.ADDED, id, null, now.text(),
                        "Added " + id + ": " + why, origin, sourceId, deliverable(now)));
                continue;
            }
            if (!Objects.equals(prev.category(), now.category()) || !Objects.equals(prev.status(), now.status())) {
                String prevDesc = describe(prev);
                String nowDesc = describe(now);
                changes.add(new ScopeChange(ScopeChange.CLASSIFICATION_CHANGED, id, prevDesc, nowDesc,
                        "Classification of " + id + " changed (" + prevDesc + " to " + nowDesc + "). " + why,
                        origin, sourceId, deliverable(now)));
            }
            if (!Objects.equals(prev.text(), now.text())) {
                String type = modifyType(prev.category(), now.category());
                changes.add(new ScopeChange(type, id, prev.text(), now.text(),
                        changeLabel(type) + " for " + id + ". " + why,
                        origin, sourceId, deliverable(now)));
            }
        }
        for (Map.Entry<String, ScopeVersionItem> entry : before.entrySet()) {
            if (!after.containsKey(entry.getKey())) {
                ScopeVersionItem prev = entry.getValue();
                changes.add(new ScopeChange(ScopeChange.REMOVED, entry.getKey(), prev.text(), null,
                        "Removed " + entry.getKey() + ": " + why, origin, sourceId, deliverable(prev)));
            }
        }

        Set<String> prevDecisions = beforeUnresolved == null ? Set.of() : new LinkedHashSet<>(beforeUnresolved);
        Set<String> nextDecisions = afterUnresolved == null ? Set.of() : new LinkedHashSet<>(afterUnresolved);
        for (String decision : nextDecisions) {
            if (!prevDecisions.contains(decision)) {
                changes.add(new ScopeChange(ScopeChange.UNRESOLVED_DECISION, null, null, decision,
                        "Open decision added: " + why, origin, sourceId, null));
            }
        }
        for (String decision : prevDecisions) {
            if (!nextDecisions.contains(decision)) {
                changes.add(new ScopeChange(ScopeChange.RESOLVED_DECISION, null, decision, null,
                        "Decision resolved or replaced: " + why, origin, sourceId, null));
            }
        }
        return List.copyOf(changes);
    }

    private static String modifyType(String beforeCategory, String afterCategory) {
        String cat = afterCategory != null ? afterCategory : beforeCategory;
        if (RequirementCategory.ACCEPTANCE_CRITERIA.name().equals(cat)) {
            return ScopeChange.ACCEPTANCE_CRITERIA_UPDATED;
        }
        if (RequirementCategory.DATE_MILESTONE.name().equals(cat)) {
            return ScopeChange.DEADLINE_UPDATED;
        }
        if (RequirementCategory.DELIVERABLE.name().equals(cat)
                || RequirementCategory.PAGE_COMPONENT.name().equals(cat)
                || RequirementCategory.FEATURE.name().equals(cat)
                || RequirementCategory.CONTENT_ASSET.name().equals(cat)) {
            return ScopeChange.DELIVERABLE_UPDATED;
        }
        return ScopeChange.MODIFIED;
    }

    private static String changeLabel(String type) {
        return switch (type) {
            case ScopeChange.ACCEPTANCE_CRITERIA_UPDATED -> "Acceptance criteria updated";
            case ScopeChange.DEADLINE_UPDATED -> "Deadline updated";
            case ScopeChange.DELIVERABLE_UPDATED -> "Deliverable updated";
            default -> "Requirement modified";
        };
    }

    private static String deliverable(ScopeVersionItem item) {
        // Every requirement can affect the deliverable plan, so keep its text for traceability.
        return item == null || item.text() == null || item.text().isBlank() ? null : item.text();
    }

    private static String describe(ScopeVersionItem item) {
        return (item.status() == null ? "" : item.status())
                + (item.category() == null ? "" : " / " + item.category());
    }
}
