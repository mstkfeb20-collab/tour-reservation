package com.example.domain.lock;

import java.util.Comparator;

/** ロックする1行。種類の順、同じ種類ではID昇順（S-11-001/D-06007/1・/2・/5）が自然順序。 */
public record LockKey(LockTarget target, long id, String hash) implements Comparable<LockKey> {

    private static final Comparator<LockKey> ORDER =
        Comparator.comparing(LockKey::target)
            .thenComparing(LockKey::hash, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparingLong(LockKey::id);

    public LockKey(LockTarget target, long id) {
        this(target, id, null);
    }

    public LockKey(LockTarget target, String hash) {
        this(target, 0, hash);
    }

    public LockKey {
        if (target == null) {
            throw new IllegalArgumentException("ロックする行の種類がありません");
        }
        if (hash != null && !(target == LockTarget.PAYMENT_ORDER && !hash.isBlank() && hash.length() <= 64)
            && !((target == LockTarget.SESSION || target == LockTarget.RECEPTION_TOKEN)
            && hash.matches("[0-9a-f]{64}"))) {
            throw new IllegalArgumentException("ロックする行のハッシュが正しくありません");
        }
    }

    @Override
    public int compareTo(LockKey other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return hash == null ? target + ":" + id : target + ":[非表示]";
    }
}
