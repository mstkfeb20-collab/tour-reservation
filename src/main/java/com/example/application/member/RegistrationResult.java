package com.example.application.member;

import com.example.domain.input.ErrorSummary;
import java.util.UUID;

/** 会員登録の結果（S-22-001/D-01006/1）。完了メールは送信要求として記録した時点の識別子を返す（送信はコミット後）。 */
public sealed interface RegistrationResult {

    record Registered(long memberId, UUID mailRequestId) implements RegistrationResult {
    }

    /** 入力の誤りまたはメールアドレスの登録済み。会員は作らず、メールも要求しない。 */
    record Rejected(ErrorSummary errors) implements RegistrationResult {
    }
}
