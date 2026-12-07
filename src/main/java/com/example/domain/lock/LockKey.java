package com.example.domain.lock;

import java.util.Comparator;

/** ロックする1行。種類の順、同じ種類ではID昇順（S-11-001/D-06007/1・/2・/5）が自然順序。 */
public record LockKey(LockTarget target, long id) implements Comparable<LockKey> {

    private static final Comparator<LockKey> ORDER =
        Comparator.comparing(LockKey::target).thenComparingLong(LockKey::id);

    public LockKey {
        if (target == null) {
            throw new IllegalArgumentException("ロックする行の種類がありません");
        }
    }

    @Override
    public int compareTo(LockKey other) {
        return ORDER.compare(this, other);
    }
}
