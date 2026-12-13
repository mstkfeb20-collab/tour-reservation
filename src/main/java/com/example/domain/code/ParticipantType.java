package com.example.domain.code;

import java.time.LocalDate;
import java.time.Period;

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

    public static ParticipantType atDeparture(LocalDate birthDate, LocalDate departureDate) {
        if (birthDate == null || departureDate == null || birthDate.isAfter(departureDate)) {
            throw new IllegalArgumentException("生年月日または出発日が正しくありません");
        }
        int age = Period.between(birthDate, departureDate).getYears();
        if (age >= 12) {
            return ADULT;
        }
        if (age >= 3) {
            return CHILD;
        }
        return INFANT;
    }
}
