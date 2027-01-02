package com.example.infrastructure.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.OutboundRequestType;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.SendResult;
import com.example.infrastructure.config.TransferAccountSettings;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

@DisplayName("メール送信部品")
class SmtpMailOutboundSenderTest {

    private final JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SmtpMailOutboundSender sender = new SmtpMailOutboundSender(mailSender, objectMapper,
        new SmtpMailOutboundSender.Settings("no-reply@example.com", "ツアー予約", "support@example.com",
            "https://tour.example.com"),
        new TransferAccountSettings("サンプル銀行", "サンプル支店", "普通", "サンプルツアー"));

    @BeforeEach
    void setUp() {
        when(mailSender.createMimeMessage())
            .thenAnswer(ignored -> new MimeMessage(Session.getInstance(new Properties())));
    }

    @Test
    @Tag("S-26-001/D-15001/11")
    @Tag("S-17-001/D-14006/2")
    @DisplayName("会員登録メールは必要な値を含みパスワードを含めず配信サービスの受付を成功とする")
    void registrationMailIsRenderedAndAccepted() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.of(
            "template", "M-00001", "to", "member@example.com", "email", "member@example.com",
            "lastName", "山田", "firstName", "太郎"));

        SendResult result = sender.send(request(payload));

        assertThat(result).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        var message = capturedMessage();
        assertThat(message.getSubject()).isEqualTo("【ツアー予約】会員登録が完了しました");
        assertThat(message.getContent()).isInstanceOf(String.class)
            .asString().contains("山田太郎様", "member@example.com", "https://tour.example.com")
            .doesNotContain("Passw0rd!");
    }

    @Test
    @Tag("REQ-22004")
    @Tag("S-26-004/D-15001/9")
    @DisplayName("退会受付メールは宛先以外の会員情報なしで本文にアドレスを載せない")
    void withdrawalMailContainsNoMemberInformation() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.of(
            "template", "M-00012", "to", "member@example.com"));

        assertThat(sender.send(request(payload))).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        var message = capturedMessage();
        assertThat(message.getAllRecipients()).extracting(Object::toString).containsExactly("member@example.com");
        assertThat(message.getSubject()).isEqualTo("【ツアー予約】退会を受け付けました");
        assertThat(message.getContent()).isEqualTo(
            "ツアー予約をご利用いただき、ありがとうございました。\n"
                + "退会の手続きを受け付け、会員情報を削除しました。これからは、このメールアドレスと"
                + "パスワードでログインできません。\n"
                + "ご予約の記録は、決まった期間保管したあとに削除します。\n"
                + "退会の手続きにお心当たりがない場合は、お手数ですがsupport@example.comまでご連絡ください。");
        assertThat(message.getContent().toString()).doesNotContain("member@example.com");
    }

    @Test
    @Tag("S-26-006/D-15001/1")
    @Tag("S-17-001/D-14006/1")
    @DisplayName("振込予約メールに予約情報とダミー振込先を差し込む")
    void reservationMailContainsAllRequiredInformation() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.ofEntries(
            Map.entry("template", "M-00003"), Map.entry("to", "member@example.com"),
            Map.entry("representativeName", "山田太郎"), Map.entry("reservationNo", "ABC234567890"),
            Map.entry("tourName", "京都の旅"), Map.entry("departureDate", "2030-01-19"),
            Map.entry("participantCount", 2), Map.entry("totalPrice", 123456), Map.entry("taxAmount", 11223),
            Map.entry("accountNumber", "1234567890"), Map.entry("paymentDueDate", "2029-12-01")));

        SendResult result = sender.send(request(payload));

        assertThat(result).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        var message = capturedMessage();
        assertThat(message.getSubject()).contains("ABC234567890");
        assertThat(message.getContent()).asString()
            .contains("山田太郎様", "京都の旅", "2030年1月19日（土）", "参加人数: 2名",
                "123,456円", "サンプル銀行", "サンプル支店", "普通", "1234567890", "サンプルツアー",
                "2029年12月1日（土）")
            .doesNotContain("山田三郎");
    }

    @Test
    @DisplayName("残りのメール文面も対応し、カード予約では振込先を載せない")
    void rendersAllOtherMailTemplates() throws Exception {
        String[] templates = {"M-00002", "M-00004", "M-00005", "M-00006", "M-00007", "M-00008", "M-00009"};
        for (String template : templates) {
            String payload = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("template", template), Map.entry("to", "member@example.com"),
                Map.entry("email", "member@example.com"), Map.entry("lastName", "山田"),
                Map.entry("firstName", "太郎"), Map.entry("representativeName", "山田太郎"),
                Map.entry("reservationNo", "ABC234567890"), Map.entry("tourName", "京都の旅"),
                Map.entry("departureDate", "2030-01-19"), Map.entry("participantCount", 2),
                Map.entry("totalPrice", 123456), Map.entry("taxAmount", 11223),
                Map.entry("amount", 123456), Map.entry("excessAmount", 0),
                Map.entry("cancellationFee", 0), Map.entry("penaltyFee", 0),
                Map.entry("accountNumber", "1234567890"), Map.entry("paymentDueDate", "2029-12-01"),
                Map.entry("refundClaimNotice", "返金についての案内"),
                Map.entry("refundNotice", "返金についての案内")));

            assertThat(sender.send(request(payload))).isInstanceOf(SendResult.Succeeded.class);
        }
        var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        org.mockito.Mockito.verify(mailSender, org.mockito.Mockito.times(templates.length)).send(captor.capture());
        String cardMail = captor.getAllValues().get(1).getContent().toString();
        assertThat(cardMail).contains("クレジットカード").doesNotContain("サンプル銀行", "1234567890");
        for (MimeMessage message : captor.getAllValues()) {
            assertThat(message.getContent()).isInstanceOf(String.class);
        }
    }

    @Test
    @Tag("S-26-008/D-15001/15")
    @DisplayName("取消メールは取消料だけを載せ、消費税の内訳・注記を載せない")
    void cancellationMailOmitsTaxDetailsForSavedInclusivePrice() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.ofEntries(
            Map.entry("template", "M-00006"), Map.entry("to", "member@example.com"),
            Map.entry("representativeName", "山田太郎"), Map.entry("reservationNo", "ABC234567890"),
            Map.entry("tourName", "京都の旅"), Map.entry("departureDate", "2030-01-19"),
            Map.entry("totalPrice", 108000), Map.entry("exclusivePrice", 98182),
            Map.entry("taxAmount", 9818), Map.entry("taxRate", 0.10),
            Map.entry("cancellationFee", 21600), Map.entry("refundClaimNotice", "返金についての案内")));

        assertThat(sender.send(request(payload))).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));

        assertThat(capturedMessage().getContent()).asString()
            .contains("取消料: 21,600円")
            .doesNotContain("税抜", "消費税", "税率", "税込");
    }

    @Test
    @Tag("S-26-006/D-15001/32")
    @DisplayName("すべてのメールの件名と本文を改行まで維持する")
    void preservesCompleteMailContents() throws Exception {
        String summary = "予約番号: ABC234567890\nツアー: 京都の旅\n出発日: 2030年1月19日（土）\n";
        String reservationSubject = "【ツアー予約】ご予約を承りました（予約番号 ABC234567890）";
        String reservationStart = "山田太郎様\n\nご予約ありがとうございます。次の内容でご予約を承りました。\n\n"
            + summary + "参加人数: 2名\nお支払い金額（税込）: 123,456円（うち消費税 11,223円）\n";
        String reservationEnd = "ご予約の内容の変更はお受けしていません。変更をご希望の場合は、一度お取り消しのうえ、"
            + "あらためてご予約ください（取消料がかかります）。\nご予約の確認・お取り消し: https://tour.example.com";
        String[] subjects = {
            "【ツアー予約】会員登録が完了しました",
            "【ツアー予約】会員登録のお申し込みについて",
            reservationSubject, reservationSubject,
            "【ツアー予約】ご入金を確認しました（予約番号 ABC234567890）",
            "【ツアー予約】ご予約を取り消しました（予約番号 ABC234567890）",
            "【ツアー予約】お支払期限を過ぎたため、ご予約を取り消しました（予約番号 ABC234567890）",
            "【ツアー予約】ツアーの催行が決まりました（予約番号 ABC234567890）",
            "【ツアー予約】ツアー催行中止のお知らせ（予約番号 ABC234567890）"
        };
        String[] bodies = {
            "山田太郎様\n\nツアー予約をご利用いただき、ありがとうございます。\n"
                + "会員登録が完了しました。次のメールアドレスでログインできます。\n\n"
                + "ログインID（メールアドレス）: member@example.com\nログイン: https://tour.example.com\n\n"
                + "このメールにお心当たりがない場合は、お手数ですがsupport@example.comまでご連絡ください。",
            "ツアー予約をご利用いただき、ありがとうございます。\n\n"
                + "このメールアドレスで会員登録のお申し込みがありましたが、このメールアドレスは"
                + "すでに会員として登録されています。新しい会員は登録していません。\n"
                + "登録済みのメールアドレスでログインしてください。\nログイン: https://tour.example.com\n\n"
                + "お申し込みにお心当たりがない場合は、このメールを破棄してください。会員情報は変わっていません。\n"
                + "ご不明な点はsupport@example.comまでご連絡ください。",
            reservationStart + "お支払い方法: 銀行振込\n\n■お振込先\n"
                + "サンプル銀行サンプル支店 普通 1234567890 サンプルツアー\nお支払期限: 2029年12月1日（土）\n"
                + "このご予約専用の口座です。振込手数料はお客様のご負担となります。\n"
                + "お支払期限までにご入金が確認できない場合、ご予約は取り消しとなり、違約料をご請求することがあります。\n\n"
                + reservationEnd,
            reservationStart + "お支払い方法: クレジットカード（決済は完了しています）\n\n" + reservationEnd,
            "山田太郎様\n\n次のご予約について、ご入金を確認しました。ありがとうございます。\n\n"
                + summary + "ご入金額（累計）: 123,456円\n旅行代金（税込）: 123,456円\n\n"
                + "ご予約の確認: https://tour.example.com",
            "山田太郎様\n\n次のご予約を取り消しました。\n\n"
                + summary + "取消料: 0円\n返金についての案内\n\nまたのご利用をお待ちしております。",
            "山田太郎様\n\n次のご予約は、お支払期限（2029年12月1日（土））までに"
                + "ご入金を確認できなかったため、取り消しました。\n\n"
                + summary + "違約料: 0円\n返金についての案内\n\n"
                + "ご入金の行き違いなど、お心当たりがある場合はsupport@example.comまでご連絡ください。",
            "山田太郎様\n\nご予約のツアーは、予定どおり催行することが決まりました。\n\n"
                + summary + "当日のご案内は、あらためてお知らせします。ご予約の確認: https://tour.example.com",
            "山田太郎様\n\n誠に申し訳ございません。ご予約のツアーは、参加人数が最少催行人数に達しなかったため、"
                + "催行を中止することになりました。\n\n" + summary
                + "返金についての案内（お支払いいただいた代金は全額お返しします。取消料はかかりません）\n\n"
                + "またのご利用を心よりお待ちしております。"
        };
        String[] templates = {"M-00001", "M-00002", "M-00003", "M-00004", "M-00005", "M-00006",
            "M-00007", "M-00008", "M-00009", "MEMBER_REGISTERED", "MEMBER_ALREADY_REGISTERED",
            "REGISTERED_NOTICE", "RESERVATION_CONFIRMED"};
        int[] expected = {0, 1, 2, 3, 4, 5, 6, 7, 8, 0, 1, 1, 2};
        for (String template : templates) {
            String payload = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("template", template), Map.entry("to", "member@example.com"),
                Map.entry("email", "member@example.com"), Map.entry("lastName", "山田"),
                Map.entry("firstName", "太郎"), Map.entry("representativeName", "山田太郎"),
                Map.entry("reservationNo", "ABC234567890"), Map.entry("tourName", "京都の旅"),
                Map.entry("departureDate", "2030-01-19"), Map.entry("participantCount", 2),
                Map.entry("totalPrice", 123456), Map.entry("taxAmount", 11223),
                Map.entry("amount", 123456), Map.entry("excessAmount", 0),
                Map.entry("cancellationFee", 0), Map.entry("penaltyFee", 0),
                Map.entry("accountNumber", "1234567890"), Map.entry("paymentDueDate", "2029-12-01"),
                Map.entry("refundClaimNotice", "返金についての案内"),
                Map.entry("refundNotice", "返金についての案内")));
            assertThat(sender.send(request(payload))).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        }
        var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        org.mockito.Mockito.verify(mailSender, org.mockito.Mockito.times(templates.length)).send(captor.capture());
        for (int i = 0; i < templates.length; i++) {
            assertThat(captor.getAllValues().get(i).getSubject()).as(templates[i]).isEqualTo(subjects[expected[i]]);
            assertThat(captor.getAllValues().get(i).getContent()).as(templates[i]).isEqualTo(bodies[expected[i]]);
        }
    }

    @Test
    @Tag("REQ-22009")
    @Tag("S-26-009/D-15001/32")
    @DisplayName("過入金の確認には累計と旅行代金と超過分の返金案内を載せる")
    void paymentConfirmationIncludesOverpayment() throws Exception {
        String payload = paymentConfirmationPayload(110000, 100000, 10000);

        assertThat(sender.send(request(payload))).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        assertThat(capturedMessage().getContent()).asString().contains(
            "ご入金額（累計）: 110,000円\n旅行代金（税込）: 100,000円\n"
                + "旅行代金を超えた分（10,000円）は返金します。\n\nご予約の確認:");
    }

    @Test
    @Tag("REQ-22009")
    @Tag("S-26-009/D-15001/32")
    @DisplayName("ちょうどの入金の確認には返金案内の行を載せない")
    void paymentConfirmationOmitsRefundForExactPayment() throws Exception {
        String payload = paymentConfirmationPayload(100000, 100000, 0);

        assertThat(sender.send(request(payload))).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        assertThat(capturedMessage().getContent()).asString()
            .contains("ご入金額（累計）: 100,000円\n旅行代金（税込）: 100,000円\n\nご予約の確認:")
            .doesNotContain("返金");
    }

    private String paymentConfirmationPayload(int amount, int totalPrice, int excessAmount) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
            "template", "M-00005", "to", "member@example.com", "representativeName", "山田太郎",
            "reservationNo", "ABC234567890", "tourName", "京都の旅", "departureDate", "2030-01-19",
            "amount", amount, "totalPrice", totalPrice, "excessAmount", excessAmount));
    }

    @Test
    @DisplayName("差し込み値の中の雛形記号はそのまま出力する")
    void doesNotInterpretTemplateSyntaxInValues() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.of(
            "template", "M-00001", "to", "member@example.com", "email", "member@example.com",
            "lastName", "${serviceName}\\", "firstName", "$1"));

        assertThat(sender.send(request(payload))).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        assertThat(capturedMessage().getContent()).asString().startsWith("${serviceName}\\$1様\n");
    }

    @Test
    @DisplayName("要求形式の誤りはSMTPへ送らず確定した未配信として返す")
    void malformedRequestIsNotSent() throws Exception {
        assertNotDelivered("not JSON");
        assertNotDelivered("[]");
        assertNotDelivered("{\"template\":\"UNKNOWN\",\"to\":\"member@example.com\"}");
        assertNotDelivered("{\"template\":\"M-00001\",\"to\":\"member@example.com\"}");
        assertNotDelivered(objectMapper.writeValueAsString(Map.of(
            "template", "M-00001", "to", "bad@", "email", "member@example.com",
            "lastName", "山田", "firstName", "太郎")));
        assertNotDelivered(objectMapper.writeValueAsString(Map.of(
            "template", "M-00001", "to", "member@example.com", "email", "member@example.com",
            "lastName", "", "firstName", "太郎")));
        assertNotDelivered(objectMapper.writeValueAsString(Map.of(
            "template", "M-00001", "to", "member@example.com", "email", "member@example.com",
            "lastName", 1, "firstName", "太郎")));
        for (Object participantCount : new Object[] {null, "2", 2_147_483_648L, -1}) {
            assertNotDelivered(objectMapper.writeValueAsString(reservationPayload(participantCount)));
        }
        org.mockito.Mockito.verifyNoInteractions(mailSender);
    }

    @Test
    @DisplayName("メール要求のJSONは引用符や改行を安全にエスケープする")
    void mailPayloadEscapesStringValues() throws Exception {
        String name = "山田\"\\\b\f\n\r\t" + (char) 1 + "太郎";
        String payload = com.example.application.outbound.OutboundMailPayload.json("name", name);

        assertThat(objectMapper.readTree(payload).get("name").textValue()).isEqualTo(name);
        org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> com.example.application.outbound.OutboundMailPayload.json("orphan"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("SMTP接続前に失敗したときは未配信を返す")
    void smtpConnectionFailureIsNotDelivered() {
        Exception[] connectionFailures = {
            new ConnectException("Connection refused"),
            new UnknownHostException("mail.invalid"),
            new SocketTimeoutException("Connection timed out")
        };
        for (Exception failure : connectionFailures) {
            doThrow(new MailSendException("Mail server connection failed",
                new MessagingException("SMTP connection failed", failure)))
                .when(mailSender).send(any(MimeMessage.class));

            SendResult result = sender.send(request("""
                {"template":"M-00001","to":"member@example.com","email":"member@example.com",
                 "lastName":"山田","firstName":"太郎"}
                """));

            assertThat(result).isEqualTo(new SendResult.NotDelivered("MAIL_CONNECTION_FAILED"));
        }
    }

    @Test
    @DisplayName("SMTPの会話中に応答が不明なときは無条件再送しない結果を返す")
    void smtpFailureIsUnknown() {
        when(mailSender.createMimeMessage())
            .thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("Failed to send message",
            new MessagingException("SMTP response timed out", new SocketTimeoutException("Read timed out"))))
            .when(mailSender).send(any(MimeMessage.class));

        SendResult result = sender.send(request("""
            {"template":"M-00001","to":"member@example.com","email":"member@example.com",
             "lastName":"山田","firstName":"太郎"}
            """));

        assertThat(result).isEqualTo(new SendResult.Unknown("MAIL_DELIVERY_UNKNOWN"));
    }

    private MimeMessage capturedMessage() throws Exception {
        var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    private void assertNotDelivered(String payload) {
        assertThat(sender.send(request(payload))).isEqualTo(new SendResult.NotDelivered("MAIL_INVALID_REQUEST"));
    }

    private static Map<String, Object> reservationPayload(Object participantCount) {
        Map<String, Object> payload = new java.util.HashMap<>(Map.of(
            "template", "M-00003", "to", "member@example.com", "representativeName", "山田太郎",
            "reservationNo", "ABC234567890", "tourName", "京都の旅", "departureDate", "2030-01-19",
            "totalPrice", 123456, "accountNumber", "1234567890", "paymentDueDate", "2029-12-01"));
        if (participantCount != null) {
            payload.put("participantCount", participantCount);
        }
        payload.put("taxAmount", 11223);
        return payload;
    }

    private static OutboundRequest request(String payload) {
        return new OutboundRequest(UUID.randomUUID(), "mail-test", OutboundRequestType.MAIL, null, null, payload,
            OutboundRequestStatus.PENDING, 0, Instant.EPOCH, null, null);
    }
}
