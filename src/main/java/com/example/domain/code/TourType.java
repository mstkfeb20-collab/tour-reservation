package com.example.domain.code;

/** ツアー区分（S-15-001/D-05005/1） */
public enum TourType implements Coded {
    OVERNIGHT("宿泊あり"), DAY_TRIP("日帰り");

    private final String label;

    TourType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
