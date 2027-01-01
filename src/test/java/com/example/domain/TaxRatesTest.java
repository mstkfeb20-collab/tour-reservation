package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.reservation.TaxRates;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
@DisplayName("出発日に適用する税率")
class TaxRatesTest {
    private static final LocalDate CHANGE = LocalDate.of(2028, 4, 1);
    private static final TaxRates.Rate OLD = new TaxRates.Rate(LocalDate.of(2019, 10, 1), new BigDecimal("0.08"));
    private static final TaxRates.Rate NEW = new TaxRates.Rate(CHANGE, new BigDecimal("0.10"));

    @Test
    @Tag("S-17-001/D-04010/39")
    @DisplayName("適用開始日の前日・当日・翌日で出発日の税率を選ぶ")
    void selectsRateByDepartureDate() {
        var rates = new TaxRates(List.of(NEW, OLD), LocalDate.of(2027, 1, 1));
        assertThat(rates.forDeparture(CHANGE.minusDays(1))).isEqualByComparingTo("0.08");
        assertThat(rates.forDeparture(CHANGE)).isEqualByComparingTo("0.10");
        assertThat(rates.forDeparture(CHANGE.plusDays(1))).isEqualByComparingTo("0.10");
        assertThatThrownBy(() -> rates.forDeparture(OLD.startDate().minusDays(1)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-17-001/D-04010/40")
    @DisplayName("開始日が重なる表や受付日をカバーしない表を拒否する")
    void rejectsInvalidTable() {
        var today = LocalDate.of(2027, 1, 1);
        assertThatThrownBy(() -> new TaxRates(List.of(), today)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(List.of(OLD, OLD), today)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(List.of(NEW), today)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(null, today)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(List.of(OLD), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(java.util.Arrays.asList((TaxRates.Rate) null), today))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(List.of(new TaxRates.Rate(null, BigDecimal.ZERO)), today))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(List.of(new TaxRates.Rate(today, null)), today))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxRates(List.of(new TaxRates.Rate(today, new BigDecimal("-0.1"))), today))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
