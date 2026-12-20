package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.payment.CardPaymentOutcome;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.ReservationConfirmationTerms;
import com.example.domain.reservation.ReservationHold;
import java.time.LocalDate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
class ReservationDecisionTest {

    @Test
    @Tag("S-26-006/D-15001/12")
    @Tag("S-26-006/D-15003/7")
    void transferReasonsRespectDeadlineAndAccountPriority() {
        LocalDate today = LocalDate.of(2026, 6, 1);
        assertThat(ReservationConfirmationTerms.evaluate(today, today.minusDays(1), false, false))
            .isEqualTo(ReservationConfirmationTerms.SELECTION_CLOSED);
        assertThat(ReservationConfirmationTerms.evaluate(today, today.minusDays(1), true, false))
            .isEqualTo(ReservationConfirmationTerms.DEADLINE_PASSED);
        assertThat(ReservationConfirmationTerms.evaluate(today, today, true, false))
            .isEqualTo(ReservationConfirmationTerms.NO_ACCOUNT);
        assertThat(ReservationConfirmationTerms.evaluate(today, today, true, true))
            .isEqualTo(ReservationConfirmationTerms.AVAILABLE);
    }

    @Test
    @Tag("S-26-006/D-15001/23")
    void calendarMissingPrecedesDeadlineAndAccountReasons() {
        LocalDate today = LocalDate.of(2026, 6, 1);
        assertThat(ReservationConfirmationTerms.evaluate(today, today.minusDays(1), false, true, false))
            .isEqualTo(ReservationConfirmationTerms.SELECTION_CLOSED);
        assertThat(ReservationConfirmationTerms.evaluate(today, today.minusDays(1), true, true, false))
            .isEqualTo(ReservationConfirmationTerms.CALENDAR_MISSING);
        assertThat(ReservationConfirmationTerms.evaluate(today, today.minusDays(1), true, false, false))
            .isEqualTo(ReservationConfirmationTerms.DEADLINE_PASSED);
    }

    @Test
    @Tag("S-26-006/D-15001/8")
    void unknownAndIncompleteSuccessfulResponsesRemainUnknown() {
        assertThat(CardPaymentOutcome.from(null)).isEqualTo(CardPaymentOutcome.UNKNOWN);
        assertThat(CardPaymentOutcome.from(new CardPaymentGateway.Result(
            CardPaymentGateway.Status.SUCCEEDED, " ", null))).isEqualTo(CardPaymentOutcome.UNKNOWN);
        assertThat(CardPaymentOutcome.from(new CardPaymentGateway.Result(
            CardPaymentGateway.Status.SUCCEEDED, "payment", null))).isEqualTo(CardPaymentOutcome.SUCCEEDED);
        assertThat(CardPaymentOutcome.from(new CardPaymentGateway.Result(
            CardPaymentGateway.Status.FAILED, null, null))).isEqualTo(CardPaymentOutcome.FAILED);
        assertThat(CardPaymentOutcome.from(new CardPaymentGateway.Result(
            CardPaymentGateway.Status.CANCELLED, null, null))).isEqualTo(CardPaymentOutcome.CANCELLED);
        assertThat(CardPaymentOutcome.from(new CardPaymentGateway.Result(
            CardPaymentGateway.Status.UNKNOWN, null, null))).isEqualTo(CardPaymentOutcome.UNKNOWN);
    }

    @Test
    @Tag("S-26-006/D-15001/5")
    void holdCannotBeReleasedOrChargedAgainWhilePaymentIsInProgress() {
        assertThat(ReservationHold.from(false).canRelease()).isTrue();
        assertThat(ReservationHold.from(false).canStartPayment()).isTrue();
        assertThat(ReservationHold.from(true).canRelease()).isFalse();
        assertThat(ReservationHold.from(true).canStartPayment()).isFalse();
    }
}
