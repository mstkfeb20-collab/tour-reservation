package com.example.domain.auth;

/**
 * ログイン時のパスワード入力の扱い（S-21-002/D-02005/1）。前後空白は除去せずそのまま照合する。
 * 登録できる値（半角ASCII印字可能文字 0x21〜0x7E の1〜64文字）でない入力は、入力エラーにせず照合の前に不一致とする。
 * BCrypt は先頭72バイトしか見ないため、登録済みの値に文字を足した値が成功しないようにする。
 */
public final class LoginPassword {

    public static final int MAX_LENGTH = 64;

    private LoginPassword() {
    }

    public static boolean canMatch(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_LENGTH) {
            return false;
        }
        return raw.chars().allMatch(c -> c >= 0x21 && c <= 0x7E);
    }
}
