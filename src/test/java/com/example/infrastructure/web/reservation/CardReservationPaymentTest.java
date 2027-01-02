package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.reservation.ConfirmCardReservation;
import com.example.application.reservation.CheckCardReservationPayment;
import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.StartReservationHold;
import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ReservationEntryResult;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParty;
import com.example.application.session.ReceptionTokens;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21009")
@Tag("REQ-24001")
@Tag("REQ-22006")
@DisplayName("カード決済による予約成立")
class CardReservationPaymentTest extends ReservationConfirmationTestSupport {

    private static final Pattern CARD_INPUT_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/card/input\"[^>]*>(.*?)</form>",
            Pattern.DOTALL);
    private static final Pattern CARD_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/card\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern STATUS_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/card/status\"[^>]*>(.*?)</form>",
            Pattern.DOTALL);
    private static final Pattern TRANSFER_FORM =
        Pattern.compile("<form method=\"post\"\\s+action=\"/reservations/card/transfer\"[^>]*>(.*?)</form>",
            Pattern.DOTALL);
    private static final Pattern COMPLETE_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/complete\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern INPUT = Pattern.compile("<input\\b([^>]*)>");
    private static final Pattern NAME = Pattern.compile("\\bname=\"([^\"]+)\"");
    private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");

    @TestConfiguration(proxyBeanMethods = false)
    static class GatewayConfiguration {
        @Bean
        @Primary
        FakeCardPaymentGateway fakeCardPaymentGateway() {
            return new FakeCardPaymentGateway();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired FakeCardPaymentGateway gateway;
    @Autowired ConfirmCardReservation confirmCardReservation;
    @Autowired CheckCardReservationPayment checkCardReservationPayment;
    @Autowired StartReservationHold startReservationHold;
    @Autowired ResumeReservationEntry resumeReservationEntry;
    @Autowired CancelReservationHold cancelReservationHold;
    @Autowired ReservationEntryStore entryStore;
    @Autowired CardPaymentOrderStore paymentOrders;
    @Autowired ReceptionTokens receptionTokens;
    @Autowired com.zaxxer.hikari.HikariDataSource dataSource;

    @BeforeEach
    void resetGateway() {
        gateway.reset();
    }

    @Test
    @Tag("S-22-006/D-04003/18")
    @Tag("S-26-006/D-15001/34")
    @DisplayName("振込期限後のカード即時払いでも提示額で決済する")
    void immediateCardPaymentKeepsQuoteWhenFareChanges() throws Exception {
        ReservationFlow flow = confirmationForDeparture(com.example.domain.code.PaymentMethod.CARD, false,
            today().plusDays(15));
        assertThat(flow.confirmationBody()).contains("33000円（税込）");
        jdbc.update("UPDATE departure SET adult_price = 47000 WHERE departure_id = ?", flow.departureId());
        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "immediate-token");
        assertThat(result.getResponse().getStatus()).isEqualTo(302);
        assertThat(gateway.lastAmount).isEqualTo(33000);
        assertThat(jdbc.queryForObject("SELECT total_price FROM reservation WHERE member_id = ?", Integer.class,
            flow.memberId())).isEqualTo(33000);
    }

    @Test
    @Tag("S-26-006/D-15001/33")
    @DisplayName("決済注文額と保存した確認額が一致しなければ予約を成立させない")
    void refusesCardFinalizationWhenOrderAmountDoesNotMatchQuote() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, "TIMEOUT");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        assertThat(submitCard(flow.confirmationBody(), flow.session(), "pending-token").getResponse().getStatus())
            .isEqualTo(200);
        String orderNo = jdbc.queryForObject("SELECT payment_order_no FROM payment_order WHERE reservation_hold_id = ?",
            String.class, flow.holdId());
        jdbc.update("UPDATE payment_order SET amount = 1 WHERE payment_order_no = ?", orderNo);
        gateway.inquiryResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.SUCCEEDED, "paid", null);
        assertThat(checkCardReservationPayment.check(flow.session().getValue(), flow.memberId(), orderNo))
            .isInstanceOf(ReservationConfirmationResult.CardCancelled.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?", Integer.class,
            flow.memberId())).isZero();
    }

    @Test
    @Tag("S-26-006/D-15001/33")
    @Tag("S-26-006/D-15001/34")
    @DisplayName("カードの入力と再試行の後も提示した税込額で決済し予約に保存する")
    void cardRetryKeepsDisplayedQuoteAfterFareChanges() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        assertThat(flow.confirmationBody()).contains("33000円（税込）", "税抜 30000円", "消費税 3000円");
        jdbc.update("UPDATE departure SET adult_price = 47000 WHERE departure_id = ?", flow.departureId());
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        assertThat(cardPage).contains("33000円（税込）", "税率 10%");
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.FAILED, null, "DECLINED");
        MvcResult failed = submitCard(cardPage, flow.session(), "first-token");
        assertThat(failed.getResponse().getContentAsString()).contains("33000円（税込）");
        assertThat(gateway.lastAmount).isEqualTo(33000);
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.SUCCEEDED, "paid", null);
        gateway.duringCharge = () -> jdbc.update("UPDATE departure SET adult_price = 52000 WHERE departure_id = ?",
            flow.departureId());
        MvcResult completed = submitCard(failed.getResponse().getContentAsString(), flow.session(), "retry-token");
        assertThat(completed.getResponse().getStatus()).isEqualTo(302);
        assertThat(gateway.lastAmount).isEqualTo(33000);
        var saved = jdbc.queryForMap("""
            SELECT total_price, exclusive_price, tax_amount, tax_rate FROM reservation WHERE member_id = ?
            """, flow.memberId());
        assertThat(saved.get("total_price")).isEqualTo(33000);
        assertThat(saved.get("exclusive_price")).isEqualTo(30000);
        assertThat(saved.get("tax_amount")).isEqualTo(3000);
        assertThat((java.math.BigDecimal) saved.get("tax_rate")).isEqualByComparingTo("0.10");
    }

    @Test
    @Tag("S-26-006/D-15001/33")
    @Tag("S-26-006/D-15001/34")
    @Tag("S-26-006/D-15001/35")
    @DisplayName("カードの入力と決済を税率の異なる別の台で受けても確認額を使う")
    void cardPaymentOnAnotherNodeUsesOriginalQuote() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        jdbc.update("UPDATE departure SET adult_price = 47000 WHERE departure_id = ?", flow.departureId());
        try (var node = new org.springframework.boot.builder.SpringApplicationBuilder(
                com.example.Application.class, GatewayConfiguration.class)
            .initializers(context -> context.getEnvironment().getPropertySources().addFirst(
                new org.springframework.core.env.MapPropertySource("node-test",
                    Map.of("spring.datasource.password", dataSource.getPassword()))))
            .run("--spring.datasource.url=" + dataSource.getJdbcUrl(),
                "--spring.datasource.username=" + dataSource.getUsername(),
                "--spring.datasource.hikari.maximum-pool-size=2", "--spring.datasource.hikari.minimum-idle=0",
                "--app.security.csrf-secret=0123456789abcdef0123456789abcdef",
                "--app.tax.rates[0].start-date=2019-10-01", "--app.tax.rates[0].rate=0.25",
                "--spring.main.banner-mode=off")) {
            assertThat(node.getBean(com.example.domain.reservation.TaxRates.class)
                .forDeparture(today().plusDays(30))).isEqualByComparingTo("0.25");
            var otherNode = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .webAppContextSetup((org.springframework.web.context.WebApplicationContext) node).build();
            var enter = post("/reservations/card/input").cookie(flow.session());
            fields(flow.confirmationBody(), CARD_INPUT_FORM).forEach(enter::param);
            String page = otherNode.perform(enter.param("termsAgreed", "true"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(page).contains("33000円（税込）", "税抜 30000円", "消費税 3000円", "税率 10%");
            var charge = post("/reservations/card").cookie(flow.session());
            fields(page, CARD_FORM).forEach((name, value) -> {
                if (!"paymentToken".equals(name)) {
                    charge.param(name, value);
                }
            });
            otherNode.perform(charge.param("paymentToken", "node-b-token")).andExpect(status().is3xxRedirection());
            assertThat(node.getBean(FakeCardPaymentGateway.class).lastAmount).isEqualTo(33000);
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
    @Tag("S-26-006/D-15001/34")
    @DisplayName("カードから振込に切り替えても確認画面で見た額を保存する")
    void switchingFromCardToTransferKeepsQuote() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, true);
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        jdbc.update("UPDATE departure SET adult_price = 47000 WHERE departure_id = ?", flow.departureId());
        var request = post("/reservations/card/transfer").cookie(flow.session());
        fields(cardPage, TRANSFER_FORM).forEach(request::param);
        String transfer = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(transfer).contains("33000円（税込）");
        var complete = post("/reservations/complete").cookie(flow.session());
        fields(transfer, COMPLETE_FORM).forEach(complete::param);
        mvc.perform(complete.param("termsAgreed", "true")).andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT total_price FROM reservation WHERE member_id = ?", Integer.class,
            flow.memberId())).isEqualTo(33000);
    }

    @Test
    @Tag("S-26-006/D-15001/9")
    @Tag("S-26-006/D-15001/34")
    @DisplayName("振込先不足からカードに切り替えても確認画面で見た額を決済する")
    void switchingFromUnavailableTransferToCardKeepsQuote() throws Exception {
        jdbc.update("DELETE FROM virtual_account WHERE status = 'AVAILABLE'");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.BANK_TRANSFER, true);
        jdbc.update("DELETE FROM virtual_account WHERE virtual_account_id = ?", flow.accountId());
        jdbc.update("UPDATE departure SET adult_price = 47000 WHERE departure_id = ?", flow.departureId());
        String rejected = complete(flow, true).getResponse().getContentAsString();
        assertThat(rejected).contains("カードに切り替える");
        String cardPage = enterCard(rejected, flow.session());
        assertThat(cardPage).contains("33000円（税込）");
        assertThat(submitCard(cardPage, flow.session(), "switch-token").getResponse().getStatus()).isEqualTo(302);
        assertThat(gateway.lastAmount).isEqualTo(33000);
    }

    @Test
    @Tag("S-26-006/D-15001/10")
    @Tag("S-26-006/D-15001/32")
    @DisplayName("決済成功後に入金済みカード予約を作り、トークンを永続化しない")
    void createsPaidCardReservationWithoutRetainingToken() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String token = "ephemeral-card-token-success";
        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), token);

        assertThat(result.getResponse().getHeader("Location"))
            .matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
        Long reservationId = jdbc.queryForObject("""
            SELECT reservation_id FROM reservation
             WHERE member_id = ? AND payment_method = 'CARD' AND status = 'RESERVED'
            """, Long.class, flow.memberId());
        var mail = jdbc.queryForMap("""
            SELECT o.payload ->> 'template' AS template,
                   (o.payload ->> 'totalPrice')::integer AS total,
                   (o.payload ->> 'taxAmount')::integer AS tax,
                   r.total_price, r.tax_amount
              FROM outbound_request o JOIN reservation r ON r.reservation_id = ?
             WHERE o.request_key = ?
            """, reservationId, "reservation-confirmed:" + reservationId);
        assertThat(mail.get("template")).isEqualTo("M-00004");
        assertThat(mail.get("total")).isEqualTo(mail.get("total_price"));
        assertThat(mail.get("tax")).isEqualTo(mail.get("tax_amount"));
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment
             WHERE reservation_id = ? AND payment_method = 'CARD' AND status = 'PAID'
               AND paid_amount = amount AND payment_order_no IS NOT NULL AND card_payment_no = 'fake-payment-1'
            """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order
             WHERE reservation_id = ? AND status = 'SUCCEEDED' AND card_payment_no = 'fake-payment-1'
            """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'CONVERTED' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(0);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, flow.departureId())).isEqualTo(4);
        String persistedInput = jdbc.queryForObject("""
            SELECT reservation_input::text FROM payment_order WHERE reservation_id = ?
            """, String.class, reservationId);
        assertThat(persistedInput).doesNotContain(token);
        assertThat(gateway.lastToken).isEqualTo(token);
        assertThat(gateway.calledWithinTransaction).isFalse();
        String paymentOrderNo = jdbc.queryForObject("""
            SELECT payment_order_no FROM payment_order WHERE reservation_id = ?
            """, String.class, reservationId);
        assertThat(checkCardReservationPayment.check("session", flow.memberId(), paymentOrderNo))
            .isInstanceOf(ReservationConfirmationResult.Completed.class);
        assertThat(queryPaymentStatus(flow.session(), paymentOrderNo).getResponse().getHeader("Location"))
            .matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
    }

    @Test
    @DisplayName("決済失敗後は仮押さえを保ち、同じ操作で再試行できる")
    void failureKeepsHoldAndRetryCompletes() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.FAILED, null, "DECLINED");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        MvcResult failed = submitCard(cardPage, flow.session(), "ephemeral-card-token-failed");
        assertThat(failed.getResponse().getStatus()).isEqualTo(200);
        assertThat(failed.getResponse().getContentAsString()).contains("カード決済が完了しませんでした");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
        String paymentOrderNo = jdbc.queryForObject("""
            SELECT payment_order_no FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId());
        assertThat(checkCardReservationPayment.check("session", flow.memberId(), paymentOrderNo))
            .isInstanceOf(ReservationConfirmationResult.CardFailed.class);
        assertThat(queryPaymentStatus(flow.session(), paymentOrderNo).getResponse().getContentAsString())
            .contains("予約は成立していません");

        gateway.chargeResult = new CardPaymentGateway.Result(
            CardPaymentGateway.Status.SUCCEEDED, "fake-payment-2", null);
        MvcResult retried = submitCard(failed.getResponse().getContentAsString(), flow.session(),
            "ephemeral-card-token-retry");
        assertThat(retried.getResponse().getHeader("Location"))
            .matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT operation_key) FROM payment_order
             WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT payment_order_no) FROM payment_order
             WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isEqualTo(2);
    }

    @Test
    @Tag("S-26-006/D-15001/5")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("応答不明の間は予約せず仮押さえを維持し、照会成功後に確定する")
    void unknownOutcomeIsInquiredBeforeReservationCompletes() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, "TIMEOUT");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        MvcResult pending = submitCard(cardPage, flow.session(), "ephemeral-card-token-unknown");
        assertThat(pending.getResponse().getStatus()).isEqualTo(200);
        String pendingBody = pending.getResponse().getContentAsString();
        assertThat(pendingBody).contains("結果が確認できるまで仮押さえを維持します");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("UNKNOWN");

        MvcResult repeatedPayment = submitCard(cardPage, flow.session(),
            "ephemeral-card-token-repeat-unknown");
        assertThat(repeatedPayment.getResponse().getContentAsString())
            .contains("入力内容を確認してください");
        assertThat(gateway.chargeCalls).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isEqualTo(1);

        gateway.inquiryResult = new CardPaymentGateway.Result(
            CardPaymentGateway.Status.SUCCEEDED, "fake-payment-3", null);
        Map<String, String> fields = fields(pendingBody, STATUS_FORM);
        MockHttpServletRequestBuilder request = post("/reservations/card/status").cookie(flow.session());
        fields.forEach(request::param);
        MvcResult completed = mvc.perform(request).andExpect(status().is3xxRedirection()).andReturn();
        assertThat(completed.getResponse().getHeader("Location"))
            .matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isEqualTo(1);
        assertThat(gateway.inquiryCalls).isGreaterThanOrEqualTo(4);
        MvcResult replay = mvc.perform(request).andExpect(status().isOk()).andReturn();
        assertThat(replay.getResponse().getContentAsString()).contains("この照会はすでに受け付けています");
    }

    @Test
    @Tag("S-26-006/D-15001/7")
    @DisplayName("決済中に退会されて売上成功した場合は予約せず全額取消する")
    void withdrawDuringChargeCausesFullCancellation() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        gateway.duringCharge = () -> jdbc.update("DELETE FROM member WHERE member_id = ?", flow.memberId());
        gateway.chargeResult = new CardPaymentGateway.Result(
            CardPaymentGateway.Status.SUCCEEDED, "fake-payment-withdrawn", null);
        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-withdrawal");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("全額取り消しました");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE departure_id = ?",
            Integer.class, flow.departureId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order
             WHERE reservation_hold_id = ? AND status = 'CANCELLED'
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND member_id IS NULL AND status = 'RELEASED'
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, flow.departureId())).isEqualTo(5);
        String paymentOrderNo = jdbc.queryForObject("""
            SELECT payment_order_no FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId());
        assertThat(checkCardReservationPayment.check("session", flow.memberId(), paymentOrderNo))
            .isInstanceOf(ReservationConfirmationResult.CardCancelled.class);
        jdbc.update("DELETE FROM payment_order WHERE reservation_hold_id = ?", flow.holdId());
        jdbc.update("DELETE FROM reservation_hold WHERE reservation_hold_id = ?", flow.holdId());
    }

    @Test
    @Tag("S-26-006/D-15001/7")
    @DisplayName("決済中に催行中止が決まった場合は売上を全額取り消して席を戻す")
    void departureCancellationDuringChargeCausesFullCancellation() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        gateway.duringCharge = () -> jdbc.update(
            "UPDATE departure SET status = 'DEPARTURE_CANCELLED' WHERE departure_id = ?", flow.departureId());
        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-cancelled-tour");

        assertThat(result.getResponse().getContentAsString()).contains("全額取り消しました");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE departure_id = ?",
            Integer.class, flow.departureId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order
             WHERE reservation_hold_id = ? AND status = 'CANCELLED'
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'RELEASED' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT remaining_seats FROM departure WHERE departure_id = ?",
            Integer.class, flow.departureId())).isEqualTo(5);
        String paymentOrderNo = jdbc.queryForObject("""
            SELECT payment_order_no FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId());
        assertThat(checkCardReservationPayment.check("session", flow.memberId(), paymentOrderNo))
            .isInstanceOf(ReservationConfirmationResult.CardCancelled.class);
        assertThat(queryPaymentStatus(flow.session(), paymentOrderNo).getResponse().getContentAsString())
            .contains("全額取り消しました");
    }

    @Test
    @Tag("S-22-006/D-06006/1")
    @DisplayName("同じ受付トークンを再送しても売上要求を重複させない")
    void replayDoesNotChargeTwice() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        MvcResult first = submitCard(cardPage, flow.session(), "ephemeral-card-token-replay");
        assertThat(first.getResponse().getHeader("Location"))
            .matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
        MvcResult replay = submitCard(cardPage, flow.session(), "ephemeral-card-token-replay");
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(gateway.chargeCalls).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isEqualTo(1);
    }

    @Test
    @DisplayName("決済失敗後は振込に切り替えて仮押さえを使える")
    void failedCardCanSwitchToBankTransfer() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.FAILED, null, "DECLINED");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, true);
        MvcResult failed = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-switch");
        Map<String, String> switchFields = fields(failed.getResponse().getContentAsString(), TRANSFER_FORM);
        MockHttpServletRequestBuilder switchRequest = post("/reservations/card/transfer").cookie(flow.session());
        switchFields.forEach(switchRequest::param);
        String transferConfirmation = mvc.perform(switchRequest).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();
        assertThat(transferConfirmation).contains("<dt>支払方法</dt><dd>振込</dd>");
        Map<String, String> bookingFields = fields(transferConfirmation, COMPLETE_FORM);
        MockHttpServletRequestBuilder bookingRequest = post("/reservations/complete").cookie(flow.session());
        bookingFields.forEach(bookingRequest::param);
        bookingRequest.param("termsAgreed", "true");
        MvcResult booked = mvc.perform(bookingRequest).andExpect(status().is3xxRedirection()).andReturn();
        assertThat(booked.getResponse().getHeader("Location"))
            .matches("/reservations/completed/[A-HJKMNP-Z2-9]{12}");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment
             WHERE reservation_id IN (SELECT reservation_id FROM reservation WHERE member_id = ?)
               AND payment_method = 'BANK_TRANSFER' AND status = 'UNPAID'
            """, Integer.class, flow.memberId())).isEqualTo(1);
    }

    @Test
    @DisplayName("カードの再試行は同じ操作で3件まで")
    void cardRetryLimitIsThreeOrders() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        for (int attempt = 1; attempt <= 3; attempt++) {
            gateway.chargeResult = new CardPaymentGateway.Result(
                CardPaymentGateway.Status.FAILED, null, "DECLINED");
            MvcResult failed = submitCard(cardPage, flow.session(), "ephemeral-card-token-" + attempt);
            assertThat(failed.getResponse().getContentAsString())
                .contains("カード決済が完了しませんでした");
            cardPage = failed.getResponse().getContentAsString();
        }

        MvcResult fourth = submitCard(cardPage, flow.session(), "ephemeral-card-token-fourth");
        assertThat(fourth.getResponse().getContentAsString()).contains("この操作は現在実行できません。");
        assertThat(gateway.chargeCalls).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/7")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("取消結果が不明なら注文番号で再確認してから仮押さえを解放する")
    void unknownCancellationIsRetriedByOrderNumber() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        gateway.duringCharge = () -> jdbc.update(
            "UPDATE departure SET status = 'DEPARTURE_CANCELLED' WHERE departure_id = ?", flow.departureId());
        gateway.cancelResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, "TIMEOUT");
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        MvcResult pending = submitCard(cardPage, flow.session(), "ephemeral-card-token-cancel-unknown");
        Map<String, String> fields = fields(pending.getResponse().getContentAsString(), STATUS_FORM);
        assertThat(pending.getResponse().getContentAsString()).contains("結果が確認できるまで仮押さえを維持します");
        assertThat(jdbc.queryForObject("SELECT status FROM payment_order WHERE reservation_hold_id = ?",
            String.class, flow.holdId())).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);

        MvcResult repeatedPayment = submitCard(cardPage, flow.session(),
            "ephemeral-card-token-repeat-cancel");
        assertThat(repeatedPayment.getResponse().getContentAsString())
            .contains("入力内容を確認してください");
        assertThat(gateway.chargeCalls).isEqualTo(1);

        gateway.cancelResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.CANCELLED, null, null);
        String paymentOrderNo = fields.get("paymentOrderNo");
        assertThat(checkCardReservationPayment.check("session", flow.memberId(), paymentOrderNo))
            .isInstanceOf(ReservationConfirmationResult.CardCancelled.class);
        MockHttpServletRequestBuilder request = post("/reservations/card/status").cookie(flow.session());
        fields.forEach(request::param);
        MvcResult cancelled = mvc.perform(request).andExpect(status().isOk()).andReturn();
        assertThat(cancelled.getResponse().getContentAsString()).contains("全額取り消しました");
        assertThat(jdbc.queryForObject("SELECT status FROM payment_order WHERE reservation_hold_id = ?",
            String.class, flow.holdId())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'RELEASED' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/8")
    @DisplayName("照会に存在しない決済注文番号を指定しても予約は作らない")
    void unknownPaymentOrderCannotBeQueriedAsAnotherReservation() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, "TIMEOUT");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        MvcResult pending = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-wrong-order");
        Map<String, String> fields = fields(pending.getResponse().getContentAsString(), STATUS_FORM);
        String paymentOrderNo = fields.get("paymentOrderNo");
        assertThat(checkCardReservationPayment.belongsTo(flow.memberId(), paymentOrderNo)).isTrue();
        assertThat(checkCardReservationPayment.belongsTo(flow.memberId() + 1, paymentOrderNo)).isFalse();
        ReservationConfirmationResult.Rejected wrongMember = (ReservationConfirmationResult.Rejected)
            checkCardReservationPayment.check("session", flow.memberId() + 1, paymentOrderNo);
        assertThat(wrongMember.reason()).isEqualTo(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get("/reservations/card/status/" + paymentOrderNo).cookie(flow.session()))
            .andExpect(status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                .view().name("reservation/card-pending"));
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get("/reservations/card/status/not-a-payment-order").cookie(flow.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
            .contains("入力内容を確認してください");
        fields.put("paymentOrderNo", "not-a-payment-order");
        MockHttpServletRequestBuilder request = post("/reservations/card/status").cookie(flow.session());
        fields.forEach(request::param);

        String rejected = mvc.perform(request).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();
        assertThat(rejected).contains("この操作は現在実行できません。");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-24-001/D-07005/1")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("決済代行から取消結果が返った場合は予約を作らず仮押さえを解放する")
    void cancelledChargeDoesNotCreateReservation() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.CANCELLED, null, null);
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);

        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-cancelled");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("全額取り消しました");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'RELEASED' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-24-001/D-07005/1")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("決済成功応答に決済番号がない間は結果不明として仮押さえを維持する")
    void successWithoutPaymentNumberRemainsPending() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.SUCCEEDED, null, null);
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);

        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-no-payment-no");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("結果が確認できるまで仮押さえを維持します");
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("UNKNOWN");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
    }

    @Test
    @Tag("S-26-006/D-15001/8")
    @DisplayName("決済代行が応答を返さない場合は照会し結果不明のまま仮押さえを維持する")
    void nullChargeResponseIsInquiredAndRemainsPending() throws Exception {
        gateway.chargeResult = null;
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);

        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-null-response");

        assertThat(result.getResponse().getContentAsString()).contains("結果が確認できるまで仮押さえを維持します");
        assertThat(gateway.inquiryCalls).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("UNKNOWN");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/8")
    @DisplayName("売上要求で例外が起きても注文番号で照会し失敗確定まで予約を作らない")
    void chargeExceptionIsResolvedByInquiry() throws Exception {
        gateway.throwOnCharge = true;
        gateway.inquiryResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.FAILED, null, "DECLINED");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);

        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-charge-error");

        assertThat(result.getResponse().getContentAsString()).contains("カード決済が完了しませんでした");
        assertThat(gateway.inquiryCalls).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
            Integer.class, flow.memberId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-006/D-15001/8")
    @DisplayName("IF-31照会がnullを返し続けても仮押さえを維持する")
    void nullInquiryResponseRemainsPending() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, "TIMEOUT");
        gateway.inquiryResult = null;
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);

        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-null-inquiry");

        assertThat(result.getResponse().getContentAsString()).contains("結果が確認できるまで仮押さえを維持します");
        assertThat(gateway.inquiryCalls).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("UNKNOWN");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-22-006/D-06005/3")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("取消APIが応答しない間は仮押さえを維持し、後の照会で取消完了する")
    void nullCancellationResponseKeepsHoldUntilConfirmed() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        gateway.duringCharge = () -> jdbc.update("DELETE FROM member WHERE member_id = ?", flow.memberId());
        gateway.chargeResult = new CardPaymentGateway.Result(
            CardPaymentGateway.Status.SUCCEEDED, "fake-payment-cancel-null", null);
        gateway.cancelResult = null;

        MvcResult pending = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-cancel-null");

        assertThat(pending.getResponse().getContentAsString()).contains("結果が確認できるまで仮押さえを維持します");
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId())).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);

        String paymentOrderNo = jdbc.queryForObject("""
            SELECT payment_order_no FROM payment_order WHERE reservation_hold_id = ?
            """, String.class, flow.holdId());
        gateway.cancelResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.CANCELLED, null, null);
        assertThat(checkCardReservationPayment.check("session", flow.memberId(), paymentOrderNo))
            .isInstanceOf(ReservationConfirmationResult.CardCancelled.class);
        assertThat(jdbc.queryForObject("""
            SELECT status FROM payment_order WHERE payment_order_no = ?
            """, String.class, paymentOrderNo)).isEqualTo("CANCELLED");
        jdbc.update("DELETE FROM payment_order WHERE payment_order_no = ?", paymentOrderNo);
        jdbc.update("DELETE FROM reservation_hold WHERE reservation_hold_id = ?", flow.holdId());
    }

    @Test
    @Tag("S-11-001/D-06003/4")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("催行中止後はカード決済を開始しない")
    void cancelledDepartureCannotStartCardPayment() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String cardPage = enterCard(flow.confirmationBody(), flow.session());
        jdbc.update("UPDATE departure SET status = 'DEPARTURE_CANCELLED' WHERE departure_id = ?",
            flow.departureId());

        String sessionId = flow.session().getValue();
        ReservationConfirmationResult resultFromEntry = confirmCardReservation.confirm(sessionId, flow.memberId(),
            validBooking(flow), "ephemeral-card-token-cancelled-trip",
            receptionTokens.issue(sessionId, ReservationActions.CARD, quoted(flow)));
        assertThat(resultFromEntry).isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(((ReservationConfirmationResult.Rejected) resultFromEntry).reason())
            .isEqualTo(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        MvcResult result = submitCard(cardPage, flow.session(), "ephemeral-card-token-cancelled-trip");

        assertThat(result.getResponse().getContentAsString()).contains("入力内容を確認してください");
        assertThat(gateway.chargeCalls).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND NOT in_payment
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-21-009/D-02008/1")
    @Tag("S-22-006/D-06006/1")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("決済中の仮押さえから新しい売上要求を開始しない")
    void holdAlreadyInPaymentCannotStartAnotherCharge() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        jdbc.update("UPDATE reservation_hold SET in_payment = true WHERE reservation_hold_id = ?",
            flow.holdId());

        String sessionId = flow.session().getValue();
        ReservationConfirmationResult resultFromEntry = confirmCardReservation.confirm(sessionId, flow.memberId(),
            validBooking(flow), "ephemeral-card-token-duplicate",
            receptionTokens.issue(sessionId, ReservationActions.CARD, quoted(flow)));
        assertThat(resultFromEntry).isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(((ReservationConfirmationResult.Rejected) resultFromEntry).reason())
            .isEqualTo(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        MvcResult result = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-duplicate");

        assertThat(result.getResponse().getContentAsString()).contains("この操作は現在実行できません");
        assertThat(gateway.chargeCalls).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isZero();
    }

    @Test
    @Tag("S-21-009/D-02008/1")
    @Tag("S-22-006/D-06006/1")
    @Tag("S-26-006/D-15001/8")
    @DisplayName("結果不明の注文が残る場合は同じ仮押さえから再売上しない")
    void unresolvedOrderIsNotChargedAgain() throws Exception {
        gateway.chargeResult = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, "TIMEOUT");
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        MvcResult pending = submitCard(flow.confirmationBody(), flow.session(), "ephemeral-card-token-first");
        assertThat(pending.getResponse().getContentAsString())
            .contains("結果が確認できるまで仮押さえを維持します");

        jdbc.update("UPDATE reservation_hold SET in_payment = false WHERE reservation_hold_id = ?",
            flow.holdId());
        String sessionId = flow.session().getValue();
        ReservationConfirmationResult repeated = confirmCardReservation.confirm(sessionId, flow.memberId(),
            validBooking(flow),
            "ephemeral-card-token-repeat",
            receptionTokens.issue(sessionId, ReservationActions.CARD, quoted(flow)));

        assertThat(repeated).isInstanceOf(ReservationConfirmationResult.CardPending.class);
        assertThat(gateway.chargeCalls).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM payment_order WHERE reservation_hold_id = ?
            """, Integer.class, flow.holdId())).isEqualTo(1);
    }

    @Test
    @Tag("S-22-006/D-06003/1")
    @Tag("S-22-006/D-06003/3")
    @Tag("S-22-006/D-06006/1")
    @DisplayName("古い決済注文や仮押さえの更新は成功扱いにしない")
    void stalePaymentAndHoldUpdatesAreRejected() {
        String actor = "card-payment-test";
        assertThat(entryStore.assignVirtualAccount(-1, -1, java.time.Instant.now(), actor)).isFalse();
        assertThat(entryStore.convertHold(-1, actor)).isFalse();
        assertThat(entryStore.convertPaymentHold(-1, actor)).isFalse();
        assertThat(entryStore.setHoldInPayment(-1, true, actor)).isFalse();
        assertThat(entryStore.releaseHoldAndRestoreSeats(-1, -1, 1, actor)).isFalse();
        assertThat(entryStore.takeSeats(-1, 1, actor)).isFalse();
        assertThat(entryStore.restoreSeats(-1, 1, actor)).isFalse();
        assertThat(entryStore.releaseHold(-1, actor)).isFalse();
        assertThat(paymentOrders.updateResult("missing-order", PaymentOrderStatus.SUCCEEDED, null, null, null, actor))
            .isFalse();
    }

    @Test
    @Tag("S-21-009/D-03001/1")
    @Tag("S-21-008/D-03001/2")
    @DisplayName("カード決済操作は不正な引数と所有者不一致を拒否する")
    void cardOperationsRejectInvalidArguments() {
        ReservationBooking booking = new ReservationBooking(1, 1, new ReservationParty(1, 0, 0),
            new ReservationContact("09012345678", "booking@example.com"), LocalDate.now(),
            java.util.List.of(new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎",
                "ヤマダ", "タロウ", Gender.MALE, LocalDate.of(1990, 1, 1))));
        assertThat(confirmCardReservation.confirm(null, 0, null, null, null))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(confirmCardReservation.confirm("session", 1, booking, null, "receipt"))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(confirmCardReservation.confirm("session", 1, booking, " ", "receipt"))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(confirmCardReservation.confirm("session", 1, booking, "x".repeat(4097), "receipt"))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(checkCardReservationPayment.check(null, 0, null))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(checkCardReservationPayment.check(null, 1, "missing-order"))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(checkCardReservationPayment.check("session", 0, "missing-order"))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(checkCardReservationPayment.check("session", 1, " "))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(checkCardReservationPayment.check("session", 1, "missing-order"))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(checkCardReservationPayment.belongsTo(0, "missing-order")).isFalse();
        assertThat(checkCardReservationPayment.belongsTo(1, null)).isFalse();
        assertThat(checkCardReservationPayment.belongsTo(1, " ")).isFalse();
        assertThat(checkCardReservationPayment.belongsTo(1, "missing-order")).isFalse();
        assertThat(cancelReservationHold.cancelHold(null, 0, 0, null))
            .isInstanceOf(ReservationConfirmationResult.Rejected.class);
        assertThat(startReservationHold.start(null, 0, 0, null, null, false))
            .isInstanceOf(ReservationEntryResult.Rejected.class);
        assertThat(resumeReservationEntry.resume(null, 0, -1)).isInstanceOf(ReservationEntryResult.Rejected.class);
    }

    @Test
    @Tag("S-21-008/D-03001/2")
    @DisplayName("改ざんされたカード予約確認内容をカード入力前に拒否する")
    void cardInputRejectsInvalidConfirmationSignature() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        Map<String, String> fields = fields(flow.confirmationBody(), CARD_INPUT_FORM);
        fields.put("_confirmationSignature", "invalid-signature");
        fields.put("termsAgreed", "true");
        MockHttpServletRequestBuilder request = post("/reservations/card/input").cookie(flow.session());
        fields.forEach(request::param);

        String result = mvc.perform(request).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();

        assertThat(result).contains("入力内容を確認してください");
        assertThat(gateway.chargeCalls).isZero();
    }

    @Test
    @Tag("S-26-006/D-15001/10")
    @DisplayName("カード入力はsandbox部品の中に隔離しサーバー画面にカード項目を置かない")
    void cardDetailsRemainInsideSandboxedWidget() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        String page = enterCard(flow.confirmationBody(), flow.session());
        assertThat(page).contains("src=\"https://payment.invalid/widget\"", "sandbox=\"allow-scripts allow-forms\"",
            "event.source !== widget.contentWindow");
        assertThat(page).doesNotContain("name=\"cardNumber\"", "name=\"securityCode\"");

        String widget = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get("/card-widget.html")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(widget).contains("autocomplete=\"cc-number\"", "parent.postMessage({type: 'card-payment-token'");
        assertThat(widget).doesNotContain("fetch(", "XMLHttpRequest", "action=\"/reservations/card\"");
    }

    @Test
    @Tag("S-21-009/D-02009/1")
    @Tag("S-24-001/D-07009/1")
    @DisplayName("カード入力部品はHTTPSまたはlocalhostに限定する")
    void cardWidgetUrlAllowsOnlyDummyHttpsAndLocalTestEndpoints() throws Exception {
        assertThat(allowedWidgetUrl("https://payment.invalid/widget"))
            .isEqualTo("https://payment.invalid/widget");
        assertThat(allowedWidgetUrl("http://localhost:8080/widget"))
            .isEqualTo("http://localhost:8080/widget");
        assertThat(allowedWidgetUrl("http://127.0.0.1:8080/widget"))
            .isEqualTo("http://127.0.0.1:8080/widget");
        assertThat(allowedWidgetUrl("https://localhost/widget"))
            .isEqualTo("https://localhost/widget");
        assertThat(allowedWidgetUrl("http://[::1]:8080/widget"))
            .isEqualTo("http://[::1]:8080/widget");
        for (String value : java.util.List.of("https://payments.example.com/widget",
            "http://payment.invalid/widget", "https://user@payment.invalid/widget",
            "ftp://localhost/widget", "https:///widget", "file:/widget")) {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> allowedWidgetUrl(value)))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @Tag("S-21-009/D-02003/1")
    @Tag("S-21-009/D-02006/1")
    @DisplayName("カード入力に進む前に旅行条件書への同意を求める")
    void cardInputRequiresTermsAgreement() throws Exception {
        ReservationFlow flow = confirmation(com.example.domain.code.PaymentMethod.CARD, false);
        Map<String, String> fields = fields(flow.confirmationBody(), CARD_INPUT_FORM);
        fields.put("termsAgreed", "false");
        MockHttpServletRequestBuilder request = post("/reservations/card/input").cookie(flow.session());
        fields.forEach(request::param);

        String response = mvc.perform(request).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();

        assertThat(response).contains("旅行条件書への同意が必要です");
        assertThat(response).doesNotContain("name=\"paymentToken\"");
        assertThat(gateway.chargeCalls).isZero();
    }

    private String enterCard(String confirmationBody, Cookie session) throws Exception {
        Map<String, String> fields = fields(confirmationBody, CARD_INPUT_FORM);
        MockHttpServletRequestBuilder request = post("/reservations/card/input").cookie(session);
        fields.forEach(request::param);
        request.param("termsAgreed", "true");
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private MvcResult queryPaymentStatus(Cookie session, String paymentOrderNo) throws Exception {
        MvcResult page = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get("/reservations/card/status/" + paymentOrderNo).cookie(session))
            .andExpect(status().isOk()).andReturn();
        Map<String, String> fields = fields(page.getResponse().getContentAsString(), STATUS_FORM);
        MockHttpServletRequestBuilder request = post("/reservations/card/status").cookie(session);
        fields.forEach(request::param);
        return mvc.perform(request).andReturn();
    }

    private ReservationBooking validBooking(ReservationFlow flow) {
        return new ReservationBooking(flow.holdId(), flow.departureId(), new ReservationParty(1, 0, 0),
            new ReservationContact("09012345678", "booking@example.com"), today().plusDays(30),
            java.util.List.of(new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎",
                "ヤマダ", "タロウ", Gender.MALE, LocalDate.of(1990, 1, 1))));
    }

    private com.example.domain.reservation.ReservationQuote quoted(ReservationFlow flow) {
        return com.example.domain.reservation.ReservationQuote.calculate(flow.holdId(), flow.departureId(),
            new ReservationParty(1, 0, 0), 30_000, 20_000, new java.math.BigDecimal("0.10"));
    }

    private static String allowedWidgetUrl(String value) {
        return ReservationCardController.allowedCardWidgetUrl(value);
    }

    private MvcResult submitCard(String body, Cookie session, String token) throws Exception {
        String cardPage = body.contains("name=\"paymentToken\"") ? body : enterCard(body, session);
        Map<String, String> fields = fields(cardPage, CARD_FORM);
        MockHttpServletRequestBuilder request = post("/reservations/card").cookie(session);
        fields.forEach((name, value) -> {
            if (!"paymentToken".equals(name)) {
                request.param(name, value);
            }
        });
        request.param("paymentToken", token);
        return mvc.perform(request).andReturn();
    }

    private static Map<String, String> fields(String body, Pattern formPattern) {
        Matcher form = formPattern.matcher(body);
        assertThat(form.find()).as("matching form in response").isTrue();
        Matcher inputs = INPUT.matcher(form.group(1));
        Map<String, String> values = new LinkedHashMap<>();
        while (inputs.find()) {
            Matcher name = NAME.matcher(inputs.group(1));
            Matcher value = VALUE.matcher(inputs.group(1));
            if (name.find() && value.find()) {
                values.put(name.group(1), value.group(1));
            }
        }
        return values;
    }

    static class FakeCardPaymentGateway implements CardPaymentGateway {
        volatile Result chargeResult = new Result(Status.SUCCEEDED, "fake-payment-1", null);
        volatile Result inquiryResult = new Result(Status.UNKNOWN, null, "UNKNOWN");
        volatile Result cancelResult = new Result(Status.CANCELLED, null, null);
        volatile String lastToken;
        volatile int lastAmount;
        volatile boolean calledWithinTransaction;
        volatile int chargeCalls;
        volatile int inquiryCalls;
        volatile boolean throwOnCharge;
        volatile Runnable duringCharge = () -> { };

        void reset() {
            chargeResult = new Result(Status.SUCCEEDED, "fake-payment-1", null);
            inquiryResult = new Result(Status.UNKNOWN, null, "UNKNOWN");
            cancelResult = new Result(Status.CANCELLED, null, null);
            lastToken = null;
            lastAmount = 0;
            calledWithinTransaction = false;
            chargeCalls = 0;
            inquiryCalls = 0;
            throwOnCharge = false;
            duringCharge = () -> { };
        }

        @Override
        public Result charge(String paymentOrderNo, int amount, String currency, String token) {
            chargeCalls++;
            calledWithinTransaction =
                org.springframework.transaction.support.TransactionSynchronizationManager
                    .isActualTransactionActive();
            lastToken = token;
            lastAmount = amount;
            duringCharge.run();
            if (throwOnCharge) {
                throw new IllegalStateException("simulated transport failure");
            }
            return chargeResult;
        }

        @Override
        public Result inquire(String paymentOrderNo) {
            inquiryCalls++;
            return inquiryResult;
        }

        @Override
        public Result cancel(String paymentOrderNo, String cardPaymentNo, int amount) {
            return cancelResult;
        }
    }
}
