package com.example.domain.job;

import java.time.Instant;

/**
 * 保持期間切れの削除の対象1種類（J160の共通の仕組み。S-22-014・S-23-006）。対象ごとの保持の起点と期間は実装が決める。
 * 呼び出し側が、1回分の削除・件数・再開点を同じトランザクションでコミットする。
 */
public interface PurgeTarget {

    /** 再開点に書く名前（英小文字・数字・下線）。 */
    String name();

    /** asOf を基準に保持期間を過ぎた行を、最大 limit 件まで削除して件数を返す。 */
    int purge(Instant asOf, int limit);
}
