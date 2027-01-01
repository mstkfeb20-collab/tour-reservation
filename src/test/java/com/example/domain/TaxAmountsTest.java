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
    @DisplayName("区分ごとの税込単価を1人ずつ切り捨てて合計する")
    void roundsEachUnitBeforeMultiplication() {
        var amount = TaxAmounts.booking(1_000, 1_005, new ReservationParty(1, 2, 0), new BigDecimal("0.10"));

        assertThat(amount.inclusive()).isEqualTo(3_310);
        assertThat(amount.exclusive()).isEqualTo(3_010);
        assertThat(amount.tax()).isEqualTo(300);
        assertThat(TaxAmounts.inclusiveUnit(0, new BigDecimal("0.10"))).isZero();
    }

    @Test
    @DisplayName("不正な金額と整数円の上限超過を拒否する")
    void rejectsInvalidAmounts() {
        var party = new ReservationParty(1, 0, 0);
        assertThatThrownBy(() -> TaxAmounts.booking(-1, 0, party, BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(1, 0, party, new BigDecimal("-0.1")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxAmounts.booking(Integer.MAX_VALUE, 0, party, BigDecimal.ONE))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
