package com.scopesignal.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.ai.AiExtraction;
import com.scopesignal.ai.AiOutputParser;
import com.scopesignal.ai.AiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.Ambiguity;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.CreatedAnalysis;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SessionView;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.validation.EvidenceValidator;

/**
 * Orchestrates one analysis: validate input, call AI, check schema,
 * validate evidence, enrich with rule-based analysis, store the session.
 */
@Service
public class AnalysisService {

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");

    private final AiProvider aiProvider;
    private final AiOutputParser parser;
    private final EvidenceValidator validator;
    private final AmbiguityDetector ambiguityDetector;
    private final MissingDecisionAnalyzer missingDecisionAnalyzer;
    private final QuestionBuilder questionBuilder;
    private final SessionStore store;
    private final ScopeVersionService versionService;
    private final int minChars;
    private final int maxChars;

    public AnalysisService(
            AiProvider aiProvider,
            AiOutputParser parser,
            EvidenceValidator validator,
            AmbiguityDetector ambiguityDetector,
            MissingDecisionAnalyzer missingDecisionAnalyzer,
            QuestionBuilder questionBuilder,
            SessionStore store,
            int minChars,
            int maxChars) {
        this(aiProvider, parser, validator, ambiguityDetector, missingDecisionAnalyzer, questionBuilder,
                store, new ScopeVersionService(), minChars, maxChars);
    }

    @Autowired
    public AnalysisService(
            AiProvider aiProvider,
            AiOutputParser parser,
            EvidenceValidator validator,
            AmbiguityDetector ambiguityDetector,
            MissingDecisionAnalyzer missingDecisionAnalyzer,
            QuestionBuilder questionBuilder,
            SessionStore store,
            ScopeVersionService versionService,
            @Value("${scopesignal.limits.request-min-chars:100}") int minChars,
            @Value("${scopesignal.limits.request-max-chars:20000}") int maxChars) {
        this.aiProvider = aiProvider;
        this.parser = parser;
        this.validator = validator;
        this.ambiguityDetector = ambiguityDetector;
        this.missingDecisionAnalyzer = missingDecisionAnalyzer;
        this.questionBuilder = questionBuilder;
        this.store = store;
        this.versionService = versionService;
        this.minChars = minChars;
        this.maxChars = maxChars;
    }

    public CreatedAnalysis analyze(String requestText) {
        validateRequest(requestText);

        // The original text is kept exactly as sent. It is never modified.
        String raw = aiProvider.generateExtraction(requestText);
        AiExtraction extraction = parser.parse(raw);

        List<Requirement> requirements = validator.validate(requestText, extraction.requirements());
        List<Ambiguity> ambiguities = ambiguityDetector.merge(requestText, extraction.ambiguities(), requirements);
        List<MissingDecision> missing = missingDecisionAnalyzer.merge(
                requestText, requirements, extraction.missingDecisions());
        List<ClarificationQuestion> questions = questionBuilder.build(
                extraction.questions(), ambiguities, missing, requirements.size());

        AnalysisResult result = new AnalysisResult(
                extraction.summary(),
                requirements,
                ambiguities,
                missing,
                questions,
                aiProvider.modelId(),
                Instant.now().toString());

        String sessionId = SessionTokens.newSessionId();
        String accessToken = SessionTokens.newAccessToken();
        Instant now = Instant.now();
        List<ScopeEvent> events = new ArrayList<>();
        events.add(ScopeEvents.of(ScopeEvent.ORIGINAL_SCOPE, "ORIGINAL_REQUEST", null, null, null, null,
                "Original scope captured with " + requirements.size() + " requirements and "
                        + missing.size() + " missing decisions."));
        for (Requirement requirement : requirements) {
            events.add(ScopeEvents.of(ScopeEvent.ORIGINAL_REQUIREMENT, "ORIGINAL_REQUEST",
                    requirement.id(), null, null, requirement.text(),
                    "Original requirement: " + requirement.text()));
        }
        for (MissingDecision decision : missing) {
            events.add(ScopeEvents.of(ScopeEvent.UNRESOLVED_DECISION, "ORIGINAL_REQUEST", null, null, null, null,
                    "Remaining unresolved decision: " + decision.description()));
        }
        SessionState state = new SessionState(sessionId, now, now, requestText, result, null,
                SessionTokens.hashToken(accessToken), List.of(), null, events);
        state = versionService.recordInitial(state, now);
        store.put(state);
        // The raw access token is returned only in this create response.
        return new CreatedAnalysis(toView(state), accessToken);
    }

    public SessionView get(String id) {
        return store.get(id)
                .map(this::toView)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                        "This analysis session was not found. It may have expired."));
    }

    void validateRequest(String requestText) {
        if (requestText == null || requestText.trim().isEmpty()) {
            throw invalid("Paste the client request before analysing.");
        }
        String trimmed = requestText.trim();
        if (trimmed.length() < minChars) {
            throw invalid("The request is too short. Add at least " + minChars + " characters so the analysis has enough detail.");
        }
        if (requestText.length() > maxChars) {
            throw invalid("The request is too long. The limit is " + maxChars + " characters.");
        }
        if (CONTROL_CHARS.matcher(requestText).find()) {
            throw invalid("The request contains unsupported control characters. Paste plain text.");
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of("requestText", message));
    }

    private SessionView toView(SessionState state) {
        return new SessionView(
                state.id(), state.createdAt(), state.updatedAt(), state.originalRequest(),
                state.analysis(), state.responses());
    }
}
