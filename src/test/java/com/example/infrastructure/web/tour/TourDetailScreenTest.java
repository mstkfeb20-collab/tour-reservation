package com.example.infrastructure.web.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import com.example.domain.tour.TourSearchStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21006")
@DisplayName("ツアー詳細画面（SC-02）")
class TourDetailScreenTest extends TourScreenTestSupport {

    @Autowired TourSearchStore searchStore;

    @Test
    @Tag("S-26-005/D-15003/3")
    @Tag("S-26-005/D-15003/4")
    @Tag("S-26-005/D-15008/2")
    @DisplayName("詳細にツアー内容と状態を表示し10日前までの募集中・催行確定だけ予約可能にする")
    void displaysTourAndDepartureEligibilityAtBookingDateBoundaries() throws Exception {
        String destination = destination();
        LocalDate today = today();
        long tourId = tour(destination, "detail-tour", "DAY_TRIP");
        long recruitingElevenDays = departure(tourId, today.plusDays(11), 30_000, 20_000, 3, "RECRUITING");
        long confirmedTenDays = departure(tourId, today.plusDays(10), 31_000, 21_000, 3, "CONFIRMED");
        long recruitingNineDays = departure(tourId, today.plusDays(9), 32_000, 22_000, 3, "RECRUITING");
        long cancelled = departure(tourId, today.plusDays(11), 33_000, 23_000, 3, "DEPARTURE_CANCELLED");
        long shortSeats = departure(tourId, today.plusDays(11), 34_000, 24_000, 2, "RECRUITING");

        String body = mvc.perform(get("/tours/{id}", tourId).param("adultCount", "2").param("childCount", "1"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("detail-tour").contains(destination).contains("日帰り")
            .contains("行程").contains("含まれるもの").contains("30000").contains("20000")
            .contains("33000円（税込）／税抜 30000円", "22000円（税込）／税抜 20000円")
            .contains(TourSearchResultView.format(today.plusDays(11)))
            .contains("受付中").contains("催行確定").contains("受付終了")
            .contains("max=\"9\"")
            .contains("updateBookingButtons").contains("ツアー検索へ戻る")
            .contains("adultCount=2").contains("childCount=1");
        assertThat(row(body, recruitingElevenDays)).doesNotContain("disabled=\"disabled\"");
        assertThat(row(body, confirmedTenDays)).doesNotContain("disabled=\"disabled\"");
        assertThat(row(body, recruitingNineDays)).contains("disabled=\"disabled\"");
        assertThat(row(body, cancelled)).contains("disabled=\"disabled\"");
        assertThat(row(body, shortSeats)).contains("disabled=\"disabled\"");

        var dateRestricted = searchStore.detail(tourId, today.plusDays(10), today.plusDays(10), 0).orElseThrow();
        assertThat(dateRestricted.departures()).hasSize(1);
        var selectedResponse = mvc.perform(get("/tours/{id}", tourId)
                .param("departureFrom", today.plusDays(10).toString())
                .param("departureTo", today.plusDays(10).toString())
                .param("adultCount", "2").param("childCount", "1"))
            .andExpect(status().isOk()).andReturn();
        String selectedDate = selectedResponse.getResponse().getContentAsString();
        assertThat(selectedDate).contains(TourSearchResultView.format(today.plusDays(10)))
            .doesNotContain(TourSearchResultView.format(today.plusDays(11)));
    }

    @Test
    @Tag("S-26-005/D-15003/2")
    @DisplayName("詳細の出発日も20件ずつ日付順に表示する")
    void paginatesDeparturesInDateOrder() throws Exception {
        String destination = destination();
        long tourId = tour(destination, "many-departures", "OVERNIGHT");
        long twentiethDeparture = 0;
        long lastDeparture = 0;
        for (int day = 30; day <= 50; day++) {
            long departureId = departure(tourId, today().plusDays(day), 10_000, 8_000, 5, "RECRUITING");
            if (day == 49) {
                twentiethDeparture = departureId;
            }
            lastDeparture = departureId;
        }

        String firstPage = mvc.perform(get("/tours/{id}", tourId))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(firstPage).contains("次へ").contains("value=\"" + twentiethDeparture + "\"")
            .doesNotContain("value=\"" + lastDeparture + "\"");

        String secondPage = mvc.perform(get("/tours/{id}", tourId).param("departurePage", "1"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(secondPage).contains("value=\"" + lastDeparture + "\"");
    }

    @Test
    @Tag("S-26-005/D-15001/2")
    @DisplayName("不正なツアーIDと存在しないツアーは詳細を出さず共通エラーにする")
    void rejectsInvalidOrMissingTourId() throws Exception {
        String invalidId = mvc.perform(get("/tours/not-a-number"))
            .andExpect(status().isInternalServerError()).andReturn().getResponse().getContentAsString();
        String missingId = mvc.perform(get("/tours/999999999999999999"))
            .andExpect(status().isInternalServerError()).andReturn().getResponse().getContentAsString();

        assertThat(invalidId).contains("処理を完了できませんでした。").contains("相関ID")
            .doesNotContain("ツアー詳細");
        assertThat(missingId).contains("処理を完了できませんでした。").contains("相関ID");
    }

    private static String row(String body, long departureId) {
        int valueIndex = body.indexOf("name=\"departureId\" value=\"" + departureId + "\"");
        int rowStart = body.lastIndexOf("<tr", valueIndex);
        int rowEnd = body.indexOf("</tr>", valueIndex);
        return body.substring(rowStart, rowEnd);
    }
}
