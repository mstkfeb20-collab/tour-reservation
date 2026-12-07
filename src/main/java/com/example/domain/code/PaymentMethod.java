package com.example.domain.code;

/** 支払方法（S-15-001/D-05005/2） */
public enum PaymentMethod implements Coded {
    CARD("カード"), BANK_TRANSFER("振込");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
