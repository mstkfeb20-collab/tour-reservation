package com.example.domain.code;

/** 催行状態（S-15-001/D-05005/1） */
public enum DepartureStatus implements Coded {
    RECRUITING("募集中"), CONFIRMED("催行確定"), DEPARTURE_CANCELLED("催行中止");

    private final String label;

    DepartureStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
