package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.application.FakeTransactionBoundary;
import com.example.application.log.AppLogger;
import com.example.application.log.LogSink;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.SessionStatus;
import com.example.domain.code.TourType;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.log.LogLevel;
import com.example.domain.log.MonitoredEvent;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BankCalendar;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

@Tag("REQ-22006")
@DisplayName("振込予約確定の再判定")
class ReservationConfirmationRulesTest {
    private static final String SESSION = "session";
    private static final String TOKEN = "x".repeat(43);
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate BIRTH = LocalDate.of(1990, 1, 1);
    private static final LocalDate DEPARTURE = TODAY.plusDays(30);
    private static final ReservationParameters PARAMETERS = new ReservationParameters(3, 21, 7, 15, 14, 12, 3, 9);
    private static final BankCalendar CALENDAR = new BankCalendar(
        d -> d.equals(LocalDate.of(d.getYear(), 1, 1)));
    private static final ReservationParty PARTY = new ReservationParty(1, 0, 0);
    private static final ReservationContact CONTACT =
        ReservationContact.parse("09012345678", "booking@example.com").orElseThrow();

    @Test
    @Tag("S-26-006/D-15001/20")
    @DisplayName("受付期限を過ぎた振込は仮押さえを解きE-00015相当を返す")
    void bankTransferExpiredBookingReleasesHold() {
        Fixture f = new Fixture();
        f.departure(TODAY.plusDays(PARAMETERS.bookingDaysBeforeDeparture() - 1),
            DepartureStatus.RECRUITING);
        when(f.store.releaseHoldAndRestoreSeats(3, 2, 1, "member:1")).thenReturn(true);

        assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.BOOKING_CLOSED));
        verify(f.store).releaseHoldAndRestoreSeats(3, 2, 1, "member:1");
        verify(f.store, never()).availableAccountIds();
    }

    @Test
    @Tag("S-22-006/D-04003/8")
    @DisplayName("確定時に21日前を過ぎれば振込を成立させず仮押さえを保つ")
    void transferSelectionDeadlineIsRechecked() {
        Fixture f = new Fixture();
        f.departure(TODAY.plusDays(20), DepartureStatus.RECRUITING);
        assertThat(f.confirm()).isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00011"));
        verify(f.store, never()).createReservation(anyString(), anyLong(), anyLong(), any(), any(),
            any(), any(), any(), anyString());
        verify(f.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @Tag("S-26-006/D-15001/9")
    @DisplayName("最後の口座が利用できなくなったとき予約を成立させず仮押さえを保つ")
    void unavailableAccountsDoNotCreateReservation() {
        Fixture f = new Fixture();
        when(f.store.availableAccountIds()).thenReturn(List.of(1L));
        when(f.store.accountAvailable(1L)).thenReturn(false);
        assertThat(f.confirm()).isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00010"));
        verify(f.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("会員が退会済みなら予約を成立させない")
    void withdrawnMemberCannotBook() {
        Fixture f = new Fixture();
        when(f.locker.lock(new LockKey(LockTarget.MEMBER, 1))).thenReturn(false);
        assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE));
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("会員行の確認で会員が存在しない場合も予約を成立させない")
    void memberMustStillExist() {
        Fixture f = new Fixture();
        when(f.store.findMember(1)).thenReturn(Optional.empty());
        assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE));
    }

    @Test
    @Tag("S-22-006/D-06006/1")
    @DisplayName("使用済み受付トークンでは予約を成立させない")
    void rejectsUsedReceiptToken() {
        Fixture f = new Fixture();
        when(f.tokens.consume(anyString(), anyString(), anyString())).thenReturn(false);
        assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED));
    }

    @Test
    @Tag("S-16-004/D-05001/3")
    @DisplayName("振込の確定内容に支払期限がなければ受け付けない")
    void transferRequiresConfirmedDeadline() {
        Fixture f = new Fixture();
        assertThat(f.bank.confirmBankTransfer(SESSION, 1, f.booking(null), TOKEN))
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST));
    }

    @Test
    @Tag("S-22-006/D-04003/5")
    @DisplayName("中止要求は仮押さえの本人とセッションを再確認する")
    void cancelRequiresMatchingHoldAndSession() {
        Fixture f = new Fixture();
        assertThat(f.cancel.cancelHold(SESSION, 1, 99, TOKEN))
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));
        when(f.store.findActiveHold(1)).thenReturn(Optional.of(f.hold("different", false)));
        assertThat(f.cancel.cancelHold(SESSION, 1, 3, TOKEN))
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));
        verify(f.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @Tag("S-11-001/D-06007/6")
    void cancellationLocksInOrderAndConsumesTokenAfterRelease() {
        Fixture f = new Fixture();
        when(f.store.releaseHoldAndRestoreSeats(3, 2, 1, "member:1")).thenReturn(true);

        assertThat(f.cancel.cancelHold(SESSION, 1, 3, TOKEN))
            .isEqualTo(new ReservationConfirmationResult.Cancelled());

        var order = inOrder(f.locker, f.sessions, f.store, f.tokens);
        order.verify(f.locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(f.locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(f.locker).lock(new LockKey(LockTarget.SESSION, SessionIds.hash(SESSION)));
        order.verify(f.sessions).lockForRequest(SessionIds.hash(SESSION));
        order.verify(f.locker).lock(new LockKey(LockTarget.HOLD, 3));
        order.verify(f.store).releaseHoldAndRestoreSeats(3, 2, 1, "member:1");
        order.verify(f.tokens).consume(anyString(), anyString(), anyString());
    }

    @Test
    @Tag("S-11-001/D-06007/6")
    void cancellationStopsWhenAnInitialLockFails() {
        for (LockTarget target : List.of(LockTarget.MEMBER, LockTarget.DEPARTURE, LockTarget.SESSION)) {
            Fixture f = new Fixture();
            when(f.locker.lock(any())).thenAnswer(call -> ((LockKey) call.getArgument(0)).target() != target);
            assertThat(f.cancel.cancelHold(SESSION, 1, 3, TOKEN))
                .isEqualTo(rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED));
            verify(f.sessions, never()).lockForRequest(anyString());
            verify(f.locker, never()).lock(new LockKey(LockTarget.HOLD, 3));
            verify(f.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
        }
    }

    @Test
    @Tag("S-11-001/D-06007/6")
    void bankConfirmationLocksRowsInCommonOrderAndConsumesTokenLast() {
        Fixture f = new Fixture();
        when(f.store.availableAccountIds()).thenReturn(List.of(1L));
        when(f.store.accountAvailable(1L)).thenReturn(false);

        assertThat(f.confirm()).isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00010"));

        var order = inOrder(f.locker, f.sessions, f.store, f.tokens);
        order.verify(f.locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(f.locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(f.locker).lock(new LockKey(LockTarget.SESSION, SessionIds.hash(SESSION)));
        order.verify(f.sessions).lockForRequest(SessionIds.hash(SESSION));
        order.verify(f.locker).lock(new LockKey(LockTarget.HOLD, 3));
        order.verify(f.store).availableAccountIds();
        order.verify(f.locker).lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, 1));
        order.verify(f.store).accountAvailable(1L);
        order.verify(f.tokens).consume(anyString(), anyString(), anyString());
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("確定中に会員・出発日・セッション・仮押さえの行を取得できなければ成立させない")
    void refusesWhenRowsCannotBeLocked() {
        for (LockTarget target : List.of(LockTarget.DEPARTURE, LockTarget.SESSION, LockTarget.HOLD)) {
            Fixture f = new Fixture();
            when(f.locker.lock(any())).thenAnswer(call -> ((LockKey) call.getArgument(0)).target() != target);
            ReservationConfirmationResult.Reason expected = switch (target) {
                case DEPARTURE -> ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE;
                case SESSION -> ReservationConfirmationResult.Reason.SESSION_EXPIRED;
                default -> ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE;
            };
            assertThat(f.confirm()).isEqualTo(rejected(expected));
        }
    }

    @Test
    @Tag("S-22-006/D-06006/1")
    @DisplayName("他セッションの仮押さえや決済中の仮押さえは確定しない")
    void holdMustBelongToSessionAndNotBeInPayment() {
        for (ReservationEntryStore.ActiveHold hold : List.of(
            new Fixture().hold("different", false), new Fixture().hold(SessionIds.hash(SESSION), true))) {
            Fixture f = new Fixture();
            when(f.store.findActiveHold(1)).thenReturn(Optional.of(hold));
            assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));
        }
    }

    @Test
    @Tag("S-22-006/D-04003/8")
    @DisplayName("期限が変わった場合は前の同意のまま振込予約を成立させない")
    void changedPaymentDeadlineRequiresReconfirmation() {
        Fixture f = new Fixture();
        assertThat(f.bank.confirmBankTransfer(SESSION, 1, f.booking(TODAY), TOKEN))
            .isEqualTo(new ReservationConfirmationResult.TermsChanged());
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("会員状態とセッションが確定時にも有効であることを確認する")
    void checksCurrentMemberAndSession() {
        Fixture noSession = new Fixture();
        when(noSession.sessions.lockForRequest(anyString())).thenReturn(Optional.empty());
        assertThat(noSession.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED));

        Fixture otherMember = new Fixture();
        when(otherMember.sessions.lockForRequest(anyString())).thenReturn(Optional.of(
            new SessionStore.LockedSession(SessionIds.hash(SESSION), 2L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        assertThat(otherMember.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED));

        Fixture lockedMember = new Fixture();
        when(lockedMember.store.findMember(1)).thenReturn(Optional.of(new ReservationEntryStore.Member(1,
            "山田", "太郎", "ヤマダ", "タロウ", BIRTH, Gender.MALE, "09012345678", "member@example.com", false)));
        assertThat(lockedMember.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE));
    }

    @Test
    @Tag("S-22-006/D-04003/5")
    @Tag("S-26-006/D-15001/22")
    @DisplayName("中止時に仮押さえが消失または決済中なら席を戻さない")
    void cancelRequiresAvailableHold() {
        Fixture missing = new Fixture();
        when(missing.store.findActiveHold(1)).thenReturn(Optional.empty());
        assertThat(missing.cancel.cancelHold(SESSION, 1, 3, TOKEN))
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));
        Fixture payment = new Fixture();
        when(payment.store.findActiveHold(1)).thenReturn(
            Optional.of(payment.hold(SessionIds.hash(SESSION), true)));
        assertThat(payment.cancel.cancelHold(SESSION, 1, 3, TOKEN))
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.PAYMENT_IN_PROGRESS));
        verify(payment.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("出発日が消失または催行中止なら成立させない")
    void confirmsDepartureStillExistsAndIsNotCancelled() {
        Fixture missing = new Fixture();
        when(missing.store.findDeparture(2)).thenReturn(Optional.empty());
        assertThat(missing.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE));

        Fixture cancelled = new Fixture();
        cancelled.departure(DEPARTURE, DepartureStatus.DEPARTURE_CANCELLED);
        when(cancelled.store.releaseHoldAndRestoreSeats(3, 2, 1, "member:1")).thenReturn(true);
        assertThat(cancelled.confirm())
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE));
        verify(cancelled.store).releaseHoldAndRestoreSeats(3, 2, 1, "member:1");
    }

    @Test
    @Tag("S-22-006/D-06006/1")
    @DisplayName("保持していた仮押さえが確定前に消失した場合は成立させない")
    void holdMustStillExistAtConfirmation() {
        Fixture initial = new Fixture();
        when(initial.store.findActiveHold(1)).thenReturn(Optional.empty());
        assertThat(initial.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));

        Fixture afterLock = new Fixture();
        when(afterLock.store.findActiveHold(1))
            .thenReturn(Optional.of(afterLock.hold(SessionIds.hash(SESSION), false)), Optional.empty());
        assertThat(afterLock.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));
    }

    @Test
    @Tag("S-22-006/D-06006/1")
    @DisplayName("仮押さえの人数や対象出発日が確定内容と違えば成立させない")
    void holdMustMatchReservation() {
        List<ReservationEntryStore.ActiveHold> changed = List.of(
            new ReservationEntryStore.ActiveHold(4, 2, 1, 0, SessionIds.hash(SESSION), NOW.plusSeconds(600), false),
            new ReservationEntryStore.ActiveHold(3, 5, 1, 0, SessionIds.hash(SESSION), NOW.plusSeconds(600), false),
            new ReservationEntryStore.ActiveHold(3, 2, 2, 0, SessionIds.hash(SESSION), NOW.plusSeconds(600), false),
            new ReservationEntryStore.ActiveHold(3, 2, 1, 1, SessionIds.hash(SESSION), NOW.plusSeconds(600), false),
            new ReservationEntryStore.ActiveHold(3, 2, 1, 0, null, NOW.plusSeconds(600), false));
        for (ReservationEntryStore.ActiveHold hold : changed) {
            Fixture f = new Fixture();
            when(f.store.findActiveHold(1)).thenReturn(Optional.of(hold));
            assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE));
        }
    }

    @Test
    @Tag("S-22-006/D-06006/1")
    @DisplayName("確定前に仮押さえの期限が切れた場合は成立させず席を戻す")
    void expiredHoldIsReleased() {
        Fixture f = new Fixture();
        when(f.store.findActiveHold(1)).thenReturn(Optional.of(new ReservationEntryStore.ActiveHold(
            3, 2, 1, 0, SessionIds.hash(SESSION), NOW.minusSeconds(1), false)));
        when(f.store.releaseHoldAndRestoreSeats(3, 2, 1, "member:1")).thenReturn(true);
        assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED));
        verify(f.store).releaseHoldAndRestoreSeats(3, 2, 1, "member:1");
    }

    @Test
    @Tag("S-22-006/D-04003/5")
    @DisplayName("中止時にセッションが無効なら仮押さえを解放しない")
    void cancelRequiresActiveSession() {
        Fixture f = new Fixture();
        when(f.sessions.lockForRequest(anyString())).thenReturn(Optional.empty());
        assertThat(f.cancel.cancelHold(SESSION, 1, 3, TOKEN))
            .isEqualTo(rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED));
        verify(f.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @Tag("S-22-006/D-04003/8")
    @DisplayName("支払期限が予約日より前になれば口座があっても振込を成立させない")
    void transferCannotBeBookedAfterAdjustedPaymentDeadline() {
        Fixture f = new Fixture();
        LocalDate date = TODAY.plusDays(21);
        f.departure(date, DepartureStatus.RECRUITING);
        BankCalendar holidays = new BankCalendar(d ->
            d.equals(LocalDate.of(d.getYear(), 1, 1)) || !d.isBefore(TODAY.minusDays(10)));
        ConfirmBankReservation bank = new ConfirmBankReservation(f.store, f.sessions, null, f.locker,
            new ReceptionTokens(f.tokens, f.tx), PARAMETERS, holidays, Clock.fixed(NOW, ZoneId.of("Asia/Tokyo")),
            new AppLogger((level, line) -> { }, Clock.fixed(NOW, ZoneId.of("UTC"))));
        assertThat(bank.confirmBankTransfer(SESSION, 1, f.booking(TODAY), TOKEN))
            .isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00012"));
        verify(f.store, never()).releaseHoldAndRestoreSeats(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @Tag("S-26-006/D-15001/11")
    void closedTransferSelectionDoesNotCheckCalendarOrNotify() {
        Fixture f = new Fixture();
        BankCalendar calendar = new BankCalendar(date -> {
            throw new AssertionError("selection-closed dates must not consult the bank calendar");
        });
        LogSink sink = mock(LogSink.class);
        AppLogger logger = new AppLogger(sink, Clock.fixed(NOW, ZoneId.of("UTC")));
        f.departure(TODAY.plusDays(20), DepartureStatus.RECRUITING);
        ConfirmBankReservation bank = new ConfirmBankReservation(f.store, f.sessions, null, f.locker,
            new ReceptionTokens(f.tokens, f.tx), PARAMETERS, calendar, Clock.fixed(NOW, ZoneId.of("Asia/Tokyo")),
            logger);

        assertThat(bank.confirmBankTransfer(SESSION, 1,
            f.booking(PARAMETERS.paymentDeadline(TODAY, DEPARTURE, CALENDAR)), TOKEN))
            .isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00011"));
        verifyNoInteractions(sink);
    }

    @Test
    @Tag("S-26-006/D-15001/18")
    void missingDeadlineCalendarLogsOnceWithRequestCorrelationId() {
        Fixture f = new Fixture();
        LocalDate reservationDate = LocalDate.of(2027, 12, 26);
        LocalDate departureDate = LocalDate.of(2028, 1, 17);
        BankCalendar calendar = new BankCalendar(date -> date.equals(LocalDate.of(2027, 1, 1)));
        LogSink sink = mock(LogSink.class);
        AppLogger logger = new AppLogger(sink, Clock.fixed(NOW, ZoneId.of("UTC")));
        Clock clock = Clock.fixed(Instant.parse("2027-12-26T03:00:00Z"), ZoneId.of("Asia/Tokyo"));
        f.departure(departureDate, DepartureStatus.RECRUITING);
        ConfirmBankReservation bank = new ConfirmBankReservation(f.store, f.sessions, null, f.locker,
            new ReceptionTokens(f.tokens, f.tx), PARAMETERS, calendar, clock, logger);

        MDC.put("correlationId", "request-456");
        try {
            assertThat(bank.confirmBankTransfer(SESSION, 1,
                f.booking(PARAMETERS.paymentDeadline(reservationDate, departureDate, calendar)), TOKEN))
                .isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00014"));
        } finally {
            MDC.remove("correlationId");
        }

        verify(sink, times(1)).write(eq(LogLevel.WARN), argThat(line ->
            line.contains("eventId=" + MonitoredEvent.BANK_CALENDAR_MISSING)
                && line.contains("correlationId=request-456")
                && line.contains("functionId=S-22-006")
                && line.contains("result=result=E-00014")));
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("会員本人の参加者情報が変化していた場合は確定しない")
    void participantMustMatchMember() {
        List<ReservationBooking.Participant> changes = List.of(
            new ReservationBooking.Participant(2, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ",
                Gender.MALE, BIRTH),
            new ReservationBooking.Participant(1, ParticipantType.ADULT, "佐藤", "太郎", "ヤマダ", "タロウ",
                Gender.MALE, BIRTH),
            new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "花子", "ヤマダ", "タロウ",
                Gender.MALE, BIRTH),
            new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎", "サトウ", "タロウ",
                Gender.MALE, BIRTH),
            new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "ハナコ",
                Gender.MALE, BIRTH),
            new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ",
                Gender.FEMALE, BIRTH),
            new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ",
                Gender.MALE, BIRTH.plusDays(1)));
        for (ReservationBooking.Participant changed : changes) {
            Fixture f = new Fixture();
            ReservationBooking booking = new ReservationBooking(3, 2, PARTY, CONTACT,
                PARAMETERS.paymentDeadline(TODAY, DEPARTURE, CALENDAR), List.of(changed));
            assertThat(f.bank.confirmBankTransfer(SESSION, 1, booking, TOKEN))
                .isEqualTo(rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST));
        }
    }

    @Test
    @Tag("S-26-006/D-15001/2")
    @DisplayName("同伴者の順序や出発日時点の年齢区分が一致しなければ確定しない")
    void participantAgeAndOrderAreRechecked() {
        ReservationBooking.Participant member = new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, BIRTH);
        for (ReservationBooking.Participant child : List.of(
            new ReservationBooking.Participant(
                3, ParticipantType.CHILD, "山田", "花子", "ヤマダ", "ハナコ", Gender.FEMALE,
                DEPARTURE.minusYears(10)),
            new ReservationBooking.Participant(
                2, ParticipantType.CHILD, "山田", "花子", "ヤマダ", "ハナコ", Gender.FEMALE, BIRTH))) {
            Fixture f = new Fixture();
            when(f.tokens.findQuote(anyString(), anyString(), anyString())).thenReturn(Optional.of(
                com.example.domain.reservation.ReservationQuote.calculate(3, 2, new ReservationParty(1, 1, 0),
                    30000, 20000, new java.math.BigDecimal("0.10"))));
            when(f.store.findActiveHold(1)).thenReturn(Optional.of(new ReservationEntryStore.ActiveHold(
                3, 2, 1, 1, SessionIds.hash(SESSION), NOW.plusSeconds(600), false)));
            ReservationBooking booking = new ReservationBooking(3, 2, new ReservationParty(1, 1, 0), CONTACT,
                PARAMETERS.paymentDeadline(TODAY, DEPARTURE, CALENDAR), List.of(member, child));
            assertThat(f.bank.confirmBankTransfer(SESSION, 1, booking, TOKEN))
                .isEqualTo(rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST));
        }
    }

    @Test
    @Tag("S-22-006/D-04003/5")
    @DisplayName("空き口座の行を取得できない場合も振込を成立させない")
    void unavailableAccountLockDoesNotBook() {
        Fixture f = new Fixture();
        when(f.store.availableAccountIds()).thenReturn(List.of(1L));
        when(f.locker.lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, 1))).thenReturn(false);
        assertThat(f.confirm()).isEqualTo(new ReservationConfirmationResult.TransferUnavailable("E-00010"));
    }

    @Test
    @Tag("S-22-006/D-06003/3")
    @DisplayName("セッション期限が切れた会員の予約は成立させない")
    void expiredSessionCannotBook() {
        Fixture f = new Fixture();
        when(f.sessions.lockForRequest(anyString())).thenReturn(Optional.of(new SessionStore.LockedSession(
            SessionIds.hash(SESSION), 1L, SessionStatus.ACTIVE, NOW.minusSeconds(3600), NOW.minusSeconds(3600), NOW)));
        assertThat(f.confirm()).isEqualTo(rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED));
    }

    private static ReservationConfirmationResult.Rejected rejected(ReservationConfirmationResult.Reason reason) {
        return new ReservationConfirmationResult.Rejected(reason);
    }

    private static final class Fixture {
        final ReservationEntryStore store = mock(ReservationEntryStore.class);
        final SessionStore sessions = mock(SessionStore.class);
        final ReceptionTokenStore tokens = mock(ReceptionTokenStore.class);
        final RowLocker locker = mock(RowLocker.class);
        final FakeTransactionBoundary tx = new FakeTransactionBoundary();
        final ConfirmBankReservation bank = new ConfirmBankReservation(store, sessions, null, locker,
            new ReceptionTokens(tokens, tx), PARAMETERS, CALENDAR, Clock.fixed(NOW, ZoneId.of("Asia/Tokyo")),
            new AppLogger((level, line) -> { }, Clock.fixed(NOW, ZoneId.of("UTC"))));
        final CancelReservationHold cancel = new CancelReservationHold(
            store, sessions, locker, new ReceptionTokens(tokens, tx));

        Fixture() {
            when(tokens.consume(anyString(), anyString(), anyString())).thenReturn(true);
            when(tokens.findQuote(anyString(), anyString(), anyString())).thenReturn(Optional.of(
                com.example.domain.reservation.ReservationQuote.calculate(3, 2, PARTY, 30000, 20000,
                    new java.math.BigDecimal("0.10"))));
            when(locker.lock(any())).thenReturn(true);
            when(store.findActiveHold(1)).thenReturn(Optional.of(hold(SessionIds.hash(SESSION), false)));
            when(sessions.lockForRequest(anyString())).thenReturn(Optional.of(new SessionStore.LockedSession(
                SessionIds.hash(SESSION), 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
            when(store.findMember(1)).thenReturn(Optional.of(new ReservationEntryStore.Member(1,
                "山田", "太郎", "ヤマダ", "タロウ", BIRTH, Gender.MALE, "09012345678", "member@example.com", true)));
            departure(DEPARTURE, DepartureStatus.RECRUITING);
        }

        ReservationEntryStore.ActiveHold hold(String hash, boolean inPayment) {
            return new ReservationEntryStore.ActiveHold(3, 2, 1, 0, hash, NOW.plusSeconds(600), inPayment);
        }

        void departure(LocalDate date, DepartureStatus status) {
            when(store.findDeparture(2)).thenReturn(Optional.of(new ReservationEntryStore.Departure(
                2, "旅行", date, 30000, 20000, 4, status, TourType.OVERNIGHT)));
        }

        ReservationBooking booking(LocalDate deadline) {
            return new ReservationBooking(3, 2, PARTY, CONTACT, deadline, List.of(
                new ReservationBooking.Participant(1, ParticipantType.ADULT,
                    "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, BIRTH)));
        }

        ReservationConfirmationResult confirm() {
            return bank.confirmBankTransfer(SESSION, 1,
                booking(PARAMETERS.paymentDeadline(TODAY, DEPARTURE, CALENDAR)), TOKEN);
        }
    }
}
