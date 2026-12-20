package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.reservation.ReservationParty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21007")
@DisplayName("予約人数")
class ReservationPartyTest {

    @Test
    @Tag("S-26-006/D-15003/1")
    @DisplayName("設定上限までの人数と、幼児は大人までの人数を受け付ける")
    void acceptsPartyCountBoundaries() {
        assertThat(new ReservationParty(1, 0, 0).seats()).isEqualTo(1);
        assertThat(new ReservationParty(9, 0, 9).totalParticipants()).isEqualTo(18);
        assertThat(new ReservationParty(1, 8, 1).isWithin(9)).isTrue();
        assertThat(new ReservationParty(2, 2, 1).isWithin(3)).isFalse();
        assertThat(new ReservationParty(1, 0, 0).count(com.example.domain.code.ParticipantType.INFANT)).isZero();
        assertThat(new ReservationParty(1, 0, 0).isWithin(0)).isFalse();
    }

    @Test
    @Tag("S-26-006/D-15003/1")
    @DisplayName("大人なし、席数超過、幼児数超過を拒否する")
    void rejectsInvalidPartyCounts() {
        assertThatThrownBy(() -> new ReservationParty(0, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new ReservationParty(10, 0, 0).isWithin(9)).isFalse();
        assertThatThrownBy(() -> new ReservationParty(1, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new ReservationParty(1, 9, 0).isWithin(9)).isFalse();
        assertThatThrownBy(() -> new ReservationParty(1, 0, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParty(1, 0, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ReservationParty.parse("-1", "0", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse("1.0", "0", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse("1e0", "0", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse("10", "0", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse("1", "10", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse("1", "0", "10", 9)).isEmpty();
        assertThat(ReservationParty.parse("999999999999999999999", "0", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse(null, "0", "0", 9)).isEmpty();
        assertThat(ReservationParty.parse("2", "2", "0", 3)).isEmpty();
    }

    @Test
    @Tag("S-26-006/D-15003/1")
    @DisplayName("全角数字を半角に正規化して人数を読む")
    void normalizesWideDigits() {
        assertThat(ReservationParty.parse("１", "２", "１", 9)).contains(new ReservationParty(1, 2, 1));
    }
}
