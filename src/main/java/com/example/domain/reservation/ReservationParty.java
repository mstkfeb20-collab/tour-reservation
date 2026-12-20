package com.example.domain.reservation;

import com.example.domain.input.WholeNumberInput;
import com.example.domain.code.ParticipantType;
import java.util.Optional;

/** 予約人数（S-22-006/D-03004）。 */
public record ReservationParty(int adults, int children, int infants) {

    public ReservationParty {
        if (adults < 1 || children < 0 || infants < 0 || infants > adults) {
            throw new IllegalArgumentException("予約人数が正しくありません");
        }
    }

    public static Optional<ReservationParty> parse(String adults, String children, String infants, int maxPartySize) {
        if (maxPartySize < 1) {
            return Optional.empty();
        }
        var adultCount = WholeNumberInput.parse(adults);
        var childCount = WholeNumberInput.parse(children);
        var infantCount = WholeNumberInput.parse(infants);
        if (adultCount.isEmpty() || childCount.isEmpty() || infantCount.isEmpty()
            || adultCount.getAsLong() > maxPartySize || childCount.getAsLong() > maxPartySize
            || infantCount.getAsLong() > maxPartySize
            || adultCount.getAsLong() + childCount.getAsLong() > maxPartySize) {
            return Optional.empty();
        }
        try {
            return Optional.of(new ReservationParty((int) adultCount.getAsLong(),
                (int) childCount.getAsLong(), (int) infantCount.getAsLong()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public boolean isWithin(int maxPartySize) {
        return maxPartySize >= 1 && adults <= maxPartySize && children <= maxPartySize
            && infants <= maxPartySize && seats() <= maxPartySize;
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
