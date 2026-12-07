package com.example.application.tx;

import com.example.domain.lock.LockKey;
import java.util.Collection;

/**
 * 「読み取り → 共通順でロック → 再確認 → 更新」の1回分（S-11-001/D-06007/2〜4）。
 * ロック前の読み取りで対象の行を決め、ロック後に読み取り時から変わっていないかを確かめる。
 */
public interface LockedOperation<S, T> {

    /** ロック前の読み取り（ロックする行を決めるため）。 */
    S read();

    /** snapshot からロックする行。重複・順序は問わない（共通順に並べて取る）。不要な行は含めない。 */
    Collection<LockKey> keys(S snapshot);

    /** ロック後の再確認。読み取り時から変わっていなければ true。 */
    boolean unchanged(S snapshot);

    /** 再確認に通った後の更新。 */
    T apply(S snapshot);
}
