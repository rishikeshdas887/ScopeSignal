package com.scopesignal.web.dto;

import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;

/** Freelancer edit of one requirement. Null fields keep the current value. */
public record RequirementUpdateRequest(
        String text,
        RequirementStatus status,
        RequirementCategory category) {
}
