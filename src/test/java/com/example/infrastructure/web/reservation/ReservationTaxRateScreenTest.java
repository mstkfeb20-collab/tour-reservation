package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.PaymentMethod;
import com.example.domain.reservation.TaxRates;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-22006")
@DisplayName("確認画面の出発日による税率")
class ReservationTaxRateScreenTest extends ReservationConfirmationTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class RatesConfiguration {
        @Bean
        @Primary
        TaxRates testRates() {
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Tokyo"));
            return new TaxRates(List.of(
                new TaxRates.Rate(today.minusYears(1), new BigDecimal("0.08")),
                new TaxRates.Rate(today.plusDays(60), new BigDecimal("0.10"))), today);
        }
    }

    @Test
    @Tag("S-26-006/D-15001/28")
    @Tag("S-26-006/D-15003/8")
    @DisplayName("予約日が改定前でも出発日が適用開始日以後なら新しい税率で提示する")
    void selectsTaxRateByDepartureDateOnConfirmation() throws Exception {
        LocalDate change = today().plusDays(60);
        var before = confirmationForDeparture(PaymentMethod.BANK_TRANSFER, true, change.minusDays(1));
        var on = confirmationForDeparture(PaymentMethod.BANK_TRANSFER, true, change);
        var after = confirmationForDeparture(PaymentMethod.BANK_TRANSFER, true, change.plusDays(1));
        assertThat(before.confirmationBody()).contains("32400円（税込）", "税率 8%");
        assertThat(on.confirmationBody()).contains("33000円（税込）", "税率 10%");
        assertThat(after.confirmationBody()).contains("33000円（税込）", "税率 10%");
    }
}
