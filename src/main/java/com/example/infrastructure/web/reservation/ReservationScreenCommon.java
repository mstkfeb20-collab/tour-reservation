package com.example.infrastructure.web.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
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
}
