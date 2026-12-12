package com.example.infrastructure.tx;

import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** SELECT ... FOR UPDATE による行ロック（S-11-001/D-06007）。SQL は種類ごとの固定の文で、値はバインド変数で渡す。 */
public final class JdbcRowLocker implements RowLocker {

    private final JdbcTemplate jdbc;

    public JdbcRowLocker(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean lock(LockKey key) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("行ロックはトランザクションの中で取ってください");
        }
        Object id = key.hash() == null ? key.id() : key.hash();
        if ((key.target() == LockTarget.SESSION || key.target() == LockTarget.RECEPTION_TOKEN
            || key.target() == LockTarget.PAYMENT_ORDER)
            && key.hash() == null) {
            return false;
        }
        List<Integer> found = jdbc.queryForList(sql(key), Integer.class, id);
        return !found.isEmpty();
    }

    private static String sql(LockKey key) {
        return switch (key.target()) {
            case MEMBER -> "SELECT 1 FROM member WHERE member_id = ? FOR UPDATE";
            case DEPARTURE -> "SELECT 1 FROM departure WHERE departure_id = ? FOR UPDATE";
            case SESSION -> "SELECT 1 FROM app_session WHERE session_hash = ? FOR UPDATE";
            case HOLD -> "SELECT 1 FROM reservation_hold WHERE reservation_hold_id = ? FOR UPDATE";
            case PAYMENT_ORDER -> "SELECT 1 FROM payment_order WHERE payment_order_no = ? FOR UPDATE";
            case RESERVATION -> "SELECT 1 FROM reservation WHERE reservation_id = ? FOR UPDATE";
            case PAYMENT -> "SELECT 1 FROM payment WHERE payment_id = ? FOR UPDATE";
            case VIRTUAL_ACCOUNT -> "SELECT 1 FROM virtual_account WHERE virtual_account_id = ? FOR UPDATE";
            case RECEPTION_TOKEN -> "SELECT 1 FROM reception_token WHERE token_hash = ? FOR UPDATE";
        };
    }
}
