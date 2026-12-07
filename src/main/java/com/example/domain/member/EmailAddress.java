package com.example.domain.member;

import java.util.Locale;

/**
 * メールアドレスの比較用の形（S-11-001/D-05013/1）。前後の空白を除き、ドメイン部を小文字にそろえる。
 * ローカル部は入力どおり（大文字小文字を区別する）。登録時の一意比較と認証時の照合に、同じこの形を使う。
 * 書式の検査は画面の入力チェックで行い、ここでは行わない。
 */
public record EmailAddress(String value) {

    public EmailAddress {
        if (value == null) {
            throw new IllegalArgumentException("メールアドレスがありません");
        }
    }

    public static EmailAddress normalize(String input) {
        if (input == null) {
            throw new IllegalArgumentException("メールアドレスがありません");
        }
        String trimmed = input.strip();
        int at = trimmed.lastIndexOf('@');
        if (at < 0) {
            return new EmailAddress(trimmed);
        }
        return new EmailAddress(trimmed.substring(0, at + 1) + trimmed.substring(at + 1).toLowerCase(Locale.ROOT));
    }
}
