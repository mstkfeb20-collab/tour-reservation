package com.example.infrastructure.web.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
@Tag("REQ-21005")
class TourSearchTaxScreenTest extends TourScreenTestSupport {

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
    @Tag("S-26-005/D-15001/4")
    @Tag("S-26-005/D-15001/5")
    @DisplayName("改定日前後の税込最安値で並べ上限と同額を含め1円超を除く")
    void comparesInclusivePricesAcrossRateChange() throws Exception {
        String destination = destination();
        LocalDate change = today().plusDays(60);
        long first = tour(destination, "mixed-rates", "OVERNIGHT");
        long second = tour(destination, "old-rate", "OVERNIGHT");
        departure(first, change.minusDays(1), 1001, 0, 5, "RECRUITING");
        departure(first, change, 980, 0, 5, "RECRUITING");
        departure(second, change.minusDays(1), 1000, 0, 5, "RECRUITING");
        departure(second, change.plusDays(1), 990, 0, 5, "RECRUITING");

        String sorted = mvc.perform(get("/tours").param("destinations", destination).param("sortOrder", "PRICE"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(sorted.indexOf("mixed-rates")).isBetween(0, sorted.indexOf("old-rate") - 1);
        assertThat(sorted).contains("大人料金 1078円（税込）", "大人料金 1080円（税込）");
        assertThat(sorted).doesNotContain("税抜");

        String exact = mvc.perform(get("/tours").param("destinations", destination)
                .param("maximumAdultPrice", "1080"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(exact).contains("mixed-rates", "old-rate", "2件中");
        assertThat(exact).contains("条件に合う出発日 1件");

        String below = mvc.perform(get("/tours").param("destinations", destination)
                .param("maximumAdultPrice", "1079"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(below).contains("mixed-rates", "1件中").doesNotContain("old-rate");
    }

    @Test
    @Tag("S-26-005/D-15001/5")
    @DisplayName("税込料金順はページ分割の前に税率の違いを反映する")
    void sortsInclusivePricesBeforePaging() throws Exception {
        String destination = destination();
        LocalDate change = today().plusDays(60);
        for (int i = 1; i <= 20; i++) {
            long id = tour(destination, "old-page-" + i, "OVERNIGHT");
            departure(id, change.minusDays(1), 1000, 0, 5, "RECRUITING");
        }
        long last = tour(destination, "new-page", "OVERNIGHT");
        departure(last, change, 985, 0, 5, "RECRUITING");

        String page = mvc.perform(get("/tours").param("destinations", destination)
                .param("sortOrder", "PRICE").param("page", "1"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(page).contains("new-page", "21件中 21〜21件").doesNotContain("old-page-");
    }
}
