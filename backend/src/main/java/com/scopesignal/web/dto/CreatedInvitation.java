package com.scopesignal.web.dto;

/** Returned once when an invitation is created. The raw token is never stored or returned again. */
public record CreatedInvitation(InvitationView invitation, String token) {
}
