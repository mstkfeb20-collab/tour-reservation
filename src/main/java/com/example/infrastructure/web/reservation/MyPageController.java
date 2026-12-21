package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationInquiry;
import com.example.infrastructure.web.MemberDataAuthorization;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public final class MyPageController {
    private final ReservationInquiry inquiry;
    private final VisitorSession visitors;
    private final MemberDataAuthorization authorization;
    private final ReservationScreenCommon screen;

    public MyPageController(ReservationInquiry inquiry, VisitorSession visitors,
                            MemberDataAuthorization authorization, ReservationScreenCommon screen) {
        this.inquiry = inquiry;
        this.visitors = visitors;
        this.authorization = authorization;
        this.screen = screen;
    }

    @MemberRequired
    @GetMapping("/mypage")
    public String show(@RequestParam(defaultValue = "0") int page, HttpServletRequest request,
                       HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        authorization.requireOwner(visitor, visitor.memberId());
        model.addAttribute("reservations", inquiry.list(visitor.memberId(), page));
        screen.addHeader(model, visitor);
        screen.noStore(response);
        return "reservation/mypage";
    }
}
