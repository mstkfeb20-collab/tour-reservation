package com.example.infrastructure.web.member;

import static com.example.domain.member.MemberProfileRules.ADDRESS;
import static com.example.domain.member.MemberProfileRules.BIRTH_DATE;
import static com.example.domain.member.MemberProfileRules.CURRENT_PW_FIELD;
import static com.example.domain.member.MemberProfileRules.EMAIL;
import static com.example.domain.member.MemberProfileRules.FIRST_NAME;
import static com.example.domain.member.MemberProfileRules.FIRST_NAME_KANA;
import static com.example.domain.member.MemberProfileRules.GENDER;
import static com.example.domain.member.MemberProfileRules.LAST_NAME;
import static com.example.domain.member.MemberProfileRules.LAST_NAME_KANA;
import static com.example.domain.member.MemberProfileRules.PW_CONFIRM_FIELD;
import static com.example.domain.member.MemberProfileRules.PW_FIELD;
import static com.example.domain.member.MemberProfileRules.PHONE;
import static com.example.domain.member.MemberProfileRules.POSTAL_CODE;

import com.example.application.member.MemberProfileChange;
import com.example.application.member.MemberProfileChange.PendingMemberChangeUnavailable;
import com.example.application.member.MemberProfileChangeResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.Gender;
import com.example.domain.code.SessionEndReason;
import com.example.domain.input.ErrorSummary;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/** SC-12 会員情報変更。 */
@Controller
@MemberRequired
public class MemberProfileController {

    static final String VIEW_INPUT = "member/profile/input";
    static final String VIEW_CONFIRM = "member/profile/confirm";
    static final String VIEW_COMPLETE = "member/profile/complete";
    static final String PROFILE_PATH = "/members/profile";
    private static final String CONFIRM_ACTION = "MEMBER_PROFILE_CONFIRM";
    private static final String UPDATE_ACTION = "MEMBER_PROFILE_UPDATE";

    private final MemberProfileChange profileChange;
    private final ReceptionTokens receptionTokens;
    private final VisitorSession visitors;
    private final PendingMemberChanges pendingChanges;

    public MemberProfileController(MemberProfileChange profileChange, ReceptionTokens receptionTokens,
                                   VisitorSession visitors, PendingMemberChanges pendingChanges) {
        this.profileChange = profileChange;
        this.receptionTokens = receptionTokens;
        this.visitors = visitors;
        this.pendingChanges = pendingChanges;
    }

    @GetMapping(PROFILE_PATH)
    public String input(HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = current(request, response);
        return showInput(model, current, MemberProfileForm.from(profileChange.currentProfile(current.memberId())),
            ErrorSummary.none(), response);
    }

    @PostMapping(PROFILE_PATH + "/confirm")
    public String confirm(@ModelAttribute MemberProfileForm form,
                          @RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                          @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false) String receiptToken,
                          HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = current(request, response);
        visitors.requireCsrf(current, csrf);
        if (!receptionTokens.consume(current.sessionId(), CONFIRM_ACTION, receiptToken)) {
            return "redirect:" + PROFILE_PATH;
        }
        var prepared = profileChange.prepare(current.memberId(), form.toInput());
        if (prepared.pending() == null) {
            return showInput(model, current, form, prepared.errors(), response);
        }
        String updateToken = receptionTokens.issue(current.sessionId(), UPDATE_ACTION);
        pendingChanges.put(current.sessionId(), current.memberId(), updateToken, prepared.pending());
        noStore(response);
        model.addAttribute("member", prepared.pending().profile());
        model.addAttribute("genderLabel", prepared.pending().profile().gender().label());
        model.addAttribute("passwordChangeRequested", prepared.pending().newPasswordHash().isPresent());
        addCommonModel(model, current);
        model.addAttribute("receiptToken", updateToken);
        return VIEW_CONFIRM;
    }

    @PostMapping(PROFILE_PATH + "/update")
    public String update(@RequestParam(name = VisitorSession.CSRF_PARAMETER, required = false) String csrf,
                         @RequestParam(name = VisitorSession.RECEIPT_PARAMETER, required = false)
                             String receiptToken,
                         HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = current(request, response);
        visitors.requireCsrf(current, csrf);
        var pending = pendingChanges.get(current.sessionId(), current.memberId(), receiptToken);
        if (pending.isEmpty()) {
            return "redirect:" + PROFILE_PATH;
        }
        Optional<MemberProfileChangeResult> accepted;
        try {
            accepted = receptionTokens.execute(current.sessionId(), UPDATE_ACTION, receiptToken,
                () -> profileChange.update(current.memberId(), current.sessionId(), receiptToken, pending.get()));
        } catch (PendingMemberChangeUnavailable e) {
            return "redirect:" + PROFILE_PATH;
        }
        if (accepted.isEmpty()) {
            return "redirect:" + PROFILE_PATH;
        }
        MemberProfileChangeResult result = accepted.get();
        if (!result.updated()) {
            return showInput(model, current, MemberProfileForm.from(pending.get().profile()),
                result.errors(), response);
        }
        noStore(response);
        return "redirect:" + PROFILE_PATH + "/complete";
    }

    @GetMapping(PROFILE_PATH + "/complete")
    public String complete(HttpServletRequest request, HttpServletResponse response, Model model) {
        var current = current(request, response);
        noStore(response);
        addCommonModel(model, current);
        return VIEW_COMPLETE;
    }

    private VisitorSession.Current current(HttpServletRequest request, HttpServletResponse response) {
        var current = visitors.resolve(request, response);
        if (!current.isLoggedIn()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return current;
    }

    private String showInput(Model model, VisitorSession.Current current, MemberProfileForm form,
                             ErrorSummary errors, HttpServletResponse response) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        List<String> summary = new ArrayList<>();
        errors.errors().forEach(error -> {
            fieldErrors.put(error.fieldName(), error.message().text());
            summary.add(label(error.fieldName()) + "：" + error.message().text());
        });
        noStore(response);
        model.addAttribute("form", form.withoutPasswords());
        model.addAttribute("genders", List.of(Gender.values()));
        addCommonModel(model, current);
        model.addAttribute("receiptToken", receptionTokens.issue(current.sessionId(), CONFIRM_ACTION));
        model.addAttribute("errorHeadline", errors.hasErrors() ? errors.headline() : null);
        model.addAttribute("fieldErrors", fieldErrors);
        model.addAttribute("errorSummary", summary);
        return VIEW_INPUT;
    }

    private void addCommonModel(Model model, VisitorSession.Current current) {
        model.addAttribute("loggedIn", true);
        model.addAttribute("csrfToken", visitors.csrfToken(current));
        model.addAttribute("logoutReceiptToken",
            receptionTokens.issue(current.sessionId(), SessionEndReason.LOGOUT.code()));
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
            case CURRENT_PW_FIELD -> "現在のパスワード";
            case PW_FIELD -> "新しいパスワード";
            case PW_CONFIRM_FIELD -> "新しいパスワード（確認）";
            default -> field;
        };
    }
}
