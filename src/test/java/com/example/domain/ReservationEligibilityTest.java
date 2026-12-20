package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.code.TourType;
import com.example.domain.payment.CardPaymentOrderRules;
import com.example.domain.reservation.CardReservationEligibility;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParticipants;
import com.example.domain.reservation.ReservationParty;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
class ReservationEligibilityTest {
    private final LocalDate birth = LocalDate.of(1990, 1, 1);
    private final LocalDate date = LocalDate.of(2027, 1, 1);
    private final ReservationParty party = new ReservationParty(1, 0, 0);
    private final ReservationEntryStore.Member member = new ReservationEntryStore.Member(
        1, "山田", "太郎", "ヤマダ", "タロウ", birth, Gender.MALE, "09012345678", "a@example.com", true);
    private final ReservationEntryStore.Participant participant = new ReservationEntryStore.Participant(
        1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, birth);
    private final ReservationEntryStore.ActiveHold hold =
        new ReservationEntryStore.ActiveHold(1, 2, 1, 0, "hash", Instant.EPOCH, true);

    @Test
    @Tag("S-26-006/D-15001/2")
    void participantMustMatchMemberAndAgeAtDeparture() {
        assertThat(ReservationParticipants.matches(party, List.of(participant), member, date, 12, 3, 9)).isTrue();
        var wrongName = new ReservationEntryStore.Participant(
            1, ParticipantType.ADULT, "別", "太郎", "ヤマダ", "タロウ", Gender.MALE, birth);
        assertThat(ReservationParticipants.matches(party, List.of(wrongName), member, date, 12, 3, 9)).isFalse();
        var wrongAge = new ReservationEntryStore.Participant(
            1, ParticipantType.CHILD, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, birth);
        assertThat(ReservationParticipants.matches(party, List.of(wrongAge), member, date, 12, 3, 9)).isFalse();
        assertThat(ReservationParticipants.matches(party, List.of(participant), member, date, 12, 3, 0)).isFalse();
    }

    @Test
    @Tag("S-26-006/D-15001/7")
    void successfulPaymentCannotCreateReservationForCancelledDepartureOrWrongAmount() {
        var departure = new ReservationEntryStore.Departure(
            2, "旅行", date, 30000, 20000, 4, DepartureStatus.RECRUITING, TourType.OVERNIGHT);
        var cancelled = new ReservationEntryStore.Departure(
            2, "旅行", date, 30000, 20000, 4, DepartureStatus.DEPARTURE_CANCELLED, TourType.OVERNIGHT);
        assertThat(CardReservationEligibility.canComplete(PaymentOrderStatus.SUCCEEDED, hold, member, departure,
            party, List.of(participant), 30000, 12, 3, 9)).isTrue();
        assertThat(CardReservationEligibility.canComplete(PaymentOrderStatus.SUCCEEDED, hold, member, cancelled,
            party, List.of(participant), 30000, 12, 3, 9)).isFalse();
        assertThat(CardReservationEligibility.canComplete(PaymentOrderStatus.SUCCEEDED, hold, member, departure,
            party, List.of(participant), 29999, 12, 3, 9)).isFalse();
        assertThat(CardReservationEligibility.canComplete(PaymentOrderStatus.CANCELLED, hold, member, departure,
            party, List.of(participant), 30000, 12, 3, 9)).isFalse();
        assertThat(CardReservationEligibility.canComplete(PaymentOrderStatus.SUCCEEDED, hold, null, departure,
            party, List.of(participant), 30000, 12, 3, 9)).isFalse();
    }

    @Test
    @Tag("S-26-006/D-15001/8")
    void orderStateControlsRetriesAndUnknownUpdates() {
        assertThat(CardPaymentOrderRules.awaitsResult(PaymentOrderStatus.UNKNOWN)).isTrue();
        assertThat(CardPaymentOrderRules.awaitsResult(PaymentOrderStatus.FAILED)).isFalse();
        assertThat(CardPaymentOrderRules.canRetry(PaymentOrderStatus.FAILED, 2)).isTrue();
        assertThat(CardPaymentOrderRules.canRetry(PaymentOrderStatus.FAILED, 3)).isFalse();
        assertThat(CardPaymentOrderRules.canRetry(PaymentOrderStatus.CANCELLED, 0)).isFalse();
        assertThat(CardPaymentOrderRules.canMarkUnknown(PaymentOrderStatus.PENDING, null)).isTrue();
        assertThat(CardPaymentOrderRules.canMarkUnknown(PaymentOrderStatus.FAILED, null)).isFalse();
        assertThat(CardPaymentOrderRules.canMarkUnknown(PaymentOrderStatus.PENDING, 1L)).isFalse();
        assertThat(CardPaymentOrderRules.nextAction(PaymentOrderStatus.PENDING, 1L, "R"))
            .isEqualTo(CardPaymentOrderRules.NextAction.COMPLETED);
        assertThat(CardPaymentOrderRules.nextAction(PaymentOrderStatus.SUCCEEDED, null, null))
            .isEqualTo(CardPaymentOrderRules.NextAction.CANCEL_UNRESERVED);
        assertThat(CardPaymentOrderRules.nextAction(PaymentOrderStatus.CANCELLED, null, null))
            .isEqualTo(CardPaymentOrderRules.NextAction.CANCELLED);
        assertThat(CardPaymentOrderRules.nextAction(PaymentOrderStatus.FAILED, null, null))
            .isEqualTo(CardPaymentOrderRules.NextAction.FAILED);
        assertThat(CardPaymentOrderRules.nextAction(PaymentOrderStatus.UNKNOWN, null, null))
            .isEqualTo(CardPaymentOrderRules.NextAction.INQUIRE);
    }
}
