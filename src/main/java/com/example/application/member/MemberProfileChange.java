package com.example.application.member;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.auth.LoginPassword;
import com.example.domain.auth.NewPassword;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.input.ErrorSummary;
import com.example.domain.member.MemberProfileDraftStore;
import com.example.domain.member.MemberProfileInput;
import com.example.domain.member.MemberProfileRules;
import com.example.domain.member.MemberProfileStore;
import com.example.domain.member.MemberProfileStore.MemberProfileUpdate;
import com.example.domain.member.NewMember;
import java.util.Optional;

/** 会員本人のプロフィールと任意のパスワードを変更する（S-22-003）。 */
public final class MemberProfileChange {

    private final MemberProfileStore members;
    private final MemberProfileDraftStore drafts;
    private final PasswordHasher hasher;
    private final TransactionBoundary tx;

    public MemberProfileChange(MemberProfileStore members, MemberProfileDraftStore drafts, PasswordHasher hasher,
                               TransactionBoundary tx) {
        this.members = members;
        this.drafts = drafts;
        this.hasher = hasher;
        this.tx = tx;
    }

    public NewMember currentProfile(long memberId) {
        return members.findById(memberId).orElseThrow(() -> new IllegalStateException("会員がありません"))
            .profile();
    }

    public MemberProfilePreparation prepare(long memberId, MemberProfileInput input) {
        var checked = MemberProfileRules.validate(input);
        if (!checked.isValid()) {
            return new MemberProfilePreparation(null, checked.errors());
        }

        if (input.password() == null || input.password().isEmpty()) {
            return new MemberProfilePreparation(
                new PendingMemberChange(checked.member(), Optional.empty(), Optional.empty()), ErrorSummary.none());
        }

        var stored = members.findById(memberId).orElseThrow(() -> new IllegalStateException("会員がありません"));
        if (!LoginPassword.canMatch(input.currentPassword())
            || !hasher.matches(input.currentPassword(), stored.passwordHash())) {
            return new MemberProfilePreparation(null,
                MemberProfileRules.fieldError(MemberProfileRules.CURRENT_PW_FIELD));
        }
        if (!NewPassword.isAcceptable(input.password())) {
            return new MemberProfilePreparation(null, MemberProfileRules.fieldError(MemberProfileRules.PW_FIELD));
        }
        return new MemberProfilePreparation(new PendingMemberChange(checked.member(),
            Optional.of(stored.passwordHash()), Optional.of(hasher.hash(input.password()))), ErrorSummary.none());
    }

    public MemberProfileChangeResult update(long memberId, String sessionId, String token,
                                            PendingMemberChange pending) {
        return tx.required(() -> {
            if (!members.lockForUpdate(memberId)) {
                throw new IllegalStateException("会員がありません");
            }
            if (!drafts.consume(sessionId, memberId, token)) {
                throw new PendingMemberChangeUnavailable();
            }
            MemberProfileUpdate result = members.update(memberId, pending.profile(), pending.expectedPasswordHash(),
                pending.newPasswordHash(), Long.toString(memberId));
            return switch (result) {
                case UPDATED -> new MemberProfileChangeResult(pending.profile(), ErrorSummary.none());
                case EMAIL_ALREADY_REGISTERED -> new MemberProfileChangeResult(null,
                    MemberProfileRules.fieldError(MemberProfileRules.EMAIL));
                case PASSWORD_CHANGED -> new MemberProfileChangeResult(null,
                    MemberProfileRules.fieldError(MemberProfileRules.CURRENT_PW_FIELD));
                case MEMBER_NOT_FOUND -> throw new IllegalStateException("会員がありません");
            };
        });
    }

    public static final class PendingMemberChangeUnavailable extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
