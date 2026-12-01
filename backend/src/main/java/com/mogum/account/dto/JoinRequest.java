package com.mogum.account.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public record JoinRequest(@NotNull @AssertTrue Boolean termsAgreed) {
}
