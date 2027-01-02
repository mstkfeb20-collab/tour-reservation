package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.TaxAmounts;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
@DisplayName("税込の旅行代金")
class TaxAmountsTest {

    @Test
    @Tag("S-26-006/D-15003/8")
    @DisplayName("税込単価の端数がない場合と1円未満の場合を計算する")
    void roundsTaxInclusiveUnitAtFractionBoundary() {
        var rate = new BigDecimal("0.10");
        assertThat(TaxAmounts.inclusiveUnit(1000, rate)).isEqualTo(1100);
        assertThat(TaxAmounts.inclusiveUnit(1005, rate)).isEqualTo(1105);
    }

    @Test
    @Tag("S-22-006/D-04001/2")
    @DisplayName("区分ごとの税込単価を1人ずつ切り捨てて合計する")
    void roundsEachUnitBeforeMultiplication() {
        var amount = TaxAmounts.booking(1_000, 1_005, new ReservationParty(1, 2, 0), new BigDecimal("0.10"));

        assertThat(amount.inclusive()).isEqualTo(3_310);
        assertThat(amount.exclusive()).isEqualTo(3_010);
        assertThat(amount.tax()).isEqualTo(300);
        assertThat(TaxAmounts.inclusiveUnit(0, new BigDecimal("0.10"))).isZero();
    }

    @Test
    @Tag("S-22-006/D-04001/2")
    @DisplayName("不正な金額と整数円の上限超過を拒否する")
    void rejectsInvalidAmounts() {
        var party = new ReservationParty(1, 0, 0);
        assertThatThrownBy(() -> TaxAmounts.booking(-1, 0, party, BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(0, -1, party, BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(0, 0, null, BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParty(-1, 0, 0))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParty(1, -1, 0))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParty(1, 0, -1))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(1, 0, party, new BigDecimal("-0.1")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(Integer.MAX_VALUE, 0, party, BigDecimal.ONE))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.inclusiveUnit(-1, BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.inclusiveUnit(Integer.MAX_VALUE, BigDecimal.ONE))
            .isInstanceOf(IllegalArgumentException.class).hasCauseInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(Integer.MAX_VALUE, 0,
            new ReservationParty(2, 0, 0), BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class).hasCauseInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(Integer.MAX_VALUE, 1,
            new ReservationParty(1, 1, 0), BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class).hasCauseInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> TaxAmounts.inclusiveUnit(1, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.inclusiveUnit(1, new BigDecimal("-0.1")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-22-006/D-04001/2")
    @DisplayName("負の金額と税込額に一致しない内訳を拒否する")
    void rejectsInvalidBreakdowns() {
        assertThatThrownBy(() -> new TaxAmounts(-1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxAmounts(0, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxAmounts(0, 0, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxAmounts(100, 90, 9)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxAmounts(0, Integer.MAX_VALUE, Integer.MAX_VALUE))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
