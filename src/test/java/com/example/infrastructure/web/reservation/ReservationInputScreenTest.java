package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.DepartureStatus;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21007")
@DisplayName("予約入力（SC-07）")
class ReservationInputScreenTest extends ReservationInputTestSupport {

    private static final Pattern START_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/new\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern RECEIPT = Pattern.compile("name=\"_receiptToken\" value=\"([^\"]+)\"");

    @Autowired MockMvc mvc;

    @Test
    @Tag("S-26-006/D-15001/2")
    @Tag("S-26-006/D-15003/2")
    @DisplayName("会員本人の参加者区分と料金を表示し、残席を仮押さえする")
    void createsHoldAndShowsTheMemberAndCalculatedPrice() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        availableAccount();
        var session = session(memberId);

        MvcResult detail = mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(session))
            .andExpect(status().isOk()).andReturn();
        Tokens tokens = startTokens(detail.getResponse().getContentAsString());
        String body = mvc.perform(post("/reservations/new").cookie(session)
                .param("_csrf", tokens.csrf()).param("_receiptToken", tokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "2").param("childCount", "1").param("infantCount", "1"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("予約入力", "予約テストツアー", "山田 太郎", "参加者1（大人）",
            "80000円", "振込支払期限", "name=\"participants[1].lastName\"");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE member_id = ? AND departure_id = ? AND status = 'ACTIVE'
               AND adult_seats = 2 AND child_seats = 1
            """, Integer.class, memberId, departureId)).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/11")
    @Tag("S-26-006/D-15001/12")
    @DisplayName("振込選択期限を過ぎている場合は口座不足より期限超過を表示する")
    void prioritizesTransferDeadlineOverAccountAvailability() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(20), 30_000, 20_000, 5, "RECRUITING");
        var session = session(memberId);
        Tokens tokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String body = mvc.perform(post("/reservations/new").cookie(session)
                .param("_csrf", tokens.csrf()).param("_receiptToken", tokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("振込は出発日の21日前までしか選べません")
            .doesNotContain("現在、振込先の空きがない");
    }

    @Test
    @Tag("S-26-006/D-15003/7")
    @DisplayName("振込期限が予約日より前なら期限不成立の理由を表示する")
    void rejectsTransferWhenBusinessDayAdjustmentMovesDeadlineBeforeToday() throws Exception {
        long memberId = member();
        LocalDate departureDate = today().plusDays(21);
        long departureId = departure(departureDate, 30_000, 20_000, 5, "RECRUITING");
        for (int day = 1; day <= 7; day++) {
            LocalDate holiday = today().plusDays(day);
            if (holiday.getDayOfWeek().getValue() < 6) {
                bankHoliday(holiday);
            }
        }
        var session = session(memberId);
        Tokens tokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String body = mvc.perform(post("/reservations/new").cookie(session)
                .param("_csrf", tokens.csrf()).param("_receiptToken", tokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("銀行の休業日の都合")
            .doesNotContain("現在、振込先の空きがない", "21日前までしか選べません");
    }

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("未認証では予約入力の仮押さえを作れない")
    void requiresAnAuthenticatedMember() throws Exception {
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");

        var response = mvc.perform(post("/reservations/new")
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(response.getResponse().getHeader("Location")).contains("/login?returnTo=");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId)).isEqualTo(5);
    }

    private long tourId(long departureId) {
        return jdbc.queryForObject("SELECT tour_id FROM departure WHERE departure_id = ?", Long.class, departureId);
    }

    private static Tokens startTokens(String body) {
        Matcher form = START_FORM.matcher(body);
        assertThat(form.find()).isTrue();
        String contents = form.group(1);
        Matcher csrf = CSRF.matcher(contents);
        Matcher receipt = RECEIPT.matcher(contents);
        assertThat(csrf.find()).isTrue();
        assertThat(receipt.find()).isTrue();
        return new Tokens(csrf.group(1), receipt.group(1));
    }

    private record Tokens(String csrf, String receipt) {
    }
}
