package com.example.domain.input;

import java.util.Optional;

/** 画面は入力・確認・完了の順（S-12-001/D-02009/1）。 */
public enum ScreenStep {
    INPUT, CONFIRM, COMPLETE;

    public Optional<ScreenStep> next() {
        return this == COMPLETE ? Optional.empty() : Optional.of(values()[ordinal() + 1]);
    }
}
