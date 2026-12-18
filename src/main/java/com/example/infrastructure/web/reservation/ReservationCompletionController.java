package com.example.infrastructure.web.reservation;

import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;

@Controller
public final class ReservationCompletionController extends ReservationControllerSupport {
    public ReservationCompletionController(ReservationControllerDependencies dependencies) {
        super(dependencies);
    }

    @MemberRequired
    @org.springframework.web.bind.annotation.GetMapping("/reservations/completed/{reservationNo}")
    public String completed(@org.springframework.web.bind.annotation.PathVariable String reservationNo,
                            jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        var completion = getReservationCompletion.get(reservationNo);
        authorization.requireOwner(visitor, completion == null ? null : completion.memberId());
        model.addAttribute("completion", completion);
        model.addAttribute("mailSettings", mailSettings);
        addHeader(model, visitor);
        noStore(response);
        return "reservation/completed";
    }
}
