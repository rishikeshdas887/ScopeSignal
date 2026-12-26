package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.BriefEdits;
import com.scopesignal.model.ChecklistItem;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.HistoryEntry;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.validation.DesignReferences;
import com.scopesignal.web.dto.BriefUpdateRequest;

/**
 * Builds the scope brief from accepted data only. AI assumptions that failed
 * checks, are unclear or still need review never enter the confirmed sections.
 */
@Service
public class BriefService {

    public static final String DISCLAIMER = "This is a project scope clarification record, not a legal contract.";
    static final int MAX_ITEMS = 50;
    static final int MAX_ITEM_LENGTH = 500;
    static final int MAX_TITLE = 120;
    static final int MAX_OBJECTIVE = 2000;

    // Keys of the fields the freelancer can edit. Also used in ScopeBrief.manualSections.
    public static final String F_TITLE = "projectTitle";
    public static final String F_OBJECTIVE = "objective";
    public static final String F_DELIVERABLES = "deliverables";
    public static final String F_FEATURES = "features";
    public static final String F_CONSTRAINTS = "constraints";
    public static final String F_DATES = "datesAndMilestones";
    public static final String F_CLIENT_RESP = "clientResponsibilities";
    public static final String F_DEV_RESP = "developerResponsibilities";
    public static final String F_ACCEPTANCE = "acceptanceCriteria";
    public static final String F_UNRESOLVED = "unresolvedDecisions";
    public static final String F_TO_BE_CONFIRMED = "toBeConfirmed";
    private static final List<String> EDITABLE_SECTIONS = List.of(
            F_TITLE, F_OBJECTIVE, F_DELIVERABLES, F_FEATURES, F_CONSTRAINTS, F_DATES,
            F_CLIENT_RESP, F_DEV_RESP, F_ACCEPTANCE, F_UNRESOLVED, F_TO_BE_CONFIRMED);

    private static final Map<MissingTopic, String> TOPIC_LABELS = Map.ofEntries(
            Map.entry(MissingTopic.PAGES, "Pages"),
            Map.entry(MissingTopic.FEATURES, "Features"),
            Map.entry(MissingTopic.CONTENT_ASSETS, "Content and assets"),
            Map.entry(MissingTopic.DEADLINE, "Deadline"),
            Map.entry(MissingTopic.DESIGN_REFERENCE, "Design reference"),
            Map.entry(MissingTopic.ACCEPTANCE_CRITERIA, "Acceptance criteria"),
            Map.entry(MissingTopic.CLIENT_RESPONSIBILITIES, "Client responsibilities"),
            Map.entry(MissingTopic.DEVELOPER_RESPONSIBILITIES, "Developer responsibilities"));

    private final SessionStore store;
    private final ScopeVersionService versionService;

    public BriefService(SessionStore store) {
        this(store, new ScopeVersionService());
    }

    @Autowired
    public BriefService(SessionStore store, ScopeVersionService versionService) {
        this.store = store;
        this.versionService = versionService;
    }

    public synchronized ScopeBrief getBrief(String sessionId) {
        SessionState session = require(sessionId);
        if (session.brief() != null) {
            return session.brief();
        }
        ScopeBrief merged = applyEdits(compose(session), session.briefEdits());
        store.put(session.withBrief(merged, Instant.now()));
        return merged;
    }

    /** Rebuilds the whole brief from current accepted data. Freelancer edits are dropped on purpose. */
    public synchronized ScopeBrief regenerate(String sessionId) {
        SessionState session = require(sessionId);
        ScopeBrief composed = compose(session);
        store.put(session.withBriefAndEdits(composed, null, Instant.now()));
        return composed;
    }

    /**
     * Saves freelancer edits. Fields that differ from the generated brief are kept
     * as manual edits. Checklist, history and disclaimer stay server-controlled.
     */
    public synchronized ScopeBrief update(String sessionId, BriefUpdateRequest request) {
        SessionState session = require(sessionId);
        if (request == null) {
            throw invalid("brief", "Send the brief fields to save.");
        }
        ScopeBrief base = compose(session);
        String title = validateTitle(request.projectTitle());
        String objective = validateObjective(request.objective());
        List<String> deliverables = validateList(F_DELIVERABLES, request.deliverables());
        List<String> features = validateList(F_FEATURES, request.features());
        List<String> constraints = validateList(F_CONSTRAINTS, request.constraints());
        List<String> dates = validateList(F_DATES, request.datesAndMilestones());
        List<String> clientResp = validateList(F_CLIENT_RESP, request.clientResponsibilities());
        List<String> devResp = validateList(F_DEV_RESP, request.developerResponsibilities());
        List<String> acceptance = validateList(F_ACCEPTANCE, request.acceptanceCriteria());
        List<String> unresolved = validateList(F_UNRESOLVED, request.unresolvedDecisions());
        List<String> toBeConfirmed = validateList(F_TO_BE_CONFIRMED, request.toBeConfirmed());

        LinkedHashSet<String> edited = new LinkedHashSet<>();
        if (!title.equals(base.projectTitle())) {
            edited.add(F_TITLE);
        }
        if (!objective.equals(base.objective())) {
            edited.add(F_OBJECTIVE);
        }
        if (!deliverables.equals(base.deliverables())) {
            edited.add(F_DELIVERABLES);
        }
        if (!features.equals(base.features())) {
            edited.add(F_FEATURES);
        }
        if (!constraints.equals(base.constraints())) {
            edited.add(F_CONSTRAINTS);
        }
        if (!dates.equals(base.datesAndMilestones())) {
            edited.add(F_DATES);
        }
        if (!clientResp.equals(base.clientResponsibilities())) {
            edited.add(F_CLIENT_RESP);
        }
        if (!devResp.equals(base.developerResponsibilities())) {
            edited.add(F_DEV_RESP);
        }
        if (!acceptance.equals(base.acceptanceCriteria())) {
            edited.add(F_ACCEPTANCE);
        }
        if (!unresolved.equals(base.unresolvedDecisions())) {
            edited.add(F_UNRESOLVED);
        }
        if (!toBeConfirmed.equals(base.toBeConfirmed())) {
            edited.add(F_TO_BE_CONFIRMED);
        }

        BriefEdits edits = edited.isEmpty() ? null : new BriefEdits(
                Set.copyOf(edited), title, objective, deliverables, features, constraints, dates,
                clientResp, devResp, acceptance, unresolved, toBeConfirmed);
        ScopeBrief updated = applyEdits(base, edits);
        Instant now = Instant.now();
        ScopeEvent event = edited.isEmpty() ? null : ScopeEvents.of(ScopeEvent.BRIEF_EDITED,
                "FREELANCER_EDIT", null, null, null, String.join(", ", edited),
                "Brief sections edited by the freelancer: " + String.join(", ", edited) + ".");
        SessionState next = session.withBriefAndEdits(updated, edits, now).withEvent(event, now);
        if (!edited.isEmpty()) {
            next = versionService.recordBriefEdit(next, edited, now);
        }
        store.put(next);
        return updated;
    }

    /** Returns the Markdown export and records the export time. Manual edits are kept. */
    public synchronized String exportMarkdown(String sessionId) {
        SessionState session = require(sessionId);
        ScopeBrief current = session.brief() != null
                ? session.brief()
                : applyEdits(compose(session), session.briefEdits());
        ScopeBrief exported = new ScopeBrief(
                current.projectTitle(), current.objective(),
                current.deliverables(), current.features(), current.constraints(), current.datesAndMilestones(),
                current.clientResponsibilities(), current.developerResponsibilities(), current.acceptanceCriteria(),
                current.unresolvedDecisions(), current.toBeConfirmed(), current.manualSections(),
                current.confirmedChecklist(), current.clarificationHistory(), DISCLAIMER, Instant.now().toString());
        store.put(session.withBrief(exported, Instant.now()));
        return BriefMarkdown.render(exported);
    }

    /**
     * Merges the freelancer's manual edits over a freshly composed brief. Sections
     * the freelancer did not edit always show the latest accepted data.
     */
    ScopeBrief applyEdits(ScopeBrief base, BriefEdits edits) {
        if (edits == null || edits.sections().isEmpty()) {
            return base;
        }
        Set<String> s = edits.sections();
        List<String> manual = EDITABLE_SECTIONS.stream().filter(s::contains).toList();
        return new ScopeBrief(
                s.contains(F_TITLE) ? edits.projectTitle() : base.projectTitle(),
                s.contains(F_OBJECTIVE) ? edits.objective() : base.objective(),
                s.contains(F_DELIVERABLES) ? edits.deliverables() : base.deliverables(),
                s.contains(F_FEATURES) ? edits.features() : base.features(),
                s.contains(F_CONSTRAINTS) ? edits.constraints() : base.constraints(),
                s.contains(F_DATES) ? edits.datesAndMilestones() : base.datesAndMilestones(),
                s.contains(F_CLIENT_RESP) ? edits.clientResponsibilities() : base.clientResponsibilities(),
                s.contains(F_DEV_RESP) ? edits.developerResponsibilities() : base.developerResponsibilities(),
                s.contains(F_ACCEPTANCE) ? edits.acceptanceCriteria() : base.acceptanceCriteria(),
                s.contains(F_UNRESOLVED) ? edits.unresolvedDecisions() : base.unresolvedDecisions(),
                s.contains(F_TO_BE_CONFIRMED) ? edits.toBeConfirmed() : base.toBeConfirmed(),
                manual, base.confirmedChecklist(), base.clarificationHistory(), DISCLAIMER, base.exportedAt());
    }

    /** Composes a fresh brief from the session data. No AI call. */
    ScopeBrief compose(SessionState session) {
        List<Requirement> usable = session.analysis().requirements().stream()
                .filter(r -> r.reviewState() == ReviewState.ACCEPTED
                        || r.reviewState() == ReviewState.EDITED_BY_FREELANCER)
                .toList();

        List<String> deliverables = new ArrayList<>();
        List<String> features = new ArrayList<>();
        List<String> constraints = new ArrayList<>();
        List<String> dates = new ArrayList<>();
        List<String> clientResp = new ArrayList<>();
        List<String> devResp = new ArrayList<>();
        List<String> acceptance = new ArrayList<>();
        List<String> objectiveParts = new ArrayList<>();
        List<ChecklistItem> checklist = new ArrayList<>();

        for (Requirement r : usable) {
            if (r.status() != RequirementStatus.CONFIRMED) {
                continue;
            }
            String text = r.text().trim();
            switch (r.category()) {
                case OBJECTIVE -> objectiveParts.add(text);
                case DELIVERABLE, PAGE_COMPONENT, CONTENT_ASSET -> deliverables.add(text);
                case FEATURE -> features.add(text);
                case CONSTRAINT -> constraints.add(text);
                case DATE_MILESTONE -> dates.add(text);
                case RESPONSIBILITY -> {
                    if (mentionsClient(text)) {
                        clientResp.add(text);
                    } else {
                        devResp.add(text);
                    }
                }
                case ACCEPTANCE_CRITERIA -> acceptance.add(text);
            }
            // The confirmed-only checklist lists deliverables, not responsibilities or the objective.
            if (r.category() == RequirementCategory.DELIVERABLE
                    || r.category() == RequirementCategory.PAGE_COMPONENT
                    || r.category() == RequirementCategory.CONTENT_ASSET) {
                checklist.add(new ChecklistItem("chk-" + r.id(), text, r.id()));
            }
        }

        String objective = objectiveParts.isEmpty() ? "To be confirmed" : String.join(" ", objectiveParts);

        Set<String> unresolved = new LinkedHashSet<>();
        for (Requirement r : usable) {
            if (r.status() == RequirementStatus.UNCLEAR) {
                unresolved.add(r.text().trim());
            }
        }
        List<String> toBeConfirmed = new ArrayList<>();
        for (MissingDecision m : session.analysis().missingDecisions()) {
            // A confirmed, reviewed client answer for the same topic settles the decision.
            if (resolvedByClientAnswer(m, usable)) {
                continue;
            }
            String label = TOPIC_LABELS.getOrDefault(m.topic(), m.topic().name());
            toBeConfirmed.add(label + ": To be confirmed");
            unresolved.add(m.description().trim());
        }

        String title = defaultTitle(session.originalRequest());
        List<HistoryEntry> history = new ArrayList<>();
        for (ClarificationQuestion q : session.analysis().questions()) {
            history.add(new HistoryEntry(
                    "1",
                    "Freelancer question list",
                    q.text(),
                    "",
                    q.approved() ? "UNANSWERED" : "DRAFT",
                    q.approved() ? "Shared or ready to share; no client answer recorded yet."
                            : "Not approved yet."));
        }
        // Round 1 is the question list; each client-response round adds the next round.
        for (ClientResponse response : session.responses()) {
            String round = String.valueOf(response.round() + 1);
            for (ResponseAnswer answer : response.answers()) {
                history.add(new HistoryEntry(
                        round,
                        "Client response",
                        answer.questionText(),
                        answer.answerText() == null ? "" : answer.answerText(),
                        historyState(answer.state()),
                        answer.interpretation()));
            }
        }

        return new ScopeBrief(
                title, objective,
                List.copyOf(deliverables), List.copyOf(features), List.copyOf(constraints), List.copyOf(dates),
                List.copyOf(clientResp), List.copyOf(devResp), List.copyOf(acceptance),
                List.copyOf(unresolved), List.copyOf(toBeConfirmed), List.of(),
                List.copyOf(checklist), List.copyOf(history), DISCLAIMER, null);
    }

    private static boolean mentionsClient(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("client") || lower.contains("customer");
    }

    /** True when an accepted CONFIRMED client answer covers this missing topic. */
    private static boolean resolvedByClientAnswer(MissingDecision decision, List<Requirement> usable) {
        List<Requirement> fromClient = usable.stream()
                .filter(r -> r.status() == RequirementStatus.CONFIRMED)
                .filter(r -> r.evidence() != null && r.evidence().sourceType() == SourceType.CLIENT_RESPONSE)
                .toList();
        if (fromClient.isEmpty()) {
            return false;
        }
        return switch (decision.topic()) {
            case PAGES -> fromClient.stream().anyMatch(r -> r.category() == RequirementCategory.PAGE_COMPONENT);
            case FEATURES -> fromClient.stream().anyMatch(r -> r.category() == RequirementCategory.FEATURE);
            case CONTENT_ASSETS -> fromClient.stream().anyMatch(r ->
                    r.category() == RequirementCategory.CONTENT_ASSET
                            || (r.category() == RequirementCategory.RESPONSIBILITY
                                    && containsAny(r.text(), "content", "image", "asset", "copy", "photo")));
            case DEADLINE -> fromClient.stream().anyMatch(r -> r.category() == RequirementCategory.DATE_MILESTONE);
            case DESIGN_REFERENCE -> fromClient.stream().anyMatch(r ->
                    r.category() == RequirementCategory.CONSTRAINT && DesignReferences.looksLike(r.text()));
            case ACCEPTANCE_CRITERIA -> fromClient.stream()
                    .anyMatch(r -> r.category() == RequirementCategory.ACCEPTANCE_CRITERIA);
            case CLIENT_RESPONSIBILITIES -> fromClient.stream().anyMatch(r ->
                    r.category() == RequirementCategory.RESPONSIBILITY && mentionsClient(r.text()));
            case DEVELOPER_RESPONSIBILITIES -> fromClient.stream().anyMatch(r ->
                    r.category() == RequirementCategory.RESPONSIBILITY && !mentionsClient(r.text()));
        };
    }

    private static boolean containsAny(String text, String... words) {
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (String w : words) {
            if (lower.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static String historyState(ResponseAnswerState state) {
        return switch (state) {
            case FULLY_ANSWERED -> "ANSWERED";
            case PARTIALLY_ANSWERED -> "PARTIAL";
            case AMBIGUOUS -> "AMBIGUOUS";
            case CONFLICTING -> "CONFLICTING";
            case UNANSWERED -> "UNANSWERED";
        };
    }

    static String defaultTitle(String originalRequest) {
        String firstLine = originalRequest == null ? "" : originalRequest.strip().lines().findFirst().orElse("").strip();
        if (firstLine.isEmpty()) {
            return "Scope brief";
        }
        String snippet = firstLine.length() > 60 ? firstLine.substring(0, 60).trim() + "..." : firstLine;
        return "Scope brief: " + snippet;
    }

    private SessionState require(String sessionId) {
        return store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
    }

    private static String validateTitle(String value) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) {
            throw invalid("projectTitle", "Add a project title for the brief.");
        }
        if (v.length() > MAX_TITLE) {
            throw invalid("projectTitle", "The title is too long. The limit is " + MAX_TITLE + " characters.");
        }
        return v;
    }

    private static String validateObjective(String value) {
        String v = value == null ? "" : value.trim();
        if (v.length() > MAX_OBJECTIVE) {
            throw invalid("objective", "The objective is too long. The limit is " + MAX_OBJECTIVE + " characters.");
        }
        return v;
    }

    private static List<String> validateList(String field, List<String> items) {
        if (items == null) {
            return List.of();
        }
        if (items.size() > MAX_ITEMS) {
            throw invalid(field, "At most " + MAX_ITEMS + " items are allowed in this section.");
        }
        List<String> cleaned = new ArrayList<>();
        for (String item : items) {
            String v = item == null ? "" : item.trim();
            if (v.isEmpty()) {
                throw invalid(field, "Remove empty lines from this section before saving.");
            }
            if (v.length() > MAX_ITEM_LENGTH) {
                throw invalid(field, "An item is too long. The limit is " + MAX_ITEM_LENGTH + " characters.");
            }
            cleaned.add(v);
        }
        return List.copyOf(cleaned);
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
