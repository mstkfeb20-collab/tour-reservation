package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.TourType;
import com.example.domain.reservation.CancellationRates;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22008")
class CancellationRatesTest {

    @Test
    @Tag("S-26-008/D-15003/1")
    @DisplayName("宿泊あり・日帰りの取消料率の境界値を一元管理する")
    void returnsRatesForBothTourTypes() {
        assertThat(rate(TourType.OVERNIGHT, 21)).isEqualTo("0");
        assertThat(rate(TourType.OVERNIGHT, 20)).isEqualTo("0.20");
        assertThat(rate(TourType.OVERNIGHT, 8)).isEqualTo("0.20");
        assertThat(rate(TourType.OVERNIGHT, 7)).isEqualTo("0.30");
        assertThat(rate(TourType.DAY_TRIP, 11)).isEqualTo("0");
        assertThat(rate(TourType.DAY_TRIP, 10)).isEqualTo("0.20");
        assertThat(rate(TourType.DAY_TRIP, 8)).isEqualTo("0.20");
        assertThat(rate(TourType.DAY_TRIP, 7)).isEqualTo("0.30");
        assertThat(rate(TourType.OVERNIGHT, 2)).isEqualTo("0.30");
        assertThat(rate(TourType.OVERNIGHT, 1)).isEqualTo("0.40");
        assertThat(rate(TourType.OVERNIGHT, 0)).isEqualTo("0.50");
        assertThat(rate(TourType.OVERNIGHT, -1)).isEqualTo("1");
    }

    private static BigDecimal rate(TourType type, long daysBeforeDeparture) {
        return CancellationRates.forDaysBeforeDeparture(type, daysBeforeDeparture);
    }
}
