package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21008")
@DisplayName("予約確認（SC-08）")
class ReservationConfirmationScreenTest extends ReservationConfirmationTestSupport {

    @Test
    @Tag("S-21-008/D-02002/1")
    @Tag("S-21-008/D-02006/1")
    @Tag("S-21-008/D-02009/1")
    @DisplayName("確認内容・取消条件・振込期限と同意操作を表示する")
    void showsConfirmationDetailsAndRequiredConsent() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.BANK_TRANSFER, true);

        assertThat(flow.confirmationBody()).contains(
            "予約内容の確認", "予約テストツアー", "旅行代金", "振込支払期限",
            "取消料の規定", "旅行条件書に同意する", "振込で予約を確定する");
        assertThat(flow.confirmationBody()).contains("21日前まで：無料", "旅行代金の100%");
    }

    @Test
    @Tag("S-21-008/D-02006/1")
    @Tag("S-21-008/D-03001/1")
    @DisplayName("同意なしまたは改変された確認内容では予約を確定しない")
    void requiresConsentAndRejectsTamperedConfirmation() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.BANK_TRANSFER, true);
        Map<String, String> fields = completionFields(flow);

        var noConsent = post("/reservations/complete").cookie(flow.session());
        fields.forEach(noConsent::param);
        String confirmationAgain = mvc.perform(noConsent).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();
        assertThat(confirmationAgain).contains("旅行条件書への同意が必要です。");
        assertThat(reservationCount(flow)).isZero();

        fields.put("contactEmail", "changed@example.com");
        var tampered = post("/reservations/complete").cookie(flow.session());
        fields.forEach(tampered::param);
        tampered.param("termsAgreed", "true");
        String rejected = mvc.perform(tampered).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();
        assertThat(rejected).contains("入力内容を確認してください。");
        assertThat(reservationCount(flow)).isZero();
    }

    @Test
    @Tag("S-21-008/D-02001/1")
    @Tag("S-22-006/D-11002/1")
    @DisplayName("カード選択時は予約成立せずSC-09へ進む")
    void sendsCardSelectionToCardEntryWithoutCreatingReservation() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);

        assertThat(flow.confirmationBody()).contains("action=\"/reservations/card\"", "カードで予約を確定する");
        assertThat(reservationCount(flow)).isZero();
    }

    private int reservationCount(ReservationFlow flow) {
        return jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId());
    }
}
