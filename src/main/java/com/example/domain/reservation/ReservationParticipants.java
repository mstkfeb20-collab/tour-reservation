package com.example.domain.reservation;

import com.example.domain.code.ParticipantType;
import java.time.LocalDate;
import java.util.List;

public final class ReservationParticipants {
    private ReservationParticipants() {
    }

    public static boolean matches(ReservationParty party, List<ReservationEntryStore.Participant> participants,
                                  ReservationEntryStore.Member member, LocalDate departureDate,
                                  int adultMinAge, int childMinAge, int maxPartySize) {
        if (!party.isWithin(maxPartySize) || party.seats() < 1
            || party.seats() != participants.stream().filter(p -> p.type() != ParticipantType.INFANT).count()
            || party.infants() != participants.stream().filter(p -> p.type() == ParticipantType.INFANT).count()) {
            return false;
        }
        ParticipantType memberType;
        try {
            memberType = ParticipantType.atDeparture(member.birthDate(), departureDate, adultMinAge, childMinAge);
        } catch (IllegalArgumentException e) {
            return false;
        }
        var first = participants.get(0);
        if (first.order() != 1 || first.type() != memberType || !first.lastName().equals(member.lastName())
            || !first.firstName().equals(member.firstName()) || !first.lastNameKana().equals(member.lastNameKana())
            || !first.firstNameKana().equals(member.firstNameKana()) || first.gender() != member.gender()
            || !first.birthDate().equals(member.birthDate())) {
            return false;
        }
        int adults = 0;
        int children = 0;
        int infants = 0;
        for (int i = 0; i < participants.size(); i++) {
            var participant = participants.get(i);
            if (participant.order() != i + 1) {
                return false;
            }
            try {
                if (ParticipantType.atDeparture(participant.birthDate(), departureDate,
                    adultMinAge, childMinAge) != participant.type()) {
                    return false;
                }
            } catch (IllegalArgumentException e) {
                return false;
            }
            switch (participant.type()) {
                case ADULT -> adults++;
                case CHILD -> children++;
                case INFANT -> infants++;
            }
        }
        return adults == party.adults() && children == party.children() && infants == party.infants();
    }
}
