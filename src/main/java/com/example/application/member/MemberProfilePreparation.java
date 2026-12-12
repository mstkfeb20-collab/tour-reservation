package com.example.application.member;

import com.example.domain.input.ErrorSummary;

/** Result of validating a member profile before showing confirmation. */
public record MemberProfilePreparation(PendingMemberChange pending, ErrorSummary errors) {
}
