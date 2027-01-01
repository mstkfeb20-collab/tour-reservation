package com.example.infrastructure.web.reservation;

import com.example.domain.code.TourType;
import com.example.domain.reservation.CancellationRates;
import java.util.List;
final class ReservationScreenFormat {
    private ReservationScreenFormat() {
    }

    static String signatureContent(ReservationConfirmationScreen.Confirmation confirmation) {
        StringBuilder content = new StringBuilder();
        var reservation = confirmation.reservation();
        appendSigned(content, reservation.reservationHoldId());
        appendSigned(content, reservation.departureId());
        appendSigned(content, reservation.tourName());
        appendSigned(content, reservation.departureDate());
        appendSigned(content, reservation.tourType().name());
        appendSigned(content, reservation.adultPrice());
        appendSigned(content, reservation.childPrice());
        appendSigned(content, reservation.price().yen());
        appendSigned(content, confirmation.quote().amounts().exclusive());
        appendSigned(content, confirmation.quote().amounts().tax());
        appendSigned(content, confirmation.quote().rate().toPlainString());
        appendSigned(content, reservation.party().adults());
        appendSigned(content, reservation.party().children());
        appendSigned(content, reservation.party().infants());
        appendSigned(content, confirmation.paymentMethod().name());
        appendSigned(content, confirmation.contact().phone());
        appendSigned(content, confirmation.contact().email());
        appendSigned(content, confirmation.confirmedPaymentDeadline());
        for (ReservationConfirmationScreen.ParticipantView participant : confirmation.participants()) {
            appendSigned(content, participant.order());
            appendSigned(content, participant.type().name());
            appendSigned(content, participant.lastName());
            appendSigned(content, participant.firstName());
            appendSigned(content, participant.lastNameKana());
            appendSigned(content, participant.firstNameKana());
            appendSigned(content, participant.gender().name());
            appendSigned(content, participant.birthDate());
        }
        return content.toString();
    }

    static List<String> cancellationTerms(TourType tourType, CancellationRates rates) {
        return rates.terms(tourType);
    }

    private static void appendSigned(StringBuilder target, Object value) {
        String text = String.valueOf(value);
        target.append(text.length()).append(':').append(text);
    }
}
