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
    @Tag("S-26-006/D-15001/1")
    @Tag("S-17-001/D-14006/1")
    @DisplayName("振込予約メールに予約情報とダミー振込先を差し込む")
    void reservationMailContainsAllRequiredInformation() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.of(
            "template", "M-00003", "to", "member@example.com", "representativeName", "山田太郎",
            "reservationNo", "ABC234567890", "tourName", "京都の旅", "departureDate", "2030-01-19",
            "participantCount", 2, "totalPrice", 123456, "accountNumber", "1234567890",
            "paymentDueDate", "2029-12-01"));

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
                Map.entry("totalPrice", 123456), Map.entry("amount", 123456),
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
        return payload;
    }

    private static OutboundRequest request(String payload) {
        return new OutboundRequest(UUID.randomUUID(), "mail-test", OutboundRequestType.MAIL, null, null, payload,
            OutboundRequestStatus.PENDING, 0, Instant.EPOCH, null, null);
    }
}
