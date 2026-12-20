package com.example.domain.reservation;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.PaymentOrderStatus;
import java.time.Instant;

public final class CardReservationEligibility {
    private CardReservationEligibility() {
    }

    public static boolean canComplete(PaymentOrderStatus status, ReservationEntryStore.ActiveHold hold,
                                      ReservationEntryStore.Member member, ReservationEntryStore.Departure departure,
                                      ReservationParty party, java.util.List<ReservationEntryStore.Participant> people,
                                      int amount, int adultMinAge, int childMinAge, int maxPartySize) {
        return canComplete(status, hold, member, departure, party, people, amount, adultMinAge, childMinAge,
            maxPartySize, null);
    }

    public static boolean canComplete(PaymentOrderStatus status, ReservationEntryStore.ActiveHold hold,
                                      ReservationEntryStore.Member member, ReservationEntryStore.Departure departure,
                                      ReservationParty party, java.util.List<ReservationEntryStore.Participant> people,
                                      int amount, int adultMinAge, int childMinAge, int maxPartySize,
                                      Instant paymentSentAt) {
        return status != PaymentOrderStatus.CANCELLED && hold != null && hold.inPayment()
            && member != null && member.active() && departure != null
            && departure.status() != DepartureStatus.DEPARTURE_CANCELLED
            && ReservationParticipants.matches(party, people, member, departure.departureDate(),
                adultMinAge, childMinAge, maxPartySize)
            && ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(), party).yen() == amount;
    }
}
