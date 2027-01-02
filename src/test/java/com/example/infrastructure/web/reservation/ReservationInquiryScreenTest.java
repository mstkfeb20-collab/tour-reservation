package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-22007")
@DisplayName("予約照会")
class ReservationInquiryScreenTest extends ReservationConfirmationTestSupport {

    @Test
    @Tag("REQ-21011")
    @Tag("REQ-21012")
    @Tag("S-26-007/D-15001/1")
    @Tag("S-26-007/D-15001/2")
    @Tag("S-26-007/D-15003/3")
    @DisplayName("本人のみ予約一覧と詳細を表示し入金後は振込先を表示しない")
    void showsOnlyOwnersReservationAndUnpaidTransferDetails() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        assertThat(complete(flow, true).getResponse().getStatus()).isEqualTo(302);
        long reservationId = jdbc.queryForObject("SELECT reservation_id FROM reservation WHERE member_id = ?",
            Long.class, flow.memberId());
        String path = "/reservations/" + reservationId;

        String list = mvc.perform(get("/mypage").cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(list).contains("予約テストツアー", path, "これからの予約", "過去の予約", "未入金");
        assertThat(list).contains("33000円（税込）").doesNotContain("税抜", "消費税");
        String detail = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(detail).contains("予約テストツアー", "booking@example.com", "参加者", "振込",
            "支払期限", "仮想口座番号", "取消料の目安", "返金額の目安");
        var dateFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd");
        String departureDate = today().plusDays(30).format(dateFormat);
        var dueDate = jdbc.queryForObject("SELECT payment_due_date FROM reservation WHERE reservation_id = ?",
            java.time.LocalDate.class, reservationId);
        assertThat(list).contains(departureDate);
        assertThat(detail).contains(departureDate, "1990/01/01", dueDate.format(dateFormat));
        mvc.perform(get(path).cookie(session(member()))).andExpect(status().isNotFound());
        mvc.perform(get("/reservations/{id}", Long.MAX_VALUE).cookie(flow.session())).andExpect(status().isNotFound());
        mvc.perform(get(path)).andExpect(status().is3xxRedirection());

        jdbc.update("UPDATE payment SET status = ?, paid_amount = amount WHERE reservation_id = ?",
            com.example.domain.code.PaymentStatus.PAID.code(), reservationId);
        String paid = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(paid).contains("入金済").doesNotContain("支払期限", "仮想口座番号");
    }

    @Test
    @Tag("S-26-007/D-15001/3")
    @Tag("S-26-007/D-15001/4")
    @DisplayName("税率が変わっても税込の旅行代金を保ち内訳だけを出し直す")
    void showsSavedOrRecalculatedTaxBreakdown() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        assertThat(complete(flow, true).getResponse().getStatus()).isEqualTo(302);
        long reservationId = jdbc.queryForObject("SELECT reservation_id FROM reservation WHERE member_id = ?",
            Long.class, flow.memberId());
        String path = "/reservations/" + reservationId;

        jdbc.update("""
            UPDATE reservation SET total_price = 159, exclusive_price = 147, tax_amount = 12, tax_rate = 0.10
             WHERE reservation_id = ?
            """, reservationId);
        String unchanged = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(unchanged).contains("159円（税込）", "税抜 147円", "消費税 12円", "税率 10%");

        jdbc.update("""
            UPDATE reservation SET total_price = 108000, exclusive_price = 100000, tax_amount = 8000, tax_rate = 0.08
             WHERE reservation_id = ?
            """, reservationId);
        String revised = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(revised).contains("108000円（税込）", "税抜 98182円", "消費税 9818円", "税率 10%");
        String list = mvc.perform(get("/mypage").cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(list).contains("108000円（税込）").doesNotContain("税抜", "消費税");
        assertThat(jdbc.queryForObject("SELECT total_price FROM reservation WHERE reservation_id = ?",
            Integer.class, reservationId)).isEqualTo(108000);

        jdbc.update("""
            UPDATE reservation SET total_price = 165, exclusive_price = 153, tax_amount = 12, tax_rate = 0.08
             WHERE reservation_id = ?
            """, reservationId);
        String small = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(small).contains("165円（税込）", "税抜 150円", "消費税 15円", "税率 10%");
    }

    @Test
    @Tag("S-26-008/D-15001/8")
    @DisplayName("税率変更後も予約済み税込額から取消料の目安を計算する")
    void estimatesCancellationFromSavedInclusivePriceAfterTaxChange() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        assertThat(complete(flow, true).getResponse().getStatus()).isEqualTo(302);
        long reservationId = jdbc.queryForObject("SELECT reservation_id FROM reservation WHERE member_id = ?",
            Long.class, flow.memberId());
        jdbc.update("UPDATE departure SET departure_date = ? WHERE departure_id = ?",
            today().plusDays(15), flow.departureId());
        jdbc.update("""
            UPDATE reservation SET total_price = 108000, exclusive_price = 100000, tax_amount = 8000, tax_rate = 0.08
             WHERE reservation_id = ?
            """, reservationId);
        jdbc.update("UPDATE payment SET amount = ?, paid_amount = ?, status = ? WHERE reservation_id = ?",
            108000, 108000, PaymentStatus.PAID.code(), reservationId);

        String body = mvc.perform(get("/reservations/{id}", reservationId).cookie(flow.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("108000円（税込）", "税抜 98182円", "消費税 9818円", "税率 10%",
            "取消料の目安: 21600円", "返金額の目安: 86400円");
        assertThat(body).doesNotContain("取消料には消費税", "取消料の目安: 21600円（税込）");
    }

    @Test
    @Tag("REQ-21011")
    @Tag("S-26-007/D-15003/2")
    @DisplayName("過去の予約が21件あっても出発当日と今後の予約を先頭ページに表示する")
    void upcomingReservationsPrecedePastBeforePaging() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        assertThat(complete(flow, true).getResponse().getStatus()).isEqualTo(302);
        long original = jdbc.queryForObject("SELECT reservation_id FROM reservation WHERE member_id = ?",
            Long.class, flow.memberId());
        long pastDeparture = departure(today().minusDays(1), 30000, 20000, 5, "RECRUITING");
        long todayDeparture = departure(today(), 30000, 20000, 5, "RECRUITING");
        String alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ";
        for (int i = 0; i < 21; i++) {
            copyReservation(flow.memberId(), original, pastDeparture, "PASTAAAAAA" + alphabet.charAt(i) + "2");
        }
        long todayReservation = copyReservation(flow.memberId(), original, todayDeparture, "TDAAYAAAAAA2");
        long cancelled = copyReservation(flow.memberId(), original, flow.departureId(), "CANCAAAAAAA2");
        jdbc.update("""
            UPDATE reservation SET status = ?, cancel_reason = ?, cancelled_at = now()
             WHERE reservation_id = ?
            """, ReservationStatus.RESERVATION_CANCELLED.code(),
            com.example.domain.code.CancelReason.CUSTOMER_CANCEL.code(), cancelled);

        String first = mvc.perform(get("/mypage").cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String todayLink = "href=\"/reservations/" + todayReservation + "\"";
        String originalLink = "href=\"/reservations/" + original + "\"";
        String cancelledLink = "href=\"/reservations/" + cancelled + "\"";
        assertThat(first).contains(todayLink, originalLink, "次へ").doesNotContain(cancelledLink);
        assertThat(first.indexOf(todayLink)).isLessThan(first.indexOf(originalLink));
        String second = mvc.perform(get("/mypage").param("page", "1").cookie(flow.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(second).contains(cancelledLink, "前へ").doesNotContain(originalLink, todayLink);
    }

    private long copyReservation(long memberId, long original, long departureId, String number) {
        long id = jdbc.queryForObject("""
            INSERT INTO reservation (reservation_no, member_id, departure_id, adult_count, child_count,
                infant_count, total_price, exclusive_price, tax_amount, tax_rate,
                contact_phone, contact_email, payment_method, payment_due_date,
                created_by, updated_by)
            SELECT ?, member_id, ?, adult_count, child_count, infant_count, total_price,
                   exclusive_price, tax_amount, tax_rate, contact_phone,
                   contact_email, payment_method, payment_due_date, created_by, updated_by
              FROM reservation WHERE member_id = ? AND reservation_id = ?
            RETURNING reservation_id
            """, Long.class, number, departureId, memberId, original);
        jdbc.update("""
            INSERT INTO payment (reservation_id, payment_method, amount, paid_amount, status, created_by, updated_by)
            SELECT ?, payment_method, amount, paid_amount, ?, created_by, updated_by
              FROM payment WHERE reservation_id = ?
            """, id, PaymentStatus.UNPAID.code(), original);
        return id;
    }
}
