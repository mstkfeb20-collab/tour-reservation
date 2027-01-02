package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.PaymentMethod;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21010")
@DisplayName("予約完了（SC-10）")
class ReservationCompletionScreenTest extends ReservationConfirmationTestSupport {

    @Test
    @Tag("S-21-010/D-02002/4")
    @Tag("S-21-010/D-02003/1")
    @Tag("S-21-010/D-02004/1")
    @Tag("S-21-010/D-03001/1")
    @Tag("S-21-010/D-02009/1")
    @Tag("S-16-011/D-05014/2")
    @DisplayName("予約所有者だけが予約番号から完了内容を再表示できる")
    void showsReservationAndTransferDetailsOnlyToOwner() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        Map<String, String> fields = completionFields(flow);
        var booking = post("/reservations/complete").cookie(flow.session());
        fields.forEach(booking::param);
        booking.param("termsAgreed", "true");
        var response = mvc.perform(booking).andExpect(status().is3xxRedirection()).andReturn();
        String location = response.getResponse().getHeader("Location");
        String reservationNo = location.substring(location.lastIndexOf('/') + 1);
        long reservationCount = jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Long.class, flow.memberId());

        String completed = mvc.perform(get(location).cookie(flow.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(completed).contains(reservationNo, "予約テストツアー", "旅行代金",
            "33000円（税込）／税抜 30000円／消費税 3000円（税率 10%）",
            "振込支払期限", "仮想口座番号", "サンプル銀行", "サンプル支店", "普通",
            "口座名義: サンプルツアー", "予約確認メールは未送信です。")
            .doesNotContain("カード番号");

        jdbc.update("""
            UPDATE reservation SET total_price = 108000, exclusive_price = 100000, tax_amount = 8000, tax_rate = 0.08
             WHERE reservation_no = ?
            """, reservationNo);
        String saved = mvc.perform(get(location).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(saved).contains("108000円（税込）／税抜 100000円／消費税 8000円（税率 8%）");

        mvc.perform(get(location).cookie(session(member())))
            .andExpect(status().isNotFound());
        mvc.perform(get(location)).andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Long.class, flow.memberId())).isEqualTo(reservationCount);
    }
}
