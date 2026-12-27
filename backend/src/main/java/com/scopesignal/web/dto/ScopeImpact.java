package com.scopesignal.web.dto;

import java.util.List;

/**
 * Structured impact between two scope versions. Values are computed only from stored data.
 * Unknown fields are stated as not calculable instead of being guessed.
 */
public record ScopeImpact(
        List<String> affectedDeliverables,
        List<String> checklistChanges,
        List<String> deadlineChanges,
        List<String> briefSectionsAffected,
        List<String> resolvedDecisions,
        List<String> openDecisions,
        List<String> dependencyChanges,
        List<String> priorityChanges,
        boolean budgetCalculable,
        String budgetNote,
        String checklistNote,
        String dependencyNote,
        String priorityNote,
        String disclaimer) {

    public ScopeImpact {
        affectedDeliverables = affectedDeliverables == null ? List.of() : List.copyOf(affectedDeliverables);
        checklistChanges = checklistChanges == null ? List.of() : List.copyOf(checklistChanges);
        deadlineChanges = deadlineChanges == null ? List.of() : List.copyOf(deadlineChanges);
        briefSectionsAffected = briefSectionsAffected == null ? List.of() : List.copyOf(briefSectionsAffected);
        resolvedDecisions = resolvedDecisions == null ? List.of() : List.copyOf(resolvedDecisions);
        openDecisions = openDecisions == null ? List.of() : List.copyOf(openDecisions);
        dependencyChanges = dependencyChanges == null ? List.of() : List.copyOf(dependencyChanges);
        priorityChanges = priorityChanges == null ? List.of() : List.copyOf(priorityChanges);
    }
}
