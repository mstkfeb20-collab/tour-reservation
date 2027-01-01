package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.reservation.TaxAmounts;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22007")
@DisplayName("予約後の税額内訳")
class TaxBreakdownTest {

    @Test
    @Tag("S-17-001/D-04002/4")
    @Tag("S-17-001/D-04002/5")
    @DisplayName("税率が変われば税込額を変えずに内訳を出し直す")
    void preservesTotalAfterRateChange() {
        var saved = new TaxAmounts(108_000, 100_000, 8_000);
        assertThat(saved.atRate(new BigDecimal("0.08"), new BigDecimal("0.10")))
            .isEqualTo(new TaxAmounts(108_000, 98_182, 9_818));
        assertThat(saved.atRate(new BigDecimal("0.080"), new BigDecimal("0.08"))).isEqualTo(saved);
    }

    @Test
    @Tag("S-26-007/D-15001/6")
    @DisplayName("内税は整数で計算する")
    void calculatesIncludedTaxWithIntegers() {
        for (int[] example : new int[][] {{165, 15}, {187, 17}, {275, 25}, {330, 30}}) {
            var saved = new TaxAmounts(example[0], example[0], 0);
            assertThat(saved.atRate(BigDecimal.ZERO, new BigDecimal("0.10")).tax()).isEqualTo(example[1]);
        }
    }

    @Test
    @Tag("S-17-001/D-04002/4")
    @DisplayName("整数の率と小数の率で出し直し、税額が1円未満なら切り捨てる")
    void handlesIntegerRatesAndZeroTax() {
        var saved = new TaxAmounts(165, 165, 0);
        assertThat(saved.atRate(BigDecimal.ZERO, BigDecimal.ONE)).isEqualTo(new TaxAmounts(165, 83, 82));
        assertThat(saved.atRate(BigDecimal.ONE, BigDecimal.ZERO)).isEqualTo(saved);
        assertThat(new TaxAmounts(1, 1, 0).atRate(BigDecimal.ZERO, new BigDecimal("0.10")))
            .isEqualTo(new TaxAmounts(1, 1, 0));
        assertThat(saved.atRate(BigDecimal.ZERO, new BigDecimal("1E+1")))
            .isEqualTo(new TaxAmounts(165, 15, 150));
    }

    @Test
    @Tag("S-17-001/D-04002/4")
    @DisplayName("保存時または現在の税率が未指定・負の場合は拒否する")
    void rejectsInvalidRates() {
        var saved = new TaxAmounts(100, 100, 0);
        assertThatThrownBy(() -> saved.atRate(null, BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> saved.atRate(new BigDecimal("-0.1"), BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> saved.atRate(BigDecimal.ZERO, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> saved.atRate(BigDecimal.ZERO, new BigDecimal("-0.1")))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
