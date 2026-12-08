package com.example.domain.input;

import java.util.Optional;

/**
 * 郵便番号・電話番号の入力の正規化（S-12-001/D-03012/3）。半角・全角の数字と半角・全角のハイフンだけを受け付け、
 * 全角数字を半角にしてハイフンを除いた半角数字にする。桁数の検査は呼び出し側が正規化後の数字で行う。
 */
public final class HyphenatedDigits {

    private HyphenatedDigits() {
    }

    /** 数字とハイフン以外を含む場合は空。数字が1文字もない場合も空。 */
    public static Optional<String> normalize(String input) {
        if (input == null) {
            return Optional.empty();
        }
        StringBuilder digits = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (c >= '０' && c <= '９') {
                digits.append((char) (c - '０' + '0'));
            } else if (c != '-' && c != '－') {
                return Optional.empty();
            }
        }
        return digits.isEmpty() ? Optional.empty() : Optional.of(digits.toString());
    }
}
