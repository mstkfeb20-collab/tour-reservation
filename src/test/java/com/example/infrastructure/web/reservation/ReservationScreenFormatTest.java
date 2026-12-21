package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.TourType;
import com.example.domain.reservation.CancellationRates;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ReservationScreenFormatTest {

    @Test
    @Tag("S-26-008/D-15003/1")
    @DisplayName("取消料率の設定をSC-08の取消料表に反映する")
    void cancellationTermsUseConfiguredRates() {
        CancellationRates rates = new CancellationRates(21, 11, 8, 2, 1, 0, "前日",
            BigDecimal.ZERO, new BigDecimal("0.25"), new BigDecimal("0.35"),
            new BigDecimal("0.45"), new BigDecimal("0.55"), BigDecimal.ONE);

        assertThat(ReservationScreenFormat.cancellationTerms(TourType.OVERNIGHT, rates))
            .contains("出発日の20〜8日前：旅行代金の25%", "出発日の7〜2日前：旅行代金の35%",
                "出発日の前日：旅行代金の45%", "出発日当日の規定の出発時刻より前：旅行代金の55%");
    }
}
