package com.example.infrastructure.web.reservation;

import com.example.application.reservation.GetReservationCompletion;
import com.example.infrastructure.config.TransferAccountSettings;
import com.example.infrastructure.web.MemberDataAuthorization;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;

@Controller
public final class ReservationCompletionController {
    private final GetReservationCompletion getReservationCompletion;
    private final VisitorSession visitors;
    private final MemberDataAuthorization authorization;
    private final TransferAccountSettings transferAccountSettings;
    private final ReservationScreenCommon screenCommon;

    public ReservationCompletionController(GetReservationCompletion getReservationCompletion, VisitorSession visitors,
                                            MemberDataAuthorization authorization, TransferAccountSettings transferAccountSettings,
                                            ReservationScreenCommon screenCommon) {
        this.getReservationCompletion = getReservationCompletion;
        this.visitors = visitors;
        this.authorization = authorization;
        this.transferAccountSettings = transferAccountSettings;
        this.screenCommon = screenCommon;
    }

    @MemberRequired
    @org.springframework.web.bind.annotation.GetMapping("/reservations/completed/{reservationNo}")
    public String completed(@org.springframework.web.bind.annotation.PathVariable String reservationNo,
                            jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        var completion = getReservationCompletion.get(reservationNo);
        authorization.requireOwner(visitor, completion == null ? null : completion.memberId());
        model.addAttribute("completion", completion);
        model.addAttribute("transferAccountSettings", transferAccountSettings);
        screenCommon.addHeader(model, visitor);
        screenCommon.noStore(response);
        return "reservation/completed";
    }
}
