package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationInquiry;
import com.example.infrastructure.config.TransferAccountSettings;
import com.example.infrastructure.web.MemberDataAuthorization;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

@Controller
public final class ReservationDetailController {
    private final ReservationInquiry inquiry;
    private final VisitorSession visitors;
    private final MemberDataAuthorization authorization;
    private final TransferAccountSettings transferAccount;
    private final ReservationScreenCommon screen;

    public ReservationDetailController(ReservationInquiry inquiry, VisitorSession visitors,
                                       MemberDataAuthorization authorization, TransferAccountSettings transferAccount,
                                       ReservationScreenCommon screen) {
        this.inquiry = inquiry;
        this.visitors = visitors;
        this.authorization = authorization;
        this.transferAccount = transferAccount;
        this.screen = screen;
    }

    @MemberRequired
    @GetMapping("/reservations/{reservationId}")
    public String show(@PathVariable long reservationId, HttpServletRequest request,
                       HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        authorization.requireOwner(visitor, visitor.memberId());
        var detail = inquiry.detail(visitor.memberId(), reservationId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("view", detail);
        model.addAttribute("transferAccount", transferAccount);
        screen.addHeader(model, visitor);
        screen.noStore(response);
        return "reservation/detail";
    }
}
