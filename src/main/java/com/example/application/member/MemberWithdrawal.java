package com.example.application.member;

import com.example.application.tx.TransactionBoundary;
import com.example.application.outbound.OutboundMailPayload;
import com.example.application.outbound.OutboundRequests;
import com.example.domain.auth.LoginPassword;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.code.ReservationStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.member.MemberWithdrawalStore;
import com.example.domain.member.MemberWithdrawalStore.Reservation;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** 会員本人の退会を行い、予約履歴を保持する（S-22-004）。 */
public final class MemberWithdrawal {

    private final MemberWithdrawalStore members;
    private final OutboundRequests outbound;
    private final PasswordHasher hasher;
    private final TransactionBoundary tx;
    private final RowLocker locker;
    private final Clock clock;

    public MemberWithdrawal(MemberWithdrawalStore members, OutboundRequests outbound, PasswordHasher hasher,
                            TransactionBoundary tx, RowLocker locker, Clock clock) {
        this.members = members;
        this.outbound = outbound;
        this.hasher = hasher;
        this.tx = tx;
        this.locker = locker;
        this.clock = clock;
    }

    public MemberWithdrawalResult preview(long memberId) {
        return members.snapshot(memberId)
            .map(snapshot -> {
                List<Reservation> blockers = blockers(snapshot.reservations());
                return result(blockers.isEmpty() ? MemberWithdrawalResult.Status.READY
                    : MemberWithdrawalResult.Status.BLOCKED, snapshot.member().name(), blockers);
            })
            .orElseGet(() -> result(MemberWithdrawalResult.Status.MEMBER_NOT_FOUND, "", List.of()));
    }

    public MemberWithdrawalResult withdraw(long memberId, boolean confirmed, String currentPassword) {
        return tx.required(() -> withdrawInTransaction(memberId, confirmed, currentPassword));
    }

    private MemberWithdrawalResult withdrawInTransaction(long memberId, boolean confirmed, String currentPassword) {
        if (members.snapshot(memberId).isEmpty()) {
            return result(MemberWithdrawalResult.Status.MEMBER_NOT_FOUND, "", List.of());
        }
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))) {
            return result(MemberWithdrawalResult.Status.MEMBER_NOT_FOUND, "", List.of());
        }
        var snapshot = members.snapshot(memberId);
        if (snapshot.isEmpty()) {
            return result(MemberWithdrawalResult.Status.MEMBER_NOT_FOUND, "", List.of());
        }
        var current = snapshot.get();
        List<LockKey> keys = new ArrayList<>();
        current.reservations().stream().map(Reservation::departureId).distinct()
            .map(id -> new LockKey(LockTarget.DEPARTURE, id)).forEach(keys::add);
        current.holds().stream().map(MemberWithdrawalStore.Hold::departureId).distinct()
            .map(id -> new LockKey(LockTarget.DEPARTURE, id)).forEach(keys::add);
        current.sessions().stream().map(MemberWithdrawalStore.Session::sessionHash)
            .map(hash -> new LockKey(LockTarget.SESSION, hash)).forEach(keys::add);
        current.holds().stream().map(MemberWithdrawalStore.Hold::holdId)
            .map(id -> new LockKey(LockTarget.HOLD, id)).forEach(keys::add);
        current.reservations().stream().map(Reservation::reservationId)
            .map(id -> new LockKey(LockTarget.RESERVATION, id)).forEach(keys::add);
        if (!locks.lockAll(keys).isEmpty()) {
            return result(MemberWithdrawalResult.Status.RETRY, current.member().name(), List.of());
        }

        var lockedSnapshot = members.snapshot(memberId);
        if (lockedSnapshot.isEmpty()) {
            return result(MemberWithdrawalResult.Status.MEMBER_NOT_FOUND, "", List.of());
        }
        var finalSnapshot = lockedSnapshot.get();
        if (!current.equals(finalSnapshot)) {
            return result(MemberWithdrawalResult.Status.RETRY, finalSnapshot.member().name(), List.of());
        }
        if (!confirmed || !LoginPassword.canMatch(currentPassword)
            || !hasher.matches(currentPassword, current.member().passwordHash())) {
            return result(MemberWithdrawalResult.Status.INVALID_INPUT, current.member().name(), List.of());
        }

        List<Reservation> blockers = blockers(current.reservations());
        if (!blockers.isEmpty()) {
            return result(MemberWithdrawalResult.Status.BLOCKED, current.member().name(), blockers);
        }

        members.endActiveSessions(memberId, Long.toString(memberId));
        if (!members.deleteMember(memberId)) {
            return result(MemberWithdrawalResult.Status.RETRY, current.member().name(), List.of());
        }
        String actor = Long.toString(memberId);
        outbound.withdrawMemberMailRequests(memberId, current.member().email(), actor);
        outbound.record(NewOutboundRequest.mail("member-withdrawn:" + memberId,
            OutboundMailPayload.json("template", "M-00012", "to", current.member().email())), actor);
        return result(MemberWithdrawalResult.Status.WITHDRAWN, current.member().name(), List.of());
    }

    private List<Reservation> blockers(List<Reservation> reservations) {
        var today = BusinessTime.today(clock);
        return reservations.stream()
            .filter(reservation -> reservation.status() == ReservationStatus.RESERVED)
            .filter(reservation -> reservation.departureDate().isAfter(today))
            .toList();
    }

    private static MemberWithdrawalResult result(MemberWithdrawalResult.Status status, String memberName,
                                                  List<Reservation> blockers) {
        return new MemberWithdrawalResult(status, memberName, blockers);
    }
}
