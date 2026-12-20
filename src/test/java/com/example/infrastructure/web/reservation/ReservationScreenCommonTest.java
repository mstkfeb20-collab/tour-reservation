package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.example.domain.reservation.ReservationParameters;
import com.example.application.reservation.ReservationConfirmationResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ReservationScreenCommonTest {

    @Test
    @Tag("S-26-006/D-15001/18")
    @Tag("S-26-006/D-15001/23")
    @DisplayName("暦がない年にはE-00014を表示する")
    void missingCalendarShowsE00014() {
        var parameters = new ReservationParameters(10, 14, 7, 15, 14, 12, 3, 9);
        var common = new ReservationScreenCommon(mock(com.example.infrastructure.web.VisitorSession.class),
            mock(com.example.application.session.ReceptionTokens.class), parameters);

        assertThat(common.bankTransferMessage("E-00014"))
            .isEqualTo("この出発日は、銀行の営業日がまだ決まっていないため、振込を選べません。カードをお選びください。");
    }

    @Test
    @Tag("S-26-006/D-15001/20")
    @DisplayName("受付期限切れにはE-00015を表示する")
    void bookingCutoffShowsE00015() {
        var parameters = new ReservationParameters(10, 14, 7, 15, 14, 12, 3, 9);
        var common = new ReservationScreenCommon(mock(com.example.infrastructure.web.VisitorSession.class),
            mock(com.example.application.session.ReceptionTokens.class), parameters);

        assertThat(common.confirmationRejectionMessage(
            ReservationConfirmationResult.Reason.BOOKING_CLOSED))
            .isEqualTo("お申し込みの受付期限を過ぎたため、このご予約は承れませんでした。お取りしていた席はお戻ししました。別の出発日をお選びください。");
    }

    @Test
    @Tag("S-26-006/D-15001/22")
    @DisplayName("決済中の中止要求にはE-00013を表示する")
    void paymentInProgressCancellationShowsE00013() {
        var parameters = new ReservationParameters(10, 14, 7, 15, 14, 12, 3, 9);
        var common = new ReservationScreenCommon(mock(com.example.infrastructure.web.VisitorSession.class),
            mock(com.example.application.session.ReceptionTokens.class), parameters);

        assertThat(common.confirmationRejectionMessage(
            ReservationConfirmationResult.Reason.PAYMENT_IN_PROGRESS))
            .isEqualTo("カードのお支払いの結果を確かめています。結果が出るまで、この予約の取り消しや別の出発日での予約はできません。しばらくしてからマイページでご確認ください。");
    }

    @Test
    @Tag("S-26-006/D-15001/11")
    @DisplayName("振込期限の設定をE-00011の表示に反映する")
    void bankTransferDeadlineMessageUsesConfiguredDays() {
        var parameters = new ReservationParameters(10, 14, 7, 15, 14, 12, 3, 9);
        var common = new ReservationScreenCommon(mock(com.example.infrastructure.web.VisitorSession.class),
            mock(com.example.application.session.ReceptionTokens.class), parameters);

        assertThat(common.bankTransferMessage("E-00011"))
            .isEqualTo("振込は出発日の14日前までしか選べません。カードをお選びください。");
    }
}
