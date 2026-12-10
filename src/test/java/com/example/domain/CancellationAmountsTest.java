package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.money.CancellationAmounts;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22008")
class CancellationAmountsTest {

    @Test
    @Tag("S-26-008/D-15003/2")
    @DisplayName("取消料の端数を切り捨て、返金額はゼロ未満にしない")
    void roundsAndClampsRefund() {
        assertThat(CancellationAmounts.fee(0, new BigDecimal("0.2"))).isZero();
        assertThat(CancellationAmounts.fee(4, new BigDecimal("0.2"))).isZero();
        assertThat(CancellationAmounts.fee(5, new BigDecimal("0.2"))).isEqualTo(1);
        assertThat(CancellationAmounts.fee(101, new BigDecimal("0.2"))).isEqualTo(20);
        assertThat(CancellationAmounts.refund(10, 20)).isZero();
        assertThat(CancellationAmounts.refund(20, 20)).isZero();
        assertThat(CancellationAmounts.refund(21, 20)).isEqualTo(1);
        assertThat(CancellationAmounts.fee(Long.MAX_VALUE, BigDecimal.ONE)).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    @DisplayName("負の金額と範囲外の料率を拒む")
    void rejectsInvalidAmountsAndRates() {
        assertThatThrownBy(() -> CancellationAmounts.fee(-1, BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CancellationAmounts.fee(1, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CancellationAmounts.fee(1, new BigDecimal("-0.01")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CancellationAmounts.fee(1, new BigDecimal("1.01")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CancellationAmounts.refund(-1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CancellationAmounts.refund(0, -1)).isInstanceOf(IllegalArgumentException.class);
    }
}
