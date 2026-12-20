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

    public static ParticipantType atDeparture(LocalDate birthDate, LocalDate departureDate,
                                              int adultMinAge, int childMinAge) {
        if (birthDate == null || departureDate == null || birthDate.isAfter(departureDate)) {
            throw new IllegalArgumentException("生年月日または出発日が正しくありません");
        }
        if (adultMinAge <= childMinAge || childMinAge < 0) {
            throw new IllegalArgumentException("参加者区分の年齢設定が正しくありません");
        }
        int age = Period.between(birthDate, departureDate).getYears();
        if (age >= adultMinAge) {
            return ADULT;
        }
        if (age >= childMinAge) {
            return CHILD;
        }
        return INFANT;
    }
}
