package com.example.infrastructure.web.member;

import com.example.application.auth.Authenticator;
import com.example.application.auth.LoginResult;
import com.example.application.session.ReceptionTokens;
import com.example.application.session.SharedSessions;
import com.example.domain.auth.LoginInputRules;
import com.example.domain.code.SessionEndReason;
import com.example.domain.input.ErrorSummary;
import com.example.domain.message.MessageId;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/** SC-03 ログイン（S-21-002・S-22-002）。 */
@Controller
public class MemberLoginController {

    static final String VIEW_INPUT = "member/login/input";
    private static final String LOGIN_ACTION = "LOGIN";
    private static final String LOGOUT_ACTION = "LOGOUT";
    // Replace with SC-01 when its route exists.
    private static final String DEFAULT_DESTINATION = "/login";

    private final Authenticator authenticator;
    private final SharedSessions sessions;
    private final ReceptionTokens receptionTokens;
    private final VisitorSession visitors;

    public MemberLoginController(Authenticator authenticator, SharedSessions sessions, ReceptionTokens receptionTokens,
                                 VisitorSession visitors) {
        this.authenticator = authenticator;
        this.sessions = sessions;
        this.receptionTokens = receptionTokens;
        this.visitors = visitors;
    }

    @GetMapping("/login")
    public String input(@RequestParam(name = "returnTo", required = false) String returnTo,
                        @RequestParam(name = "retry", required = false) boolean retry,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        noStore(response);
        model.addAttribute("logoutReceiptToken",
            visitor.isLoggedIn() ? receptionTokens.issue(visitor.sessionId(), LOGOUT_ACTION) : null);
        return showInput(model, visitor, LoginForm.blank(), ErrorSummary.none(),
            retry ? MessageId.E_00004 : null, safeReturnTo(returnTo));
    }

    @PostMapping("/login")
    public String login(@ModelAttribute LoginForm form,
                        @RequestParam(name = "returnTo", required = false) String returnTo,
                        @RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                        @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false) String receiptToken,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        if (!visitors.hasValidCsrf(visitor, csrf)) {
            noStore(response);
            return "redirect:/login?retry=1";
        }
        String destination = safeReturnTo(returnTo);
        ErrorSummary errors = LoginInputRules.validate(form.email(), form.password());
        if (errors.hasErrors()) {
            noStore(response);
            return showInput(model, visitor, form, errors, null, destination);
        }
        if (visitor.isLoggedIn()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        var accepted = receptionTokens.execute(visitor.sessionId(), LOGIN_ACTION, receiptToken,
            () -> authenticator.login(form.email(), form.password(), visitor.sessionId()));
        if (accepted.isEmpty()) {
            noStore(response);
            return "redirect:/login?retry=1";
        }
        LoginResult result = accepted.get();
        if (result instanceof LoginResult.Failure failure) {
            noStore(response);
            return showInput(model, visitor, form, ErrorSummary.none(), failure.message(), destination);
        }
        LoginResult.Success success = (LoginResult.Success) result;
        visitors.setSessionCookie(response, success.sessionId());
        noStore(response);
        return "redirect:" + destination;
    }

    @PostMapping("/logout")
    public String logout(@RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                         @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false) String receiptToken,
                         HttpServletRequest request, HttpServletResponse response) {
        var visitor = visitors.resolve(request, response);
        if (!visitors.hasValidCsrf(visitor, csrf) || !visitor.isLoggedIn()) {
            noStore(response);
            return "redirect:/login?retry=1";
        }
        var accepted = receptionTokens.execute(visitor.sessionId(), LOGOUT_ACTION, receiptToken,
            () -> sessions.end(visitor.sessionId(), SessionEndReason.LOGOUT, Long.toString(visitor.memberId())));
        if (accepted.isEmpty()) {
            noStore(response);
            return "redirect:/login?retry=1";
        }
        visitors.clearSessionCookie(response);
        noStore(response);
        return "redirect:" + DEFAULT_DESTINATION;
    }

    private String showInput(Model model, VisitorSession.Current visitor, LoginForm form, ErrorSummary errors,
                             MessageId loginError, String returnTo) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        errors.errors().forEach(error -> fieldErrors.put(error.fieldName(), error.message().text()));
        model.addAttribute("form", form.withoutPassword());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("errorHeadline", errors.hasErrors() ? errors.headline() : null);
        model.addAttribute("fieldErrors", fieldErrors);
        model.addAttribute("errorSummary", errors.errors().stream()
            .map(error -> label(error.fieldName()) + "：" + error.message().text()).toList());
        model.addAttribute("loginError", loginError == null ? null : loginError.text());
        model.addAttribute("loggedIn", visitor.isLoggedIn());
        model.addAttribute("returnTo", returnTo);
        model.addAttribute("receiptToken", receptionTokens.issue(visitor.sessionId(), LOGIN_ACTION));
        return VIEW_INPUT;
    }

    private static String safeReturnTo(String candidate) {
        if (candidate == null || candidate.isBlank() || candidate.startsWith("//") || candidate.contains("\\")) {
            return DEFAULT_DESTINATION;
        }
        try {
            URI uri = URI.create(candidate);
            if (candidate.startsWith("/") && !uri.isAbsolute() && uri.getRawAuthority() == null) {
                return candidate;
            }
        } catch (IllegalArgumentException ignored) {
            return DEFAULT_DESTINATION;
        }
        return DEFAULT_DESTINATION;
    }

    private static String label(String field) {
        return switch (field) {
            case "email" -> "メールアドレス";
            case "password" -> "パスワード";
            default -> field;
        };
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}
