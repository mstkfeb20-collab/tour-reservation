package com.example.domain.code;

/** コード定義（S-15-001）の列挙型の共通の形。物理値は列挙子の名前（DB の CHECK 制約と同じ英字）、名称は業務値。 */
public interface Coded {

    /** 業務値（画面・帳票に出す名称） */
    String label();

    /** DB に保存する物理値 */
    default String code() {
        return ((Enum<?>) this).name();
    }

    /** DB に保存できる値か。DB に持たない値（退会した会員の状態など）は false。 */
    default boolean persisted() {
        return true;
    }
}
