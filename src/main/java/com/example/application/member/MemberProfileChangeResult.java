package com.example.application.member;

import com.example.domain.input.ErrorSummary;
import com.example.domain.member.NewMember;

/** Updated profile on success, or item errors when the update was rejected. */
public record MemberProfileChangeResult(NewMember member, ErrorSummary errors) {

    public boolean updated() {
        return member != null;
    }
}
