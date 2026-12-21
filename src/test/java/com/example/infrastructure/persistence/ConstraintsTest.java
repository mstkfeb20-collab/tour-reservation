package com.example.infrastructure.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** DDL の制約（一意・外部キー・CHECK・部分一意索引）が、実際の PostgreSQL で効くこと（作業一覧 S-16 の D-05015）。 */
@DisplayName("制約がデータベースで効く")
class ConstraintsTest extends PostgresTestBase {

    private Long nullableLong(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Nested
    @DisplayName("会員（S-16-001）")
    class Member {
        @Test
        @DisplayName("同じメールアドレスの会員は2人作れない")
        void duplicateEmail() {
            members.saveAndFlush(member().email("dup@example.com").build());
            assertViolates("uq_member_email", () -> members.saveAndFlush(member().email("dup@example.com").build()));
        }

        @Test
        @DisplayName("メールアドレスで会員を引ける")
        void findByEmail() {
            members.saveAndFlush(member().email("find@example.com").build());
            assertThat(members.findByEmail("find@example.com")).isPresent();
        }

        @Test
        @DisplayName("性別・郵便番号・電話番号・状態・失敗回数の範囲を外れると拒まれる")
        void checks() {
            assertViolates("ck_member_gender", () -> members.saveAndFlush(member().gender("X").build()));
        }

        @Test
        void postalCode() {
            assertViolates("ck_member_postal_code", () -> members.saveAndFlush(member().postalCode("100-001").build()));
        }

        @Test
        void phone() {
            assertViolates("ck_member_phone", () -> members.saveAndFlush(member().phone("03-12345678").build()));
        }

        @Test
        void status() {
            assertViolates("ck_member_status", () -> members.saveAndFlush(member().status("WITHDRAWN").build()));
        }

        @Test
        void failedLoginCount() {
            assertViolates("ck_member_failed_login_count",
                () -> members.saveAndFlush(member().failedLoginCount((short) -1).build()));
        }
    }

    @Nested
    @DisplayName("ツアー・出発日（S-16-002・003）")
    class TourAndDeparture {
        @Test
        @DisplayName("日数1未満・不明なツアー区分は拒まれる")
        void tourChecks() {
            assertViolates("ck_tour_days", () -> tours.saveAndFlush(tour().days((short) 0).build()));
        }

        @Test
        void tourType() {
            assertViolates("ck_tour_type", () -> tours.saveAndFlush(tour().tourType("X").build()));
        }

        @Test
        @DisplayName("存在しないツアーの出発日は作れない")
        void departureNeedsTour() {
            assertViolates("fk_departure_tour", () -> departures.saveAndFlush(departure(-1).build()));
        }

        @Test
        @DisplayName("出発日が残るツアーは削除できない")
        void tourDeleteRestricted() {
            long tourId = tours.saveAndFlush(tour().build()).getTourId();
            departures.saveAndFlush(departure(tourId).build());
            assertViolates("fk_departure_tour", () -> jdbc.update("DELETE FROM tour WHERE tour_id = ?", tourId));
        }

        @Test
        @DisplayName("残席は定員を超えられず、マイナスにもならない")
        void remainingSeats() {
            long tourId = tours.saveAndFlush(tour().build()).getTourId();
            assertViolates("ck_departure_remaining_seats",
                () -> departures.saveAndFlush(departure(tourId).remainingSeats((short) 21).build()));
        }

        @Test
        void remainingSeatsNegative() {
            long tourId = tours.saveAndFlush(tour().build()).getTourId();
            DepartureEntity saved = departures.saveAndFlush(departure(tourId).build());
            assertViolates("ck_departure_remaining_seats",
                () -> jdbc.update("UPDATE departure SET remaining_seats = remaining_seats - 21 WHERE departure_id = ?",
                    saved.getDepartureId()));
        }

        @Test
        @DisplayName("最少催行人数は定員以下")
        void minParticipants() {
            long tourId = tours.saveAndFlush(tour().build()).getTourId();
            assertViolates("ck_departure_min_participants",
                () -> departures.saveAndFlush(departure(tourId).minParticipants((short) 21).build()));
        }

        @Test
        void departureStatus() {
            long tourId = tours.saveAndFlush(tour().build()).getTourId();
            assertViolates("ck_departure_status", () -> departures.saveAndFlush(departure(tourId).status("X").build()));
        }
    }

    @Nested
    @DisplayName("予約・参加者（S-16-004・005）")
    class ReservationAndParticipant {
        @Test
        @DisplayName("予約番号は一意")
        void duplicateNo() {
            long departureId = savedDeparture();
            reservations.saveAndFlush(reservation(null, departureId).reservationNo("ABCDEFGH2222").build());
            assertViolates("uq_reservation_no", () -> reservations
                .saveAndFlush(reservation(null, departureId).reservationNo("ABCDEFGH2222").build()));
        }

        @Test
        @Tag("S-14-001/D-11003/1")
        @DisplayName("予約番号を知っていても本人以外と未認証では参照できない")
        void findByNo() {
            long owner = savedMember();
            long other = savedMember();
            long departure = savedDeparture();
            reservations.saveAndFlush(reservation(owner, departure).reservationNo("ABCDEFGH3333").build());
            reservations.saveAndFlush(reservation(null, departure).reservationNo("ABCDEFGH4444").build());
            assertThat(reservations.findByReservationNoAndMemberId("ABCDEFGH3333", owner)).isPresent();
            assertThat(reservations.findByReservationNoAndMemberId("ABCDEFGH3333", other)).isEmpty();
            assertThat(reservations.findByReservationNoAndMemberId("ABCDEFGH3333", null)).isEmpty();
            assertThat(reservations.findByReservationNoAndMemberId("ABCDEFGH4444", null)).isEmpty();
        }

        @Test
        @DisplayName("予約番号に使えない文字（O・I・L・0・1）は拒まれる")
        void noFormat() {
            assertViolates("ck_reservation_no_format", () -> reservations
                .saveAndFlush(reservation(null, savedDeparture()).reservationNo("ABCDEFGH0000").build()));
        }

        @Test
        @DisplayName("存在しない出発日・会員の予約は作れない")
        void foreignKeys() {
            assertViolates("fk_reservation_departure", () -> reservations.saveAndFlush(reservation(null, -1).build()));
        }

        @Test
        void unknownMember() {
            assertViolates("fk_reservation_member",
                () -> reservations.saveAndFlush(reservation(-1L, savedDeparture()).build()));
        }

        @Test
        @DisplayName("会員の退会（物理削除）で予約の会員IDは空になり、予約は残る")
        void memberDeleteSetsNull() {
            long memberId = savedMember();
            long reservationId = savedReservation(memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
            assertThat(nullableLong("SELECT member_id FROM reservation WHERE reservation_id = ?", reservationId)).isNull();
            assertThat(reservations.existsById(reservationId)).isTrue();
        }

        @Test
        @DisplayName("予約が残る出発日は削除できない")
        void departureDeleteRestricted() {
            long departureId = savedDeparture();
            reservations.saveAndFlush(reservation(null, departureId).build());
            assertViolates("fk_reservation_departure",
                () -> jdbc.update("DELETE FROM departure WHERE departure_id = ?", departureId));
        }

        @Test
        @DisplayName("大人1〜9人、大人と子供で9人以下、幼児は大人以下")
        void counts() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_adult_count",
                () -> reservations.saveAndFlush(reservation(null, departureId).adultCount((short) 0).build()));
        }

        @Test
        void childCount() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_child_count", () -> reservations
                .saveAndFlush(reservation(null, departureId).adultCount((short) 5).childCount((short) 5).build()));
        }

        @Test
        void infantCount() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_infant_count", () -> reservations
                .saveAndFlush(reservation(null, departureId).adultCount((short) 1).infantCount((short) 2).build()));
        }

        @Test
        @DisplayName("取消理由は取消済のときだけ入る")
        void cancelSet() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_cancel_set", () -> reservations
                .saveAndFlush(reservation(null, departureId).cancelReason("CUSTOMER_CANCEL").build()));
        }

        @Test
        void cancelledNeedsReason() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_cancel_set", () -> reservations
                .saveAndFlush(reservation(null, departureId).status("RESERVATION_CANCELLED").build()));
        }

        @Test
        @DisplayName("支払期限は振込のときだけ入る")
        void dueDate() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_due_date",
                () -> reservations.saveAndFlush(reservation(null, departureId).paymentDueDate(null).build()));
        }

        @Test
        void dueDateForCard() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_due_date",
                () -> reservations.saveAndFlush(reservation(null, departureId).paymentMethod("CARD").build()));
        }

        @Test
        @DisplayName("参加者の表示順は予約内で一意で、1〜18")
        void participantOrder() {
            long reservationId = savedReservation(null);
            participants.saveAndFlush(participant(reservationId, 1).build());
            assertViolates("uq_participant_order",
                () -> participants.saveAndFlush(participant(reservationId, 1).build()));
        }

        @Test
        void participantOrderRange() {
            long reservationId = savedReservation(null);
            assertViolates("ck_participant_order",
                () -> participants.saveAndFlush(participant(reservationId, 19).build()));
        }

        @Test
        @DisplayName("参加者は表示順に取得できる")
        void participantsInOrder() {
            long reservationId = savedReservation(null);
            participants.saveAndFlush(participant(reservationId, 2).build());
            participants.saveAndFlush(participant(reservationId, 1).build());
            assertThat(participants.findByReservationIdOrderByDisplayOrder(reservationId))
                .extracting(ParticipantEntity::getDisplayOrder).containsExactly((short) 1, (short) 2);
        }

        @Test
        @DisplayName("参加者が残る予約は削除できない")
        void reservationDeleteRestricted() {
            long reservationId = savedReservation(null);
            participants.saveAndFlush(participant(reservationId, 1).build());
            assertViolates("fk_participant_reservation",
                () -> jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", reservationId));
        }

        @Test
        void participantType() {
            long reservationId = savedReservation(null);
            assertViolates("ck_participant_type", () -> participants
                .saveAndFlush(participant(reservationId, 1).participantType("X").build()));
        }
    }

    @Nested
    @DisplayName("支払・返金・請求・入金明細（S-16-006〜009）")
    class Money {
        @Test
        @DisplayName("カード払いのときだけ決済注文番号を持つ")
        void cardNeedsOrder() {
            long reservationId = savedReservation(null);
            assertViolates("ck_payment_card_order", () -> payments
                .saveAndFlush(bankTransferPayment(reservationId).paymentMethod("CARD").build()));
        }

        @Test
        void transferWithOrder() {
            long reservationId = savedReservation(null);
            String orderNo = paymentOrders.saveAndFlush(paymentOrder().build()).getPaymentOrderNo();
            assertViolates("ck_payment_card_order",
                () -> payments.saveAndFlush(bankTransferPayment(reservationId).paymentOrderNo(orderNo).build()));
        }

        @Test
        @DisplayName("存在しない決済注文のカード支払は作れない")
        void unknownOrder() {
            long reservationId = savedReservation(null);
            assertViolates("fk_payment_order", () -> payments.saveAndFlush(
                bankTransferPayment(reservationId).paymentMethod("CARD").paymentOrderNo("none").build()));
        }

        @Test
        @DisplayName("入金済みの額の累計は未入金のまま増やせ、マイナスにはならない")
        void paidAmount() {
            long reservationId = savedReservation(null);
            PaymentEntity saved = payments.saveAndFlush(bankTransferPayment(reservationId).paidAmount(30000).build());
            assertThat(saved.getStatus()).isEqualTo("UNPAID");
            assertViolates("ck_payment_paid_amount", () -> payments
                .saveAndFlush(bankTransferPayment(reservationId).paidAmount(-1).build()));
        }

        @Test
        void paymentStatus() {
            long reservationId = savedReservation(null);
            assertViolates("ck_payment_status",
                () -> payments.saveAndFlush(bankTransferPayment(reservationId).status("X").build()));
        }

        @Test
        @DisplayName("支払が残る予約は削除できない")
        void reservationDeleteRestricted() {
            long reservationId = savedReservation(null);
            payments.saveAndFlush(bankTransferPayment(reservationId).build());
            assertViolates("fk_payment_reservation",
                () -> jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", reservationId));
        }

        private long savedPayment() {
            return payments.saveAndFlush(bankTransferPayment(savedReservation(null)).build()).getPaymentId();
        }

        private RefundEntity.RefundEntityBuilder refund(long paymentId) {
            return RefundEntity.builder().paymentId(paymentId).amount(1000).reason("OVERPAYMENT")
                .audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("返金額は正の値")
        void refundAmount() {
            long paymentId = savedPayment();
            assertViolates("ck_refund_amount", () -> refunds.saveAndFlush(refund(paymentId).amount(0).build()));
        }

        @Test
        @DisplayName("返金済のときだけ完了日時が入る")
        void refundCompleted() {
            long paymentId = savedPayment();
            assertViolates("ck_refund_completed",
                () -> refunds.saveAndFlush(refund(paymentId).status("REFUNDED").build()));
        }

        @Test
        void refundNotCompletedHasTime() {
            long paymentId = savedPayment();
            assertViolates("ck_refund_completed",
                () -> refunds.saveAndFlush(refund(paymentId).completedAt(Instant.now()).build()));
        }

        @Test
        void refundReason() {
            long paymentId = savedPayment();
            assertViolates("ck_refund_reason", () -> refunds.saveAndFlush(refund(paymentId).reason("X").build()));
        }

        @Test
        @DisplayName("返金が残る支払は削除できない")
        void paymentDeleteRestricted() {
            long paymentId = savedPayment();
            refunds.saveAndFlush(refund(paymentId).build());
            assertViolates("fk_refund_payment", () -> jdbc.update("DELETE FROM payment WHERE payment_id = ?", paymentId));
        }

        @Test
        @DisplayName("請求額は正の値で、請求理由は決められた値")
        void claimChecks() {
            long reservationId = savedReservation(null);
            assertViolates("ck_claim_amount", () -> claims.saveAndFlush(ClaimEntity.builder()
                .reservationId(reservationId).amount(0).reason("UNPAID_CANCEL").audit(Audit.by(ACTOR)).build()));
        }

        @Test
        void claimReason() {
            long reservationId = savedReservation(null);
            assertViolates("ck_claim_reason", () -> claims.saveAndFlush(ClaimEntity.builder()
                .reservationId(reservationId).amount(1).reason("X").audit(Audit.by(ACTOR)).build()));
        }

        private BankDepositEntity.BankDepositEntityBuilder deposit(String inquiryNo) {
            return BankDepositEntity.builder().inquiryNo(inquiryNo).depositDate(LocalDate.of(2027, 3, 1))
                .accountNumber("1234567890").amount(1000L).remitterName("ヤマダ").matchResult("MATCHED")
                .importJobId("J110").audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("同じ明細（入金日・入金先口座番号・照会番号が同じ）は再取込できない")
        void duplicateInquiryNo() {
            bankDeposits.saveAndFlush(deposit("INQ-1").build());
            assertViolates("uq_bank_deposit_detail", () -> bankDeposits.saveAndFlush(deposit("INQ-1").build()));
        }

        @Test
        @DisplayName("同じ照会番号でも、入金日か入金先口座番号が違えば別の明細として取り込める（S-24-002/D-06006/2）")
        void sameInquiryNoOtherDetail() {
            bankDeposits.saveAndFlush(deposit("INQ-3").build());
            bankDeposits.saveAndFlush(deposit("INQ-3").depositDate(LocalDate.of(2027, 3, 2)).build());
            bankDeposits.saveAndFlush(deposit("INQ-3").accountNumber("1234567891").build());
            assertThat(bankDeposits.count()).isGreaterThanOrEqualTo(3);
        }

        @Test
        void depositByInquiryNo() {
            bankDeposits.saveAndFlush(deposit("INQ-2").build());
            assertThat(bankDeposits.findByDepositDateAndAccountNumberAndInquiryNo(
                LocalDate.of(2027, 3, 1), "1234567890", "INQ-2")).isPresent();
        }

        @Test
        @DisplayName("予約につながらない入金明細も記録でき、振込金額は正の値")
        void depositWithoutReservation() {
            assertThat(bankDeposits.saveAndFlush(deposit("INQ-3").build()).getReservationId()).isNull();
            assertViolates("ck_bank_deposit_amount",
                () -> bankDeposits.saveAndFlush(deposit("INQ-4").amount(0L).build()));
        }

        @Test
        void depositMatchResult() {
            assertViolates("ck_bank_deposit_match_result",
                () -> bankDeposits.saveAndFlush(deposit("INQ-5").matchResult("X").build()));
        }

        @Test
        void depositUnknownReservation() {
            assertViolates("fk_bank_deposit_reservation",
                () -> bankDeposits.saveAndFlush(deposit("INQ-6").reservationId(-1L).build()));
        }
    }

    @Nested
    @DisplayName("手配連携・振込口座・口座割当（S-16-010・011・015）")
    class Arrangement {
        private ArrangementEntity.ArrangementEntityBuilder arrangement(long departureId, Long reservationId, String op) {
            return ArrangementEntity.builder().arrangementNo(UUID.randomUUID()).departureId(departureId)
                .reservationId(reservationId).operation(op).occurredAt(Instant.now()).audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("名簿は予約を持たず、追加・取消は予約を持つ")
        void target() {
            long departureId = savedDeparture();
            long reservationId = savedReservation(null);
            assertViolates("ck_arrangement_target",
                () -> arrangements.saveAndFlush(arrangement(departureId, reservationId, "ROSTER").build()));
        }

        @Test
        void addNeedsReservation() {
            long departureId = savedDeparture();
            assertViolates("ck_arrangement_target",
                () -> arrangements.saveAndFlush(arrangement(departureId, null, "ADD").build()));
        }

        @Test
        @DisplayName("名簿は出発日につき1件")
        void oneRoster() {
            long departureId = savedDeparture();
            arrangements.saveAndFlush(arrangement(departureId, null, "ROSTER").build());
            assertViolates("uq_arrangement_roster",
                () -> arrangements.saveAndFlush(arrangement(departureId, null, "ROSTER").build()));
        }

        @Test
        @DisplayName("同じ予約の追加・取消は1件ずつ")
        void oneOperationPerReservation() {
            long departureId = savedDeparture();
            long reservationId = savedReservation(null);
            arrangements.saveAndFlush(arrangement(departureId, reservationId, "ADD").build());
            arrangements.saveAndFlush(arrangement(departureId, reservationId, "CANCEL").build());
            assertViolates("uq_arrangement_reservation_operation",
                () -> arrangements.saveAndFlush(arrangement(departureId, reservationId, "ADD").build()));
        }

        @Test
        @DisplayName("連携番号は一意で、連携番号から引ける")
        void duplicateNo() {
            long departureId = savedDeparture();
            UUID no = UUID.randomUUID();
            arrangements.saveAndFlush(arrangement(departureId, null, "ROSTER").arrangementNo(no).build());
            assertThat(arrangements.findByArrangementNo(no)).isPresent();
            long other = savedDeparture();
            assertViolates("uq_arrangement_no", () -> arrangements
                .saveAndFlush(arrangement(other, null, "ROSTER").arrangementNo(no).build()));
        }

        @Test
        @DisplayName("先行連携の削除で、後続連携の先行連携IDは空になる")
        void precedingSetNull() {
            long departureId = savedDeparture();
            long reservationId = savedReservation(null);
            long roster = arrangements.saveAndFlush(arrangement(departureId, null, "ROSTER").build()).getArrangementId();
            long add = arrangements.saveAndFlush(arrangement(departureId, reservationId, "ADD")
                .precedingArrangementId(roster).build()).getArrangementId();
            jdbc.update("DELETE FROM arrangement WHERE arrangement_id = ?", roster);
            assertThat(nullableLong("SELECT preceding_arrangement_id FROM arrangement WHERE arrangement_id = ?", add))
                .isNull();
        }

        @Test
        @DisplayName("手配連携が残る出発日は削除できない")
        void departureDeleteRestricted() {
            long departureId = savedDeparture();
            arrangements.saveAndFlush(arrangement(departureId, null, "ROSTER").build());
            assertViolates("fk_arrangement_departure",
                () -> jdbc.update("DELETE FROM departure WHERE departure_id = ?", departureId));
        }

        @Test
        @DisplayName("振込口座の番号は一意で、半角数字だけ")
        void accountNumber() {
            virtualAccounts.saveAndFlush(virtualAccount().accountNumber("111").build());
            assertViolates("uq_virtual_account_number",
                () -> virtualAccounts.saveAndFlush(virtualAccount().accountNumber("111").build()));
        }

        @Test
        void accountNumberFormat() {
            assertViolates("ck_virtual_account_number",
                () -> virtualAccounts.saveAndFlush(virtualAccount().accountNumber("12-3").build()));
        }

        @Test
        @DisplayName("空き口座は予約を持たず、使い回し待ちは解除日を持つ")
        void accountState() {
            long reservationId = savedReservation(null);
            assertViolates("ck_virtual_account_state",
                () -> virtualAccounts.saveAndFlush(virtualAccount().reservationId(reservationId).build()));
        }

        @Test
        void reusePendingNeedsReleasedOn() {
            assertViolates("ck_virtual_account_state",
                () -> virtualAccounts.saveAndFlush(virtualAccount().status("REUSE_PENDING").build()));
        }

        @Test
        @DisplayName("1つの予約に使用中の口座は1つ")
        void oneAssignedPerReservation() {
            long reservationId = savedReservation(null);
            virtualAccounts.saveAndFlush(virtualAccount().status("ASSIGNED").reservationId(reservationId).build());
            assertViolates("uq_virtual_account_assigned_reservation", () -> virtualAccounts
                .saveAndFlush(virtualAccount().status("ASSIGNED").reservationId(reservationId).build()));
        }

        @Test
        @DisplayName("予約の削除で振込口座の予約IDは空になる")
        void accountReservationSetNull() {
            long reservationId = savedReservation(null);
            long accountId = virtualAccounts.saveAndFlush(
                virtualAccount().status("ASSIGNED").reservationId(reservationId).build()).getVirtualAccountId();
            jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", reservationId);
            assertThat(nullableLong("SELECT reservation_id FROM virtual_account WHERE virtual_account_id = ?", accountId))
                .isNull();
        }

        private AccountAssignmentEntity.AccountAssignmentEntityBuilder assignment(long accountId, long reservationId) {
            return AccountAssignmentEntity.builder().virtualAccountId(accountId).reservationId(reservationId)
                .assignedAt(Instant.now()).audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("口座につき現行の割当（解除日が空）は1件まで。解除後は再割当できる")
        void oneCurrentAssignment() {
            long accountId = virtualAccounts.saveAndFlush(virtualAccount().build()).getVirtualAccountId();
            long first = savedReservation(null);
            long second = savedReservation(null);
            AccountAssignmentEntity current = accountAssignments.saveAndFlush(assignment(accountId, first).build());
            assertViolates("uq_account_assignment_current",
                () -> accountAssignments.saveAndFlush(assignment(accountId, second).build()));
        }

        @Test
        @DisplayName("解放後は同じ口座を別の予約に割り当てられる")
        void reassignAfterRelease() {
            long accountId = virtualAccounts.saveAndFlush(virtualAccount().build()).getVirtualAccountId();
            long first = savedReservation(null);
            long second = savedReservation(null);
            AccountAssignmentEntity current = accountAssignments.saveAndFlush(assignment(accountId, first).build());
            jdbc.update("UPDATE account_assignment SET released_on = ? WHERE account_assignment_id = ?",
                LocalDate.of(2027, 1, 1), current.getAccountAssignmentId());
            accountAssignments.saveAndFlush(assignment(accountId, second).build());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM account_assignment WHERE virtual_account_id = ?",
                Long.class, accountId)).isEqualTo(2L);
        }

        @Test
        @DisplayName("履歴が残る予約・口座は削除できない")
        void assignmentRestricted() {
            long accountId = virtualAccounts.saveAndFlush(virtualAccount().build()).getVirtualAccountId();
            long reservationId = savedReservation(null);
            accountAssignments.saveAndFlush(assignment(accountId, reservationId).build());
            assertViolates("fk_account_assignment_reservation",
                () -> jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", reservationId));
        }

        @Test
        void assignmentAccountRestricted() {
            long accountId = virtualAccounts.saveAndFlush(virtualAccount().build()).getVirtualAccountId();
            accountAssignments.saveAndFlush(assignment(accountId, savedReservation(null)).build());
            assertViolates("fk_account_assignment_account",
                () -> jdbc.update("DELETE FROM virtual_account WHERE virtual_account_id = ?", accountId));
        }
    }

    @Nested
    @DisplayName("仮押さえ・決済注文・共有セッション（S-16-012・013・019）")
    class HoldAndSession {
        private AppSessionEntity.AppSessionEntityBuilder session(String hash) {
            return AppSessionEntity.builder().sessionHash(hash).audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("有効な仮押さえは会員につき1件。解放後は再び取得できる")
        void oneActivePerMember() {
            long memberId = savedMember();
            long departureId = savedDeparture();
            holds.saveAndFlush(hold(memberId, departureId).build());
            assertViolates("uq_reservation_hold_active_member",
                () -> holds.saveAndFlush(hold(memberId, departureId).build()));
        }

        @Test
        @DisplayName("解放後は同じ会員が再び仮押さえできる")
        void reholdAfterRelease() {
            long memberId = savedMember();
            long departureId = savedDeparture();
            ReservationHoldEntity first = holds.saveAndFlush(hold(memberId, departureId).build());
            jdbc.update("UPDATE reservation_hold SET status = 'RELEASED', ended_at = now() WHERE reservation_hold_id = ?",
                first.getReservationHoldId());
            holds.saveAndFlush(hold(memberId, departureId).build());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_hold WHERE member_id = ?",
                Long.class, memberId)).isEqualTo(2L);
        }

        @Test
        @DisplayName("席数は大人1以上、合計9以下")
        void seats() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_hold_seats",
                () -> holds.saveAndFlush(hold(null, departureId).adultSeats((short) 5).childSeats((short) 5).build()));
        }

        @Test
        @DisplayName("終了時刻は有効でないときだけ入る")
        void ended() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_hold_ended",
                () -> holds.saveAndFlush(hold(null, departureId).endedAt(Instant.now()).build()));
        }

        @Test
        @DisplayName("決済中にできるのは有効な仮押さえだけ")
        void inPayment() {
            long departureId = savedDeparture();
            assertViolates("ck_reservation_hold_in_payment", () -> holds.saveAndFlush(
                hold(null, departureId).status("RELEASED").endedAt(Instant.now()).inPayment(true).build()));
        }

        @Test
        @DisplayName("会員の退会で仮押さえの会員IDは空になり、仮押さえは残る")
        void memberDeleteSetsNull() {
            long memberId = savedMember();
            long holdId = holds.saveAndFlush(hold(memberId, savedDeparture()).build()).getReservationHoldId();
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
            assertThat(nullableLong("SELECT member_id FROM reservation_hold WHERE reservation_hold_id = ?", holdId))
                .isNull();
        }

        @Test
        @DisplayName("仮押さえが残る出発日は削除できない")
        void departureDeleteRestricted() {
            long departureId = savedDeparture();
            holds.saveAndFlush(hold(null, departureId).build());
            assertViolates("fk_reservation_hold_departure",
                () -> jdbc.update("DELETE FROM departure WHERE departure_id = ?", departureId));
        }

        @Test
        @DisplayName("セッションの削除で仮押さえのセッションは空になる（決済注文は失われない）")
        void sessionDeleteSetsNull() {
            String hash = sessionHash();
            appSessions.saveAndFlush(session(hash).build());
            long holdId = holds.saveAndFlush(hold(null, savedDeparture()).sessionHash(hash).build())
                .getReservationHoldId();
            jdbc.update("DELETE FROM app_session WHERE session_hash = ?", hash);
            assertThat(jdbc.queryForObject("SELECT session_hash FROM reservation_hold WHERE reservation_hold_id = ?",
                String.class, holdId)).isNull();
        }

        @Test
        @DisplayName("仮押さえの削除で決済注文の仮押さえIDは空になり、注文は残る")
        void holdDeleteKeepsOrder() {
            long holdId = holds.saveAndFlush(hold(null, savedDeparture()).build()).getReservationHoldId();
            String orderNo = paymentOrders.saveAndFlush(paymentOrder().reservationHoldId(holdId).build())
                .getPaymentOrderNo();
            jdbc.update("DELETE FROM reservation_hold WHERE reservation_hold_id = ?", holdId);
            assertThat(jdbc.queryForObject("SELECT reservation_hold_id FROM payment_order WHERE payment_order_no = ?",
                Long.class, orderNo)).isNull();
            assertThat(paymentOrders.existsById(orderNo)).isTrue();
        }

        @Test
        @DisplayName("操作の識別子は一意でなく、やり直しの注文を複数持てる")
        void retryOrders() {
            paymentOrders.saveAndFlush(paymentOrder().operationKey("same").build());
            paymentOrders.saveAndFlush(paymentOrder().operationKey("same").build());
            assertThat(paymentOrders.findByOperationKey("same")).hasSize(2);
        }

        @Test
        @DisplayName("決済注文の金額は正の値で、状態は決められた値")
        void orderChecks() {
            assertViolates("ck_payment_order_amount",
                () -> paymentOrders.saveAndFlush(paymentOrder().amount(0).build()));
        }

        @Test
        void orderStatus() {
            assertViolates("ck_payment_order_status",
                () -> paymentOrders.saveAndFlush(paymentOrder().status("X").build()));
        }

        @Test
        @DisplayName("予約の入力（JSONB）を保存して読み出せる")
        void reservationInputJson() {
            String orderNo = paymentOrders.saveAndFlush(paymentOrder().reservationInput("{\"adult\":2}").build())
                .getPaymentOrderNo();
            assertThat(jdbc.queryForObject(
                "SELECT reservation_input ->> 'adult' FROM payment_order WHERE payment_order_no = ?", String.class,
                orderNo)).isEqualTo("2");
        }

        @Test
        @DisplayName("予約が残る決済注文の予約は削除できない")
        void orderReservationRestricted() {
            long reservationId = savedReservation(null);
            paymentOrders.saveAndFlush(paymentOrder().reservationId(reservationId).build());
            assertViolates("fk_payment_order_reservation",
                () -> jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", reservationId));
        }

        @Test
        @DisplayName("セッションIDのハッシュは小文字16進64文字")
        void sessionHashFormat() {
            assertViolates("ck_app_session_hash", () -> appSessions.saveAndFlush(session("A".repeat(64)).build()));
        }

        @Test
        @DisplayName("終了したセッションだけが終了時刻と理由を持つ")
        void sessionEnded() {
            assertViolates("ck_app_session_ended",
                () -> appSessions.saveAndFlush(session(sessionHash()).status("ENDED").build()));
        }

        @Test
        void sessionActiveWithReason() {
            assertViolates("ck_app_session_ended",
                () -> appSessions.saveAndFlush(session(sessionHash()).endReason("LOGOUT").build()));
        }

        @Test
        @DisplayName("会員の退会でセッションの会員IDは空になる")
        void sessionMemberSetNull() {
            long memberId = savedMember();
            String hash = sessionHash();
            appSessions.saveAndFlush(session(hash).memberId(memberId).build());
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
            assertThat(jdbc.queryForObject("SELECT member_id FROM app_session WHERE session_hash = ?", Long.class, hash))
                .isNull();
        }
    }

    @Nested
    @DisplayName("送信要求・ジョブ実行・帳票出力・銀行休業日（S-16-014・016〜018）")
    class Operations {
        @Test
        @DisplayName("要求キーは一意で、同じ業務更新からの要求を二重に作らない")
        void duplicateKey() {
            outboundRequests.saveAndFlush(outboundMail().requestKey("k1").build());
            assertViolates("uq_outbound_request_key",
                () -> outboundRequests.saveAndFlush(outboundMail().requestKey("k1").build()));
        }

        @Test
        void findByKey() {
            outboundRequests.saveAndFlush(outboundMail().requestKey("k2").build());
            assertThat(outboundRequests.findByRequestKey("k2")).isPresent();
        }

        @Test
        @DisplayName("メールは対象を持たず、返金は返金、全額取消は決済注文を対象にする")
        void target() {
            assertViolates("ck_outbound_request_target",
                () -> outboundRequests.saveAndFlush(outboundMail().paymentOrderNo("x").build()));
        }

        @Test
        void refundNeedsRefund() {
            assertViolates("ck_outbound_request_target",
                () -> outboundRequests.saveAndFlush(outboundMail().requestType("REFUND").build()));
        }

        @Test
        void fullCancelNeedsOrder() {
            assertViolates("ck_outbound_request_target",
                () -> outboundRequests.saveAndFlush(outboundMail().requestType("FULL_CANCEL").build()));
        }

        @Test
        @DisplayName("全額取消の要求は決済注文を指せ、決済注文が残る間は削除できない")
        void fullCancelTarget() {
            String orderNo = paymentOrders.saveAndFlush(paymentOrder().build()).getPaymentOrderNo();
            outboundRequests.saveAndFlush(
                outboundMail().requestType("FULL_CANCEL").paymentOrderNo(orderNo).build());
            assertViolates("fk_outbound_request_order",
                () -> jdbc.update("DELETE FROM payment_order WHERE payment_order_no = ?", orderNo));
        }

        @Test
        @DisplayName("完了した要求は完了日時を持つ")
        void doneNeedsCompletedAt() {
            assertViolates("ck_outbound_request_done",
                () -> outboundRequests.saveAndFlush(outboundMail().status("DONE").build()));
        }

        @Test
        void outboundStatus() {
            assertViolates("ck_outbound_request_status",
                () -> outboundRequests.saveAndFlush(outboundMail().status("X").build()));
        }

        private JobExecutionEntity.JobExecutionEntityBuilder lease(String jobId) {
            return JobExecutionEntity.builder().rowKind("LEASE").jobId(jobId).leaseOwner("app1")
                .leaseGeneration(1L).leaseExpiresAt(Instant.now().plusSeconds(60)).audit(Audit.by(ACTOR));
        }

        private JobExecutionEntity.JobExecutionEntityBuilder run(String jobId, int runNo) {
            return JobExecutionEntity.builder().rowKind("RUN").jobId(jobId).businessDate(LocalDate.of(2027, 1, 1))
                .runNo((short) runNo).status("RUNNING").audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("実行権の行はジョブIDにつき1行")
        void oneLease() {
            jobExecutions.saveAndFlush(lease("J140").build());
            assertViolates("uq_job_execution_lease", () -> jobExecutions.saveAndFlush(lease("J140").build()));
        }

        @Test
        @DisplayName("実行権の行は業務日付・状態を持たず、期限と世代を持つ")
        void leaseShape() {
            assertViolates("ck_job_execution_lease", () -> jobExecutions.saveAndFlush(
                lease("J150").businessDate(LocalDate.of(2027, 1, 1)).build()));
        }

        @Test
        @DisplayName("実行記録は業務日付・実行回数・状態を持ち、同じ回は重複しない")
        void runShape() {
            assertViolates("ck_job_execution_run", () -> jobExecutions.saveAndFlush(run("J160", 1).runNo(null).build()));
        }

        @Test
        void duplicateRun() {
            jobExecutions.saveAndFlush(run("J160", 1).build());
            assertViolates("uq_job_execution_run", () -> jobExecutions.saveAndFlush(run("J160", 1).build()));
        }

        @Test
        @DisplayName("実行番号が違えば同じジョブを登録できる")
        void differentRunNo() {
            jobExecutions.saveAndFlush(run("J160", 1).build());
            jobExecutions.saveAndFlush(run("J160", 2).build());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM job_execution WHERE job_id = ?",
                Long.class, "J160")).isEqualTo(2L);
        }

        @Test
        @DisplayName("再開点（JSONB）と削除件数を保存できる。削除件数はマイナスにならない")
        void resumePoint() {
            JobExecutionEntity saved = jobExecutions.saveAndFlush(
                run("J170", 1).resumePoint("{\"last\":10}").deletedCount(5).build());
            assertThat(jdbc.queryForObject("SELECT resume_point ->> 'last' FROM job_execution WHERE job_execution_id = ?",
                String.class, saved.getJobExecutionId())).isEqualTo("10");
            assertViolates("ck_job_execution_deleted_count",
                () -> jobExecutions.saveAndFlush(run("J170", 2).deletedCount(-1).build()));
        }

        private ReportOutputEntity.ReportOutputEntityBuilder reportRun(int outputNo) {
            return ReportOutputEntity.builder().rowKind("RUN").reportId("R-03")
                .businessDate(LocalDate.of(2027, 1, 1)).outputNo((short) outputNo).destination("社内")
                .targetCount(0).audit(Audit.by(ACTOR));
        }

        private ReportOutputEntity.ReportOutputEntityBuilder reportTarget(long targetId) {
            return ReportOutputEntity.builder().rowKind("TARGET").reportId("R-03")
                .businessDate(LocalDate.of(2027, 1, 1)).outputNo((short) 1).targetType("REFUND").targetId(targetId)
                .status("OUTPUT").audit(Audit.by(ACTOR));
        }

        @Test
        @DisplayName("同じ業務日付・帳票の同じ出力回は二重に記録できない")
        void duplicateOutput() {
            reportOutputs.saveAndFlush(reportRun(1).build());
            assertViolates("uq_report_output_run", () -> reportOutputs.saveAndFlush(reportRun(1).build()));
        }

        @Test
        @DisplayName("出力済みの対象は、同じ帳票で二重に数えられない")
        void duplicateTarget() {
            reportOutputs.saveAndFlush(reportTarget(7).build());
            assertViolates("uq_report_output_target", () -> reportOutputs.saveAndFlush(reportTarget(7).build()));
        }

        @Test
        @DisplayName("出力の行は対象を持たず、対象の行は出力先を持たない")
        void reportShapes() {
            assertViolates("ck_report_output_run",
                () -> reportOutputs.saveAndFlush(reportRun(2).targetType("REFUND").build()));
        }

        @Test
        void targetShape() {
            assertViolates("ck_report_output_target",
                () -> reportOutputs.saveAndFlush(reportTarget(8).destination("社内").build()));
        }

        @Test
        @DisplayName("対象に外部キーは張らない（存在しない返金IDでも記録できる）")
        void targetHasNoForeignKey() {
            assertThat(reportOutputs.saveAndFlush(reportTarget(999999).build()).getReportOutputId()).isNotNull();
        }

        @Test
        void outputStatus() {
            assertViolates("ck_report_output_status",
                () -> reportOutputs.saveAndFlush(reportTarget(9).status("X").build()));
        }

        @Test
        @DisplayName("同じ休業日は重複登録できない")
        void duplicateHoliday() {
            bankHolidays.saveAndFlush(BankHolidayEntity.builder().holidayDate(LocalDate.of(2027, 1, 1))
                .holidayName("元日").audit(Audit.by(ACTOR)).build());
            assertViolates("pk_bank_holiday", () -> jdbc.update(
                "INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by) VALUES (?, ?, ?, ?)",
                LocalDate.of(2027, 1, 1), "元日", ACTOR, ACTOR));
        }
    }
}
