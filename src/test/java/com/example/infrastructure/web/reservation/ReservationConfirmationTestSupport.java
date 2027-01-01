package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.PaymentMethod;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

abstract class ReservationConfirmationTestSupport extends ReservationInputTestSupport {

    private static final Pattern START_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/new\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern INPUT_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/confirm\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern COMPLETE_FORM =
        Pattern.compile("<form method=\"post\" action=\"/reservations/complete\"[^>]*>(.*?)</form>", Pattern.DOTALL);
    private static final Pattern INPUT = Pattern.compile("<input\\b([^>]*)>");
    private static final Pattern NAME = Pattern.compile("\\bname=\"([^\"]+)\"");
    private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");
    private static final Pattern CHECKBOX = Pattern.compile("\\btype=\"checkbox\"");
    private static final Pattern CHECKED = Pattern.compile("\\bchecked(?:\\s|=|$)");

    @Autowired MockMvc mvc;
    private final List<Long> testMemberIds = new ArrayList<>();

    @AfterEach
    void cleanUpReservationTestData() {
        for (long memberId : testMemberIds) {
            jdbc.update("""
                DELETE FROM outbound_request
                 WHERE request_key IN (
                     SELECT 'reservation-confirmed:' || reservation_id
                       FROM reservation WHERE member_id = ?)
                """, memberId);
            jdbc.update("DELETE FROM payment WHERE reservation_id IN "
                + "(SELECT reservation_id FROM reservation WHERE member_id = ?)", memberId);
            jdbc.update("""
                DELETE FROM payment_order
                 WHERE reservation_id IN (SELECT reservation_id FROM reservation WHERE member_id = ?)
                    OR reservation_hold_id IN (
                        SELECT reservation_hold_id FROM reservation_hold WHERE member_id = ?)
                """, memberId, memberId);
            jdbc.update("DELETE FROM participant WHERE reservation_id IN "
                + "(SELECT reservation_id FROM reservation WHERE member_id = ?)", memberId);
            jdbc.update("DELETE FROM account_assignment WHERE reservation_id IN "
                + "(SELECT reservation_id FROM reservation WHERE member_id = ?)", memberId);
            jdbc.update("DELETE FROM virtual_account WHERE reservation_id IN "
                + "(SELECT reservation_id FROM reservation WHERE member_id = ?)", memberId);
            jdbc.update("DELETE FROM reservation_hold WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM reservation WHERE member_id = ?", memberId);
        }
    }

    ReservationFlow confirmation(PaymentMethod paymentMethod, boolean withAccount) throws Exception {
        return confirmationForDeparture(paymentMethod, withAccount, today().plusDays(30));
    }

    ReservationFlow confirmationForDeparture(PaymentMethod paymentMethod, boolean withAccount, LocalDate departureDate)
        throws Exception {
        return confirmationForDeparture(paymentMethod, withAccount, departureDate, ignored -> { });
    }

    ReservationFlow confirmationForDeparture(PaymentMethod paymentMethod, boolean withAccount, LocalDate departureDate,
                                               LongConsumer beforeConfirmation) throws Exception {
        return confirmationForParty(paymentMethod, withAccount, departureDate, beforeConfirmation, 0);
    }

    ReservationFlow confirmationForParty(PaymentMethod paymentMethod, boolean withAccount, LocalDate departureDate,
                                          LongConsumer beforeConfirmation, int children) throws Exception {
        long memberId = member();
        testMemberIds.add(memberId);
        long departureId = departure(departureDate, 30_000, 20_000, 5, "RECRUITING");
        long accountId = withAccount ? availableAccountId() : 0;
        Cookie session = session(memberId);
        String tourBody = mvc.perform(get("/tours/{tourId}", tourId(departureId)).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, String> startFields = fields(tourBody, START_FORM);
        String inputBody = mvc.perform(post("/reservations/new").cookie(session)
                .param("_csrf", startFields.get("_csrf")).param("_receiptToken", startFields.get("_receiptToken"))
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", Integer.toString(children)).param("infantCount", "0"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        beforeConfirmation.accept(memberId);
        Map<String, String> confirmFields = fields(inputBody, INPUT_FORM);
        var confirm = post("/reservations/confirm").cookie(session)
                .param("_csrf", confirmFields.get("_csrf"))
                .param("_receiptToken", confirmFields.get("_receiptToken"))
                .param("departureId", Long.toString(departureId))
                .param("adultCount", "1").param("childCount", Integer.toString(children)).param("infantCount", "0")
                .param("contactPhone", "09012345678").param("contactEmail", "booking@example.com")
                .param("paymentMethod", paymentMethod.name());
        for (int i = 0; i < children; i++) {
            String prefix = "participants[" + i + "].";
            confirm.param(prefix + "lastName", "山田").param(prefix + "firstName", "花子")
                .param(prefix + "lastNameKana", "ヤマダ").param(prefix + "firstNameKana", "ハナコ")
                .param(prefix + "gender", "FEMALE")
                .param(prefix + "birthDate", departureDate.minusYears(8 + i).toString());
        }
        String confirmationBody = mvc.perform(confirm).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();
        long holdId = jdbc.queryForObject("""
            SELECT reservation_hold_id FROM reservation_hold
             WHERE member_id = ? AND status = 'ACTIVE'
            """, Long.class, memberId);
        return new ReservationFlow(memberId, departureId, accountId, holdId, session, confirmationBody);
    }

    Map<String, String> completionFields(ReservationFlow flow) {
        return fields(flow.confirmationBody(), COMPLETE_FORM);
    }

    MvcResult complete(ReservationFlow flow, boolean agree) throws Exception {
        Map<String, String> fields = completionFields(flow);
        var request = post("/reservations/complete").cookie(flow.session());
        fields.forEach(request::param);
        if (agree) {
            request.param("termsAgreed", "true");
        }
        return mvc.perform(request).andReturn();
    }

    long availableAccountId() {
        String number = (UUID.randomUUID().toString().replaceAll("[^0-9]", "")
            + "00000000000000000000").substring(0, 20);
        return jdbc.queryForObject("""
            INSERT INTO virtual_account (account_number, created_by, updated_by)
            VALUES (?, 'reservation-confirmation-test', 'reservation-confirmation-test')
            RETURNING virtual_account_id
            """, Long.class, number);
    }

    private long tourId(long departureId) {
        return jdbc.queryForObject("SELECT tour_id FROM departure WHERE departure_id = ?", Long.class, departureId);
    }

    private static Map<String, String> fields(String body, Pattern formPattern) {
        Matcher form = formPattern.matcher(body);
        assertThat(form.find()).as("matching form in response").isTrue();
        Matcher inputs = INPUT.matcher(form.group(1));
        Map<String, String> values = new LinkedHashMap<>();
        while (inputs.find()) {
            String attributes = inputs.group(1);
            if (CHECKBOX.matcher(attributes).find() && !CHECKED.matcher(attributes).find()) {
                continue;
            }
            Matcher name = NAME.matcher(attributes);
            Matcher value = VALUE.matcher(attributes);
            if (name.find() && value.find()) {
                values.put(name.group(1), value.group(1));
            }
        }
        return values;
    }

    record ReservationFlow(long memberId, long departureId, long accountId, long holdId, Cookie session,
                           String confirmationBody) {
    }
}
