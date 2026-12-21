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
@Tag("REQ-21005")
@DisplayName("ツアー検索画面（SC-01）")
class TourSearchScreenTest extends TourScreenTestSupport {

    @Test
    @DisplayName("ツアー検索画面はキャッシュしない")
    void searchScreenIsNotCached() throws Exception {
        var response = mvc.perform(get("/tours")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    @Tag("S-26-005/D-15001/1")
    @Tag("S-26-005/D-15001/2")
    @Tag("S-26-005/D-15003/1")
    @Tag("S-26-005/D-15003/2")
    @DisplayName("複数目的地・日付・人数・区分・価格上限を満たす出発日のあるツアーだけを表示する")
    void filtersToursByAllConditionsAndBookingAvailability() throws Exception {
        String firstDestination = destination();
        String secondDestination = destination();
        String otherDestination = destination();
        LocalDate today = today();
        long matching = tour(secondDestination, "matching-tour", "OVERNIGHT");
        long otherDestinationTour = tour(otherDestination, "other-destination-tour", "OVERNIGHT");
        long wrongTypeTour = tour(firstDestination, "wrong-type-tour", "DAY_TRIP");
        long expensiveTour = tour(firstDestination, "expensive-tour", "OVERNIGHT");
        long fewSeatsTour = tour(firstDestination, "few-seats-tour", "OVERNIGHT");
        long cancelledTour = tour(firstDestination, "cancelled-tour", "OVERNIGHT");
        long closedTour = tour(firstDestination, "closed-tour", "OVERNIGHT");

        departure(matching, today.plusDays(10), 40_000, 30_000, 2, "RECRUITING");
        departure(matching, today.plusDays(11), 40_001, 30_000, 2, "RECRUITING");
        departure(otherDestinationTour, today.plusDays(10), 20_000, 20_000, 2, "RECRUITING");
        departure(wrongTypeTour, today.plusDays(10), 20_000, 20_000, 2, "RECRUITING");
        departure(expensiveTour, today.plusDays(10), 40_001, 20_000, 2, "RECRUITING");
        departure(fewSeatsTour, today.plusDays(10), 20_000, 20_000, 1, "RECRUITING");
        departure(cancelledTour, today.plusDays(10), 20_000, 20_000, 2, "DEPARTURE_CANCELLED");
        departure(closedTour, today.plusDays(9), 20_000, 20_000, 2, "RECRUITING");

        String departureFrom = today.plusDays(10).toString();
        String body = mvc.perform(get("/tours")
                .param("destinations", firstDestination, secondDestination)
                .param("departureFrom", departureFrom)
                .param("departureTo", today.plusDays(12).toString())
                .param("adultCount", "1").param("childCount", "1")
                .param("tourType", "OVERNIGHT").param("maximumAdultPrice", "40000"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("matching-tour").contains("1件")
            .contains("href=\"/tours/" + matching).contains("departureFrom=" + departureFrom)
            .contains("b.disabled=true;")
            .doesNotContain("other-destination-tour", "wrong-type-tour", "expensive-tour", "few-seats-tour",
                "cancelled-tour", "closed-tour");
    }

    @Test
    @Tag("S-26-005/D-15001/3")
    @DisplayName("最早出発日順と最安大人料金順を条件に合う出発日から計算し同値はツアー番号順にする")
    void sortsByEarliestMatchingDepartureAndLowestMatchingAdultPrice() throws Exception {
        String destination = destination();
        LocalDate today = today();
        long laterButCheapest = tour(destination, "later-but-cheapest", "OVERNIGHT");
        long earliest = tour(destination, "earliest", "OVERNIGHT");
        long tiedEarliest = tour(destination, "tied-earliest", "OVERNIGHT");
        departure(laterButCheapest, today.plusDays(11), 20_000, 15_000, 5, "RECRUITING");
        departure(laterButCheapest, today.plusDays(12), 2_000, 1_500, 5, "RECRUITING");
        departure(earliest, today.plusDays(10), 3_000, 2_000, 5, "RECRUITING");
        departure(tiedEarliest, today.plusDays(10), 3_000, 2_000, 5, "RECRUITING");

        String byDate = mvc.perform(get("/tours").param("destinations", destination))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertBefore(byDate, "earliest", "tied-earliest");
        assertBefore(byDate, "tied-earliest", "later-but-cheapest");

        String byPrice = mvc.perform(get("/tours").param("destinations", destination).param("sortOrder", "PRICE"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertBefore(byPrice, "later-but-cheapest", "earliest");
        assertBefore(byPrice, "earliest", "tied-earliest");
    }

    @Test
    @Tag("S-26-005/D-15003/2")
    @DisplayName("検索結果を20件ずつ表示し21件目を次ページに送る")
    void paginatesAtTwentyResultsAndFiltersThePriceCeilingInclusively() throws Exception {
        String destination = destination();
        LocalDate date = today().plusDays(10);
        for (int i = 1; i <= 21; i++) {
            long tourId = tour(destination, "page-tour-" + i, "OVERNIGHT");
            departure(tourId, date, 10_000, 8_000, 5, "RECRUITING");
        }
        long abovePriceCeiling = tour(destination, "above-price-ceiling", "OVERNIGHT");
        departure(abovePriceCeiling, date, 10_001, 8_000, 5, "RECRUITING");

        String firstPage = mvc.perform(get("/tours").param("destinations", destination)
                .param("maximumAdultPrice", "10000"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(firstPage).contains("page-tour-1").contains("page-tour-20")
            .doesNotContain("page-tour-21", "above-price-ceiling").contains("21件中 1〜20件");
        assertThat(firstPage).contains("次へ");

        String secondPage = mvc.perform(get("/tours").param("destinations", destination)
                .param("maximumAdultPrice", "10000").param("page", "1"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(secondPage).contains("page-tour-21").doesNotContain("page-tour-20")
            .doesNotContain("above-price-ceiling").contains("21件中 21〜21件");
    }

    @Test
    @Tag("S-26-005/D-15001/1")
    @DisplayName("一致する出発日がない検索はエラーでなく0件として表示する")
    void reportsNoMatchesAsNormalResult() throws Exception {
        String destination = destination();
        long tourId = tour(destination, "sold-out", "OVERNIGHT");
        departure(tourId, today().plusDays(10), 10_000, 8_000, 0, "RECRUITING");

        String body = mvc.perform(get("/tours").param("destinations", destination))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("条件に合うツアーはありません。")
            .doesNotContain("sold-out").doesNotContain("入力内容にエラー");
    }

    private static void assertBefore(String body, String first, String second) {
        assertThat(body.indexOf(first)).isGreaterThanOrEqualTo(0);
        assertThat(body.indexOf(second)).isGreaterThan(body.indexOf(first));
    }
}
