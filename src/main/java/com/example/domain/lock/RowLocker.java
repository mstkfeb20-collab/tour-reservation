package com.example.domain.lock;

/** 行を排他ロックする入口（実装は infrastructure）。 */
public interface RowLocker {

    /**
     * 行を排他ロックする。トランザクション内で呼ぶ。
     *
     * @return 行があってロックできたとき true。行がない（退会した会員など）ときは false
     */
    boolean lock(LockKey key);
}
