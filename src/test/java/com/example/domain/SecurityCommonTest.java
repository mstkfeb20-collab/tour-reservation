package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.log.AppLogger;
import com.example.domain.auth.LoginLockPolicy;
import com.example.domain.auth.LoginPassword;
import com.example.domain.input.ErrorSummary;
import com.example.domain.input.JapaneseFormat;
import com.example.domain.input.ScreenStep;
import com.example.domain.input.TextInput;
import com.example.domain.input.WholeNumberInput;
import com.example.domain.log.LogLevel;
import com.example.domain.log.Masking;
import com.example.domain.log.MonitoredEvent;
import com.example.domain.message.MessageId;
import com.example.domain.security.CsrfTokens;
import com.example.domain.security.HtmlEscaper;
import com.example.infrastructure.auth.BCryptPasswordHasher;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("セキュリティと共通（S-12・S-13・S-14）")
class SecurityCommonTest {

    @Test
    @Tag("S-14-001/D-11006/1")
    @DisplayName("確認内容の署名はセッション・用途・内容の変更や署名なしを拒否する")
    void confirmationSignatureIsBoundToSessionPurposeAndContent() {
        CsrfTokens tokens = new CsrfTokens("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        String signature = tokens.sign("session", "confirmation", "content");
        assertThat(tokens.isValidSignature("session", "confirmation", "content", signature)).isTrue();
        assertThat(tokens.isValidSignature("other-session", "confirmation", "content", signature)).isFalse();
        assertThat(tokens.isValidSignature("session", "other-purpose", "content", signature)).isFalse();
        assertThat(tokens.isValidSignature("session", "confirmation", "changed", signature)).isFalse();
        assertThat(tokens.isValidSignature("session", "confirmation", "content", null)).isFalse();
    }

    @Test
    @Tag("S-13-001/D-09010/1")
    @DisplayName("メッセージIDは種別接頭辞と5桁の連番で、重複しない")
    void messageIdFormat() {
        assertThat(MessageId.values()).extracting(MessageId::id).allMatch(id -> MessageId.FORMAT.matcher(id).matches());
        assertThat(new HashSet<>(Arrays.stream(MessageId.values()).map(MessageId::id).toList())).hasSize(16);
        assertThat(new HashSet<>(Arrays.stream(MessageId.values()).map(MessageId::text).toList())).hasSize(16);
        assertThat(MessageId.S_00001.isSystemError()).isTrue();
        assertThat(MessageId.E_00001.isSystemError()).isFalse();
    }

    @Test
    @Tag("S-13-001/D-10001/1")
    @Tag("S-13-001/D-10001/2")
    @Tag("S-13-001/D-10001/3")
    @Tag("S-13-001/D-10001/4")
    @Tag("S-13-001/D-10001/5")
    @Tag("S-13-001/D-10001/7")
    @Tag("S-13-001/D-10001/8")
    @Tag("S-13-001/D-10001/9")
    @Tag("S-13-001/D-10001/10")
    @Tag("S-13-001/D-10001/11")
    @Tag("S-13-001/D-10001/12")
    @Tag("S-13-001/D-10001/13")
    @DisplayName("設計書のメッセージID・文言のとおり")
    void messageTexts() {
        assertThat(MessageId.E_00001.text()).isEqualTo("入力内容を確認してください。");
        assertThat(MessageId.E_00002.text()).isEqualTo("メールアドレスまたはパスワードが違います。");
        assertThat(MessageId.E_00003.text()).isEqualTo("残席が不足しています。出発日を選び直してください。");
        assertThat(MessageId.E_00004.text()).isEqualTo("この操作は現在実行できません。画面を更新してください。");
        assertThat(MessageId.S_00001.text())
            .isEqualTo("処理を完了できませんでした。お問い合わせの際は相関IDをお伝えください。");
        assertThat(MessageId.E_00005.text())
            .isEqualTo("ログインが一時的にロックされています。しばらくしてから再度お試しください。");
        assertThat(MessageId.E_00006.text())
            .isEqualTo("現在、振込先の空きがないため振込を選べません。カードをお選びください。");
        assertThat(MessageId.E_00007.text()).isEqualTo("催行中止のため予約は成立しません。カード決済は全額取り消します。");
        assertThat(MessageId.E_00008.text()).isEqualTo(
            "別の出発日で予約を始めますか。前の仮押さえを解いて続けるか、やめて前の仮押さえを残すかを選んでください。");
        assertThat(MessageId.E_00009.text()).isEqualTo("取消条件が変わりました。最新の内容を確認してください。");
        assertThat(MessageId.E_00010.text()).isEqualTo("振込先の空きがなくなったため、振込では予約できません。"
            + "仮押さえを保ったままカードに切り替えるか、予約をやめるかを選んでください。");
        assertThat(MessageId.E_00011.text(21)).isEqualTo("振込は出発日の21日前までしか選べません。カードをお選びください。");
    }

    @Test
    @Tag("S-13-001/D-10002/1")
    @DisplayName("利用者向け文言に、認証情報・個人情報・内部エラーの語を含めず、システムエラーは相関IDを案内する")
    void messageWording() {
        for (MessageId m : MessageId.values()) {
            assertThat(m.text()).doesNotContain("Exception", "SQL", "stack", "トレース", "スタック");
            assertThat(m.text()).endsWith("。");
        }
        assertThat(MessageId.E_00002.text()).doesNotContain("メールアドレスが", "パスワードが誤");
        assertThat(MessageId.S_00001.text()).contains("相関ID");
    }

    @Test
    @Tag("S-14-001/D-11001/2")
    @DisplayName("パスワードはBCryptの不可逆ハッシュ。同じ値でもハッシュは毎回変わり、72バイト以内に収まる")
    void bcrypt() {
        BCryptPasswordHasher hasher = new BCryptPasswordHasher();
        String raw = "a1".repeat(32);
        String h1 = hasher.hash(raw);
        String h2 = hasher.hash(raw);

        assertThat(h1).startsWith("$2").doesNotContain(raw).isNotEqualTo(h2);
        assertThat(h1.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(72);
        assertThat(hasher.matches(raw, h1)).isTrue();
        assertThat(hasher.matches(raw.substring(0, 63) + "z", h1)).isFalse();
    }

    @Test
    @Tag("S-26-002/D-15003/4")
    @DisplayName("ログインで照合できるパスワードは半角印字可能文字の1〜64文字")
    void loginPassword() {
        assertThat(LoginPassword.canMatch("a".repeat(64))).isTrue();
        assertThat(LoginPassword.canMatch("a".repeat(65))).isFalse();
        assertThat(LoginPassword.canMatch("!~")).isTrue();
        assertThat(LoginPassword.canMatch(" a")).isFalse();
        assertThat(LoginPassword.canMatch("a\u007f")).isFalse();
        assertThat(LoginPassword.canMatch("あ")).isFalse();
        assertThat(LoginPassword.canMatch("")).isFalse();
        assertThat(LoginPassword.canMatch(null)).isFalse();
    }

    @Test
    @Tag("S-14-001/D-11009/2")
    @DisplayName("ロックの境界：4回目まではロックせず、5回目でロック、満了ちょうどは解除")
    void lockBoundaries() {
        Instant now = Instant.parse("2025-01-01T00:00:00Z");

        assertThat(LoginLockPolicy.afterFailure(3, now).lockedUntil()).isNull();
        assertThat(LoginLockPolicy.afterFailure(4, now).lockedUntil()).isEqualTo(now.plus(Duration.ofMinutes(15)));
        assertThat(LoginLockPolicy.afterFailure(4, now).failedCount()).isEqualTo(5);
        Instant until = now.plus(Duration.ofMinutes(15));
        assertThat(LoginLockPolicy.isLocked(until, until.minusMillis(1))).isTrue();
        assertThat(LoginLockPolicy.isLocked(until, until)).isFalse();
        assertThat(LoginLockPolicy.isLocked(null, now)).isFalse();
    }

    @Test
    @Tag("S-12-001/D-03007/1")
    @DisplayName("制御文字と不正な符号列を拒否し、日本語・絵文字は許容する")
    void textInput() {
        assertThat(TextInput.isValid("山田 太郎 𠮷")).isTrue();
        assertThat(TextInput.isValid("a\u0000b")).isFalse();
        assertThat(TextInput.isValid("a\nb")).isFalse();
        assertThat(TextInput.isValid("a\u007fb")).isFalse();
        assertThat(TextInput.isValid("a\ud800b")).as("対のないサロゲート").isFalse();
        assertThat(TextInput.isValid("a\ufffdb")).isFalse();
        assertThat(TextInput.isValid("a\uffffb")).isFalse();
        assertThat(TextInput.isValid(null)).isFalse();
        assertThat(TextInput.decodeUtf8(new byte[] {(byte) 0xE3, (byte) 0x81, (byte) 0x82})).isEqualTo("あ");
        assertThat(TextInput.decodeUtf8(new byte[] {(byte) 0xC3, 0x28})).isNull();
    }

    @Test
    @Tag("S-12-001/D-03008/1")
    @Tag("S-12-001/D-03012/2")
    @DisplayName("整数だけを受け付け、全角数字を半角に正規化する")
    void wholeNumbers() {
        assertThat(WholeNumberInput.parse("0")).isEqualTo(OptionalLong.of(0));
        assertThat(WholeNumberInput.parse("80000")).isEqualTo(OptionalLong.of(80000));
        assertThat(WholeNumberInput.parse("８００００")).isEqualTo(OptionalLong.of(80000));
        for (String bad : new String[] {"-1", "+1", "1.5", "1e3", "1E3", " 1", "1 ", "", "0x10", "1,000"}) {
            assertThat(WholeNumberInput.parse(bad)).as(bad).isEmpty();
        }
        assertThat(WholeNumberInput.parse("9".repeat(19))).isEmpty();
        assertThat(WholeNumberInput.parse(null)).isEmpty();
    }

    @Test
    @Tag("S-12-001/D-02016/1")
    @DisplayName("日付は日本時間の西暦年月日で表示する")
    void japaneseDate() {
        assertThat(JapaneseFormat.date(LocalDate.of(2027, 4, 1))).isEqualTo("2027年4月1日");
        assertThat(JapaneseFormat.date(Instant.parse("2026-12-31T15:00:00Z"))).isEqualTo("2027年1月1日");
        assertThat(JapaneseFormat.ZONE).isEqualTo(ZoneId.of("Asia/Tokyo"));
        assertThat(JapaneseFormat.LOCALE.getLanguage()).isEqualTo("ja");
    }

    @Test
    @Tag("S-12-001/D-02009/2")
    @DisplayName("画面は入力・確認・完了の順")
    void screenSteps() {
        assertThat(ScreenStep.INPUT.next()).contains(ScreenStep.CONFIRM);
        assertThat(ScreenStep.CONFIRM.next()).contains(ScreenStep.COMPLETE);
        assertThat(ScreenStep.COMPLETE.next()).isEmpty();
    }

    @Test
    @Tag("S-12-001/D-02012/1")
    @DisplayName("画面上部に出すエラーの件数と要約。項目ごとのエラーを保持する")
    void errorSummary() {
        ErrorSummary none = new ErrorSummary(List.of());
        List<ErrorSummary.FieldError> list = new ArrayList<>(
            List.of(new ErrorSummary.FieldError("メールアドレス", MessageId.E_00001)));
        ErrorSummary one = new ErrorSummary(list);
        list.add(new ErrorSummary.FieldError("氏名", MessageId.E_00001));

        assertThat(none.hasErrors()).isFalse();
        assertThat(one.count()).as("作成後の変更は反映しない").isEqualTo(1);
        assertThat(one.headline()).isEqualTo("入力内容にエラーが1件あります。");
        assertThat(one.errors().get(0).fieldName()).isEqualTo("メールアドレス");
    }

    @Test
    @Tag("S-14-001/D-11004/1")
    @DisplayName("HTMLに出す利用者入力はエスケープする")
    void htmlEscape() {
        assertThat(HtmlEscaper.escape("<script>alert('x')</script>"))
            .isEqualTo("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;");
        assertThat(HtmlEscaper.escape("\" onmouseover=\"a&b`")).isEqualTo("&quot; onmouseover=&quot;a&amp;b&#96;");
        assertThat(HtmlEscaper.escape(null)).isEmpty();
        assertThat(HtmlEscaper.escape("山田")).isEqualTo("山田");
    }

    @Test
    @Tag("S-14-001/D-11006/1")
    @DisplayName("CSRFトークンはセッションにひもづき、別のセッション・改ざん・なしは通らない。更新はGET以外で検証する")
    void csrf() {
        CsrfTokens tokens = new CsrfTokens("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        String t = tokens.issue("session-a");

        assertThat(tokens.isValid("session-a", t)).isTrue();
        assertThat(tokens.isValid("session-b", t)).isFalse();
        assertThat(tokens.isValid("session-a", t + "x")).isFalse();
        assertThat(tokens.isValid("session-a", null)).isFalse();
        assertThat(tokens.isValid(null, t)).isFalse();
        assertThat(CsrfTokens.requiresToken("POST")).isTrue();
        assertThat(CsrfTokens.requiresToken("delete")).isTrue();
        assertThat(CsrfTokens.requiresToken("GET")).isFalse();
        assertThat(CsrfTokens.requiresToken("get")).isFalse();
        assertThat(CsrfTokens.requiresToken(null)).isTrue();
        assertThatThrownBy(() -> new CsrfTokens(new byte[31])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.issue("")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-13-001/D-10005/1")
    @DisplayName("メールアドレスは先頭1文字とドメイン以外を伏字にする")
    void masking() {
        assertThat(Masking.email("taro.yamada@example.com")).isEqualTo("t***@example.com");
        assertThat(Masking.email("not-an-email")).isEqualTo("***");
        assertThat(Masking.email("@example.com")).isEqualTo("***");
        assertThat(Masking.email(null)).isEmpty();
    }

    @Test
    @Tag("S-13-001/D-10004/1")
    @Tag("S-13-001/D-10009/1")
    @DisplayName("ログの1行に日時・レベル・イベントID・相関ID・機能ID・結果・所要時間を出し、改行で行を偽造できない")
    void logLine() {
        List<String> lines = new ArrayList<>();
        Clock clock = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneId.of("Asia/Tokyo"));
        AppLogger logger = new AppLogger((level, line) -> lines.add(level + "|" + line), clock);

        logger.log(LogLevel.INFO, "LOGIN", "c-1", "S-22-002", "OK", Duration.ofMillis(42));
        logger.log(LogLevel.WARN, "A\nB level=ERROR", null, "", "NG", null);

        assertThat(lines.get(0)).isEqualTo("INFO|time=2025-01-01T09:00:00+09:00 level=INFO eventId=LOGIN "
            + "correlationId=c-1 functionId=S-22-002 result=OK elapsedMs=42");
        assertThat(lines.get(1)).contains("eventId=A_B_level=ERROR", "correlationId=-", "functionId=-", "elapsedMs=0")
            .doesNotContain("\n");
    }

    @Test
    @Tag("S-13-001/D-10008/1")
    @DisplayName("監視対象のイベントは決まったIDとレベルで出る")
    void monitoredEvents() {
        List<String> lines = new ArrayList<>();
        AppLogger logger = new AppLogger((level, line) -> lines.add(level + "|" + line),
            Clock.fixed(Instant.EPOCH, ZoneId.of("Asia/Tokyo")));

        logger.monitored(MonitoredEvent.AUTH_FAILURE, "c-1", "S-22-002", "NG", Duration.ZERO);
        logger.monitored(MonitoredEvent.JOB_ABNORMAL, "c-2", "J110", "NG", Duration.ZERO);

        assertThat(lines.get(0)).startsWith("WARN|").contains("eventId=AUTH_FAILURE");
        assertThat(lines.get(1)).startsWith("ERROR|").contains("eventId=JOB_ABNORMAL");
        assertThat(MonitoredEvent.values()).hasSize(6);
    }
}
