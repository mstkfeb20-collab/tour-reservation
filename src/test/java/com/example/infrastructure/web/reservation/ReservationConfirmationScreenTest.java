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
    @Tag("S-26-006/D-15001/26")
    @DisplayName("確認内容・取消条件・振込期限と同意操作を表示する")
    void showsConfirmationDetailsAndRequiredConsent() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.BANK_TRANSFER, true);

        assertThat(flow.confirmationBody()).contains(
            "予約内容の確認", "予約テストツアー", "旅行代金", "振込支払期限",
            "取消料の規定", "旅行条件書に同意する", "振込で予約を確定する");
        assertThat(flow.confirmationBody()).contains("21日前まで：無料", "旅行代金の100%");
        assertThat(flow.confirmationBody()).contains(
            "<li>出発日の前日：旅行代金の40%</li>"
                + "<li>出発日当日の規定の出発時刻より前：旅行代金の50%</li>"
                + "<li>規定の出発時刻以降・無連絡の不参加：旅行代金の100%</li>");
    }

    @Test
    @Tag("S-26-006/D-15001/4")
    @Tag("S-21-008/D-02003/1")
    @DisplayName("確認画面で予約変更不可と取消料を確定操作より前に目立つ位置へ表示する")
    void showsNoChangeTermsBeforeBookingAction() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.BANK_TRANSFER, true);
        String body = flow.confirmationBody();

        assertThat(body).contains("予約内容の変更はできません。変更する場合は取消料が発生する取消と再予約が必要です。");
        assertThat(body.indexOf("予約内容の変更はできません。"))
            .isLessThan(body.indexOf("振込で予約を確定する"));
        assertThat(body.indexOf("旅行代金の100%"))
            .isLessThan(body.indexOf("振込で予約を確定する"));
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

        assertThat(flow.confirmationBody()).contains("action=\"/reservations/card/input\"", "カード情報入力へ進む");
        assertThat(reservationCount(flow)).isZero();
    }

    private int reservationCount(ReservationFlow flow) {
        return jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId());
    }
}
