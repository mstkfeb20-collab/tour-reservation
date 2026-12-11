package com.example.domain.input;

import java.util.OptionalLong;

/** 金額（円）・数量の入力（S-12-001/D-03008/1）。整数だけを受け付け、符号・小数・指数表記・空白を拒否する。 */
public final class WholeNumberInput {

    private WholeNumberInput() {
    }

    /** 半角数字だけの文字列を非負の整数にする。それ以外・long に収まらない値は空。 */
    public static OptionalLong parse(String input) {
        String normalized = InputNormalizer.wideDigits(input);
        if (normalized == null || normalized.isEmpty() || normalized.length() > 18) {
            return OptionalLong.empty();
        }
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c < '0' || c > '9') {
                return OptionalLong.empty();
            }
        }
        return OptionalLong.of(Long.parseLong(normalized));
    }
}
