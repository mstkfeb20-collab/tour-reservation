package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.PaymentMethod;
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
    @Tag("S-26-007/D-15001/1")
    @Tag("S-26-007/D-15001/2")
    @Tag("S-26-007/D-15003/1")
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
        String detail = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(detail).contains("予約テストツアー", "booking@example.com", "参加者", "振込",
            "支払期限", "仮想口座番号", "取消料の目安", "返金額の目安");
        mvc.perform(get(path).cookie(session(member()))).andExpect(status().isNotFound());
        mvc.perform(get("/reservations/{id}", Long.MAX_VALUE).cookie(flow.session())).andExpect(status().isNotFound());
        mvc.perform(get(path)).andExpect(status().is3xxRedirection());

        jdbc.update("UPDATE payment SET status = ?, paid_amount = amount WHERE reservation_id = ?",
            com.example.domain.code.PaymentStatus.PAID.code(), reservationId);
        String paid = mvc.perform(get(path).cookie(flow.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(paid).contains("入金済").doesNotContain("支払期限", "仮想口座番号");
    }
}
