package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.code.ClaimReason;
import com.example.domain.code.Codes;
import com.example.domain.code.MemberStatus;
import com.example.domain.code.RefundReason;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.UnexpectedCodeException;
import com.example.domain.member.EmailAddress;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FoundationDomainTest {

    @Test
    @DisplayName("コード値は列挙型に変換する。想定外・空は拒み、値そのものはメッセージに出さない（D-09008）")
    void codes() {
        assertThat(Codes.of(ReservationStatus.class, ReservationStatus.values()[0].name()))
            .isEqualTo(ReservationStatus.values()[0]);
        assertThatThrownBy(() -> Codes.of(ReservationStatus.class, "SECRET-123"))
            .isInstanceOf(UnexpectedCodeException.class).hasMessageNotContaining("SECRET-123");
        assertThatThrownBy(() -> Codes.of(ReservationStatus.class, null))
            .isInstanceOf(UnexpectedCodeException.class);
        assertThatThrownBy(() -> Codes.of(ReservationStatus.class, "confirmed"))
            .isInstanceOf(UnexpectedCodeException.class);
        assertThat(ReservationStatus.values()[0].label()).isNotBlank();
    }

    @Test
    @DisplayName("退会は会員状態の値としては保存しない")
    void withdrawnNotPersisted() {
        assertThat(MemberStatus.WITHDRAWN.persisted()).isFalse();
        assertThat(MemberStatus.ACTIVE.persisted()).isTrue();
        assertThatThrownBy(() -> Codes.of(MemberStatus.class, "WITHDRAWN"))
            .isInstanceOf(UnexpectedCodeException.class);
    }

    @Test
    @DisplayName("請求の理由は4値、返金の理由は8値")
    void valueCounts() {
        assertThat(ClaimReason.values()).hasSize(4);
        assertThat(RefundReason.values()).hasSize(8);
    }

    @Test
    @DisplayName("メールアドレスは前後の空白を除き、ドメイン部だけ小文字にそろえる（D-05013/1）")
    void email() {
        assertThat(EmailAddress.normalize("  User.Name@Example.COM ").value()).isEqualTo("User.Name@example.com");
        assertThat(EmailAddress.normalize("a@b@C.D").value()).isEqualTo("a@b@c.d");
        assertThat(EmailAddress.normalize(" NoAt ").value()).isEqualTo("NoAt");
        assertThat(EmailAddress.normalize("x@I.COM")).isEqualTo(EmailAddress.normalize("x@i.com"));
        assertThatThrownBy(() -> EmailAddress.normalize(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EmailAddress(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("業務日付は日本時間の日付（UTC 15:00 で翌日になる）")
    void businessDate() {
        Clock before = Clock.fixed(Instant.parse("2025-03-31T14:59:59Z"), ZoneOffset.UTC);
        Clock after = Clock.fixed(Instant.parse("2025-03-31T15:00:00Z"), ZoneOffset.UTC);
        assertThat(BusinessTime.today(before)).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(BusinessTime.today(after)).isEqualTo(LocalDate.of(2025, 4, 1));
        assertThat(BusinessTime.systemClock().getZone()).isEqualTo(BusinessTime.JST);
    }
}
