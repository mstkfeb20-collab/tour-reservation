package com.example.application.auth;

import com.example.application.log.OperationLogger;
import com.example.application.session.SharedSessions;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.auth.CredentialStore;
import com.example.domain.auth.CredentialStore.Credential;
import com.example.domain.auth.LoginLockPolicy;
import com.example.domain.auth.LoginPassword;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.code.SessionEndReason;
import com.example.domain.member.EmailAddress;
import com.example.domain.message.MessageId;
import java.util.Optional;

/**
 * メールアドレスとパスワードによる認証（S-14-001/D-11001・D-11009、S-22-002）。
 * 会員行を FOR UPDATE でロックして読むので、同じ会員への同時の失敗は直列になり、失敗回数を取りこぼさない。
 * 成功時はログイン前のセッションを終了し、新しいセッションIDを作る（セッション固定攻撃への対策）。
 */
public final class Authenticator {

    private final CredentialStore store;
    private final PasswordHasher hasher;
    private final SharedSessions sessions;
    private final TransactionBoundary tx;
    private final String absentMemberHash;
    private final OperationLogger operationLog;

    public Authenticator(CredentialStore store, PasswordHasher hasher, SharedSessions sessions,
                         TransactionBoundary tx, OperationLogger operationLog) {
        this.store = store;
        this.hasher = hasher;
        this.sessions = sessions;
        this.tx = tx;
        this.operationLog = operationLog;
        this.absentMemberHash = hasher.hash("absent-member-timing-guard");
    }

    /** oldSessionId はログイン前のセッションID（なければ null）。 */
    public LoginResult login(String email, String rawPassword, String oldSessionId) {
        if (email == null) {
            LoginResult result = failure();
            logOperation(result);
            return result;
        }
        EmailAddress normalized = EmailAddress.normalize(email);
        return tx.required(() -> {
            Optional<Credential> found = store.lockByEmail(normalized.value());
            LoginResult result;
            if (found.isEmpty()) {
                // 会員の有無を応答時間で見分けられないよう、同じ照合の仕事をする
                hasher.matches(rawPassword == null ? "" : rawPassword, absentMemberHash);
                result = failure();
            } else {
                result = authenticate(found.get(), rawPassword, oldSessionId);
            }
            tx.afterCommit(() -> logOperation(result));
            return result;
        });
    }

    private void logOperation(LoginResult result) {
        if (result instanceof LoginResult.Success success) {
            operationLog.recordBestEffort("anonymous", "LOGIN", "member", Long.toString(success.memberId()),
                "ANONYMOUS", "AUTHENTICATED", "SUCCESS");
        } else {
            LoginResult.Failure failure = (LoginResult.Failure) result;
            operationLog.recordBestEffort("anonymous", "LOGIN", "member", "-",
                "ANONYMOUS", "ANONYMOUS", failure.message().id());
        }
    }

    private LoginResult authenticate(Credential member, String rawPassword, String oldSessionId) {
        String actor = Long.toString(member.memberId());
        int failedCount = member.failedCount();
        if (member.lockedUntil() != null) {
            if (LoginLockPolicy.isLocked(member.lockedUntil(), member.dbNow())) {
                return new LoginResult.Failure(MessageId.E_00005);
            }
            store.clearFailures(member.memberId(), actor);
            failedCount = 0;
        }
        boolean matched = LoginPassword.canMatch(rawPassword) && hasher.matches(rawPassword, member.passwordHash());
        if (!matched) {
            LoginLockPolicy.FailureState state = LoginLockPolicy.afterFailure(failedCount, member.dbNow());
            store.recordFailure(member.memberId(), state.failedCount(), state.lockedUntil(), actor);
            return failure();
        }
        if (failedCount > 0) {
            store.clearFailures(member.memberId(), actor);
        }
        if (oldSessionId != null && !oldSessionId.isEmpty()) {
            sessions.end(oldSessionId, SessionEndReason.LOGOUT, actor);
        }
        return new LoginResult.Success(member.memberId(), sessions.start(member.memberId(), actor));
    }

    private static LoginResult failure() {
        return new LoginResult.Failure(MessageId.E_00002);
    }
}
