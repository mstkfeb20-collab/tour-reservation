package com.example.domain.reservation;

import com.example.domain.input.WholeNumberInput;
import com.example.domain.code.ParticipantType;
import java.util.Optional;

/** 予約人数（S-22-006/D-03004）。 */
public record ReservationParty(int adults, int children, int infants) {

    public ReservationParty {
        if (adults < 1 || adults > 9 || children < 0 || adults + children > 9
            || infants < 0 || infants > adults) {
            throw new IllegalArgumentException("予約人数が正しくありません");
        }
    }

    public static Optional<ReservationParty> parse(String adults, String children, String infants) {
        var adultCount = WholeNumberInput.parse(adults);
        var childCount = WholeNumberInput.parse(children);
        var infantCount = WholeNumberInput.parse(infants);
        if (adultCount.isEmpty() || childCount.isEmpty() || infantCount.isEmpty()
            || adultCount.getAsLong() > 9 || childCount.getAsLong() > 9 || infantCount.getAsLong() > 9) {
            return Optional.empty();
        }
        try {
            return Optional.of(new ReservationParty((int) adultCount.getAsLong(),
                (int) childCount.getAsLong(), (int) infantCount.getAsLong()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public int seats() {
        return adults + children;
    }

    public int totalParticipants() {
        return seats() + infants;
    }

    public int count(ParticipantType type) {
        return switch (type) {
            case ADULT -> adults;
            case CHILD -> children;
            case INFANT -> infants;
        };
    }
}
