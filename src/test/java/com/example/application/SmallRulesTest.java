package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.outbound.OutboundPolicy;
import com.example.application.tx.TransientFailureException;
import com.example.domain.code.MatchResult;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.infrastructure.tx.RetryableErrors;
import java.sql.SQLException;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DeadlockLoserDataAccessException;

class SmallRulesTest {

    @Test
    @DisplayName("再試行してよいのは一時的な障害とデッドロックだけ。原因の連鎖も見る（D-09005/1）")
    void retryableErrors() {
        assertThat(RetryableErrors.isRetryable(new TransientFailureException("n", null))).isTrue();
        assertThat(RetryableErrors.isRetryable(new DeadlockLoserDataAccessException("d", null))).isTrue();
        assertThat(RetryableErrors.isRetryable(new RuntimeException(new SQLException("x", "40P01")))).isTrue();
        assertThat(RetryableErrors.isRetryable(new RuntimeException(new SQLException("x", "23505")))).isFalse();
        assertThat(RetryableErrors.isRetryable(new IllegalArgumentException("入力"))).isFalse();
        assertThat(RetryableErrors.isRetryable(null)).isFalse();
    }

    @Test
    @DisplayName("再送回数の境界: 上限0なら初回だけ。4回なら5回目の試行で停止")
    void outboundPolicy() {
        OutboundPolicy p = new OutboundPolicy(4, Duration.ofMinutes(30));
        assertThat(p.mayResend(4)).isTrue();
        assertThat(p.mayResend(5)).isFalse();
        assertThat(new OutboundPolicy(0, Duration.ofSeconds(1)).mayResend(1)).isFalse();
        assertThatThrownBy(() -> new OutboundPolicy(-1, Duration.ofSeconds(1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboundPolicy(1, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboundPolicy(1, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("ロックキーは種類の順、同じ種類ならID昇順。種類なしは拒む")
    void lockKey() {
        assertThat(new LockKey(LockTarget.MEMBER, 9)).isLessThan(new LockKey(LockTarget.DEPARTURE, 1));
        assertThat(new LockKey(LockTarget.MEMBER, 1)).isLessThan(new LockKey(LockTarget.MEMBER, 2));
        assertThat(new LockKey(LockTarget.MEMBER, 1)).isEqualByComparingTo(new LockKey(LockTarget.MEMBER, 1));
        assertThatThrownBy(() -> new LockKey(null, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("照合結果のうち不一致として扱うもの")
    void matchResult() {
        for (MatchResult r : MatchResult.values()) {
            boolean expected = r == MatchResult.UNDERPAID || r == MatchResult.UNASSIGNED_ACCOUNT
                || r == MatchResult.REASSIGNMENT_DAY_DEPOSIT || r == MatchResult.BANK_CORRECTION;
            assertThat(r.isMismatch()).as(r.name()).isEqualTo(expected);
        }
    }
}
