package com.example.infrastructure.web.reservation;

import com.example.domain.code.TourType;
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

    static List<String> cancellationTerms(TourType tourType) {
        int noFeeDays = tourType == TourType.OVERNIGHT ? 21 : 11;
        return List.of(
            "出発日の" + noFeeDays + "日前まで：無料",
            "出発日の" + (noFeeDays - 1) + "〜8日前：旅行代金の20%",
            "出発日の7〜2日前：旅行代金の30%",
            "出発日の前日：旅行代金の40%",
            "出発日当日：旅行代金の50%",
            "出発後：旅行代金の100%");
    }

    private static void appendSigned(StringBuilder target, Object value) {
        String text = value.toString();
        target.append(text.length()).append(':').append(text);
    }
}
