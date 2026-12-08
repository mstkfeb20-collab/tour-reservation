package com.example.application.member;

import com.example.application.outbound.OutboundRequests;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.member.MemberRegistrationRules;
import com.example.domain.member.MemberStore;
import com.example.domain.member.NewMember;
import com.example.domain.member.RegistrationInput;
import com.example.domain.outbound.NewOutboundRequest;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * 会員登録（S-22-001）。入力をサーバ側で検査し、会員の保存と完了メールの送信要求の記録を1つのトランザクションで行う。
 * メールの送信はコミット後（S-11-001/D-06001/3）。メールアドレスが登録済みなら会員もメール要求も作らない。
 */
public final class MemberRegistration {

    /** 作成者・更新者。登録の時点では会員IDがないので処理名を使う。 */
    static final String ACTOR = "member-registration";

    private final MemberStore members;
    private final PasswordHasher hasher;
    private final OutboundRequests outbound;
    private final TransactionBoundary tx;

    public MemberRegistration(MemberStore members, PasswordHasher hasher, OutboundRequests outbound,
                              TransactionBoundary tx) {
        this.members = members;
        this.hasher = hasher;
        this.outbound = outbound;
        this.tx = tx;
    }

    public RegistrationResult register(RegistrationInput input) {
        var checked = MemberRegistrationRules.validate(input);
        if (!checked.isValid()) {
            return new RegistrationResult.Rejected(checked.errors());
        }
        NewMember member = checked.member();
        String passwordHash = hasher.hash(input.password());
        return tx.required(() -> {
            OptionalLong memberId = members.createIfEmailAbsent(member, passwordHash, ACTOR);
            if (memberId.isEmpty()) {
                return new RegistrationResult.Rejected(MemberRegistrationRules.emailAlreadyRegistered());
            }
            UUID mailRequestId = outbound.record(registrationMail(memberId.getAsLong()), ACTOR);
            return new RegistrationResult.Registered(memberId.getAsLong(), mailRequestId);
        });
    }

    private static NewOutboundRequest registrationMail(long memberId) {
        return NewOutboundRequest.mail("member-registered:" + memberId,
            "{\"template\":\"MEMBER_REGISTERED\",\"memberId\":" + memberId + "}");
    }
}
