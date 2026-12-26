package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.validation.EvidenceValidator;
import com.scopesignal.validation.NumberWords;
import com.scopesignal.validation.VagueWords;
import com.scopesignal.web.dto.RequirementUpdateRequest;

/**
 * Human review of requirements: accept or reject flagged items and edit the
 * wording. Items that came from a reviewed client answer are changed in the
 * Client responses tab, not here. Edits are re-checked by the evidence rules.
 */
@Service
public class RequirementService {

    static final int MIN_TEXT = 3;
    static final int MAX_TEXT = 500;
    static final String NOTE_NO_QUOTE = EvidenceValidator.NOTE_NO_QUOTE;
    static final String NOTE_NOT_FOUND = EvidenceValidator.NOTE_NOT_FOUND;
    static final String NOTE_VAGUE = EvidenceValidator.NOTE_VAGUE;
    static final String NOTE_EXTRA_DETAIL = EvidenceValidator.NOTE_EXTRA_DETAIL;
    static final String NOTE_MISSING = "No quotation: this item describes information that is missing.";

    private final SessionStore store;
    private final ScopeVersionService versionService;

    public RequirementService(SessionStore store) {
        this(store, new ScopeVersionService());
    }

    @Autowired
    public RequirementService(SessionStore store, ScopeVersionService versionService) {
        this.store = store;
        this.versionService = versionService;
    }

    /** ACCEPT or REJECT one requirement flagged for review. */
    public synchronized Requirement review(String sessionId, String requirementId, String decision) {
        SessionState session = require(sessionId);
        String clean = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
        if (!"ACCEPT".equals(clean) && !"REJECT".equals(clean)) {
            throw invalid("decision", "Choose ACCEPT or REJECT.");
        }
        List<Requirement> requirements = new ArrayList<>(session.analysis().requirements());
        int index = indexOf(requirements, requirementId);
        if (index < 0) {
            throw notFound("This requirement was not found.");
        }
        Requirement current = requirements.get(index);
        ensureNotFromClientAnswer(current);

        boolean accept = "ACCEPT".equals(clean);
        Requirement updated = new Requirement(
                current.id(), current.category(), current.text(), current.status(), current.evidence(),
                accept ? ReviewState.ACCEPTED : ReviewState.REJECTED,
                accept ? "Accepted by the freelancer after review." : "Rejected by the freelancer.",
                null, List.of());
        requirements.set(index, updated);
        ScopeEvent event = ScopeEvents.of(
                accept ? ScopeEvent.CLARIFICATION_ACCEPTED : ScopeEvent.REQUIREMENT_REJECTED,
                "FREELANCER", current.id(), null, current.text(), accept ? current.text() : null,
                accept ? "Requirement accepted after review." : "Requirement rejected by the freelancer.");
        save(session, requirements, event);
        return updated;
    }

    /** Edit the text, status or category of a requirement. Evidence is kept for traceability. */
    public synchronized Requirement update(String sessionId, String requirementId, RequirementUpdateRequest request) {
        SessionState session = require(sessionId);
        if (request == null) {
            throw invalid("requirement", "Send the requirement fields to save.");
        }
        String text = request.text() == null ? "" : request.text().trim();
        if (text.length() < MIN_TEXT) {
            throw invalid("text", "Add the requirement text (at least " + MIN_TEXT + " characters).");
        }
        if (text.length() > MAX_TEXT) {
            throw invalid("text", "The requirement text is too long. The limit is " + MAX_TEXT + " characters.");
        }
        List<Requirement> requirements = new ArrayList<>(session.analysis().requirements());
        int index = indexOf(requirements, requirementId);
        if (index < 0) {
            throw notFound("This requirement was not found.");
        }
        Requirement current = requirements.get(index);
        ensureNotFromClientAnswer(current);

        RequirementCategory category = request.category() == null ? current.category() : request.category();
        RequirementStatus status = request.status() == null ? current.status() : request.status();
        Evidence oldEvidence = current.evidence();
        List<String> notes = new ArrayList<>();
        Evidence evidence;
        boolean flagged = false;
        String sourceId = "freelancer-edit-" + current.id();

        if (status == RequirementStatus.MISSING) {
            notes.add(NOTE_MISSING);
            evidence = new Evidence("", SourceType.FREELANCER_EDIT, sourceId, false, NOTE_MISSING);
        } else {
            String quote = oldEvidence.quote() == null ? "" : oldEvidence.quote();
            boolean verified = oldEvidence.verified() && !quote.isBlank();
            if (!verified) {
                String note = quote.isBlank() ? NOTE_NO_QUOTE : NOTE_NOT_FOUND;
                notes.add(note);
                flagged = true;
                evidence = new Evidence(quote, SourceType.FREELANCER_EDIT, sourceId, false, note);
            } else {
                evidence = new Evidence(quote, SourceType.FREELANCER_EDIT, sourceId, true,
                        oldEvidence.verificationNote());
            }
        }

        if (status == RequirementStatus.CONFIRMED && !VagueWords.findTerms(text).isEmpty()) {
            status = RequirementStatus.UNCLEAR;
            notes.add(NOTE_VAGUE);
        }
        if (status != RequirementStatus.MISSING && evidence.verified()
                && !NumberWords.numbersNotSupportedBy(text, evidence.quote()).isEmpty()) {
            flagged = true;
            notes.add(NOTE_EXTRA_DETAIL);
        }

        Requirement updated = new Requirement(
                current.id(), category, text, status, evidence,
                flagged ? ReviewState.NEEDS_REVIEW : ReviewState.EDITED_BY_FREELANCER,
                String.join(" ", notes), null, List.of());
        requirements.set(index, updated);
        ScopeEvent event = ScopeEvents.of(ScopeEvent.REQUIREMENT_MODIFIED, "FREELANCER", current.id(), null,
                current.text(), text, "Requirement edited by the freelancer.");
        save(session, requirements, event);
        return updated;
    }

    private void save(SessionState session, List<Requirement> requirements, ScopeEvent event) {
        AnalysisResult old = session.analysis();
        AnalysisResult updated = new AnalysisResult(
                old.summary(), List.copyOf(requirements), old.ambiguities(), old.missingDecisions(),
                old.questions(), old.model(), old.generatedAt());
        Instant now = Instant.now();
        SessionState next = session.withAnalysis(updated, now).withEvent(event, now);
        next = versionService.record(next, ScopeVersionService.ORIGIN_FREELANCER, event.description(),
                event.requirementId(), now);
        store.put(next);
    }

    /** Requirement rows created from a reviewed client answer are owned by the Client responses tab. */
    private static void ensureNotFromClientAnswer(Requirement requirement) {
        boolean fromClientAnswer = requirement.evidence() != null
                && requirement.evidence().sourceType() == SourceType.CLIENT_RESPONSE;
        if (fromClientAnswer) {
            throw invalid("requirementId",
                    "This item comes from a reviewed client answer. Change it in the Client responses tab.");
        }
    }

    private static int indexOf(List<Requirement> requirements, String requirementId) {
        if (requirementId == null) {
            return -1;
        }
        for (int i = 0; i < requirements.size(); i++) {
            if (requirements.get(i).id().equals(requirementId)) {
                return i;
            }
        }
        return -1;
    }

    private SessionState require(String sessionId) {
        return store.get(sessionId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "NOT_FOUND", "This analysis session was not found. It may have expired."));
    }

    private static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
