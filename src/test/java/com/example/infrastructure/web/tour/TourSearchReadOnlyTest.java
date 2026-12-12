package com.example.infrastructure.web.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-22005")
@DisplayName("ツアー検索処理（S-22-005）")
class TourSearchReadOnlyTest extends TourScreenTestSupport {

    @Test
    @Tag("S-26-005/D-15001/2")
    @Tag("S-26-005/D-15008/2")
    @DisplayName("訪問者は検索と詳細を参照でき検索は10日前を含み9日前と催行中止を除外する")
    void allowsAnonymousSearchAndDetailsWithoutChangingDepartureState() throws Exception {
        String destination = destination();
        LocalDate today = today();
        long tourId = tour(destination, "public-tour", "OVERNIGHT");
        long openDeparture = departure(tourId, today.plusDays(10), 20_000, 15_000, 5, "RECRUITING");
        long closedDeparture = departure(tourId, today.plusDays(9), 20_000, 15_000, 5, "RECRUITING");
        long cancelledDeparture = departure(tourId, today.plusDays(11), 20_000, 15_000, 5,
            "DEPARTURE_CANCELLED");

        Integer remainingBefore = remainingSeats(openDeparture);
        String statusBefore = departureStatus(openDeparture);
        String search = mvc.perform(get("/tours").param("destinations", destination))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String detail = mvc.perform(get("/tours/{id}", tourId))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(search).contains("public-tour").contains(TourSearchResultView.format(today.plusDays(10)))
            .doesNotContain(TourSearchResultView.format(today.plusDays(9)));
        assertThat(detail).contains("public-tour").contains("受付中").contains("受付終了");
        assertThat(remainingSeats(openDeparture)).isEqualTo(remainingBefore);
        assertThat(departureStatus(openDeparture)).isEqualTo(statusBefore);
        assertThat(remainingSeats(closedDeparture)).isEqualTo(5);
        assertThat(remainingSeats(cancelledDeparture)).isEqualTo(5);
    }

    private Integer remainingSeats(long departureId) {
        return jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId);
    }

    private String departureStatus(long departureId) {
        return jdbc.queryForObject("SELECT status FROM departure WHERE departure_id = ?", String.class, departureId);
    }
}
