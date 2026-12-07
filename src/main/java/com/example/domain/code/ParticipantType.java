package com.example.domain.code;

/** 参加者区分（S-15-001/D-05005/4） */
public enum ParticipantType implements Coded {
    ADULT("大人"), CHILD("子供"), INFANT("幼児");

    private final String label;

    ParticipantType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
