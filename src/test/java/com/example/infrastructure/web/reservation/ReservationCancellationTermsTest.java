package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.TourType;
import com.example.domain.reservation.CancellationRates;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21008")
class ReservationCancellationTermsTest {

    @Test
    @Tag("S-26-006/D-15001/26")
    @DisplayName("取消料の規定は当日の出発時刻前後と無連絡の不参加に設定した率を表示する")
    void displaysConfiguredRatesAfterEarlierCancellationTerms() {
        CancellationRates rates = new CancellationRates(21, 11, 8, 2, 1, 0, "前日",
            BigDecimal.ZERO, new BigDecimal("0.25"), new BigDecimal("0.35"),
            new BigDecimal("0.45"), new BigDecimal("0.55"), new BigDecimal("0.95"));

        for (TourType tourType : new TourType[] {TourType.OVERNIGHT, TourType.DAY_TRIP}) {
            assertThat(ReservationScreenFormat.cancellationTerms(tourType, rates))
                .endsWith("出発日の前日：旅行代金の45%",
                    "出発日当日の規定の出発時刻より前：旅行代金の55%",
                    "規定の出発時刻以降・無連絡の不参加：旅行代金の95%");
        }
    }
}
