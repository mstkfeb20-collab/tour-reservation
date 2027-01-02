package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.ReservationEntryResult;
import com.example.domain.code.DepartureStatus;
import com.example.domain.session.SessionIds;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
    private static final Pattern CONFIRM_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/confirm\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern REPLACE_HOLD_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/new\"[^>]*>(.*?)</form>", Pattern.DOTALL);

    @Autowired MockMvc mvc;
    @Autowired ResumeReservationEntry reservationEntry;

    @Test
    @DisplayName("予約入力画面はキャッシュしない")
    void reservationInputIsNotCached() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "1", "0", "0");

        assertThat(input.result().getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    @DisplayName("仮押さえは同じセッションで期限内にのみ再開できる")
    void resumesOnlyForMatchingUnexpiredSession() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "1", "0", "0");
        String sessionId = input.session().getValue();

        assertThat(reservationEntry.resume(sessionId, memberId, 0))
            .isInstanceOf(ReservationEntryResult.Started.class);
        assertThat(reservationEntry.resume(session(memberId).getValue(), memberId, 0))
            .isEqualTo(new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.SESSION_EXPIRED, departureId));

        jdbc.update("UPDATE reservation_hold SET session_hash = NULL WHERE member_id = ?", memberId);
        assertThat(reservationEntry.resume(sessionId, memberId, 0))
            .isEqualTo(new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.SESSION_EXPIRED, departureId));

        jdbc.update("UPDATE reservation_hold SET session_hash = ?, expires_at = clock_timestamp() - interval '1 second'"
            + " WHERE member_id = ?", SessionIds.hash(sessionId), memberId);
        assertThat(reservationEntry.resume(sessionId, memberId, 0))
            .isEqualTo(new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.SESSION_EXPIRED, departureId));
    }

    @Test
    @Tag("S-21-007/D-02002/1")
    @Tag("S-21-007/D-02006/1")
    @Tag("S-21-007/D-02007/1")
    @Tag("S-21-007/D-03001/1")
    @Tag("S-21-007/D-11012/1")
    @Tag("S-21-007/D-02009/1")
    @DisplayName("予約入力は会員本人を先頭に参加者数分の必須欄と支払方法を表示する")
    void rendersRequiredInputsForEachParticipantWithoutFileUpload() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "2", "1", "1");
        String body = input.result().getResponse().getContentAsString();

        assertThat(body).contains("予約入力", "予約テストツアー", "出発日", "大人料金", "子供料金",
            "旅行代金", "参加者1（大人）", "山田 太郎", "代表者連絡先", "カード", "振込",
            "男性", "女性", "回答しない", "type=\"date\"", "type=\"tel\"", "type=\"email\"", "required");
        assertThat(body.split("<fieldset", -1)).hasSize(5);
        assertThat(body).contains("name=\"adultCount\" value=\"2\"", "name=\"childCount\" value=\"1\"",
            "name=\"infantCount\" value=\"1\"", "name=\"participants[0].lastName\"",
            "name=\"participants[1].lastName\"", "name=\"participants[2].lastName\"",
            "name=\"contactPhone\"", "name=\"contactEmail\"", "name=\"paymentMethod\"");
        assertThat(body).doesNotContain("participants[-1]", "type=\"file\"");
    }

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
            "33000円（税込）／税抜 30000円", "22000円（税込）／税抜 20000円",
            "88000円（税込）", "振込支払期限", "name=\"participants[0].lastName\"");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE member_id = ? AND departure_id = ? AND status = 'ACTIVE'
               AND adult_seats = 2 AND child_seats = 1
            """, Integer.class, memberId, departureId)).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15003/1")
    @DisplayName("不正な人数では仮押さえを作らない")
    void rejectsInvalidPartyBeforeCreatingHold() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        var session = session(memberId);
        Tokens tokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String body = mvc.perform(post("/reservations/new").cookie(session)
                .param("_csrf", tokens.csrf()).param("_receiptToken", tokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1.5").param("childCount", "0").param("infantCount", "0"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("入力内容を確認してください。");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_hold WHERE member_id = ?",
            Integer.class, memberId)).isZero();
    }

    @Test
    @Tag("S-26-006/D-15003/2")
    @DisplayName("受付期限10日前と必要残席ちょうどを受け付け、期限11日前と残席不足を拒否する")
    void checksBookingCutoffAndExactRemainingSeats() throws Exception {
        long acceptedMember = member();
        long exactSeatsDeparture = departure(today().plusDays(10), 30_000, 20_000, 1, "RECRUITING");
        String accepted = startInput(acceptedMember, exactSeatsDeparture, "1", "0", "0")
            .result().getResponse().getContentAsString();
        assertThat(accepted).contains("予約入力");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, exactSeatsDeparture)).isZero();

        long shortSeatsMember = member();
        long shortSeatsDeparture = departure(today().plusDays(10), 30_000, 20_000, 0, "RECRUITING");
        String shortSeats = startInput(shortSeatsMember, shortSeatsDeparture, "1", "0", "0")
            .result().getResponse().getContentAsString();
        assertThat(shortSeats).doesNotContain("name=\"participants[0].lastName\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_hold WHERE member_id = ?",
            Integer.class, shortSeatsMember)).isZero();

        long lateMember = member();
        long lateDeparture = departure(today().plusDays(9), 30_000, 20_000, 1, "RECRUITING");
        String tooLate = startInput(lateMember, lateDeparture, "1", "0", "0")
            .result().getResponse().getContentAsString();
        assertThat(tooLate).doesNotContain("name=\"participants[0].lastName\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_hold WHERE member_id = ?",
            Integer.class, lateMember)).isZero();
    }

    @Test
    @Tag("S-26-006/D-15001/6")
    @Tag("S-21-007/D-02005/2")
    @DisplayName("参加者の入力を検証し、確認画面に正規化済みの内容を表示する")
    void validatesParticipantsAndMovesToConfirmation() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "2", "1", "1");
        String inputBody = input.result().getResponse().getContentAsString();
        Tokens confirmationTokens = tokens(inputBody, CONFIRM_FORM);

        String body = mvc.perform(post("/reservations/confirm").cookie(input.session())
                .param("_csrf", confirmationTokens.csrf()).param("_receiptToken", confirmationTokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "2").param("childCount", "1").param("infantCount", "1")
                .param("participants[0].lastName", " 佐藤 ").param("participants[0].firstName", "花子")
                .param("participants[0].lastNameKana", "サトウ").param("participants[0].firstNameKana", "ハナコ")
                .param("participants[0].gender", "FEMALE").param("participants[0].birthDate", "1990-05-01")
                .param("participants[1].lastName", "鈴木").param("participants[1].firstName", "一郎")
                .param("participants[1].lastNameKana", "スズキ").param("participants[1].firstNameKana", "イチロウ")
                .param("participants[1].gender", "MALE").param("participants[1].birthDate",
                    today().plusDays(30).minusYears(8).toString())
                .param("participants[2].lastName", "佐藤").param("participants[2].firstName", "次郎")
                .param("participants[2].lastNameKana", "サトウ").param("participants[2].firstNameKana", "ジロウ")
                .param("participants[2].gender", "NOT_DISCLOSED").param("participants[2].birthDate",
                    today().plusDays(30).minusYears(1).toString())
                .param("contactPhone", "０３－１２３４－５６７８")
                .param("contactEmail", "booking@example.com").param("paymentMethod", "CARD"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("予約内容の確認", "佐藤 花子", "鈴木 一郎", "佐藤 次郎",
            "0312345678", "booking@example.com", "80000円", "カード");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation", Integer.class)).isZero();
    }

    @Test
    @Tag("S-26-006/D-15001/6")
    @Tag("S-26-006/D-15003/2")
    @DisplayName("生年月日の年齢区分が人数の区分と異なると入力画面で訂正を求める")
    void keepsInputAndRejectsMismatchedParticipantAgeCategory() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "1", "1", "0");
        Tokens confirmationTokens = tokens(input.result().getResponse().getContentAsString(), CONFIRM_FORM);

        String body = mvc.perform(post("/reservations/confirm").cookie(input.session())
                .param("_csrf", confirmationTokens.csrf()).param("_receiptToken", confirmationTokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "1").param("infantCount", "0")
                .param("participants[0].lastName", "鈴木").param("participants[0].firstName", "一郎")
                .param("participants[0].lastNameKana", "スズキ").param("participants[0].firstNameKana", "イチロウ")
                .param("participants[0].gender", "MALE")
                .param("participants[0].birthDate", today().plusDays(30).minusYears(12).toString())
                .param("contactPhone", "09012345678").param("contactEmail", "booking@example.com")
                .param("paymentMethod", "CARD"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("参加者情報", "出発日時点の年齢区分を確認してください。",
            "value=\"鈴木\"", "name=\"participants[0].birthDate\"");
    }

    @Test
    @Tag("S-26-006/D-15001/6")
    @DisplayName("同一会員の二重送信では席を重ねて仮押さえしない")
    void preventsDuplicateHoldForTheSameMember() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "1", "0", "0");
        Tokens tokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(input.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        mvc.perform(post("/reservations/new").cookie(input.session())
                .param("_csrf", tokens.csrf()).param("_receiptToken", tokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
            .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_hold WHERE member_id = ? AND status = 'ACTIVE'",
            Integer.class, memberId)).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/6")
    @DisplayName("別の出発日を選ぶと前の仮押さえを解放するか選べる")
    void offersChoiceBeforeReplacingExistingHold() throws Exception {
        long memberId = member();
        long previousDepartureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        long requestedDepartureId = departure(today().plusDays(40), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens previous = startInput(memberId, previousDepartureId, "1", "0", "0");
        Tokens startTokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(requestedDepartureId))
            .cookie(previous.session())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String conflictBody = mvc.perform(post("/reservations/new").cookie(previous.session())
                .param("_csrf", startTokens.csrf()).param("_receiptToken", startTokens.receipt())
                .param("departureId", Long.toString(requestedDepartureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(conflictBody).contains("前の仮押さえを解放して今回の予約を続ける",
            "前の仮押さえを残して今回の予約をやめる");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, previousDepartureId)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, requestedDepartureId)).isEqualTo(5);

        Tokens replaceTokens = tokens(conflictBody, REPLACE_HOLD_FORM);
        String inputBody = mvc.perform(post("/reservations/new").cookie(previous.session())
                .param("_csrf", replaceTokens.csrf()).param("_receiptToken", replaceTokens.receipt())
                .param("departureId", Long.toString(requestedDepartureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0")
                .param("replaceExisting", "true"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(inputBody).contains("予約入力");

        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, previousDepartureId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, requestedDepartureId)).isEqualTo(4);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE member_id = ? AND status = 'RELEASED'
            """, Integer.class, memberId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE member_id = ? AND status = 'ACTIVE'
            """, Integer.class, memberId)).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15008/1")
    @DisplayName("残席1席を同時に仮押さえしても一方だけが成立する")
    void serializesCompetingHoldsForTheLastSeat() throws Exception {
        long firstMember = member();
        long secondMember = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 1, "RECRUITING");
        var firstSession = session(firstMember);
        var secondSession = session(secondMember);
        Tokens firstTokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId))
            .cookie(firstSession)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        Tokens secondTokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId))
            .cookie(secondSession)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Future<String> firstResponse = executor.submit(() -> {
            start.await();
            return mvc.perform(post("/reservations/new").cookie(firstSession)
                    .param("_csrf", firstTokens.csrf()).param("_receiptToken", firstTokens.receipt())
                    .param("departureId", Long.toString(departureId))
                    .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
                .andReturn().getResponse().getContentAsString();
        });
        Future<String> secondResponse = executor.submit(() -> {
            start.await();
            return mvc.perform(post("/reservations/new").cookie(secondSession)
                    .param("_csrf", secondTokens.csrf()).param("_receiptToken", secondTokens.receipt())
                    .param("departureId", Long.toString(departureId))
                    .param("adultCount", "1").param("childCount", "0").param("infantCount", "0"))
                .andReturn().getResponse().getContentAsString();
        });
        start.countDown();
        String firstBody = firstResponse.get();
        String secondBody = secondResponse.get();
        executor.shutdownNow();

        assertThat(List.of(firstBody, secondBody).stream().filter(body -> body.contains("残席が不足しています")).count())
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, departureId)).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold WHERE departure_id = ? AND status = 'ACTIVE'
            """, Integer.class, departureId)).isEqualTo(1);
    }

    @Test
    @Tag("S-21-007/D-02007/2")
    @Tag("S-26-006/D-15001/11")
    @DisplayName("期限内でも空き口座がない場合は振込不可の理由を表示する")
    void displaysNoAccountReasonWithinTransferPeriod() throws Exception {
        jdbc.update("DELETE FROM virtual_account WHERE status = 'AVAILABLE'");
        long memberId = member();
        long departureId = departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "1", "0", "0");
        String body = input.result().getResponse().getContentAsString();

        assertThat(body).contains("現在、振込先の空きがないため振込を選べません。")
            .doesNotContain("振込支払期限");
    }

    @Test
    @Tag("S-26-006/D-15001/11")
    @Tag("S-26-006/D-15001/12")
    @DisplayName("振込選択期限を過ぎている場合は口座不足より期限超過を表示する")
    void prioritizesTransferDeadlineOverAccountAvailability() throws Exception {
        long memberId = member();
        availableAccount();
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
    @Tag("S-26-006/D-15001/12")
    @DisplayName("期限内で空き口座がある場合は理由を表示せず振込を選べる")
    void allowsTransferWithinPeriodWhenAccountIsAvailable() throws Exception {
        long memberId = member();
        availableAccount();
        CookieAndTokens input = startInput(memberId,
            departure(today().plusDays(30), 30_000, 20_000, 5, "RECRUITING"), "1", "0", "0");
        String body = input.result().getResponse().getContentAsString();

        assertThat(body).contains("id=\"paymentMethodBankTransfer\"", "振込支払期限")
            .doesNotContain("現在、振込先の空きがない", "21日前までしか選べません");
    }

    @Test
    @Tag("S-26-006/D-15003/7")
    @DisplayName("振込期限が予約日より前なら期限不成立の理由を表示する")
    void rejectsTransferWhenBusinessDayAdjustmentMovesDeadlineBeforeToday() throws Exception {
        long memberId = member();
        LocalDate departureDate = today().plusDays(21);
        long departureId = departure(departureDate, 30_000, 20_000, 5, "RECRUITING");
        List<LocalDate> insertedHolidays = new java.util.ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            LocalDate holiday = today().plusDays(day);
            if (holiday.getDayOfWeek().getValue() < 6
                && jdbc.queryForObject("SELECT count(*) FROM bank_holiday WHERE holiday_date = ?",
                    Integer.class, holiday) == 0) {
                bankHoliday(holiday);
                insertedHolidays.add(holiday);
            }
        }
        try {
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
        } finally {
            insertedHolidays.forEach(date ->
                jdbc.update("DELETE FROM bank_holiday WHERE holiday_date = ?", date));
        }
    }

    @Test
    @Tag("S-26-006/D-15001/11")
    @DisplayName("振込不可の選択と未定義の支払方法を確認画面に進めない")
    void rejectsUnavailableAndUnknownPaymentMethods() throws Exception {
        long memberId = member();
        long departureId = departure(today().plusDays(20), 30_000, 20_000, 5, "RECRUITING");
        CookieAndTokens input = startInput(memberId, departureId, "1", "0", "0");
        Tokens confirmationTokens = tokens(input.result().getResponse().getContentAsString(), CONFIRM_FORM);

        String unavailableBody = mvc.perform(post("/reservations/confirm").cookie(input.session())
                .param("_csrf", confirmationTokens.csrf()).param("_receiptToken", confirmationTokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0")
                .param("contactPhone", "09012345678").param("contactEmail", "booking@example.com")
                .param("paymentMethod", "BANK_TRANSFER"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(unavailableBody).contains("振込は出発日の21日前までしか選べません。");

        String unknownBody = mvc.perform(post("/reservations/confirm").cookie(input.session())
                .param("_csrf", confirmationTokens.csrf()).param("_receiptToken", confirmationTokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", "0").param("infantCount", "0")
                .param("contactPhone", "09012345678").param("contactEmail", "booking@example.com")
                .param("paymentMethod", "UNKNOWN"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(unknownBody).contains("支払方法：入力内容を確認してください。");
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

    private CookieAndTokens startInput(long memberId, long departureId, String adults, String children,
                                       String infants) throws Exception {
        var session = session(memberId);
        Tokens tokens = startTokens(mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        MvcResult result = mvc.perform(post("/reservations/new").cookie(session)
                .param("_csrf", tokens.csrf()).param("_receiptToken", tokens.receipt())
                .param("departureId", Long.toString(departureId))
                .param("adultCount", adults).param("childCount", children).param("infantCount", infants))
            .andExpect(status().isOk()).andReturn();
        return new CookieAndTokens(session, result);
    }

    private static Tokens startTokens(String body) {
        return tokens(body, START_FORM);
    }

    private static Tokens tokens(String body, Pattern formPattern) {
        Matcher form = formPattern.matcher(body);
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

    private record CookieAndTokens(jakarta.servlet.http.Cookie session, MvcResult result) {
    }
}
