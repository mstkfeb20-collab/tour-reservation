package com.example.infrastructure.web.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.OutboundRequestType;
import com.example.domain.code.PaymentMethod;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.SendResult;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.config.TransferAccountSettings;
import com.example.infrastructure.outbound.SmtpMailOutboundSender;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;

@SpringBootTest(properties = {
    "app.security.csrf-secret=0123456789abcdef0123456789abcdef",
    "app.transfer-account.bank-name=別の銀行",
    "app.transfer-account.bank-branch=別の支店",
    "app.transfer-account.account-type=別の口座種別",
    "app.transfer-account.account-holder=別の口座名義"
})
@AutoConfigureMockMvc
@DisplayName("振込先の共通設定")
class TransferAccountSettingsTest extends ReservationConfirmationTestSupport {

    private final JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
    @Autowired ObjectMapper objectMapper;
    @Autowired SmtpMailOutboundSender.Settings mailSettings;
    @Autowired TransferAccountSettings transferAccountSettings;

    @Test
    @DisplayName("設定した振込先が完了画面と振込予約メールに反映される")
    void configuredAccountIsSharedByScreenAndMail() throws Exception {
        ReservationFlow flow = confirmation(PaymentMethod.BANK_TRANSFER, true);
        String location = complete(flow, true).getResponse().getHeader("Location");
        String completed = mvc.perform(get(location).cookie(flow.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(completed).contains("別の銀行", "別の支店", "別の口座種別", "口座名義: 別の口座名義")
            .doesNotContain("サンプル銀行", "サンプル支店", "サンプルツアー");

        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        String payload = """
            {"template":"M-00003","to":"member@example.com","representativeName":"山田太郎",
             "reservationNo":"ABC234567890","tourName":"京都の旅","departureDate":"2030-01-19",
             "participantCount":2,"totalPrice":123456,"taxAmount":11223,
             "accountNumber":"1234567890","paymentDueDate":"2029-12-01"}
            """;
        OutboundRequest request = new OutboundRequest(UUID.randomUUID(), "mail-test", OutboundRequestType.MAIL,
            null, null, payload, OutboundRequestStatus.PENDING, 0, Instant.EPOCH, null, null);
        var sender = new FoundationConfig().smtpMailOutboundSender(mailSender, objectMapper, mailSettings,
            transferAccountSettings);
        assertThat(sender.send(request)).isEqualTo(new SendResult.Succeeded("MAIL_ACCEPTED"));
        var message = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(message.capture());
        assertThat(message.getValue().getContent()).asString()
            .contains("別の銀行別の支店 別の口座種別 1234567890 別の口座名義")
            .doesNotContain("サンプル銀行", "サンプル支店", "サンプルツアー");
    }
}
