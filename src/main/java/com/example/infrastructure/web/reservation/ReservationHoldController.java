package com.example.infrastructure.web.reservation;

import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public final class ReservationHoldController {
    private final CancelReservationHold cancelReservationHold;
    private final VisitorSession visitors;
    private final ReservationScreenCommon screenCommon;

    public ReservationHoldController(CancelReservationHold cancelReservationHold, VisitorSession visitors,
                                     ReservationScreenCommon screenCommon) {
        this.cancelReservationHold = cancelReservationHold;
        this.visitors = visitors;
        this.screenCommon = screenCommon;
    }

    @MemberRequired
    @PostMapping("/reservations/cancel")
    public String cancel(@RequestParam MultiValueMap<String, String> values,
                         jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        long holdId = com.example.domain.input.WholeNumberInput.parse(values.getFirst("reservationHoldId"))
            .orElse(0);
        ReservationConfirmationResult result = cancelReservationHold.cancelHold(visitor.sessionId(),
            visitor.memberId(), holdId, values.getFirst("_receiptToken"));
        screenCommon.noStore(response);
        if (result instanceof ReservationConfirmationResult.Cancelled) {
            return "redirect:/tours";
        }
        return screenCommon.unavailable(model, response, visitor,
            screenCommon.confirmationRejectionMessage(((ReservationConfirmationResult.Rejected) result).reason()));
    }
}
