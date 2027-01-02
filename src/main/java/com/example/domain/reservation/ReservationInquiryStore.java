package com.example.domain.reservation;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.TourType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** 会員本人の予約を読み取る。 */
public interface ReservationInquiryStore {
    List<Summary> list(long memberId, LocalDate today, long offset, int limit);

    Optional<Detail> find(long memberId, long reservationId);

    record Summary(long id, String reservationNo, String tourName, LocalDate departureDate, TourType tourType,
                   int adultCount, int childCount, int infantCount, int totalPrice, ReservationStatus status,
                   PaymentMethod paymentMethod, PaymentStatus paymentStatus, int paidAmount,
                   DepartureStatus departureStatus) {
        public boolean past(LocalDate today) {
            return status == ReservationStatus.RESERVATION_CANCELLED || departureDate.isBefore(today);
        }

        public boolean cancellable(LocalDate today) {
            return status == ReservationStatus.RESERVED && today.isBefore(departureDate);
        }

        public boolean showTransfer() {
            return paymentMethod == PaymentMethod.BANK_TRANSFER && paymentStatus == PaymentStatus.UNPAID;
        }
    }

    record Participant(String lastName, String firstName, String lastNameKana, String firstNameKana,
                       Gender gender, LocalDate birthDate, ParticipantType type) {
    }

    record Detail(Summary reservation, String contactPhone, String contactEmail, LocalDate paymentDueDate,
                  String accountNumber, List<Participant> participants, TaxAmounts amounts, BigDecimal taxRate) {
    }
}
