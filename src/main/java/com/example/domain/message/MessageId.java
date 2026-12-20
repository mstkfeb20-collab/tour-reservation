package com.example.domain.message;

import java.util.regex.Pattern;

/**
 * 利用者向けメッセージの一元定義（S-13-001/D-09010/1・D-10001）。画面・処理はこのIDを指定し、文言を別の場所に書かない。
 * IDは種別接頭辞（E=業務・入力、S=システム）と5桁の連番。
 */
public enum MessageId {
    E_00001("E-00001", "入力内容を確認してください。"),
    E_00002("E-00002", "メールアドレスまたはパスワードが違います。"),
    E_00003("E-00003", "残席が不足しています。出発日を選び直してください。"),
    E_00004("E-00004", "この操作は現在実行できません。画面を更新してください。"),
    E_00005("E-00005", "ログインが一時的にロックされています。しばらくしてから再度お試しください。"),
    E_00006("E-00006", "現在、振込先の空きがないため振込を選べません。カードをお選びください。"),
    E_00007("E-00007", "催行中止のため予約は成立しません。カード決済は全額取り消します。"),
    E_00008("E-00008", "別の出発日で予約を始めますか。前の仮押さえを解いて続けるか、やめて前の仮押さえを残すかを選んでください。"),
    E_00009("E-00009", "取消条件が変わりました。最新の内容を確認してください。"),
    E_00010("E-00010", "振込先の空きがなくなったため、振込では予約できません。"
        + "仮押さえを保ったままカードに切り替えるか、予約をやめるかを選んでください。"),
    E_00011("E-00011", "振込は出発日の{days}日前までしか選べません。カードをお選びください。"),
    E_00012("E-00012", "この出発日は、銀行の休業日の都合で振込の支払期限を設けられないため、振込を選べません。カードをお選びください。"),
    E_00015("E-00015", "お申し込みの受付期限を過ぎたため、このご予約は承れませんでした。お取りしていた席はお戻ししました。別の出発日をお選びください。"),
    S_00001("S-00001", "処理を完了できませんでした。お問い合わせの際は相関IDをお伝えください。");

    public static final Pattern FORMAT = Pattern.compile("^[ES]-[0-9]{5}$");

    private final String id;
    private final String text;

    MessageId(String id, String text) {
        this.id = id;
        this.text = text;
    }

    public String id() {
        return id;
    }

    public String text() {
        return text;
    }

    public String text(int daysBeforeDeparture) {
        return text.replace("{days}", Integer.toString(daysBeforeDeparture));
    }

    public boolean isSystemError() {
        return id.startsWith("S-");
    }
}
