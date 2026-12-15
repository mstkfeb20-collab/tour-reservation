package com.example.application.member;

import com.example.domain.input.ErrorSummary;
import java.util.UUID;

/** 会員登録の結果（S-22-001/D-01006/1）。完了メールは送信要求として記録した時点の識別子を返す（送信はコミット後）。 */
public sealed interface RegistrationResult {

    record Registered(long memberId, UUID mailRequestId) implements RegistrationResult {
    }

    record AlreadyRegistered() implements RegistrationResult {
    }

    /** 入力の誤り。 */
    record Rejected(ErrorSummary errors) implements RegistrationResult {
    }
}
