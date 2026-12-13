package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.PaymentMethod;
import java.time.LocalDate;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-22006")
@DisplayName("振込予約の成立")
class ReservationBookingTest extends ReservationConfirmationTestSupport {

    private static final Pattern CANCEL_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/cancel\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern INPUT = Pattern.compile("<input\\b([^>]*)>");
    private static final Pattern NAME = Pattern.compile("\\bname=\"([^\"]+)\"");
    private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");

    @Test
    @Tag("S-26-006/D-15001/1")
    @Tag("S-26-006/D-15001/3")
    @Tag("S-26-006/D-15003/5")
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
               AND amount = 30000 AND paid_amount = 0 AND payment_order_no IS NULL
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

}
