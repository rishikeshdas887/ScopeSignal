package com.scopesignal.service;

import java.util.List;

import com.scopesignal.model.ChecklistItem;
import com.scopesignal.model.HistoryEntry;
import com.scopesignal.model.ScopeBrief;

/** Renders a scope brief as Markdown for copy and export. */
public final class BriefMarkdown {

    private BriefMarkdown() {
    }

    public static String render(ScopeBrief brief) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(oneLine(brief.projectTitle())).append("\n\n");
        sb.append("_").append(oneLine(brief.disclaimer())).append("_\n\n");

        String objective = brief.objective() == null || brief.objective().isBlank()
                ? "To be confirmed" : brief.objective().trim();
        sb.append("## Objective\n\n").append(objective).append("\n\n");

        listSection(sb, "Confirmed deliverables", brief.deliverables(), "None confirmed yet.");
        listSection(sb, "Confirmed features", brief.features(), "None confirmed yet.");
        listSection(sb, "Stated constraints", brief.constraints(), "None recorded.");
        listSection(sb, "Dates and milestones", brief.datesAndMilestones(), "To be confirmed.");
        listSection(sb, "Client responsibilities", brief.clientResponsibilities(), "To be confirmed.");
        listSection(sb, "Developer responsibilities", brief.developerResponsibilities(), "To be confirmed.");
        listSection(sb, "Acceptance criteria", brief.acceptanceCriteria(), "To be confirmed.");

        sb.append("## Confirmed-only checklist\n\n");
        if (brief.confirmedChecklist() == null || brief.confirmedChecklist().isEmpty()) {
            sb.append("_No confirmed items yet._\n\n");
        } else {
            for (ChecklistItem item : brief.confirmedChecklist()) {
                sb.append("- [ ] ").append(oneLine(item.label())).append("\n");
            }
            sb.append("\n");
        }

        listSection(sb, "Unresolved decisions", brief.unresolvedDecisions(), "None recorded.");
        listSection(sb, "To be confirmed", brief.toBeConfirmed(), "None recorded.");

        sb.append("## Clarification history\n\n");
        if (brief.clarificationHistory() == null || brief.clarificationHistory().isEmpty()) {
            sb.append("_No questions recorded yet._\n\n");
        } else {
            sb.append("| Round | Source | Question | Answer | State | Note |\n");
            sb.append("|---|---|---|---|---|---|\n");
            for (HistoryEntry h : brief.clarificationHistory()) {
                sb.append("| ").append(cell(h.round()))
                        .append(" | ").append(cell(h.source()))
                        .append(" | ").append(cell(h.question()))
                        .append(" | ").append(cell(h.answer() == null || h.answer().isBlank() ? "No answer yet" : h.answer()))
                        .append(" | ").append(cell(h.state()))
                        .append(" | ").append(cell(h.note()))
                        .append(" |\n");
            }
            sb.append("\n");
        }

        sb.append("---\n\n");
        if (brief.exportedAt() != null && !brief.exportedAt().isBlank()) {
            sb.append("Exported: ").append(brief.exportedAt()).append("\n");
        }
        return sb.toString();
    }

    private static void listSection(StringBuilder sb, String heading, List<String> items, String emptyText) {
        sb.append("## ").append(heading).append("\n\n");
        if (items == null || items.isEmpty()) {
            sb.append("_").append(emptyText).append("_\n\n");
            return;
        }
        for (String item : items) {
            sb.append("- ").append(oneLine(item)).append("\n");
        }
        sb.append("\n");
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.trim().replaceAll("\\s+", " ");
    }

    private static String cell(String text) {
        return oneLine(text).replace("|", "\\|");
    }
}
