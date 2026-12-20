package com.example.infrastructure.web.member;

import com.example.application.member.MemberWithdrawal;
import com.example.application.member.MemberWithdrawalResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.SessionEndReason;
import com.example.domain.member.MemberWithdrawalStore.Reservation;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** SC-13 退会。 */
@Controller
public class MemberWithdrawalController {

    static final String WITHDRAWAL_PATH = "/members/withdrawal";
    static final String VIEW_INPUT = "member/withdrawal/input";
    static final String VIEW_COMPLETE = "member/withdrawal/complete";
    private static final String WITHDRAWAL_ACTION = "MEMBER_WITHDRAWAL";

    private final MemberWithdrawal withdrawal;
    private final ReceptionTokens receptionTokens;
    private final VisitorSession visitors;
    private final int departureRetentionYears;

    public MemberWithdrawalController(MemberWithdrawal withdrawal, ReceptionTokens receptionTokens,
                                      VisitorSession visitors,
                                      @Value("${app.retention.departure-years}") int departureRetentionYears) {
        if (departureRetentionYears < 1) {
            throw new IllegalArgumentException("departure retention must be positive");
        }
        this.withdrawal = withdrawal;
        this.receptionTokens = receptionTokens;
        this.visitors = visitors;
        this.departureRetentionYears = departureRetentionYears;
    }

    @GetMapping(WITHDRAWAL_PATH)
    @MemberRequired
    public String input(HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = visitors.resolve(request, response);
        var preview = withdrawal.preview(current.memberId());
        if (preview.status() == MemberWithdrawalResult.Status.MEMBER_NOT_FOUND) {
            return "redirect:/login?retry=1";
        }
        return showInput(model, current, preview.memberName(), preview.blockingReservations(), null, response);
    }

    @PostMapping(WITHDRAWAL_PATH)
    @MemberRequired
    public String withdraw(@RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                           @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false) String receiptToken,
                           @RequestParam(name = "confirmed", defaultValue = "false") boolean confirmed,
                           @RequestParam(name = "currentPassword", required = false) String currentPassword,
                           HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = visitors.resolve(request, response);
        visitors.requireCsrf(current, csrf);
        var accepted = receptionTokens.execute(current.sessionId(), WITHDRAWAL_ACTION, receiptToken,
            () -> withdrawal.withdraw(current.memberId(), confirmed, currentPassword));
        if (accepted.isEmpty()) {
            return "redirect:" + WITHDRAWAL_PATH;
        }

        var result = accepted.get();
        if (result.status() == MemberWithdrawalResult.Status.WITHDRAWN) {
            visitors.clearSessionCookie(response);
            noStore(response);
            return "redirect:" + WITHDRAWAL_PATH + "/complete";
        }
        if (result.status() == MemberWithdrawalResult.Status.MEMBER_NOT_FOUND) {
            visitors.clearSessionCookie(response);
            return "redirect:/login?retry=1";
        }
        String error = switch (result.status()) {
            case BLOCKED -> null;
            case INVALID_INPUT -> "退会確認にチェックし、現在のパスワードを正しく入力してください。";
            case RETRY -> "状態が更新されました。内容を確認して、もう一度お試しください。";
            default -> null;
        };
        return showInput(model, current, result.memberName(), result.blockingReservations(), error, response);
    }

    @GetMapping(WITHDRAWAL_PATH + "/complete")
    public String complete(HttpServletResponse response, Model model) {
        noStore(response);
        model.addAttribute("loggedIn", false);
        model.addAttribute("departureRetentionYears", departureRetentionYears);
        return VIEW_COMPLETE;
    }

    private String showInput(Model model, VisitorSession.Current current, String memberName,
                             List<Reservation> reservations, String error, HttpServletResponse response) {
        noStore(response);
        model.addAttribute("loggedIn", true);
        model.addAttribute("departureRetentionYears", departureRetentionYears);
        model.addAttribute("memberName", memberName);
        model.addAttribute("blockingReservations", reservations);
        model.addAttribute("hasBlockingReservations", !reservations.isEmpty());
        model.addAttribute("errorMessage", error);
        model.addAttribute("csrfToken", visitors.csrfToken(current));
        model.addAttribute("logoutReceiptToken",
            receptionTokens.issue(current.sessionId(), SessionEndReason.LOGOUT.code()));
        model.addAttribute("receiptToken", receptionTokens.issue(current.sessionId(), WITHDRAWAL_ACTION));
        return VIEW_INPUT;
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}
