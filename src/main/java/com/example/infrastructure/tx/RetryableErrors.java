package com.example.infrastructure.tx;

import com.example.application.tx.TransientFailureException;
import java.sql.SQLException;
import org.springframework.dao.DeadlockLoserDataAccessException;

/** 再試行してよいエラー（S-11-001/D-09005/1）: 一時的な通信障害と DB のデッドロックだけ。 */
public final class RetryableErrors {

    private static final String DEADLOCK_SQL_STATE = "40P01";

    private RetryableErrors() {
    }

    public static boolean isRetryable(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof TransientFailureException || t instanceof DeadlockLoserDataAccessException) {
                return true;
            }
            if (t instanceof SQLException sql && DEADLOCK_SQL_STATE.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
