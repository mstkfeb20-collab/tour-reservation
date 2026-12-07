package com.example.domain.lock;

import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * 1つのトランザクションでのロック取得。共通順（S-11-001/D-06007）に反する取得は例外にする。
 * トランザクションごとに作り、共有しない。
 */
public final class LockSession {

    private final RowLocker locker;
    private LockKey last;

    public LockSession(RowLocker locker) {
        this.locker = locker;
    }

    /** 1行をロックする。直前にロックした行より先の行は拒む。同じ行の再取得は何もしない。 */
    public boolean lock(LockKey key) {
        if (last != null) {
            int cmp = key.compareTo(last);
            if (cmp < 0) {
                throw new LockOrderViolationException(last, key);
            }
            if (cmp == 0) {
                return true;
            }
        }
        boolean locked = locker.lock(key);
        last = key;
        return locked;
    }

    /** 複数行を、重複を除いて共通順（種類の順・ID昇順）にロックする。ロックできなかった行を返す。 */
    public List<LockKey> lockAll(Collection<LockKey> keys) {
        return new TreeSet<>(keys).stream().filter(key -> !lock(key)).toList();
    }
}
