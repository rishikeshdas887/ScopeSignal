package com.scopesignal.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.scopesignal.ai.AiExtraction.ExtractedMissingDecision;
import com.scopesignal.model.MissingDecision;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.validation.DesignReferences;

/**
 * Finds important project decisions that the request does not answer.
 * Uses fixed coverage rules, so a decision stays visible even when the AI misses it.
 */
@Component
public class MissingDecisionAnalyzer {

    private static final Pattern DESIGN_HINT = Pattern.compile(
            "(?i)(design reference|style guide|brand guideline|example site|reference site|mockup|mock-up|screenshot|existing website|existing site)");
    private static final Pattern DEVELOPER_HINT = Pattern.compile(
            "(?i)(developer|freelancer|contractor|studio)");

    private static final Map<MissingTopic, String> DEFAULT_DESCRIPTIONS = Map.ofEntries(
            Map.entry(MissingTopic.PAGES, "The pages or screens required are not specified."),
            Map.entry(MissingTopic.FEATURES, "The required features are not specified."),
            Map.entry(MissingTopic.CONTENT_ASSETS, "Who supplies images and other content is not specified."),
            Map.entry(MissingTopic.DEADLINE, "The expected delivery deadline is not specified."),
            Map.entry(MissingTopic.DESIGN_REFERENCE, "No design reference or style direction is specified."),
            Map.entry(MissingTopic.ACCEPTANCE_CRITERIA,
                    "What must be true for the client to accept the work is not specified."),
            Map.entry(MissingTopic.CLIENT_RESPONSIBILITIES, "The client's responsibilities are not specified."),
            Map.entry(MissingTopic.DEVELOPER_RESPONSIBILITIES, "The developer's responsibilities are not specified."));

    public List<MissingDecision> merge(
            String source, List<Requirement> requirements, List<ExtractedMissingDecision> aiDecisions) {
        List<Requirement> usable = requirements.stream()
                .filter(r -> r.status() != RequirementStatus.MISSING)
                .filter(r -> r.reviewState() == ReviewState.ACCEPTED
                        || r.reviewState() == ReviewState.EDITED_BY_FREELANCER)
                .toList();

        // Only a confirmed accepted requirement settles a topic. An unclear item keeps it open.
        List<Requirement> confirmed = usable.stream()
                .filter(r -> r.status() == RequirementStatus.CONFIRMED)
                .toList();

        Map<MissingTopic, String> descriptions = new LinkedHashMap<>();
        for (ExtractedMissingDecision d : aiDecisions) {
            // A topic already settled by a confirmed requirement is not missing, even if the AI says so.
            if (descriptions.containsKey(d.topic()) || isCovered(d.topic(), confirmed, null)) {
                continue;
            }
            descriptions.put(d.topic(), d.description().trim());
        }

        for (MissingTopic topic : MissingTopic.values()) {
            if (descriptions.containsKey(topic)) {
                continue;
            }
            if (!isCovered(topic, usable, source)) {
                descriptions.put(topic, DEFAULT_DESCRIPTIONS.getOrDefault(topic, "This decision is not specified."));
            }
        }

        List<MissingDecision> result = new ArrayList<>();
        int n = 0;
        for (Map.Entry<MissingTopic, String> entry : descriptions.entrySet()) {
            n++;
            result.add(new MissingDecision("md-" + n, entry.getKey(), entry.getValue(), List.of()));
        }
        return List.copyOf(result);
    }

    private static boolean isCovered(MissingTopic topic, List<Requirement> usable, String source) {
        return switch (topic) {
            case PAGES -> hasCategory(usable, RequirementCategory.PAGE_COMPONENT);
            case FEATURES -> hasCategory(usable, RequirementCategory.FEATURE);
            case CONTENT_ASSETS -> hasCategory(usable, RequirementCategory.CONTENT_ASSET) || usable.stream()
                    .anyMatch(r -> r.category() == RequirementCategory.RESPONSIBILITY
                            && containsAny(r.text(), "content", "image", "asset", "copy", "photo"));
            case DEADLINE -> hasCategory(usable, RequirementCategory.DATE_MILESTONE);
            case DESIGN_REFERENCE -> usable.stream()
                    .anyMatch(r -> r.category() == RequirementCategory.CONSTRAINT
                            && DesignReferences.looksLike(r.text()))
                    || (source != null && DESIGN_HINT.matcher(source).find());
            case ACCEPTANCE_CRITERIA -> hasCategory(usable, RequirementCategory.ACCEPTANCE_CRITERIA);
            case CLIENT_RESPONSIBILITIES -> usable.stream()
                    .anyMatch(r -> r.category() == RequirementCategory.RESPONSIBILITY
                            && containsAny(r.text(), "client", "customer"));
            case DEVELOPER_RESPONSIBILITIES -> usable.stream()
                    .anyMatch(r -> r.category() == RequirementCategory.RESPONSIBILITY
                            && DEVELOPER_HINT.matcher(r.text()).find());
        };
    }

    private static boolean hasCategory(List<Requirement> usable, RequirementCategory category) {
        return usable.stream().anyMatch(r -> r.category() == category);
    }

    private static boolean containsAny(String text, String... words) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String w : words) {
            if (lower.contains(w)) {
                return true;
            }
        }
        return false;
    }
}
