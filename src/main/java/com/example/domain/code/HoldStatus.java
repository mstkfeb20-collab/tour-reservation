package com.example.domain.code;

/** 仮押さえの状態（S-15-001/D-05005/12） */
public enum HoldStatus implements Coded {
    ACTIVE("有効"), RELEASED("解放"), CONVERTED("予約へ移行");

    private final String label;

    HoldStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
