package com.example.infrastructure.web.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.domain.message.MessageId;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

@Component
final class ReservationScreenCommon {
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;

    ReservationScreenCommon(VisitorSession visitors, ReceptionTokens receptionTokens) {
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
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
}
