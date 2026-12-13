package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.reservation.ReservationContact;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21007")
@DisplayName("予約代表者の連絡先")
class ReservationContactTest {

    @Test
    @Tag("S-26-006/D-15003/6")
    @DisplayName("電話番号は正規化後10〜11桁で受け付ける")
    void normalizesPhoneNumberAndChecksDigitLength() {
        assertThat(ReservationContact.parse(" ０３－１２３４－５６７８ ", "a@example.com"))
            .contains(new ReservationContact("0312345678", "a@example.com"));
        assertThat(ReservationContact.parse("09012345678", "a@example.com")).isPresent();
        assertThat(ReservationContact.parse("123456789", "a@example.com")).isEmpty();
        assertThat(ReservationContact.parse("123456789012", "a@example.com")).isEmpty();
    }

    @Test
    @Tag("S-26-006/D-15003/6")
    @DisplayName("メールアドレスは254文字まで受け付ける")
    void checksEmailLengthAfterTrimming() {
        String max = "a".repeat(242) + "@example.com";
        assertThat(max.codePointCount(0, max.length())).isEqualTo(254);
        assertThat(ReservationContact.parse("09012345678", " " + max + " ")).isPresent();
        assertThat(ReservationContact.parse("09012345678", "a".repeat(243) + "@example.com")).isEmpty();
    }

    @Test
    @Tag("S-26-006/D-15003/6")
    @DisplayName("メールの形式と電話番号の欠落を拒否する")
    void rejectsMalformedEmailAndMissingPhone() {
        assertThat(ReservationContact.parse(null, "a@example.com")).isEmpty();
        assertThat(ReservationContact.parse("09012345678", null)).isEmpty();
        for (String email : List.of("missing-at.example", "a@@example.com", "a b@example.com",
            "a@localhost", "a@.example.com", "a@example..com", "a@example.", "a@-example.com",
            "a@example-.com", "a@example!.com", "あ@example.com")) {
            assertThat(ReservationContact.parse("09012345678", email)).as(email).isEmpty();
        }
    }

    @Test
    @Tag("S-26-006/D-15003/6")
    @DisplayName("メールのASCII文字を検証し、ドメインを正規化する")
    void normalizesEmailDomainAndAcceptsAddressCharacters() {
        assertThat(ReservationContact.parse("09012345678", "User_1+tag%ok@EXAMPLE-2.COM"))
            .contains(new ReservationContact("09012345678", "User_1+tag%ok@example-2.com"));
    }
}
