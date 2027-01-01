package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.time.BusinessTime;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.application.member.MemberWithdrawal;
import com.example.application.member.MemberWithdrawalResult;
import com.example.application.member.MemberRegistration;
import com.example.application.member.RegistrationResult;
import com.example.application.outbound.OutboundMailPayload;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.member.RegistrationInput;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.beans.factory.annotation.Autowired;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21004")
@Tag("REQ-22004")
@DisplayName("退会の画面と処理（SC-13）")
class MemberWithdrawalFlowTest extends LoginWebTestSupport {

    private static final String PASSWORD = "Passw0rd!";
    private static final String PATH = "/members/withdrawal";
    private static final Pattern RECEIPT = Pattern.compile("name=\"_receiptToken\" value=\"([^\"]+)\"");
    private static final String RESERVATION_NO_DIGITS = "23456789";
    private static final AtomicLong RESERVATION_SEQUENCE = new AtomicLong();

    @Autowired MemberWithdrawal withdrawal;
    @Autowired MemberRegistration registration;
    @Autowired OutboundRequestStore outboundRequests;
    @Autowired TransactionBoundary tx;
    @Autowired RowLocker locker;

    private record WithdrawalVisit(Cookie session, String csrf, String receiptToken) {
    }

    private String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private Cookie loginExistingMember(String address) throws Exception {
        Visit visit = open(PATH);
        return mvc.perform(login(visit, address, PASSWORD)).andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getCookie(VisitorSession.COOKIE_NAME);
    }

    private static String reservationNo() {
        long n = RESERVATION_SEQUENCE.incrementAndGet();
        StringBuilder suffix = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            suffix.append(RESERVATION_NO_DIGITS.charAt((int) (n % 8)));
            n /= 8;
        }
        return "ABCDEFGH" + suffix;
    }

    private WithdrawalVisit openWithdrawal(Cookie session) throws Exception {
        MvcResult result = mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk()).andReturn();
        return new WithdrawalVisit(session, csrf(result), withdrawalReceiptToken(result));
    }

    private MvcResult submit(WithdrawalVisit visit, boolean confirmed, String currentPassword) throws Exception {
        var request = post(PATH).cookie(visit.session()).param("_csrf", visit.csrf())
            .param("_receiptToken", visit.receiptToken());
        if (confirmed) {
            request.param("confirmed", "true");
        }
        if (currentPassword != null) {
            request.param("currentPassword", currentPassword);
        }
        return mvc.perform(request).andReturn();
    }

    private static String withdrawalReceiptToken(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        int formStart = body.indexOf("action=\"" + PATH + "\"");
        int formEnd = body.indexOf("</form>", formStart);
        Matcher matcher = RECEIPT.matcher(body.substring(formStart, formEnd));
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private long createReservation(long memberId, LocalDate departureDate, String tourName) {
        long tourId = jdbc.queryForObject("""
            INSERT INTO tour (tour_name, destination, days, tour_type, itinerary, inclusions, created_by, updated_by)
            VALUES (?, '京都府', 2, 'OVERNIGHT', '清水寺', '宿泊', 'withdrawal-test', 'withdrawal-test')
            RETURNING tour_id
            """, Long.class, tourName);
        long departureId = jdbc.queryForObject("""
            INSERT INTO departure (tour_id, departure_date, capacity, remaining_seats, adult_price, child_price,
                min_participants, created_by, updated_by)
            VALUES (?, ?, 20, 20, 30000, 20000, 10, 'withdrawal-test', 'withdrawal-test')
            RETURNING departure_id
            """, Long.class, tourId, departureDate);
        return jdbc.queryForObject("""
            INSERT INTO reservation (reservation_no, member_id, departure_id, adult_count, child_count,
                infant_count, total_price, exclusive_price, tax_amount, tax_rate,
                contact_phone, contact_email, payment_method, created_by, updated_by)
            VALUES (?, ?, ?, 1, 0, 0, 30000, 30000, 0, 0, '0312345678', 'contact@example.com', 'CARD',
                'withdrawal-test', 'withdrawal-test')
            RETURNING reservation_id
            """, Long.class, reservationNo(), memberId, departureId);
    }

    private long createDeparture(LocalDate departureDate, String tourName) {
        long tourId = jdbc.queryForObject("""
            INSERT INTO tour (tour_name, destination, days, tour_type, itinerary, inclusions, created_by, updated_by)
            VALUES (?, '京都府', 2, 'OVERNIGHT', '清水寺', '宿泊', 'withdrawal-test', 'withdrawal-test')
            RETURNING tour_id
            """, Long.class, tourName);
        return jdbc.queryForObject("""
            INSERT INTO departure (tour_id, departure_date, capacity, remaining_seats, adult_price, child_price,
                min_participants, created_by, updated_by)
            VALUES (?, ?, 20, 20, 30000, 20000, 10, 'withdrawal-test', 'withdrawal-test')
            RETURNING departure_id
            """, Long.class, tourId, departureDate);
    }

    private void book(long memberId, long departureId) {
        jdbc.update("""
            INSERT INTO reservation (reservation_no, member_id, departure_id, adult_count, child_count,
                infant_count, total_price, exclusive_price, tax_amount, tax_rate,
                contact_phone, contact_email, payment_method, created_by, updated_by)
            VALUES (?, ?, ?, 1, 0, 0, 30000, 30000, 0, 0, '0312345678', 'contact@example.com', 'CARD',
                'withdrawal-test', 'withdrawal-test')
            """, reservationNo(), memberId, departureId);
    }

    private void cancelReservation(long reservationId) {
        jdbc.update("""
            UPDATE reservation
            SET status = 'RESERVATION_CANCELLED', cancel_reason = 'CUSTOMER_CANCEL',
                cancel_fee = 0, cancelled_at = clock_timestamp(), cancelled_by = 'withdrawal-test'
            WHERE reservation_id = ?
            """, reservationId);
    }

    @Test
    @Tag("S-26-004/D-15001/1")
    @Tag("S-26-004/D-15003/1")
    @DisplayName("出発日前の未取消予約を表示して退会を拒否する")
    void showsAndRejectsFutureReservation() throws Exception {
        String address = email("future");
        long memberId = register(address, PASSWORD);
        long reservationId = createReservation(memberId, BusinessTime.today(java.time.Clock.systemUTC()).plusDays(2),
            "退会不可ツアー");
        String reservationNo = jdbc.queryForObject(
            "SELECT reservation_no FROM reservation WHERE reservation_id = ?", String.class, reservationId);
        Cookie session = loginExistingMember(address);

        MvcResult page = mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk()).andReturn();
        assertThat(page.getResponse().getContentAsString())
            .contains("退会不可ツアー", reservationNo, "disabled", "name=\"confirmed\"",
                "id=\"currentPassword\"", "name=\"currentPassword\"", "required");
        MvcResult rejected = submit(new WithdrawalVisit(session, csrf(page), withdrawalReceiptToken(page)), true,
            PASSWORD);

        assertThat(rejected.getResponse().getStatus()).isEqualTo(200);
        assertThat(rejected.getResponse().getContentAsString()).contains("退会できない予約", reservationNo);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE member_id = ?", Integer.class, memberId))
            .isEqualTo(1);
        assertThat(sessionStatus(session.getValue())).isEqualTo("ACTIVE");
    }

    @Test
    @Tag("S-26-004/D-15001/4")
    @DisplayName("未確認・未入力・不一致・前後空白付きのパスワードでは退会せずセッションを維持する")
    void rejectsUnconfirmedAndInvalidCurrentPasswords() throws Exception {
        String address = email("invalid");
        long memberId = register(address, PASSWORD);
        Cookie session = loginExistingMember(address);

        for (var attempt : java.util.List.of(
            new Attempt(false, PASSWORD),
            new Attempt(true, null),
            new Attempt(true, "Wrongpass1"),
            new Attempt(true, " " + PASSWORD + " "))) {
            WithdrawalVisit visit = openWithdrawal(session);
            MvcResult rejected = submit(visit, attempt.confirmed(), attempt.password());
            assertThat(rejected.getResponse().getStatus()).isEqualTo(200);
            assertThat(rejected.getResponse().getContentAsString()).contains("退会確認にチェックし");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE member_id = ?", Integer.class, memberId))
                .isEqualTo(1);
            assertThat(sessionStatus(session.getValue())).isEqualTo("ACTIVE");
        }
    }

    private record Attempt(boolean confirmed, String password) {
    }

    @Test
    @Tag("S-26-004/D-15003/1")
    @Tag("S-26-004/D-15003/2")
    @DisplayName("出発日前日・当日は退会でき、翌日の予約は取消済みの場合だけ退会できる")
    void allowsDepartedTodayAndCancelledFutureReservations() throws Exception {
        String address = email("boundary");
        long memberId = register(address, PASSWORD);
        LocalDate today = BusinessTime.today(java.time.Clock.systemUTC());
        long yesterday = createReservation(memberId, today.minusDays(1), "前日ツアー");
        long sameDay = createReservation(memberId, today, "当日ツアー");
        long cancelledFuture = createReservation(memberId, today.plusDays(1), "取消済ツアー");
        cancelReservation(cancelledFuture);
        Cookie session = loginExistingMember(address);

        WithdrawalVisit visit = openWithdrawal(session);
        assertThat(submit(visit, true, PASSWORD).getResponse().getHeader("Location"))
            .isEqualTo(PATH + "/complete");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE member_id = ?", Integer.class, memberId))
            .isZero();
        assertThat(jdbc.queryForObject("SELECT member_id FROM reservation WHERE reservation_id = ?",
            Long.class, yesterday)).isNull();
        assertThat(jdbc.queryForObject("SELECT member_id FROM reservation WHERE reservation_id = ?",
            Long.class, sameDay)).isNull();

        String tomorrowAddress = email("tomorrow");
        long tomorrowMember = register(tomorrowAddress, PASSWORD);
        createReservation(tomorrowMember, today.plusDays(1), "翌日ツアー");
        Cookie tomorrowSession = loginExistingMember(tomorrowAddress);
        MvcResult tomorrowPage = mvc.perform(get(PATH).cookie(tomorrowSession)).andExpect(status().isOk())
            .andReturn();
        MvcResult tomorrowResult = submit(new WithdrawalVisit(tomorrowSession, csrf(tomorrowPage),
            withdrawalReceiptToken(tomorrowPage)), true, PASSWORD);
        assertThat(tomorrowResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE member_id = ?", Integer.class, tomorrowMember))
            .isEqualTo(1);
    }

    @Test
    @Tag("S-26-004/D-15001/3")
    @Tag("S-26-002/D-15007/1")
    @Tag("S-14-001/D-11011/1")
    @DisplayName("退会で会員と全共有セッションを削除・終了し、予約と参加者を保持して再ログインを拒否する")
    void withdrawsAccountEndsAllSessionsAndRetainsReservationHistory() throws Exception {
        String address = email("success");
        long memberId = register(address, PASSWORD);
        long reservationId = createReservation(memberId, BusinessTime.today(java.time.Clock.systemUTC()).minusDays(2),
            "予約履歴ツアー");
        jdbc.update("""
            INSERT INTO participant (reservation_id, display_order, last_name, first_name, last_name_kana,
                first_name_kana, gender, birth_date, participant_type, created_by, updated_by)
            VALUES (?, 1, '山田', '花子', 'ヤマダ', 'ハナコ', 'FEMALE', '1990-05-05', 'ADULT',
                'withdrawal-test', 'withdrawal-test')
            """, reservationId);
        Cookie firstSession = loginExistingMember(address);
        Cookie secondSession = loginExistingMember(address);
        String reservationNo = jdbc.queryForObject(
            "SELECT reservation_no FROM reservation WHERE reservation_id = ?", String.class, reservationId);

        MvcResult page = mvc.perform(get(PATH).cookie(firstSession)).andExpect(status().isOk()).andReturn();
        assertThat(page.getResponse().getContentAsString()).contains("山田 太郎", "退会すると会員情報は削除されます");
        MvcResult result = submit(new WithdrawalVisit(firstSession, csrf(page), withdrawalReceiptToken(page)), true,
            PASSWORD);
        assertThat(result.getResponse().getStatus()).isEqualTo(302);
        assertThat(result.getResponse().getHeader("Location")).isEqualTo(PATH + "/complete");
        assertThat(result.getResponse().getCookie(VisitorSession.COOKIE_NAME).getMaxAge()).isZero();
        assertThat(mvc.perform(get(PATH + "/complete")).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString()).contains("退会が完了しました");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE member_id = ?", Integer.class, memberId))
            .isZero();
        assertThat(jdbc.queryForObject("SELECT member_id FROM reservation WHERE reservation_id = ?",
            Long.class, reservationId)).isNull();
        assertThat(jdbc.queryForObject("SELECT reservation_no FROM reservation WHERE reservation_id = ?",
            String.class, reservationId)).isEqualTo(reservationNo);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM participant WHERE reservation_id = ?",
            Integer.class, reservationId)).isEqualTo(1);
        assertThat(sessionStatus(firstSession.getValue())).isEqualTo("ENDED");
        assertThat(sessionStatus(secondSession.getValue())).isEqualTo("ENDED");
        assertThat(sessionEndReason(firstSession.getValue())).isEqualTo("WITHDRAWAL");
        assertThat(sessionEndReason(secondSession.getValue())).isEqualTo("WITHDRAWAL");
        assertThat(mvc.perform(get("/members/profile").cookie(secondSession)).andReturn().getResponse().getHeader(
            "Location")).contains("/login?returnTo=");

        Visit login = open(null);
        assertThat(mvc.perform(login(login, address, PASSWORD)).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString()).contains("メールアドレスまたはパスワードが違います。");
    }

    @Test
    @Tag("S-26-004/D-15001/2")
    @Tag("S-26-002/D-15007/1")
    @DisplayName("予約のない会員は退会でき、退会後のログインを拒否する")
    void withdrawsMemberWithoutReservationAndRejectsLogin() throws Exception {
        String address = email("empty");
        long memberId = register(address, PASSWORD);
        Cookie session = loginExistingMember(address);
        WithdrawalVisit visit = openWithdrawal(session);

        MvcResult result = submit(visit, true, PASSWORD);

        assertThat(result.getResponse().getHeader("Location")).isEqualTo(PATH + "/complete");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE member_id = ?", Integer.class, memberId))
            .isZero();
        Visit login = open(null);
        assertThat(mvc.perform(login(login, address, PASSWORD)).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString()).contains("メールアドレスまたはパスワードが違います。");
    }

    @Test
    @Tag("S-26-004/D-15001/11")
    @Tag("S-26-004/D-15001/12")
    @Tag("S-26-004/D-15001/10")
    @Tag("S-26-004/D-15001/9")
    @DisplayName("会員登録後に完了メールを送って退会すると受付要求を記録し完了要求の個人情報を消す")
    void withdrawalRecordsAcknowledgementAndScrubsSentRegistrationMail() {
        String address = email("withdraw-mail");
        var registered = registration.register(new RegistrationInput("山田", "太郎", "ヤマダ", "タロウ",
            "1980-01-31", "MALE", "100-0001", "東京都千代田区", "03-1234-5678", address,
            PASSWORD, PASSWORD, true, true));
        assertThat(registered).isInstanceOf(RegistrationResult.Registered.class);
        long memberId = ((RegistrationResult.Registered) registered).memberId();
        var sentMailId = ((RegistrationResult.Registered) registered).mailRequestId();

        jdbc.update("""
            UPDATE outbound_request
            SET status = 'DONE', attempt_count = 1, completed_at = clock_timestamp(),
                payload = ?::jsonb
            WHERE request_id = ?
            """, OutboundMailPayload.json("template", "M-00001", "memberId", memberId,
            "to", address, "lastName", "山田", "firstName", "太郎", "email", address), sentMailId);
        var pendingNotice = tx.required(() -> outboundRequests.register(NewOutboundRequest.mail(
            "member-notice:" + memberId + ":test",
            "{\"template\":\"M-00002\",\"memberId\":" + memberId + ",\"to\":\"" + address
                + "\",\"lastName\":\"山田\",\"firstName\":\"太郎\",\"email\":\"" + address + "\"}"),
            Long.toString(memberId)));

        var result = withdrawal.withdraw(memberId, true, PASSWORD);

        assertThat(result.status()).isEqualTo(MemberWithdrawalResult.Status.WITHDRAWN);
        var withdrawalMail = jdbc.queryForMap("SELECT * FROM outbound_request WHERE request_key = ?",
            "member-withdrawn:" + memberId);
        assertThat(withdrawalMail.get("request_type")).isEqualTo("MAIL");
        assertThat(withdrawalMail.get("request_key").toString()).doesNotContain(address);
        if ("DONE".equals(withdrawalMail.get("status"))) {
            assertThat(withdrawalMail.get("payload").toString()).doesNotContain(address);
        } else {
            assertThat(withdrawalMail.get("payload").toString()).contains("\"template\": \"M-00012\"",
                "\"to\": \"" + address + "\"");
        }
        var sentMail = jdbc.queryForMap("SELECT * FROM outbound_request WHERE request_id = ?", sentMailId);
        assertThat(sentMail.toString()).doesNotContain(address, "山田", "太郎");
        assertThat(sentMail.get("status")).isEqualTo("DONE");
        var skippedNotice = jdbc.queryForMap("SELECT * FROM outbound_request WHERE request_id = ?",
            pendingNotice.requestId());
        assertThat(skippedNotice.toString()).doesNotContain(address, "山田", "太郎");
        assertThat(skippedNotice.get("status")).isEqualTo("DONE");
        assertThat(skippedNotice.get("result_code")).isEqualTo("SKIPPED_WITHDRAWN");
    }

    @Test
    @Tag("S-26-004/D-15008/2")
    @DisplayName("実DBで予約成立と退会を競合させ、どちらが先でも予約条件を破らない")
    void serializesReservationAndWithdrawalInEitherOrder() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            long firstMember = register(email("booking-first"), PASSWORD);
            long firstDeparture = createDeparture(BusinessTime.today(java.time.Clock.systemUTC()).plusDays(2),
                "予約先行ツアー");
            CountDownLatch bookingLocked = new CountDownLatch(1);
            CountDownLatch allowBookingCommit = new CountDownLatch(1);
            Future<?> booking = pool.submit(() -> tx.required(() -> {
                new LockSession(locker).lockAll(List.of(new LockKey(LockTarget.MEMBER, firstMember),
                    new LockKey(LockTarget.DEPARTURE, firstDeparture)));
                bookingLocked.countDown();
                await(allowBookingCommit);
                book(firstMember, firstDeparture);
                return null;
            }));
            assertThat(bookingLocked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<MemberWithdrawalResult> blockedWithdrawal =
                pool.submit(() -> withdrawal.withdraw(firstMember, true, PASSWORD));
            Thread.sleep(300);
            assertThat(blockedWithdrawal.isDone()).isFalse();
            allowBookingCommit.countDown();
            booking.get(10, TimeUnit.SECONDS);
            assertThat(blockedWithdrawal.get(10, TimeUnit.SECONDS).status())
                .isEqualTo(MemberWithdrawalResult.Status.BLOCKED);

            long secondMember = register(email("withdrawal-first"), PASSWORD);
            long secondDeparture = createDeparture(BusinessTime.today(java.time.Clock.systemUTC()).plusDays(2),
                "退会先行ツアー");
            CountDownLatch deletedUncommitted = new CountDownLatch(1);
            CountDownLatch allowWithdrawalCommit = new CountDownLatch(1);
            Future<?> deletion = pool.submit(() -> tx.required(() -> {
                assertThat(locker.lock(new LockKey(LockTarget.MEMBER, secondMember))).isTrue();
                assertThat(withdrawal.withdraw(secondMember, true, PASSWORD).status())
                    .isEqualTo(MemberWithdrawalResult.Status.WITHDRAWN);
                deletedUncommitted.countDown();
                await(allowWithdrawalCommit);
                return null;
            }));
            assertThat(deletedUncommitted.await(10, TimeUnit.SECONDS)).isTrue();
            CountDownLatch bookingAttempting = new CountDownLatch(1);
            Future<Boolean> rejectedBooking = pool.submit(() -> {
                bookingAttempting.countDown();
                return tx.required(() -> {
                    if (!locker.lock(new LockKey(LockTarget.MEMBER, secondMember))) {
                        return false;
                    }
                    new LockSession(locker).lock(new LockKey(LockTarget.DEPARTURE, secondDeparture));
                    book(secondMember, secondDeparture);
                    return true;
                });
            });
            assertThat(bookingAttempting.await(10, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(300);
            assertThat(rejectedBooking.isDone()).isFalse();
            allowWithdrawalCommit.countDown();
            deletion.get(10, TimeUnit.SECONDS);
            assertThat(rejectedBooking.get(10, TimeUnit.SECONDS)).isFalse();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE member_id = ?",
                Integer.class, secondMember)).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("競合テストの待機がタイムアウトしました");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
