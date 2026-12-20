package com.example.infrastructure.web.member;

import static com.example.domain.member.MemberRegistrationRules.ADDRESS;
import static com.example.domain.member.MemberRegistrationRules.AGREE_PRIVACY;
import static com.example.domain.member.MemberRegistrationRules.AGREE_TERMS;
import static com.example.domain.member.MemberRegistrationRules.BIRTH_DATE;
import static com.example.domain.member.MemberRegistrationRules.EMAIL;
import static com.example.domain.member.MemberRegistrationRules.FIRST_NAME;
import static com.example.domain.member.MemberRegistrationRules.FIRST_NAME_KANA;
import static com.example.domain.member.MemberRegistrationRules.GENDER;
import static com.example.domain.member.MemberRegistrationRules.LAST_NAME;
import static com.example.domain.member.MemberRegistrationRules.LAST_NAME_KANA;
import static com.example.domain.member.MemberRegistrationRules.PW_FIELD;
import static com.example.domain.member.MemberRegistrationRules.PW_CONFIRM_FIELD;
import static com.example.domain.member.MemberRegistrationRules.PHONE;
import static com.example.domain.member.MemberRegistrationRules.POSTAL_CODE;

import com.example.application.member.MemberRegistration;
import com.example.application.member.RegistrationResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.Gender;
import com.example.domain.code.SessionEndReason;
import com.example.domain.input.ErrorSummary;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/**
 * SC-04 会員登録（S-21-001）。入力 → 確認 → 完了の順（S-12-001/D-02009/1）。確認へ進むときも登録するときも、
 * サーバ側で入力を再び検査する（S-12-001/D-03006/1）。登録できるのは未ログインの訪問者だけ（S-22-001/D-11002/1）。
 */
@Controller
public class MemberRegistrationController {

    static final String VIEW_INPUT = "member/register/input";
    static final String VIEW_CONFIRM = "member/register/confirm";
    static final String VIEW_COMPLETE = "member/register/complete";
    private static final String CONFIRM_ACTION = "MEMBER_REGISTER_CONFIRM";
    private static final String REGISTER_ACTION = "MEMBER_REGISTER";

    private final MemberRegistration registration;
    private final ReceptionTokens receptionTokens;
    private final VisitorSession visitors;
    private final PendingRegistrations pending;

    public MemberRegistrationController(MemberRegistration registration, ReceptionTokens receptionTokens,
                                        VisitorSession visitors,
                                        PendingRegistrations pending) {
        this.registration = registration;
        this.receptionTokens = receptionTokens;
        this.visitors = visitors;
        this.pending = pending;
    }

    @GetMapping("/members/new")
    public String input(HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitor(request, response);
        return showInput(model, visitor, blankForm(), ErrorSummary.none());
    }

    @PostMapping("/members/new/confirm")
    public String confirm(@ModelAttribute MemberRegistrationForm form,
                          @RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                          @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false) String receiptToken,
                          HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, csrf);
        if (!receptionTokens.consume(visitor.sessionId(), CONFIRM_ACTION, receiptToken)) {
            return "redirect:/members/new";
        }
        var prepared = registration.prepare(form.toInput());
        if (prepared.pending() == null) {
            return showInput(model, visitor, form, prepared.errors());
        }
        if (visitor.isLoggedIn()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String registerToken = receptionTokens.issue(visitor.sessionId(), REGISTER_ACTION);
        pending.put(visitor.sessionId(), registerToken, prepared.pending());
        noStore(response);
        model.addAttribute("member", prepared.pending().member());
        model.addAttribute("genderLabel", prepared.pending().member().gender().label());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("receiptToken", registerToken);
        return VIEW_CONFIRM;
    }

    @PostMapping("/members")
    public String register(@RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                           @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false)
                               String receiptToken,
                           HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitor(request, response);
        visitors.requireCsrf(visitor, csrf);
        var waiting = pending.get(visitor.sessionId(), receiptToken);
        if (waiting.isEmpty()) {
            return "redirect:/members/new";
        }
        java.util.Optional<RegistrationResult> accepted;
        try {
            accepted = receptionTokens.execute(visitor.sessionId(), REGISTER_ACTION, receiptToken, () -> {
                RegistrationResult result = registration.register(waiting.get());
                if (!pending.consume(visitor.sessionId(), receiptToken)) {
                    throw new DraftAlreadyUsed();
                }
                return result;
            });
        } catch (DraftAlreadyUsed e) {
            return "redirect:/members/new";
        }
        if (accepted.isEmpty()) {
            return "redirect:/members/new";
        }
        RegistrationResult result = accepted.get();
        if (result instanceof RegistrationResult.Rejected rejected) {
            return showInput(model, visitor, MemberRegistrationForm.from(waiting.get().member()),
                rejected.errors());
        }

        return "redirect:/members/complete";
    }

    private static final class DraftAlreadyUsed extends RuntimeException {
    }

    @GetMapping("/members/complete")
    public String complete(HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = visitors.resolve(request, response);
        model.addAttribute("loggedIn", current.isLoggedIn());
        if (current.isLoggedIn()) {
            model.addAttribute("csrfToken", visitors.csrfToken(current));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(current.sessionId(), SessionEndReason.LOGOUT.code()));
        }
        return VIEW_COMPLETE;
    }

    private VisitorSession.Current visitor(HttpServletRequest request, HttpServletResponse response) {
        var visitor = visitors.resolve(request, response);
        if (visitor.isLoggedIn()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return visitor;
    }

    private String showInput(Model model, VisitorSession.Current visitor, MemberRegistrationForm form,
                             ErrorSummary errors) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        List<String> summary = new ArrayList<>();
        errors.errors().forEach(e -> {
            fieldErrors.put(e.fieldName(), e.message().text());
            summary.add(label(e.fieldName()) + "：" + e.message().text());
        });
        model.addAttribute("form", form.withoutPasswords());
        model.addAttribute("genders", List.of(Gender.values()));
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("receiptToken", receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION));
        model.addAttribute("errorHeadline", errors.hasErrors() ? errors.headline() : null);
        model.addAttribute("fieldErrors", fieldErrors);
        model.addAttribute("errorSummary", summary);
        return VIEW_INPUT;
    }

    private static MemberRegistrationForm blankForm() {
        return new MemberRegistrationForm("", "", "", "", "", "", "", "", "", "", "", "", false, false);
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    private static String label(String field) {
        return switch (field) {
            case LAST_NAME -> "氏名（漢字）姓";
            case FIRST_NAME -> "氏名（漢字）名";
            case LAST_NAME_KANA -> "氏名（カナ）姓";
            case FIRST_NAME_KANA -> "氏名（カナ）名";
            case BIRTH_DATE -> "生年月日";
            case GENDER -> "性別";
            case POSTAL_CODE -> "郵便番号";
            case ADDRESS -> "住所";
            case PHONE -> "電話番号";
            case EMAIL -> "メールアドレス";
            case PW_FIELD -> "パスワード";
            case PW_CONFIRM_FIELD -> "パスワード（確認）";
            case AGREE_TERMS -> "利用規約への同意";
            case AGREE_PRIVACY -> "個人情報の取扱いへの同意";
            default -> field;
        };
    }
}
