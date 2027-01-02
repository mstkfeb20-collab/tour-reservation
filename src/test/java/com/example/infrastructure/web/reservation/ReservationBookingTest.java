package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.PaymentMethod;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.DayOfWeek;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.zaxxer.hikari.HikariDataSource;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-22006")
@DisplayName("振込予約の成立")
class ReservationBookingTest extends ReservationConfirmationTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfiguration {

        @Bean
        @Primary
        TestClock reservationTestClock() {
            return new TestClock();
        }
    }

    private static final Pattern CANCEL_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/cancel\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern COMPLETE_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/complete\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern INPUT = Pattern.compile("<input\\b([^>]*)>");
    private static final Pattern NAME = Pattern.compile("\\bname=\"([^\"]+)\"");
    private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");

    @Autowired TestClock clock;
    @Autowired ReservationParameters reservationParameters;
    @Autowired BankCalendar bankCalendar;
    @Autowired HikariDataSource dataSource;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.now());
    }

    @Test
    @Tag("S-26-006/D-15001/27")
    @Tag("S-26-006/D-15001/30")
    @Tag("S-26-006/D-15001/34")
    @DisplayName("確認画面の1人ごとの端数処理と内訳をそのまま予約に保存する")
    void displaysAndPersistsPerPersonTaxBreakdown() throws Exception {
        ReservationFlow flow = confirmationForParty(PaymentMethod.BANK_TRANSFER, true, today().plusDays(30),
            member -> jdbc.update("""
                UPDATE departure SET child_price = 1005 WHERE departure_id =
                    (SELECT departure_id FROM reservation_hold WHERE member_id = ? AND status = 'ACTIVE')
                """, member), 2);
        assertThat(flow.confirmationBody()).contains("35210円（税込）", "税抜 32010円", "消費税 3200円", "税率 10%");
        jdbc.update("UPDATE departure SET adult_price = ?, child_price = ? WHERE departure_id = ?",
            Integer.MAX_VALUE, Integer.MAX_VALUE, flow.departureId());
        assertThat(complete(flow, true).getResponse().getStatus()).isEqualTo(302);
        var saved = jdbc.queryForMap("""
            SELECT total_price, exclusive_price, tax_amount, tax_rate FROM reservation WHERE member_id = ?
            """, flow.memberId());
        assertThat(saved.get("total_price")).isEqualTo(35210);
        assertThat(saved.get("exclusive_price")).isEqualTo(32010);
        assertThat(saved.get("tax_amount")).isEqualTo(3200);
        assertThat((java.math.BigDecimal) saved.get("tax_rate")).isEqualByComparingTo("0.10");
    }

    @Test
    @Tag("S-26-006/D-15001/29")
    @Tag("S-26-006/D-15001/34")
    @Tag("S-26-006/D-15001/35")
    @DisplayName("別の台で税率と料金が変わっても提示額を使い、画面からの改ざんを使わない")
    void confirmsOnAnotherNodeWithOriginalQuote() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        assertThat(flow.confirmationBody()).contains("33000円（税込）", "税抜 30000円", "消費税 3000円", "税率 10%");
        Map<String, String> original = completionFields(flow);
        Map<String, String> altered = new java.util.LinkedHashMap<>(original);
        altered.put("adultCount", "2");
        var tampered = post("/reservations/complete").cookie(flow.session());
        altered.forEach(tampered::param);
        mvc.perform(tampered.param("termsAgreed", "true")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        jdbc.update("UPDATE departure SET adult_price = 47000, child_price = 45000 WHERE departure_id = ?",
            flow.departureId());
        try (var node = new SpringApplicationBuilder(com.example.Application.class)
            .initializers(context -> context.getEnvironment().getPropertySources().addFirst(
                new org.springframework.core.env.MapPropertySource("node-test",
                    java.util.Map.of("spring.datasource.password", dataSource.getPassword()))))
            .run(
                "--spring.datasource.url=" + dataSource.getJdbcUrl(),
                "--spring.datasource.username=" + dataSource.getUsername(),
                "--spring.datasource.hikari.maximum-pool-size=2", "--spring.datasource.hikari.minimum-idle=0",
                "--app.security.csrf-secret=0123456789abcdef0123456789abcdef",
                "--app.tax.rates[0].start-date=2019-10-01", "--app.tax.rates[0].rate=0.25",
                "--spring.main.banner-mode=off")) {
            assertThat(node.getBean(com.example.domain.reservation.TaxRates.class)
                .forDeparture(today().plusDays(30))).isEqualByComparingTo("0.25");
            var otherNode = MockMvcBuilders.webAppContextSetup((WebApplicationContext) node).build();
            var request = post("/reservations/complete").cookie(flow.session());
            original.forEach(request::param);
            MvcResult result = otherNode.perform(request.param("termsAgreed", "true")
                .param("totalPrice", "1").param("exclusivePrice", "1").param("taxRate", "0"))
                .andExpect(status().is3xxRedirection()).andReturn();
            assertThat(result.getResponse().getHeader("Location")).startsWith("/reservations/completed/");
        }
        var saved = jdbc.queryForMap("""
            SELECT total_price, exclusive_price, tax_amount, tax_rate FROM reservation WHERE member_id = ?
            """, flow.memberId());
        assertThat(saved.get("total_price")).isEqualTo(33000);
        assertThat(saved.get("exclusive_price")).isEqualTo(30000);
        assertThat(saved.get("tax_amount")).isEqualTo(3000);
        assertThat((java.math.BigDecimal) saved.get("tax_rate")).isEqualByComparingTo("0.10");
    }

    @Test
    @Tag("REQ-22007")
    @Tag("S-26-006/D-15001/29")
    @Tag("S-26-007/D-15001/5")
    @DisplayName("予約成立後に税率表が変わっても保存した金額と一覧の税込額は変わらない")
    void preservesSavedAmountsAfterTaxRateChanges() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        assertThat(complete(flow, true).getResponse().getStatus()).isEqualTo(302);
        var beforeInquiry = jdbc.queryForMap("""
            SELECT reservation_id, total_price, exclusive_price, tax_amount, tax_rate
              FROM reservation WHERE member_id = ?
            """, flow.memberId());
        assertThat(beforeInquiry.get("total_price")).isEqualTo(33000);
        assertThat(beforeInquiry.get("exclusive_price")).isEqualTo(30000);
        assertThat(beforeInquiry.get("tax_amount")).isEqualTo(3000);
        assertThat((java.math.BigDecimal) beforeInquiry.get("tax_rate")).isEqualByComparingTo("0.10");

        try (var node = new SpringApplicationBuilder(com.example.Application.class)
            .initializers(context -> context.getEnvironment().getPropertySources().addFirst(
                new org.springframework.core.env.MapPropertySource("node-test",
                    java.util.Map.of("spring.datasource.password", dataSource.getPassword()))))
            .run(
                "--spring.datasource.url=" + dataSource.getJdbcUrl(),
                "--spring.datasource.username=" + dataSource.getUsername(),
                "--spring.datasource.hikari.maximum-pool-size=2", "--spring.datasource.hikari.minimum-idle=0",
                "--app.security.csrf-secret=0123456789abcdef0123456789abcdef",
                "--app.tax.rates[0].start-date=2019-10-01", "--app.tax.rates[0].rate=0.25",
                "--spring.main.banner-mode=off")) {
            assertThat(node.getBean(com.example.domain.reservation.TaxRates.class)
                .forDeparture(today().plusDays(30))).isEqualByComparingTo("0.25");
            var otherNode = MockMvcBuilders.webAppContextSetup((WebApplicationContext) node).build();
            String list = otherNode.perform(get("/mypage").cookie(flow.session())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(list).contains("33000円（税込）").doesNotContain("税抜", "消費税");
            String detail = otherNode.perform(get("/reservations/{id}", beforeInquiry.get("reservation_id"))
                    .cookie(flow.session())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(detail).contains("33000円（税込）", "税抜 26400円", "消費税 6600円", "税率 25%");
            assertThat(jdbc.queryForMap("""
                SELECT reservation_id, total_price, exclusive_price, tax_amount, tax_rate
                  FROM reservation WHERE member_id = ?
                """, flow.memberId())).isEqualTo(beforeInquiry);
        }
    }

    @org.junit.jupiter.api.AfterEach
    void cleanMidnightTestHolidays() {
        jdbc.update("DELETE FROM bank_holiday WHERE holiday_name = 'reservation-midnight-test'");
    }

    @Test
    @Tag("S-26-006/D-15001/19")
    @DisplayName("予約成立時の代表者情報を記録し、会員情報の変更後も保つ")
    void preservesRepresentativeAtBooking() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        MvcResult booking = complete(flow, true);
        assertThat(booking.getResponse().getStatus()).isEqualTo(302);
        String location = booking.getResponse().getHeader("Location");
        String reservationNo = location.substring(location.lastIndexOf('/') + 1);
        jdbc.update("UPDATE member SET last_name = ?, postal_code = ?, address = ? WHERE member_id = ?",
            "佐藤", "1000001", "千代田区", flow.memberId());
        var saved = jdbc.queryForMap("""
            SELECT representative_name, representative_postal_code, representative_address
              FROM reservation WHERE reservation_no = ?
            """, reservationNo);
        assertThat(saved.get("representative_name")).isEqualTo("山田太郎");
        assertThat(saved.get("representative_postal_code")).isEqualTo("1500001");
        assertThat(saved.get("representative_address")).isEqualTo("東京都");
    }

    @Test
    @Tag("S-26-006/D-15001/1")
    @Tag("S-26-006/D-15001/54")
    @Tag("S-26-006/D-15003/5")
    @Tag("S-26-006/D-15001/32")
    @DisplayName("振込を確定すると予約・参加者・未入金支払・口座履歴を一括記録する")
    void createsReservationAndShowsCompletionForBankTransfer() throws Exception {
        jdbc.update("DELETE FROM virtual_account WHERE status = 'AVAILABLE'");
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        Map<String, String> fields = completionFields(flow);
        var request = post("/reservations/complete").cookie(flow.session());
        fields.forEach(request::param);
        request.param("termsAgreed", "true");

        MvcResult booking = mvc.perform(request).andExpect(status().is3xxRedirection()).andReturn();
        String location = booking.getResponse().getHeader("Location");
        assertThat(location).matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
        String reservationNo = location.substring(location.lastIndexOf('/') + 1);
        Long reservationId = jdbc.queryForObject(
            "SELECT reservation_id FROM reservation WHERE reservation_no = ? AND member_id = ?",
            Long.class, reservationNo, flow.memberId());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation
             WHERE reservation_id = ? AND status = 'RESERVED' AND payment_method = 'BANK_TRANSFER'
               AND payment_due_date IS NOT NULL AND adult_count = 1 AND child_count = 0 AND infant_count = 0
            """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM participant
             WHERE reservation_id = ? AND display_order = 1 AND last_name = '山田' AND participant_type = 'ADULT'
            """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment
             WHERE reservation_id = ? AND payment_method = 'BANK_TRANSFER' AND status = 'UNPAID'
               AND amount = 33000 AND paid_amount = 0 AND payment_order_no IS NULL
            """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM virtual_account
             WHERE virtual_account_id = ? AND status = 'ASSIGNED' AND reservation_id = ?
            """, Integer.class, flow.accountId(), reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM account_assignment
             WHERE virtual_account_id = ? AND reservation_id = ? AND released_on IS NULL
            """, Integer.class, flow.accountId(), reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM outbound_request
             WHERE request_key = ? AND request_type = 'MAIL'
            """, Integer.class, "reservation-confirmed:" + reservationId)).isEqualTo(1);
        String mailPayload = jdbc.queryForObject("""
            SELECT payload::text FROM outbound_request WHERE request_key = ?
            """, String.class, "reservation-confirmed:" + reservationId);
        assertThat(mailPayload).contains("\"template\": \"M-00003\"", "\"to\": \"booking@example.com\"",
            "\"representativeName\": \"山田太郎\"", "\"reservationNo\": \"" + reservationNo + "\"",
            "\"tourName\":", "\"departureDate\":", "\"participantCount\": 1", "\"totalPrice\": 33000",
            "\"taxAmount\": 3000",
            "\"accountNumber\":", "\"paymentDueDate\":");
        assertThat(jdbc.queryForObject("""
            SELECT status FROM reservation_hold WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("CONVERTED");
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, flow.departureId())).isEqualTo(4);

        String completed = mvc.perform(get(location).cookie(flow.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(completed).contains(reservationNo, "予約が完了しました", "仮想口座番号", "振込支払期限")
            .doesNotContain("カード番号");
    }

    @Test
    @Tag("S-26-006/D-15001/9")
    @Tag("S-22-006/D-04003/5")
    @DisplayName("確定時に口座がなくなれば振込予約を作らず仮押さえを保ち、やめると解放する")
    void keepsHoldWhenAccountRunsOutAndReleasesItOnCancel() throws Exception {
        jdbc.update("DELETE FROM virtual_account WHERE status = 'AVAILABLE'");
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        jdbc.update("DELETE FROM virtual_account WHERE virtual_account_id = ?", flow.accountId());
        Map<String, String> fields = completionFields(flow);
        var request = post("/reservations/complete").cookie(flow.session());
        fields.forEach(request::param);
        request.param("termsAgreed", "true");
        String rejected = mvc.perform(request).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();

        assertThat(rejected).contains("振込先の空きがなくなったため", "カードに切り替える", "予約をやめる");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE'
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, flow.departureId())).isEqualTo(4);

        Map<String, String> cancelFields = fields(rejected, CANCEL_FORM);
        var cancel = post("/reservations/cancel").cookie(flow.session());
        cancelFields.forEach(cancel::param);
        mvc.perform(cancel).andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'RELEASED'
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, flow.departureId())).isEqualTo(5);
    }

    @Test
    @Tag("S-26-006/D-15001/1")
    @DisplayName("確定トークンを再利用しても予約を重複作成しない")
    void doesNotCreateDuplicateReservationOnReplay() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        Map<String, String> fields = completionFields(flow);
        var request = post("/reservations/complete").cookie(flow.session());
        fields.forEach(request::param);
        request.param("termsAgreed", "true");
        mvc.perform(request).andExpect(status().is3xxRedirection());

        var replay = post("/reservations/complete").cookie(flow.session());
        fields.forEach(replay::param);
        replay.param("termsAgreed", "true");
        mvc.perform(replay).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/11")
    @DisplayName("確認後に振込期限が変わったら同意を取り直す")
    void requiresAgreementAgainWhenPaymentDeadlineChanges() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        jdbc.update("UPDATE departure SET adult_price = 47000 WHERE departure_id = ?", flow.departureId());
        Map<String, String> fields = completionFields(flow);
        LocalDate confirmedDeadline = LocalDate.parse(fields.get("_confirmedPaymentDeadline"));
        jdbc.update("""
            INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by)
            VALUES (?, 'テスト休業日', 'reservation-booking-test', 'reservation-booking-test')
            ON CONFLICT (holiday_date) DO NOTHING
            """, confirmedDeadline);

        var response = complete(flow, true);
        assertThat(response.getResponse().getStatus()).isEqualTo(200);
        String changed = response.getResponse().getContentAsString();
        assertThat(changed).contains("振込支払期限が変わりました。内容を確認して、もう一度同意してください。");
        assertThat(changed).contains("33000円（税込）", "税抜 30000円", "消費税 3000円");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE'
            """, Integer.class, flow.holdId())).isEqualTo(1);
        var repeat = post("/reservations/complete").cookie(flow.session());
        fields(changed, COMPLETE_FORM).forEach(repeat::param);
        mvc.perform(repeat.param("termsAgreed", "true")).andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT total_price FROM reservation WHERE member_id = ?", Integer.class,
            flow.memberId())).isEqualTo(33000);
    }

    @Test
    @Tag("S-26-006/D-15001/14")
    @DisplayName("23時59分に選べた振込が0時01分に期限を過ぎたら成立せず仮押さえを保つ")
    void transferCutoffIsRecheckedAcrossMidnight() throws Exception {
        LocalDate inputDate = nextBusinessTestDate();
        setClockToEndOfDay(inputDate);
        ReservationFlow flow = confirmationForDeparture(PaymentMethod.BANK_TRANSFER, true, inputDate.plusDays(21),
            this::prepareMidnightConfirmation);
        clock.advance(Duration.ofMinutes(2));

        MvcResult result = complete(flow, true);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String response = result.getResponse().getContentAsString();
        assertThat(response).contains("振込は出発日の21日前までしか選べません", "カードに切り替える", "予約をやめる");
        assertNoReservationAndActiveHold(flow);
    }

    @Test
    @Tag("S-26-006/D-15001/14")
    @DisplayName("0時01分に繰り上げ後の支払期限が過去なら成立せず仮押さえを保つ")
    void adjustedPaymentDeadlineIsRecheckedAcrossMidnight() throws Exception {
        LocalDate inputDate = nextBusinessTestDate();
        setClockToEndOfDay(inputDate);
        for (LocalDate holiday = inputDate.plusDays(1); !holiday.isAfter(inputDate.plusDays(8));
             holiday = holiday.plusDays(1)) {
            jdbc.update("""
                INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by)
                VALUES (?, 'reservation-midnight-test', 'reservation-booking-test', 'reservation-booking-test')
                ON CONFLICT (holiday_date) DO NOTHING
                """, holiday);
        }
        assertThat(bankCalendar.previousOrSame(inputDate.plusDays(8))).isEqualTo(inputDate);
        assertThat(reservationParameters.paymentDeadline(inputDate, inputDate.plusDays(30), bankCalendar))
            .isEqualTo(inputDate);
        ReservationFlow flow = confirmationForDeparture(PaymentMethod.BANK_TRANSFER, true, inputDate.plusDays(30),
            this::prepareMidnightConfirmation);
        clock.advance(Duration.ofMinutes(2));
        assertThat(BusinessTime.today(clock)).isEqualTo(inputDate.plusDays(1));
        assertThat(reservationParameters.paymentDeadline(BusinessTime.today(clock), inputDate.plusDays(30),
            bankCalendar)).isBefore(BusinessTime.today(clock));

        MvcResult result = complete(flow, true);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String response = result.getResponse().getContentAsString();
        assertThat(response).contains("振込の支払期限を設けられないため", "カードに切り替える", "予約をやめる");
        assertNoReservationAndActiveHold(flow);
    }

    private LocalDate nextBusinessTestDate() {
        LocalDate date = today();
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY
            || jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM bank_holiday WHERE holiday_date = ?)",
                Boolean.class, date)) {
            date = date.plusDays(1);
        }
        return date;
    }

    private void setClockToEndOfDay(LocalDate date) {
        clock.set(ZonedDateTime.of(date, java.time.LocalTime.of(23, 59), ZoneId.of("Asia/Tokyo")).toInstant());
    }

    private void prepareMidnightConfirmation(long memberId) {
        jdbc.update("""
            UPDATE reservation_hold
               SET expires_at = ?
             WHERE member_id = ? AND status = 'ACTIVE'
            """, java.sql.Timestamp.from(clock.instant().plus(Duration.ofMinutes(30))), memberId);
    }

    private void assertNoReservationAndActiveHold(ReservationFlow flow) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE'
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    private static Map<String, String> fields(String body, Pattern formPattern) {
        Matcher form = formPattern.matcher(body);
        assertThat(form.find()).as("matching form in response").isTrue();
        Matcher inputs = INPUT.matcher(form.group(1));
        Map<String, String> values = new java.util.LinkedHashMap<>();
        while (inputs.find()) {
            Matcher name = NAME.matcher(inputs.group(1));
            Matcher value = VALUE.matcher(inputs.group(1));
            if (name.find() && value.find()) {
                values.put(name.group(1), value.group(1));
            }
        }
        return values;
    }

    static final class TestClock extends Clock {

        private volatile Instant current = Instant.now();

        void set(Instant instant) {
            current = instant;
        }

        void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Tokyo");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(current, zone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
