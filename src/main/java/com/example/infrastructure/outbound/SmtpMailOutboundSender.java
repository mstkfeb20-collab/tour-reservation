package com.example.infrastructure.outbound;

import com.example.domain.code.OutboundRequestType;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.OutboundSender;
import com.example.domain.outbound.SendResult;
import com.example.infrastructure.config.TransferAccountSettings;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.mail.MailSendException;

/** SMTP implementation of the persisted mail request sender. */
public final class SmtpMailOutboundSender implements OutboundSender {

    private static final DateTimeFormatter JAPANESE_DATE =
        DateTimeFormatter.ofPattern("yyyy年M月d日（E）", Locale.JAPANESE);
    private static final String INVALID_REQUEST = "MAIL_INVALID_REQUEST";
    private static final String CONNECTION_FAILED = "MAIL_CONNECTION_FAILED";
    private static final String DELIVERY_UNKNOWN = "MAIL_DELIVERY_UNKNOWN";
    private static final String ACCEPTED = "MAIL_ACCEPTED";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z][A-Za-z0-9]*)}");

    private final JavaMailSender mailSender;
    private final ObjectMapper objectMapper;
    private final Settings settings;
    private final TransferAccountSettings transferAccountSettings;

    public SmtpMailOutboundSender(JavaMailSender mailSender, ObjectMapper objectMapper, Settings settings,
                                  TransferAccountSettings transferAccountSettings) {
        this.mailSender = mailSender;
        this.objectMapper = objectMapper;
        this.settings = settings;
        this.transferAccountSettings = transferAccountSettings;
    }

    @Override
    public OutboundRequestType type() {
        return OutboundRequestType.MAIL;
    }

    @Override
    public SendResult send(OutboundRequest request) {
        MimeMessage message;
        try {
            JsonNode payload = objectMapper.readTree(request.payload());
            RenderedMail rendered = render(payload);
            InternetAddress from = address(settings.from());
            InternetAddress to = address(rendered.to());
            message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(rendered.subject());
            helper.setText(rendered.body(), false);
        } catch (JsonProcessingException | IllegalArgumentException | MessagingException e) {
            return new SendResult.NotDelivered(INVALID_REQUEST);
        }
        try {
            mailSender.send(message);
            return new SendResult.Succeeded(ACCEPTED);
        } catch (MailSendException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Mail server connection failed")) {
                return new SendResult.NotDelivered(CONNECTION_FAILED);
            }
            return new SendResult.Unknown(DELIVERY_UNKNOWN);
        } catch (RuntimeException e) {
            return new SendResult.Unknown(DELIVERY_UNKNOWN);
        }
    }

    private RenderedMail render(JsonNode payload) {
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("メール要求の形式が正しくありません");
        }
        String to = text(payload, "to");
        String template = switch (text(payload, "template")) {
            case "M-00001", "MEMBER_REGISTERED" -> "M-00001";
            case "M-00002", "MEMBER_ALREADY_REGISTERED", "REGISTERED_NOTICE" -> "M-00002";
            case "M-00003", "RESERVATION_CONFIRMED" -> "M-00003";
            case "M-00004" -> "M-00004";
            case "M-00005" -> "M-00005";
            case "M-00006" -> "M-00006";
            case "M-00007" -> "M-00007";
            case "M-00008" -> "M-00008";
            case "M-00009" -> "M-00009";
            case "M-00012" -> "M-00012";
            default -> throw new IllegalArgumentException("未対応のメール文面です");
        };
        Map<String, String> values = new HashMap<>();
        values.put("serviceName", settings.serviceName());
        values.put("contact", settings.contact());
        values.put("siteUrl", settings.siteUrl());
        switch (template) {
            case "M-00001" -> {
                values.put("lastName", text(payload, "lastName"));
                values.put("firstName", text(payload, "firstName"));
                values.put("email", text(payload, "email"));
            }
            case "M-00002", "M-00012" -> { }
            default -> {
                values.put("reservationNo", text(payload, "reservationNo"));
                values.put("representativeName", text(payload, "representativeName"));
                values.put("tourName", text(payload, "tourName"));
                values.put("departureDate", date(payload, "departureDate"));
            }
        }
        switch (template) {
            case "M-00003", "M-00004" -> {
                values.put("participantCount", Integer.toString(integer(payload, "participantCount")));
                values.put("totalPrice", yen(payload, "totalPrice"));
                values.put("taxAmount", yen(payload, "taxAmount"));
                if (template.equals("M-00003")) {
                    values.put("bankName", transferAccountSettings.bankName());
                    values.put("bankBranch", transferAccountSettings.bankBranch());
                    values.put("accountType", transferAccountSettings.accountType());
                    values.put("accountNumber", text(payload, "accountNumber"));
                    values.put("accountHolder", transferAccountSettings.accountHolder());
                    values.put("paymentDueDate", date(payload, "paymentDueDate"));
                }
            }
            case "M-00005" -> {
                values.put("amount", yen(payload, "amount"));
                values.put("totalPrice", yen(payload, "totalPrice"));
                int excess = integer(payload, "excessAmount");
                values.put("refundNotice", excess > 0
                    ? "旅行代金を超えた分（" + yen(payload, "excessAmount") + "円）は返金します。\n" : "");
            }
            case "M-00006" -> {
                values.put("cancellationFee", yen(payload, "cancellationFee"));
                values.put("refundClaimNotice", text(payload, "refundClaimNotice"));
            }
            case "M-00007" -> {
                values.put("paymentDueDate", date(payload, "paymentDueDate"));
                values.put("penaltyFee", yen(payload, "penaltyFee"));
                values.put("refundClaimNotice", text(payload, "refundClaimNotice"));
            }
            case "M-00009" -> values.put("refundNotice", text(payload, "refundNotice"));
            default -> { }
        }
        String content = loadTemplate(template);
        int separator = content.indexOf('\n');
        if (separator < 0 || !content.endsWith("\n")) {
            throw new IllegalStateException("メール雛形の形式が正しくありません: " + template);
        }
        return new RenderedMail(to, substitute(content.substring(0, separator), values),
            substitute(content.substring(separator + 1, content.length() - 1), values));
    }

    private static String loadTemplate(String template) {
        try {
            return new ClassPathResource("mail/" + template + ".txt").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("メール雛形を読み込めません: " + template, e);
        }
    }

    private static String substitute(String template, Map<String, String> values) {
        return PLACEHOLDER.matcher(template).replaceAll(match -> {
            String value = values.get(match.group(1));
            if (value == null) {
                throw new IllegalStateException("メール雛形の項目がありません: " + match.group(1));
            }
            return Matcher.quoteReplacement(value);
        });
    }

    private static String text(JsonNode payload, String field) {
        JsonNode value = payload.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException("メール要求の項目がありません");
        }
        return value.textValue();
    }

    private static int integer(JsonNode payload, String field) {
        JsonNode value = payload.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw new IllegalArgumentException("メール要求の数値が正しくありません");
        }
        return value.intValue();
    }

    private static String yen(JsonNode payload, String field) {
        return NumberFormat.getIntegerInstance(Locale.JAPAN).format(integer(payload, field));
    }

    private static String date(JsonNode payload, String field) {
        return LocalDate.parse(text(payload, field)).format(JAPANESE_DATE);
    }

    private static InternetAddress address(String value) throws MessagingException {
        InternetAddress address = new InternetAddress(value, true);
        address.validate();
        return address;
    }

    public record Settings(String from, String serviceName, String contact, String siteUrl) {
    }

    private record RenderedMail(String to, String subject, String body) {
    }
}
