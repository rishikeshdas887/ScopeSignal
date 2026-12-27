package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeSignOff;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.ScopeVersionItem;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.web.dto.ScopeSignOffRequest;
import com.scopesignal.web.dto.ScopeVersionComparison;

/** Append-only reviewer sign-offs and markdown impact reports for scope versions. */
@Service
public class ScopeSignOffService {

    static final String DISCLAIMER = "This is a project scope decision record, not a legal acceptance or a signed contract.";
    private static final int MAX_REASON = 1000;

    private final SessionStore store;
    private final SessionRepository repository;
    private final InsightsService insightsService;

    public ScopeSignOffService(SessionStore store, SessionRepository repository, InsightsService insightsService) {
        this.store = store;
        this.repository = repository;
        this.insightsService = insightsService;
    }

    public List<ScopeSignOff> list(String sessionId, String versionId) {
        requireSession(sessionId);
        if (versionId != null && !versionId.isBlank()) {
            requireVersion(sessionId, versionId);
        }
        return repository.findSignOffs(sessionId, versionId);
    }

    public synchronized ScopeSignOff create(String sessionId, String versionId, ScopeSignOffRequest request) {
        SessionState session = requireSession(sessionId);
        List<ScopeVersion> versions = insightsService.versions(sessionId);
        ScopeVersion version = findVersion(versions, versionId);
        if (version == null) {
            throw versionNotFound();
        }
        if (request == null) {
            throw invalid("signoff", "Send the sign-off details.");
        }
        String id;
        if (request.requestId() == null || request.requestId().isBlank()) {
            id = UUID.randomUUID().toString();
        } else {
            try {
                id = UUID.fromString(request.requestId().trim()).toString();
            } catch (RuntimeException e) {
                throw invalid("requestId", "The request id must be a UUID.");
            }
        }
        ScopeSignOff existing = repository.findSignOffById(id).orElse(null);
        if (existing != null) {
            if (!existing.sessionId().equals(sessionId)) {
                throw new ApiException(HttpStatus.CONFLICT, "SIGN_OFF_ID_CONFLICT",
                        "This request id was already used. Try again.");
            }
            return existing;
        }
        String proposedChange = required(request.proposedChange(), "proposedChange",
                "Describe the proposed change (at least 5 characters).", 5, 1000);
        String reviewer = required(request.reviewer(), "reviewer", "Add the reviewer name (at least 2 characters).", 2, 120);
        String decision = request.decision() == null ? "" : request.decision().trim().toUpperCase(java.util.Locale.ROOT);
        if (!List.of(ScopeSignOff.APPROVED, ScopeSignOff.REJECTED, ScopeSignOff.CHANGES_REQUESTED).contains(decision)) {
            throw invalid("decision", "Choose APPROVED, REJECTED or CHANGES_REQUESTED.");
        }
        String reason = required(request.reason(), "reason", "Add a reason of at least 3 characters.", 3, MAX_REASON);
        String sourceEvidence = optional(request.sourceEvidence(), "sourceEvidence", 1000);
        String clientResponseId = optional(request.clientResponseId(), "clientResponseId", 80);
        if (clientResponseId != null && session.responses().stream()
                .noneMatch(r -> r.id().equals(clientResponseId))) {
            throw invalid("clientResponseId", "This client response was not found in this session.");
        }
        List<String> affectedRequirements = validatedRequirements(session, version, request.affectedRequirements());
        List<String> affectedDeliverables = validatedList(request.affectedDeliverables(), "affectedDeliverables", 500);
        String previousVersionId = request.previousVersionId();
        if (previousVersionId == null || previousVersionId.isBlank()) {
            int index = versions.indexOf(version);
            previousVersionId = index > 0 ? versions.get(index - 1).id() : null;
        } else if (findVersion(versions, previousVersionId) == null) {
            throw invalid("previousVersionId", "The previous version was not found.");
        }
        ScopeSignOff signOff = new ScopeSignOff(
                id, sessionId, version.id(), previousVersionId, proposedChange, reviewer, decision, reason,
                sourceEvidence, clientResponseId, affectedRequirements, affectedDeliverables, Instant.now());
        return repository.addSignOff(sessionId, signOff);
    }

    /** Builds a readable markdown impact report from the same comparison data used on screen. */
    public String impactReport(String sessionId, String fromId, String toId) {
        ScopeVersionComparison comparison = insightsService.compare(sessionId, fromId, toId);
        List<ScopeSignOff> signOffs = repository.findSignOffs(sessionId, comparison.to().id());
        ScopeVersion from = comparison.from();
        ScopeVersion to = comparison.to();
        StringBuilder md = new StringBuilder();
        md.append("# ScopeSignal impact report\n\n");
        md.append("> ").append(DISCLAIMER).append("\n\n");
        md.append("- Generated: ").append(Instant.now()).append("\n");
        md.append("- Previous version: ").append(versionLabel(from)).append("\n");
        md.append("- Current version: ").append(versionLabel(to)).append("\n");
        md.append("- Changes: ").append(comparison.added()).append(" added, ")
                .append(comparison.removed()).append(" removed, ")
                .append(comparison.modified()).append(" modified\n");
        md.append("- Snapshot hash check: previous ").append(from.hashValid() ? "valid" : "INVALID")
                .append(", current ").append(to.hashValid() ? "valid" : "INVALID").append("\n\n");

        md.append("## Added items\n\n");
        appendChanges(md, comparison.changes(), List.of(ScopeChange.ADDED));
        md.append("\n## Removed items\n\n");
        appendChanges(md, comparison.changes(), List.of(ScopeChange.REMOVED));
        md.append("\n## Modified items\n\n");
        appendChanges(md, comparison.changes(), List.of(ScopeChange.MODIFIED, ScopeChange.CLASSIFICATION_CHANGED,
                ScopeChange.ACCEPTANCE_CRITERIA_UPDATED, ScopeChange.DEADLINE_UPDATED, ScopeChange.DELIVERABLE_UPDATED));

        md.append("\n## Affected deliverables\n\n");
        appendList(md, comparison.impact() == null ? List.of() : comparison.impact().affectedDeliverables(),
                "No deliverable changes were identified from structured deliverable categories.");
        md.append("\n## Checklist changes\n\n");
        appendList(md, comparison.impact() == null ? List.of() : comparison.impact().checklistChanges(),
                "No checklist changes were identified.");
        md.append("\n## Deadline changes\n\n");
        appendList(md, comparison.impact() == null ? List.of() : comparison.impact().deadlineChanges(),
                "No deadline changes were identified.");
        md.append("\n## Brief sections affected\n\n");
        appendList(md, comparison.impact() == null ? List.of() : comparison.impact().briefSectionsAffected(),
                "No brief section changes were identified.");

        md.append("\n## Unresolved and open decisions\n\n");
        appendList(md, comparison.impact() == null ? List.of() : comparison.impact().openDecisions(),
                "No unresolved decisions are listed in the current version.");
        md.append("\n## Resolved decisions in this comparison\n\n");
        appendList(md, comparison.impact() == null ? List.of() : comparison.impact().resolvedDecisions(),
                "No decisions were resolved in this comparison.");

        md.append("\n## Other impact checks\n\n");
        if (comparison.impact() != null) {
            md.append("- Budget: ").append(comparison.impact().budgetNote()).append("\n");
            md.append("- Dependencies: ").append(comparison.impact().dependencyNote()).append("\n");
            md.append("- Priority: ").append(comparison.impact().priorityNote()).append("\n");
            md.append("- Checklist: ").append(comparison.impact().checklistNote()).append("\n");
        }

        md.append("\n## Approval and sign-off history for ").append(versionLabel(to)).append("\n\n");
        if (signOffs.isEmpty()) {
            md.append("No reviewer sign-off is recorded for this version yet.\n");
        } else {
            ScopeSignOff latest = signOffs.get(signOffs.size() - 1);
            md.append("Latest decision: **").append(latest.decision()).append("** by ")
                    .append(latest.reviewer()).append(" at ").append(latest.createdAt()).append(".\n\n");
            for (ScopeSignOff signOff : signOffs) {
                md.append("- ").append(signOff.createdAt()).append(" | ").append(signOff.decision())
                        .append(" | reviewer: ").append(signOff.reviewer())
                        .append(" | reason: ").append(oneLine(signOff.reason())).append("\n");
                if (signOff.proposedChange() != null) {
                    md.append("  - Proposed change: ").append(oneLine(signOff.proposedChange())).append("\n");
                }
                if (signOff.sourceEvidence() != null) {
                    md.append("  - Source evidence: ").append(oneLine(signOff.sourceEvidence())).append("\n");
                }
                if (signOff.clientResponseId() != null) {
                    md.append("  - Related client response: ").append(signOff.clientResponseId()).append("\n");
                }
                if (!signOff.affectedRequirements().isEmpty()) {
                    md.append("  - Affected requirements: ")
                            .append(String.join(", ", signOff.affectedRequirements())).append("\n");
                }
                if (!signOff.affectedDeliverables().isEmpty()) {
                    md.append("  - Affected deliverables: ")
                            .append(String.join("; ", signOff.affectedDeliverables())).append("\n");
                }
            }
        }
        md.append("\n## Snapshot integrity\n\n");
        md.append("- Previous version SHA-256: `").append(from.snapshotHash()).append("` (")
                .append(from.hashValid() ? "matches snapshot contents" : "DOES NOT MATCH snapshot contents")
                .append(")\n");
        md.append("- Current version SHA-256: `").append(to.snapshotHash()).append("` (")
                .append(to.hashValid() ? "matches snapshot contents" : "DOES NOT MATCH snapshot contents")
                .append(")\n");
        md.append("\n").append(DISCLAIMER).append("\n");
        return md.toString();
    }

    private static void appendChanges(StringBuilder md, List<ScopeChange> changes, List<String> types) {
        boolean any = false;
        for (ScopeChange change : changes) {
            if (!types.contains(change.type())) {
                continue;
            }
            any = true;
            md.append("- **").append(change.type()).append("**");
            if (change.requirementId() != null) {
                md.append(" `").append(change.requirementId()).append("`");
            }
            md.append(": ");
            if (change.before() != null) {
                md.append(oneLine(change.before()));
            }
            if (change.before() != null && change.after() != null) {
                md.append(" -> ");
            }
            if (change.after() != null) {
                md.append(oneLine(change.after()));
            }
            if (change.explanation() != null && !change.explanation().isBlank()) {
                md.append(" (").append(oneLine(change.explanation())).append(")");
            }
            if (change.origin() != null) {
                md.append(" [source: ").append(change.origin());
                if (change.sourceId() != null) {
                    md.append(" / ").append(change.sourceId());
                }
                md.append("]");
            }
            md.append("\n");
        }
        if (!any) {
            md.append("None.\n");
        }
    }

    private static void appendList(StringBuilder md, List<String> items, String empty) {
        if (items == null || items.isEmpty()) {
            md.append(empty).append("\n");
            return;
        }
        for (String item : items) {
            md.append("- ").append(oneLine(item)).append("\n");
        }
    }

    private static String versionLabel(ScopeVersion version) {
        String number = version.number() > 0 ? "v" + version.number() + " (" + version.id() + ")" : version.id();
        return number + " - " + oneLine(version.label()) + " - " + version.timestamp();
    }

    private static String oneLine(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }

    private static List<String> validatedRequirements(SessionState session, ScopeVersion version,
                                                      List<String> raw) {
        List<String> values = validatedList(raw, "affectedRequirements", 80);
        if (values.isEmpty()) {
            return values;
        }
        java.util.Set<String> allowed = new java.util.HashSet<>();
        for (ScopeVersionItem item : version.items()) {
            allowed.add(item.id());
        }
        for (com.scopesignal.model.Requirement requirement : session.analysis().requirements()) {
            allowed.add(requirement.id());
        }
        for (String value : values) {
            if (!allowed.contains(value)) {
                throw invalid("affectedRequirements", "Requirement " + value + " was not found in this scope.");
            }
        }
        return values;
    }

    private static List<String> validatedList(List<String> raw, String field, int maxLength) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (raw.size() > 40) {
            throw invalid(field, "At most 40 items are allowed.");
        }
        for (String value : raw) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String clean = value.trim();
            if (clean.length() > maxLength) {
                throw invalid(field, "An item is too long. The limit is " + maxLength + " characters.");
            }
            if (!out.contains(clean)) {
                out.add(clean);
            }
        }
        return List.copyOf(out);
    }

    private static String required(String value, String field, String message, int min, int max) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() < min) {
            throw invalid(field, message);
        }
        if (clean.length() > max) {
            throw invalid(field, "This field is too long. The limit is " + max + " characters.");
        }
        return clean;
    }

    private static String optional(String value, String field, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String clean = value.trim();
        if (clean.length() > max) {
            throw invalid(field, "This field is too long. The limit is " + max + " characters.");
        }
        return clean;
    }

    private ScopeVersion findVersion(List<ScopeVersion> versions, String versionId) {
        for (ScopeVersion version : versions) {
            if (version.id().equals(versionId)) {
                return version;
            }
        }
        return null;
    }

    private void requireVersion(String sessionId, String versionId) {
        if (findVersion(insightsService.versions(sessionId), versionId) == null) {
            throw versionNotFound();
        }
    }

    private SessionState requireSession(String sessionId) {
        return store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
    }

    private static ApiException versionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This scope version was not found.");
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
