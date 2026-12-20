package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    @DisplayName("取消料の期間と率の設定は整合している必要がある")
    void rejectsInconsistentSettings() {
        BigDecimal zero = BigDecimal.ZERO;
        BigDecimal twenty = new BigDecimal("0.20");
        BigDecimal thirty = new BigDecimal("0.30");
        BigDecimal forty = new BigDecimal("0.40");
        BigDecimal fifty = new BigDecimal("0.50");
        BigDecimal full = BigDecimal.ONE;
        assertThatThrownBy(() -> new CancellationRates(7, 11, 8, 2, 1, 0,
            "前日", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 7, 8, 2, 1, 0,
            "前日", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 11, 2, 2, 1, 0,
            "前日", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 11, 8, 1, 1, 0,
            "前日", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 11, 8, 2, 0, 0,
            "前日", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 11, 8, 2, 1, -1,
            "前日", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 11, 8, 2, 1, 0,
            " ", zero, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CancellationRates(21, 11, 8, 2, 1, 0,
            "前日", null, twenty, thirty, forty, fifty, full)).isInstanceOf(IllegalArgumentException.class);
    }

    private static BigDecimal rate(TourType type, long daysBeforeDeparture) {
        return rates().forDaysBeforeDeparture(type, daysBeforeDeparture);
    }

    static CancellationRates rates() {
        return new CancellationRates(21, 11, 8, 2, 1, 0, "前日",
            BigDecimal.ZERO, new BigDecimal("0.20"), new BigDecimal("0.30"),
            new BigDecimal("0.40"), new BigDecimal("0.50"), BigDecimal.ONE);
    }
}
