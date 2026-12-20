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
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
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
        String template = text(payload, "template");
        String subject;
        String body;
        switch (template) {
            case "M-00001", "MEMBER_REGISTERED" -> {
                String name = text(payload, "lastName") + text(payload, "firstName");
                subject = "【" + settings.serviceName() + "】会員登録が完了しました";
                body = name + "様\n\n"
                    + settings.serviceName() + "をご利用いただき、ありがとうございます。\n"
                    + "会員登録が完了しました。次のメールアドレスでログインできます。\n\n"
                    + "ログインID（メールアドレス）: " + text(payload, "email") + "\n"
                    + "ログイン: " + settings.siteUrl() + "\n\n"
                    + "このメールにお心当たりがない場合は、お手数ですが"
                    + settings.contact() + "までご連絡ください。";
            }
            case "M-00002", "MEMBER_ALREADY_REGISTERED", "REGISTERED_NOTICE" -> {
                subject = "【" + settings.serviceName() + "】会員登録のお申し込みについて";
                body = settings.serviceName() + "をご利用いただき、ありがとうございます。\n\n"
                    + "このメールアドレスで会員登録のお申し込みがありましたが、このメールアドレスは"
                    + "すでに会員として登録されています。新しい会員は登録していません。\n"
                    + "登録済みのメールアドレスでログインしてください。\n"
                    + "ログイン: " + settings.siteUrl() + "\n\n"
                    + "お申し込みにお心当たりがない場合は、このメールを破棄してください。会員情報は変わっていません。\n"
                    + "ご不明な点は" + settings.contact() + "までご連絡ください。";
            }
            case "M-00003", "RESERVATION_CONFIRMED" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName() + "】ご予約を承りました（予約番号 " + reservationNo + "）";
                body = reservationBody(payload, true);
            }
            case "M-00004" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName() + "】ご予約を承りました（予約番号 " + reservationNo + "）";
                body = reservationBody(payload, false);
            }
            case "M-00005" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName() + "】ご入金を確認しました（予約番号 " + reservationNo + "）";
                body = text(payload, "representativeName") + "様\n\n"
                    + "次のご予約について、ご入金を確認しました。ありがとうございます。\n\n"
                    + reservationSummary(payload) + "ご入金額: " + yen(payload, "amount") + "円\n\n"
                    + "ご予約の確認: " + settings.siteUrl();
            }
            case "M-00006" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName() + "】ご予約を取り消しました（予約番号 " + reservationNo + "）";
                body = text(payload, "representativeName") + "様\n\n"
                    + "次のご予約を取り消しました。\n\n" + reservationSummary(payload)
                    + "取消料: " + yen(payload, "cancellationFee") + "円\n"
                    + text(payload, "refundClaimNotice") + "\n\nまたのご利用をお待ちしております。";
            }
            case "M-00007" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName()
                    + "】お支払期限を過ぎたため、ご予約を取り消しました（予約番号 " + reservationNo + "）";
                body = text(payload, "representativeName") + "様\n\n"
                    + "次のご予約は、お支払期限（" + date(payload, "paymentDueDate")
                    + "）までにご入金を確認できなかったため、取り消しました。\n\n"
                    + reservationSummary(payload) + "違約料: " + yen(payload, "penaltyFee") + "円\n"
                    + text(payload, "refundClaimNotice") + "\n\n"
                    + "ご入金の行き違いなど、お心当たりがある場合は"
                    + settings.contact() + "までご連絡ください。";
            }
            case "M-00008" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName() + "】ツアーの催行が決まりました（予約番号 "
                    + reservationNo + "）";
                body = text(payload, "representativeName") + "様\n\n"
                    + "ご予約のツアーは、予定どおり催行することが決まりました。\n\n"
                    + reservationSummary(payload)
                    + "当日のご案内は、あらためてお知らせします。ご予約の確認: " + settings.siteUrl();
            }
            case "M-00009" -> {
                String reservationNo = text(payload, "reservationNo");
                subject = "【" + settings.serviceName() + "】ツアー催行中止のお知らせ（予約番号 "
                    + reservationNo + "）";
                body = text(payload, "representativeName") + "様\n\n"
                    + "誠に申し訳ございません。ご予約のツアーは、参加人数が最少催行人数に達しなかったため、"
                    + "催行を中止することになりました。\n\n"
                    + reservationSummary(payload) + text(payload, "refundNotice")
                    + "（お支払いいただいた代金は全額お返しします。取消料はかかりません）\n\n"
                    + "またのご利用を心よりお待ちしております。";
            }
            default -> throw new IllegalArgumentException("未対応のメール文面です");
        }
        return new RenderedMail(to, subject, body);
    }

    private String reservationBody(JsonNode payload, boolean bankTransfer) {
        String body = text(payload, "representativeName") + "様\n\n"
            + "ご予約ありがとうございます。次の内容でご予約を承りました。\n\n"
            + reservationSummary(payload)
            + "参加人数: " + integer(payload, "participantCount") + "名\n"
            + "お支払い金額: " + yen(payload, "totalPrice") + "円\n"
            + "お支払い方法: " + (bankTransfer ? "銀行振込" : "クレジットカード（決済は完了しています）") + "\n\n";
        if (bankTransfer) {
            body += "■お振込先\n" + transferAccountSettings.bankName() + transferAccountSettings.bankBranch() + " "
                + transferAccountSettings.accountType() + " " + text(payload, "accountNumber") + " "
                + transferAccountSettings.accountHolder() + "\n"
                + "お支払期限: " + date(payload, "paymentDueDate") + "\n"
                + "このご予約専用の口座です。振込手数料はお客様のご負担となります。\n"
                + "お支払期限までにご入金が確認できない場合、ご予約は取り消しとなり、違約料をご請求することがあります。\n\n";
        }
        return body + "ご予約の内容の変更はお受けしていません。変更をご希望の場合は、一度お取り消しのうえ、"
            + "あらためてご予約ください（取消料がかかります）。\n"
            + "ご予約の確認・お取り消し: " + settings.siteUrl();
    }

    private static String reservationSummary(JsonNode payload) {
        return "予約番号: " + text(payload, "reservationNo") + "\n"
            + "ツアー: " + text(payload, "tourName") + "\n"
            + "出発日: " + date(payload, "departureDate") + "\n";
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
