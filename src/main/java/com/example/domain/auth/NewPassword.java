package com.example.domain.auth;

/**
 * 登録するパスワードの規則（S-21-001/D-02005/3・/6）。前後の空白は除去せず、そのまま検査する（S-12-001/D-03012/4）。
 * 使える文字は半角のASCII印字可能文字（0x21〜0x7E）だけで、半角英字と半角数字を1文字以上ずつ含む8〜64文字。
 */
public final class NewPassword {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = LoginPassword.MAX_LENGTH;

    private NewPassword() {
    }

    public static boolean isAcceptable(String raw) {
        if (raw == null || raw.length() < MIN_LENGTH || raw.length() > MAX_LENGTH || !LoginPassword.canMatch(raw)) {
            return false;
        }
        boolean letter = false;
        boolean digit = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            letter |= (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
            digit |= c >= '0' && c <= '9';
        }
        return letter && digit;
    }
}
