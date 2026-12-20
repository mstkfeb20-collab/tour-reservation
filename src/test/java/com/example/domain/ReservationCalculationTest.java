package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.code.ParticipantType;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
@DisplayName("予約時の旅行代金と参加者区分")
class ReservationCalculationTest {

    @Test
    @Tag("S-26-006/D-15001/2")
    @DisplayName("旅行代金は大人と子供の料金だけを整数円で合計する")
    void calculatesAdultAndChildPriceWithoutInfantFare() {
        assertThat(ReservationPrice.calculate(30_000, 20_000, new ReservationParty(2, 1, 2)).yen())
            .isEqualTo(80_000);
    }

    @Test
    @Tag("S-26-006/D-15001/2")
    @Tag("S-26-006/D-15003/2")
    @DisplayName("出発日時点の0・2・3・11・12歳を参加者区分に分ける")
    void classifiesByAgeOnDepartureDate() {
        LocalDate departure = LocalDate.of(2027, 4, 1);
        assertThat(ParticipantType.atDeparture(LocalDate.of(2027, 4, 1), departure, 12, 3))
            .isEqualTo(ParticipantType.INFANT);
        assertThat(ParticipantType.atDeparture(LocalDate.of(2024, 4, 2), departure, 12, 3))
            .isEqualTo(ParticipantType.INFANT);
        assertThat(ParticipantType.atDeparture(LocalDate.of(2024, 4, 1), departure, 12, 3))
            .isEqualTo(ParticipantType.CHILD);
        assertThat(ParticipantType.atDeparture(LocalDate.of(2015, 4, 2), departure, 12, 3))
            .isEqualTo(ParticipantType.CHILD);
        assertThat(ParticipantType.atDeparture(LocalDate.of(2015, 4, 1), departure, 12, 3))
            .isEqualTo(ParticipantType.ADULT);
        assertThat(ParticipantType.atDeparture(LocalDate.of(2015, 4, 1), departure, 13, 4))
            .isEqualTo(ParticipantType.CHILD);
    }

    @Test
    @Tag("S-26-006/D-15003/2")
    @DisplayName("出発日より後の生年月日を拒否する")
    void rejectsBirthDateAfterDeparture() {
        assertThatThrownBy(() -> ParticipantType.atDeparture(
            LocalDate.of(2027, 4, 2), LocalDate.of(2027, 4, 1), 12, 3))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParticipantType.atDeparture(null, LocalDate.of(2027, 4, 1), 12, 3))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParticipantType.atDeparture(LocalDate.of(2027, 4, 1), null, 12, 3))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParticipantType.atDeparture(LocalDate.of(2020, 1, 1),
            LocalDate.of(2027, 4, 1), 3, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParticipantType.atDeparture(LocalDate.of(2020, 1, 1),
            LocalDate.of(2027, 4, 1), 12, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-26-006/D-15001/2")
    @DisplayName("整数円の上限を超える料金計算を拒否する")
    void rejectsTotalPriceOverflow() {
        assertThatThrownBy(() -> ReservationPrice.calculate(
            Integer.MAX_VALUE, Integer.MAX_VALUE, new ReservationParty(2, 0, 0)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-26-006/D-15001/2")
    @DisplayName("負の料金と金額を拒否する")
    void rejectsNegativePrices() {
        var party = new ReservationParty(1, 0, 0);
        assertThatThrownBy(() -> ReservationPrice.calculate(-1, 0, party))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReservationPrice.calculate(0, -1, party))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReservationPrice.calculate(0, 0, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationPrice(-1))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
