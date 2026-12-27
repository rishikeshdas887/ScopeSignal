package com.scopesignal.web.dto;

import java.util.List;

/** Optional list of approved question ids for the next invitation round. Null sends all unsent approved questions. */
public record RoundPublishRequest(List<String> questionIds) {
}
