package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.ClientResponse;

public record ResponseList(List<ClientResponse> responses) {
}
