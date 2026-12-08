package com.example.application.member;

import com.example.domain.input.ErrorSummary;

/** 確認へ進む前の検査の結果。通れば pending があり、通らなければ errors がある。 */
public record Preparation(PendingRegistration pending, ErrorSummary errors) {
}
