package com.example.infrastructure.web.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.reservation.ReservationEntryResult;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationParameters;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;

@Component
final class ReservationScreenCommon {
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;
    private final ReservationParameters parameters;

    ReservationScreenCommon(VisitorSession visitors, ReceptionTokens receptionTokens,
                            ReservationParameters parameters) {
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
    }

    void addHeader(Model model, VisitorSession.Current visitor) {
        model.addAttribute("loggedIn", visitor.isLoggedIn());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("logoutReceiptToken",
            visitor.isLoggedIn() ? receptionTokens.issue(visitor.sessionId(), "LOGOUT") : null);
    }

    void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    String unavailable(Model model, HttpServletResponse response, VisitorSession.Current visitor, String message) {
        model.addAttribute("errorMessage", message);
        model.addAttribute("errorHeadline", "予約入力を開始できません。");
        model.addAttribute("errorSummary", List.of(message));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/unavailable";
    }

    String confirmationRejectionMessage(ReservationConfirmationResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                MessageId.E_00003.text();
            case SESSION_EXPIRED, MEMBER_UNAVAILABLE ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED, HOLD_UNAVAILABLE ->
                MessageId.E_00004.text();
            case INVALID_REQUEST ->
                MessageId.E_00001.text();
            case RESERVATION_NUMBER_UNAVAILABLE ->
                MessageId.S_00001.text();
        };
    }

    String rejectionMessage(ReservationEntryResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                MessageId.E_00003.text();
            case MEMBER_HOLD_EXISTS ->
                "別の予約を仮押さえ中です。予約入力を続ける前に前の仮押さえを確認してください。";
            case SESSION_EXPIRED ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED ->
                "この操作はすでに受け付けています。画面を更新してください。";
            case MEMBER_UNAVAILABLE ->
                "会員情報を確認できません。ログインし直してください。";
            case INVALID_REQUEST ->
                MessageId.E_00001.text();
        };
    }

    String bankTransferMessage(String messageId) {
        if (messageId == null) {
            return null;
        }
        if (MessageId.E_00010.id().equals(messageId)) {
            return MessageId.E_00010.text();
        }
        if (MessageId.E_00006.id().equals(messageId)) {
            return MessageId.E_00006.text();
        }
        if (MessageId.E_00011.id().equals(messageId)) {
            return MessageId.E_00011.text(parameters.bankTransferDaysBeforeDeparture());
        }
        return MessageId.E_00012.id().equals(messageId) ? MessageId.E_00012.text() : null;
    }

    String errorLabel(String field) {
        if (field.startsWith("participants[")) {
            return "参加者情報";
        }
        return switch (field) {
            case "contactPhone" -> "電話番号";
            case "contactEmail" -> "メールアドレス";
            case "paymentMethod" -> "支払方法";
            default -> "入力内容";
        };
    }

    Map<String, String> firstValues(MultiValueMap<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        values.forEach((key, items) -> {
            if (items != null && !items.isEmpty()) {
                result.put(key, items.get(0));
            }
        });
        return Map.copyOf(result);
    }
}
