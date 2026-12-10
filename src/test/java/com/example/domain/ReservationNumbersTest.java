package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.reservation.ReservationNumbers;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
class ReservationNumbersTest {

    @Test
    @Tag("S-26-006/D-15001/13")
    @DisplayName("予約番号は見間違いやすい文字を除いた英数字12桁")
    void generatesRestrictedRandomNumbers() {
        Set<String> numbers = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String number = ReservationNumbers.generate();
            assertThat(number).matches("[A-HJ-KM-NP-Z2-9]{12}");
            numbers.add(number);
        }
        assertThat(numbers).hasSize(100);
    }
}
