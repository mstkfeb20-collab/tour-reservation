package com.example.application.member;

import com.example.application.log.OperationLogger;
import com.example.application.outbound.OutboundMailPayload;
import com.example.application.outbound.OutboundRequests;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.input.ErrorSummary;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.code.MemberStatus;
import com.example.domain.member.MemberRegistrationRules;
import com.example.domain.member.MemberStore;
import com.example.domain.member.NewMember;
import com.example.domain.member.RegistrationInput;
import com.example.domain.outbound.NewOutboundRequest;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * 会員登録（S-22-001）。入力をサーバ側で検査し、会員の保存と完了メールの送信要求の記録を1つのトランザクションで行う。
 * メールの送信はコミット後（S-11-001/D-06001/3）。
 */
public final class MemberRegistration {

    /** 作成者・更新者。登録の時点では会員IDがないので処理名を使う。 */
    static final String ACTOR = "member-registration";

    private final MemberStore members;
    private final PasswordHasher hasher;
    private final OutboundRequests outbound;
    private final TransactionBoundary tx;
    private final OperationLogger operationLog;

    public MemberRegistration(MemberStore members, PasswordHasher hasher, OutboundRequests outbound,
                              TransactionBoundary tx, OperationLogger operationLog) {
        this.members = members;
        this.hasher = hasher;
        this.outbound = outbound;
        this.tx = tx;
        this.operationLog = operationLog;
    }

    /** 入力を検査し、通れば直ちにパスワードをハッシュ化する。平文は呼び出し側に残さない（確認画面を挟むため）。 */
    public Preparation prepare(RegistrationInput input) {
        var checked = MemberRegistrationRules.validate(input);
        if (!checked.isValid()) {
            return new Preparation(null, checked.errors());
        }
        return new Preparation(new PendingRegistration(checked.member(), hasher.hash(input.password())),
            ErrorSummary.none());
    }

    public RegistrationResult register(RegistrationInput input) {
        var prepared = prepare(input);
        if (prepared.pending() == null) {
            return new RegistrationResult.Rejected(prepared.errors());
        }
        return register(prepared.pending());
    }

    public RegistrationResult register(PendingRegistration pending) {
        NewMember member = pending.member();
        return tx.required(() -> {
            OptionalLong memberId = members.createIfEmailAbsent(member, pending.passwordHash(), ACTOR);
            RegistrationResult result;
            if (memberId.isEmpty()) {
                if (!outbound.hasRecentRegistrationNotice(member.email())) {
                    long existingMemberId = members.findMemberIdByEmail(member.email()).orElseThrow(
                        () -> new IllegalStateException("登録済みメールアドレスの会員が見つかりません"));
                    outbound.record(NewOutboundRequest.mail("member-notice:" + existingMemberId + ":" + UUID.randomUUID(),
                        OutboundMailPayload.json("template", "M-00002", "to", member.email())), ACTOR);
                }
                result = new RegistrationResult.AlreadyRegistered();
            } else {
                UUID mailRequestId = outbound.record(registrationMail(memberId.getAsLong(), member), ACTOR);
                result = new RegistrationResult.Registered(memberId.getAsLong(), mailRequestId);
            }
            tx.afterCommit(() -> logOperation(result));
            return result;
        });
    }

    private void logOperation(RegistrationResult result) {
        if (result instanceof RegistrationResult.Registered registered) {
            operationLog.recordBestEffort("visitor", "MEMBER_REGISTER", "member",
                Long.toString(registered.memberId()), "ABSENT", MemberStatus.ACTIVE.code(), "SUCCESS");
        } else if (result instanceof RegistrationResult.AlreadyRegistered) {
            operationLog.recordBestEffort("visitor", "MEMBER_REGISTER", "member", "-",
                MemberStatus.UNKNOWN.code(), "UNCHANGED", "SUCCESS");
        } else {
            operationLog.recordBestEffort("visitor", "MEMBER_REGISTER", "member", "-",
                MemberStatus.UNKNOWN.code(), "UNCHANGED", "REJECTED");
        }
    }

    private static NewOutboundRequest registrationMail(long memberId, NewMember member) {
        return NewOutboundRequest.mail("member-registered:" + memberId,
            OutboundMailPayload.json("template", "M-00001", "memberId", memberId,
                "to", member.email(), "lastName", member.lastName(), "firstName", member.firstName(),
                "email", member.email()));
    }
}
