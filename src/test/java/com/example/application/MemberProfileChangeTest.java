package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.member.MemberProfileChange;
import com.example.application.member.MemberProfileChangeResult;
import com.example.application.member.PendingMemberChange;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.code.Gender;
import com.example.domain.member.EmailAddress;
import com.example.domain.member.MemberProfileInput;
import com.example.domain.member.MemberProfileDraftStore;
import com.example.domain.member.MemberProfileStore;
import com.example.domain.member.MemberProfileStore.MemberProfileUpdate;
import com.example.domain.member.NewMember;
import com.example.domain.member.StoredMember;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22003")
@DisplayName("会員情報変更の処理（S-22-003）")
class MemberProfileChangeTest {

    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private StoredMember member;
    private String otherEmail;
    private String updatedBy;
    private int updateCount;
    private boolean passwordChanged;
    private MemberProfileStore.MemberProfileUpdate nextUpdateResult;
    private boolean draftAvailable = true;
    private final MemberProfileStore store = new MemberProfileStore() {
        @Override
        public Optional<StoredMember> findById(long memberId) {
            return memberId == member.memberId() ? Optional.of(member) : Optional.empty();
        }

        @Override
        public boolean lockForUpdate(long memberId) {
            return memberId == member.memberId();
        }

        @Override
        public MemberProfileUpdate update(long memberId, NewMember profile, Optional<String> expectedPasswordHash,
                                          Optional<String> newPasswordHash, String actor) {
            if (nextUpdateResult != null) {
                MemberProfileUpdate result = nextUpdateResult;
                nextUpdateResult = null;
                if (result != MemberProfileUpdate.UPDATED) {
                    return result;
                }
            }
            if (memberId != member.memberId()) {
                return MemberProfileUpdate.MEMBER_NOT_FOUND;
            }
            if (EmailAddress.normalize(profile.email()).value().equals(otherEmail)) {
                return MemberProfileUpdate.EMAIL_ALREADY_REGISTERED;
            }
            if (expectedPasswordHash.isPresent()
                && !expectedPasswordHash.get().equals(member.passwordHash())) {
                return MemberProfileUpdate.PASSWORD_CHANGED;
            }
            member = new StoredMember(memberId, profile, newPasswordHash.orElse(member.passwordHash()));
            passwordChanged = newPasswordHash.isPresent();
            updatedBy = actor;
            updateCount++;
            return MemberProfileUpdate.UPDATED;
        }
    };
    private final MemberProfileDraftStore drafts = (sessionId, memberId, token) -> draftAvailable;
    private final PasswordHasher hasher = new PasswordHasher() {
        @Override
        public String hash(String rawPassword) {
            return "hash:" + rawPassword;
        }

        @Override
        public boolean matches(String rawPassword, String hash) {
            return hash.equals("hash:" + rawPassword);
        }
    };
    private final MemberProfileChange change = new MemberProfileChange(store, drafts, hasher, tx);

    @BeforeEach
    void setUp() {
        member = new StoredMember(41L, new NewMember("山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1980, 1, 31), Gender.MALE, "1000001", "東京都千代田区", "0312345678",
            "taro@example.com"), "hash:Current123");
        otherEmail = "other@example.com";
        updatedBy = null;
        updateCount = 0;
        passwordChanged = false;
        nextUpdateResult = null;
        draftAvailable = true;
    }

    private static MemberProfileInput input(String email, String current, String password, String confirm) {
        return new MemberProfileInput("佐藤", "花子", "サトウ", "ハナコ", "1990-02-03", "FEMALE", "150-0001",
            "東京都渋谷区", "090-1234-5678", email, current, password, confirm);
    }

    @Test
    @Tag("S-26-003/D-15001/1")
    @Tag("S-26-003/D-15003/2")
    @DisplayName("パスワードを変更せずプロフィールだけを本人の会員行に保存する")
    void updatesOwnProfileWithoutTouchingPassword() {
        var prepared = change.prepare(41L, input("new@example.com", "", "", ""));

        assertThat(prepared.pending()).isNotNull();
        MemberProfileChangeResult result = change.update(41L, "session", "token", prepared.pending());

        assertThat(result.updated()).isTrue();
        assertThat(result.member()).isEqualTo(prepared.pending().profile());
        assertThat(member.profile().email()).isEqualTo("new@example.com");
        assertThat(member.passwordHash()).isEqualTo("hash:Current123");
        assertThat(passwordChanged).isFalse();
        assertThat(updatedBy).isEqualTo("41");
        assertThat(updateCount).isEqualTo(1);
        assertThat(tx.committed).isEqualTo(1);
    }

    @Test
    @Tag("S-26-003/D-15001/6")
    @Tag("S-26-003/D-15003/2")
    @DisplayName("正しい現在のパスワードと確認一致時だけ新しいハッシュを保存する")
    void changesPasswordOnlyAfterCurrentPasswordAndConfirmationMatch() {
        var prepared = change.prepare(41L, input("new@example.com", "Current123", "Newpass123", "Newpass123"));

        assertThat(prepared.pending()).isNotNull();
        assertThat(prepared.pending().newPasswordHash()).contains("hash:Newpass123");
        assertThat(change.update(41L, "session", "token", prepared.pending()).updated()).isTrue();

        assertThat(member.passwordHash()).isEqualTo("hash:Newpass123");
        assertThat(passwordChanged).isTrue();
    }

    @Test
    @Tag("S-26-003/D-15001/2")
    @Tag("S-26-003/D-15003/2")
    @DisplayName("誤った現在パスワードや空白を含む現在値を拒否して更新しない")
    void rejectsIncorrectCurrentPasswordWithoutChangingMember() {
        for (String password : new String[] {"Wrong1234", " Current123", "Current123 "}) {
            var prepared = change.prepare(41L, input("new@example.com", password, "Newpass123", "Newpass123"));

            assertThat(prepared.pending()).isNull();
            assertThat(prepared.errors().errors()).extracting(error -> error.fieldName())
                .containsExactly("currentPassword");
        }

        assertThat(updateCount).isZero();
        assertThat(member.profile().email()).isEqualTo("taro@example.com");
        assertThat(member.passwordHash()).isEqualTo("hash:Current123");
    }

    @Test
    @Tag("S-26-003/D-15001/2")
    @Tag("S-26-003/D-15003/1")
    @DisplayName("他会員のメールアドレスへの変更はメール項目のエラーとして拒否する")
    void rejectsDuplicateEmailWithoutUpdating() {
        var prepared = change.prepare(41L, input(" other@EXAMPLE.com ", "", "", ""));
        assertThat(prepared.pending()).isNotNull();

        MemberProfileChangeResult result = change.update(41L, "session", "token", prepared.pending());

        assertThat(result.updated()).isFalse();
        assertThat(result.errors().errors()).extracting(error -> error.fieldName()).containsExactly("email");
        assertThat(member.profile().email()).isEqualTo("taro@example.com");
        assertThat(updateCount).isZero();
    }

    @Test
    @Tag("S-26-003/D-15001/4")
    @Tag("S-26-003/D-15003/1")
    @DisplayName("現行メールの前後空白・ドメイン大小違いを許しローカル部の大小違いは区別する")
    void treatsCurrentDomainCaseAndLocalCaseAsSpecified() {
        var same = change.prepare(41L, input(" taro@EXAMPLE.com ", "", "", ""));
        assertThat(same.pending()).isNotNull();
        assertThat(change.update(41L, "session", "token", same.pending()).updated()).isTrue();

        var localCase = change.prepare(41L, input("Other@example.com", "", "", ""));
        assertThat(localCase.pending()).isNotNull();
        assertThat(change.update(41L, "session", "token", localCase.pending()).updated()).isTrue();
        assertThat(member.profile().email()).isEqualTo("Other@example.com");
    }

    @Test
    @Tag("S-26-003/D-15001/2")
    @Tag("S-26-003/D-15003/2")
    @DisplayName("確認後に現在パスワードが変わっていたら更新を拒否する")
    void rejectsPasswordChangeWhenStoredPasswordChangedAfterConfirmation() {
        var prepared = change.prepare(41L, input("new@example.com", "Current123", "Newpass123", "Newpass123"));
        member = new StoredMember(41L, member.profile(), "hash:Concurrent123");

        MemberProfileChangeResult result = change.update(41L, "session", "token", prepared.pending());

        assertThat(result.updated()).isFalse();
        assertThat(result.errors().errors()).extracting(error -> error.fieldName()).containsExactly("currentPassword");
        assertThat(member.profile().email()).isEqualTo("taro@example.com");
        assertThat(member.passwordHash()).isEqualTo("hash:Concurrent123");
        assertThat(updateCount).isZero();
    }

    @Test
    @DisplayName("確認待ちが期限切れまたは使用済みなら会員情報を変更しない")
    void doesNotUpdateWhenDraftCannotBeConsumed() {
        var prepared = change.prepare(41L, input("new@example.com", "", "", ""));
        draftAvailable = false;

        org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> change.update(41L, "session", "token", prepared.pending()))
            .isInstanceOf(MemberProfileChange.PendingMemberChangeUnavailable.class);

        assertThat(member.profile().email()).isEqualTo("taro@example.com");
        assertThat(updateCount).isZero();
    }
}
