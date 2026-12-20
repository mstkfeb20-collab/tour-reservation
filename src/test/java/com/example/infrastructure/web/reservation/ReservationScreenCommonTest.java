package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.example.domain.reservation.ReservationParameters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ReservationScreenCommonTest {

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
