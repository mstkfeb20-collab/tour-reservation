package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.reservation.ReservationParticipantInput;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21007")
@DisplayName("予約参加者の入力")
class ReservationParticipantInputTest {

    @Test
    @Tag("S-26-006/D-15003/6")
    @DisplayName("氏名とカナは前後空白を除いて1〜50文字で受け付ける")
    void acceptsTrimmedNamesAtLengthBoundaries() {
        assertThat(input(" a ", "b", "カ", "ナ")).isPresent();
        assertThat(input("a".repeat(50), "b", "カ", "ナ")).isPresent();
        assertThat(input("a".repeat(51), "b", "カ", "ナ")).isEmpty();
        assertThat(input("𠮷".repeat(50), "b", "カ", "ナ")).isPresent();
        assertThat(input("𠮷".repeat(51), "b", "カ", "ナ")).isEmpty();
    }

    @Test
    @Tag("S-26-006/D-15003/6")
    @DisplayName("参加者の必須項目・性別・生年月日の形式を検証する")
    void rejectsMissingFieldsAndInvalidChoices() {
        assertThat(ReservationParticipantInput.parse(null, "名", "セイ", "メイ", "FEMALE", "2000-01-01"))
            .isEmpty();
        assertThat(ReservationParticipantInput.parse("姓", "", "セイ", "メイ", "FEMALE", "2000-01-01"))
            .isEmpty();
        assertThat(ReservationParticipantInput.parse("姓", "名", "セイ", "メイ", null, "2000-01-01"))
            .isEmpty();
        assertThat(ReservationParticipantInput.parse("姓", "名", "セイ", "メイ", "UNKNOWN", "2000-01-01"))
            .isEmpty();
        assertThat(ReservationParticipantInput.parse("姓", "名", "セイ", "メイ", "MALE", null)).isEmpty();
        for (String birthDate : List.of("", "2000/01/01", "2021-02-29", "x".repeat(300))) {
            assertThat(ReservationParticipantInput.parse(
                "姓", "名", "セイ", "メイ", "MALE", birthDate)).isEmpty();
        }
    }

    private static java.util.Optional<ReservationParticipantInput> input(
        String lastName, String firstName, String lastNameKana, String firstNameKana) {
        return ReservationParticipantInput.parse(
            lastName, firstName, lastNameKana, firstNameKana, "NOT_DISCLOSED", "2000-01-01");
    }
}
