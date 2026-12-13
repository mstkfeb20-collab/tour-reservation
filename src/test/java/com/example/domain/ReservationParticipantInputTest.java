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
    @Tag("S-21-007/D-02005/3")
    @Tag("S-26-006/D-15003/6")
    @DisplayName("氏名とカナはNFKC正規化と前後空白除去後に1〜50文字で受け付ける")
    void acceptsTrimmedNamesAtLengthBoundaries() {
        assertThat(input(" a ", "b", "カ", "ナ")).isPresent();
        assertThat(input("a", "名", "セ", "イ")).isPresent();
        assertThat(input("a".repeat(50), "b".repeat(50), "カ".repeat(50), "ナ".repeat(50))).isPresent();
        assertThat(input("", "名", "セイ", "メイ")).isEmpty();
        assertThat(input("姓", "", "セイ", "メイ")).isEmpty();
        assertThat(input("姓", "名", "", "メイ")).isEmpty();
        assertThat(input("姓", "名", "セイ", "")).isEmpty();
        assertThat(input("a".repeat(51), "b", "カ", "ナ")).isEmpty();
        assertThat(input("姓", "b".repeat(51), "カ", "ナ")).isEmpty();
        assertThat(input("姓", "名", "カ".repeat(51), "ナ")).isEmpty();
        assertThat(input("姓", "名", "カ", "ナ".repeat(51))).isEmpty();
        assertThat(input("𠮷".repeat(50), "b", "カ", "ナ")).isPresent();
        assertThat(input("𠮷".repeat(51), "b", "カ", "ナ")).isEmpty();
        assertThat(input("ﬃ".repeat(17), "名", "セイ", "メイ")).isEmpty();
        assertThat(input("ﬃ".repeat(16), "名", "セイ", "メイ")).isPresent();
        assertThat(input("ﬃ", "名", "セイ", "メイ").orElseThrow().lastName()).isEqualTo("ffi");
    }

    @Test
    @Tag("S-21-007/D-03007/1")
    @Tag("S-26-006/D-15003/6")
    @DisplayName("参加者の必須項目・性別・生年月日・制御文字を検証する")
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
        assertThat(input("姓\n", "名", "セイ", "メイ")).isEmpty();
    }

    private static java.util.Optional<ReservationParticipantInput> input(
        String lastName, String firstName, String lastNameKana, String firstNameKana) {
        return ReservationParticipantInput.parse(
            lastName, firstName, lastNameKana, firstNameKana, "NOT_DISCLOSED", "2000-01-01");
    }
}
