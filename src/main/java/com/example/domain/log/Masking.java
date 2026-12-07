package com.example.domain.log;

/** ログに出す個人情報の扱い（S-13-001/D-10005/1）。電話・住所・氏名・カード情報は出さないので、ここには変換を置かない。 */
public final class Masking {

    private Masking() {
    }

    /** メールアドレスのローカル部を先頭1文字だけ残して伏字にする。形式が違う値は全体を伏字にする。 */
    public static String email(String email) {
        if (email == null) {
            return "";
        }
        int at = email.lastIndexOf('@');
        if (at < 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
