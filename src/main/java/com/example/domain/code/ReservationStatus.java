package com.example.domain.code;

/** 予約状態（S-15-001/D-05005/1） */
public enum ReservationStatus implements Coded {
    RESERVED("予約中"), RESERVATION_CANCELLED("取消済");

    private final String label;

    ReservationStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
