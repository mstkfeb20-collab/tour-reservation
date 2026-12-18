package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ConfirmCardReservation;
import com.example.application.reservation.CheckCardReservationPayment;
import com.example.application.reservation.ConfirmBankReservation;
import com.example.application.reservation.GetReservationCompletion;
import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.StartReservationHold;
import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ReservationEntryResult;
import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.Gender;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.TourType;
import com.example.domain.message.MessageId;
import com.example.domain.security.CsrfTokens;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParticipantInput;
import com.example.domain.reservation.ReservationParty;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.MemberDataAuthorization;
import com.example.infrastructure.web.VisitorSession;
import com.example.infrastructure.outbound.SmtpMailOutboundSender;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.stereotype.Controller;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.util.MultiValueMap;

@Controller
public class ReservationController {

    private static final String CONFIRM_ACTION = "RESERVATION_CONFIRM";
    private static final String CONFIRMATION_SIGNATURE_PURPOSE = "RESERVATION_CONFIRM";

    private final ConfirmCardReservation confirmCardReservation;
    private final CheckCardReservationPayment checkCardReservationPayment;
    private final ConfirmBankReservation confirmBankReservation;
    private final GetReservationCompletion getReservationCompletion;
    private final StartReservationHold startReservationHold;
    private final CancelReservationHold cancelReservationHold;
    private final ResumeReservationEntry resumeReservationEntry;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;
    private final CsrfTokens confirmationSignatures;
    private final MemberDataAuthorization authorization;
    private final SmtpMailOutboundSender.Settings mailSettings;
    private final String cardWidgetUrl;

    public ReservationController(ConfirmCardReservation confirmCardReservation,
                                 CheckCardReservationPayment checkCardReservationPayment,
                                 ConfirmBankReservation confirmBankReservation,
                                 GetReservationCompletion getReservationCompletion,
                                 StartReservationHold startReservationHold,
                                 CancelReservationHold cancelReservationHold,
                                 ResumeReservationEntry resumeReservationEntry,
                                 VisitorSession visitors, ReceptionTokens receptionTokens,
                                 CsrfTokens confirmationSignatures, MemberDataAuthorization authorization,
                                 SmtpMailOutboundSender.Settings mailSettings,
                                 @Value("${app.payment.widget-url:https://payment.invalid/widget}") String cardWidgetUrl) {
        this.confirmCardReservation = confirmCardReservation;
        this.checkCardReservationPayment = checkCardReservationPayment;
        this.confirmBankReservation = confirmBankReservation;
        this.getReservationCompletion = getReservationCompletion;
        this.startReservationHold = startReservationHold;
        this.cancelReservationHold = cancelReservationHold;
        this.resumeReservationEntry = resumeReservationEntry;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
        this.confirmationSignatures = confirmationSignatures;
        this.authorization = authorization;
        this.mailSettings = mailSettings;
        this.cardWidgetUrl = allowedCardWidgetUrl(cardWidgetUrl);
    }

    private static String allowedCardWidgetUrl(String value) {
        java.net.URI uri = java.net.URI.create(value);
        String host = uri.getHost();
        String normalizedHost = host == null ? null : host.replace("[", "").replace("]", "");
        boolean localTest = normalizedHost != null && (normalizedHost.equals("localhost")
            || normalizedHost.equals("127.0.0.1") || normalizedHost.equals("::1"));
        boolean reservedDummy = normalizedHost != null && normalizedHost.endsWith(".invalid");
        if ((!localTest && !reservedDummy) || (localTest
            ? !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
            : !"https".equals(uri.getScheme())) || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("カード入力部品のURLは .invalid または localhost に限ります");
        }
        return uri.toString();
    }

    @MemberRequired
    @PostMapping("/reservations/new")
    public String start(@RequestParam(name = "departureId", required = false) String departureId,
                        @RequestParam(name = "adultCount", required = false) String adultCount,
                        @RequestParam(name = "childCount", required = false) String childCount,
                        @RequestParam(name = "infantCount", required = false) String infantCount,
                        @RequestParam(name = "replaceExisting", defaultValue = "false") boolean replaceExisting,
                        @RequestParam(name = "_csrf", required = false) String csrfToken,
                        @RequestParam(name = "_receiptToken", required = false) String receiptToken,
                        jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, csrfToken);
        var parsedDepartureId = com.example.domain.input.WholeNumberInput.parse(departureId);
        var party = ReservationParty.parse(adultCount, childCount, infantCount);
        if (parsedDepartureId.isEmpty() || parsedDepartureId.getAsLong() < 1 || party.isEmpty()) {
            model.addAttribute("errorMessage", MessageId.E_00001.text());
            model.addAttribute("errorHeadline", "入力内容にエラーがあります。");
            model.addAttribute("errorSummary", List.of("人数：" + MessageId.E_00001.text()));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/unavailable";
        }

        ReservationEntryResult result = startReservationHold.start(visitor.sessionId(), visitor.memberId(),
            parsedDepartureId.getAsLong(), party.get(), receiptToken, replaceExisting);
        if (result instanceof ReservationEntryResult.ExistingHold existingHold) {
            model.addAttribute("existingHold", existingHold);
            model.addAttribute("startReceiptToken", receiptToken);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("loggedIn", true);
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/hold-conflict";
        }
        if (result instanceof ReservationEntryResult.Rejected rejected) {
            model.addAttribute("errorMessage", rejectionMessage(rejected.reason()));
            model.addAttribute("errorHeadline", "予約入力を開始できません。");
            model.addAttribute("errorSummary", List.of(rejectionMessage(rejected.reason())));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/unavailable";
        }

        var started = (ReservationEntryResult.Started) result;
        model.addAttribute("reservation", started);
        model.addAttribute("participantSlots", participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("formValues", Map.of());
        model.addAttribute("fieldErrors", Map.of());
        model.addAttribute("errorHeadline", null);
        model.addAttribute("errorSummary", List.of());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION));
        model.addAttribute("loggedIn", true);
        model.addAttribute("logoutReceiptToken", receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
        model.addAttribute("bankTransferErrorMessage", bankTransferMessage(started.bankTransferError()));
        noStore(response);
        return "reservation/input";
    }

    @MemberRequired
    @PostMapping("/reservations/confirm")
    public String confirm(@RequestParam MultiValueMap<String, String> values,
                          jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        var requestedParty = ReservationParty.parse(values.getFirst("adultCount"), values.getFirst("childCount"),
            values.getFirst("infantCount"));
        if (requestedParty.isEmpty()) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        ReservationEntryResult entryResult = resumeReservationEntry.resume(visitor.sessionId(), visitor.memberId(),
            requestedParty.get().infants());
        if (!(entryResult instanceof ReservationEntryResult.Started started)
            || started.party().adults() != requestedParty.get().adults()
            || started.party().children() != requestedParty.get().children()) {
            return unavailable(model, response, visitor, rejectionMessage(
                entryResult instanceof ReservationEntryResult.Rejected rejected
                    ? rejected.reason() : ReservationEntryResult.Reason.INVALID_REQUEST));
        }

        Map<String, String> formValues = firstValues(values);
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        List<ParticipantView> participants = validateParticipants(started, values, fieldErrors);
        ReservationContact contact = ReservationContact.parse(
            values.getFirst("contactPhone"), values.getFirst("contactEmail")).orElse(null);
        if (contact == null) {
            fieldErrors.put("contactPhone", MessageId.E_00001.text());
            fieldErrors.put("contactEmail", MessageId.E_00001.text());
        }
        PaymentMethod paymentMethod = paymentMethod(values.getFirst("paymentMethod"));
        if (paymentMethod == null) {
            fieldErrors.put("paymentMethod", MessageId.E_00001.text());
        } else if (paymentMethod == PaymentMethod.BANK_TRANSFER && !started.bankTransferAvailable()) {
            fieldErrors.put("paymentMethod", bankTransferMessage(started.bankTransferError()));
        }
        if (!fieldErrors.isEmpty()) {
            return showInput(model, response, visitor, started, values.getFirst("_receiptToken"),
                formValues, fieldErrors);
        }

        var confirmation = new Confirmation(started, participants, contact, paymentMethod,
            started.paymentDeadline());
        var accepted = receptionTokens.execute(visitor.sessionId(), CONFIRM_ACTION,
            values.getFirst("_receiptToken"), () -> confirmation);
        if (accepted.isEmpty()) {
            fieldErrors.put("_receiptToken", "この操作はすでに受け付けています。画面を更新してください。");
            return showInput(model, response, visitor, started,
                receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION), formValues, fieldErrors);
        }
        String action = accepted.get().paymentMethod() == PaymentMethod.BANK_TRANSFER
            ? ReservationActions.BOOK : ReservationActions.CARD;
        return showConfirmation(model, response, visitor, accepted.get(),
            receptionTokens.issue(visitor.sessionId(), action), null, null, null, null);
    }

    @MemberRequired
    @PostMapping("/reservations/complete")
    public String complete(@RequestParam MultiValueMap<String, String> values,
                           jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, fieldErrors);
        if (confirmation == null || !fieldErrors.isEmpty()
            || confirmation.paymentMethod() != PaymentMethod.BANK_TRANSFER
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                signatureContent(confirmation), values.getFirst("_confirmationSignature"))) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        String receiptToken = values.getFirst("_receiptToken");
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showConfirmation(model, response, visitor, confirmation, receiptToken, null,
                "旅行条件書への同意が必要です。", null, null);
        }

        ReservationBooking booking = booking(confirmation);
        ReservationConfirmationResult result = confirmBankReservation.confirmBankTransfer(
            visitor.sessionId(), visitor.memberId(), booking, receiptToken);
        if (result instanceof ReservationConfirmationResult.Completed completed) {
            noStore(response);
            return "redirect:/reservations/completed/" + completed.reservationNo();
        }
        if (result instanceof ReservationConfirmationResult.TransferUnavailable unavailable) {
            Confirmation current = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), confirmation.paymentMethod(), confirmation.reservation().paymentDeadline());
            return showConfirmation(model, response, visitor, current, null,
                bankTransferMessage(unavailable.messageId()), null,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD),
                receptionTokens.issue(visitor.sessionId(), CancelReservationHold.ACTION));
        }
        if (result instanceof ReservationConfirmationResult.TermsChanged) {
            Confirmation updated = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), confirmation.paymentMethod(), confirmation.reservation().paymentDeadline());
            return showConfirmation(model, response, visitor, updated,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.BOOK),
                "振込支払期限が変わりました。内容を確認して、もう一度同意してください。", null, null, null);
        }
        ReservationConfirmationResult.Rejected rejected = (ReservationConfirmationResult.Rejected) result;
        return unavailable(model, response, visitor, confirmationRejectionMessage(rejected.reason()));
    }

    @MemberRequired
    @PostMapping("/reservations/card/input")
    public String cardInput(@RequestParam MultiValueMap<String, String> values,
                            jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                            Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, errors);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                signatureContent(confirmation), values.getFirst("_confirmationSignature"))) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showConfirmation(model, response, visitor, confirmation,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD), null,
                "旅行条件書への同意が必要です。", null, null);
        }
        return showCardEntry(model, response, visitor, confirmation, null);
    }

    @MemberRequired
    @PostMapping("/reservations/card")
    public String card(@RequestParam MultiValueMap<String, String> values,
                       jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, errors);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                signatureContent(confirmation), values.getFirst("_confirmationSignature"))) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showCardEntry(model, response, visitor, confirmation, "旅行条件書への同意が必要です。");
        }
        ReservationConfirmationResult result = confirmCardReservation.confirm(visitor.sessionId(), visitor.memberId(),
            booking(confirmation), values.getFirst("paymentToken"), values.getFirst("_receiptToken"));
        return cardResponse(result, model, response, visitor, confirmation);
    }

    @MemberRequired
    @PostMapping("/reservations/card/status")
    public String cardStatus(@RequestParam MultiValueMap<String, String> values,
                             jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                             Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        String receipt = values.getFirst("_receiptToken");
        String orderNo = values.getFirst("paymentOrderNo");
        var accepted = receptionTokens.execute(visitor.sessionId(), "CARD_STATUS", receipt, () -> orderNo);
        if (accepted.isEmpty()) {
            return unavailable(model, response, visitor, "この照会はすでに受け付けています。画面を更新してください。");
        }
        ReservationConfirmationResult result =
            checkCardReservationPayment.check(visitor.sessionId(), visitor.memberId(), accepted.get());
        return cardResponse(result, model, response, visitor, null);
    }

    @MemberRequired
    @PostMapping("/reservations/card/transfer")
    public String switchCardToTransfer(@RequestParam MultiValueMap<String, String> values,
                                       jakarta.servlet.http.HttpServletRequest request,
                                       HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, errors);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                signatureContent(confirmation), values.getFirst("_confirmationSignature"))
            || !"true".equals(values.getFirst("termsAgreed"))
            || !confirmation.reservation().bankTransferAvailable()) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        Confirmation transfer = new Confirmation(confirmation.reservation(), confirmation.participants(),
            confirmation.contact(), PaymentMethod.BANK_TRANSFER, confirmation.reservation().paymentDeadline());
        return showConfirmation(model, response, visitor, transfer,
            receptionTokens.issue(visitor.sessionId(), ReservationActions.BOOK), null, null, null, null);
    }

    private String showCardEntry(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                 Confirmation confirmation, String error) {
        model.addAttribute("confirmation", confirmation);
        model.addAttribute("confirmationSignature", confirmationSignatures.sign(visitor.sessionId(),
            CONFIRMATION_SIGNATURE_PURPOSE, signatureContent(confirmation)));
        model.addAttribute("receiptToken", receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD));
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("cardErrorMessage", error);
        model.addAttribute("cardWidgetUrl", cardWidgetUrl);
        model.addAttribute("cancellationTerms", cancellationTerms(confirmation.reservation().tourType()));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/card";
    }

    private String cardResponse(ReservationConfirmationResult result, Model model, HttpServletResponse response,
                                VisitorSession.Current visitor, Confirmation confirmation) {
        if (result instanceof ReservationConfirmationResult.Completed completed) {
            noStore(response);
            return "redirect:/reservations/completed/" + completed.reservationNo();
        }
        if (result instanceof ReservationConfirmationResult.CardFailed) {
            if (confirmation != null) {
                return showCardEntry(model, response, visitor, confirmation,
                    "カード決済が完了しませんでした。カード情報を再入力するか、振込に切り替えてください。");
            }
            model.addAttribute("resultMessage", "カード決済が完了しませんでした。予約は成立していません。");
            model.addAttribute("loggedIn", true);
            addHeader(model, visitor);
            noStore(response);
            return "reservation/card-result";
        }
        if (result instanceof ReservationConfirmationResult.CardPending pending) {
            model.addAttribute("paymentOrderNo", pending.paymentOrderNo());
            try {
                model.addAttribute("statusReceiptToken",
                    receptionTokens.issue(visitor.sessionId(), "CARD_STATUS"));
                model.addAttribute("loggedIn", true);
                addHeader(model, visitor);
            } catch (RuntimeException e) {
                noStore(response);
                return "redirect:/reservations/card/status/" + pending.paymentOrderNo();
            }
            noStore(response);
            return "reservation/card-pending";
        }
        if (result instanceof ReservationConfirmationResult.CardCancelled) {
            model.addAttribute("resultMessage", "催行中止または退会のため予約は成立せず、カード決済を全額取り消しました。");
            model.addAttribute("loggedIn", false);
            noStore(response);
            return "reservation/card-result";
        }
        ReservationConfirmationResult.Rejected rejected = (ReservationConfirmationResult.Rejected) result;
        return unavailable(model, response, visitor, confirmationRejectionMessage(rejected.reason()));
    }

    @MemberRequired
    @org.springframework.web.bind.annotation.GetMapping("/reservations/card/status/{paymentOrderNo}")
    public String cardStatusPage(@org.springframework.web.bind.annotation.PathVariable String paymentOrderNo,
                                 jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                                 Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        if (!checkCardReservationPayment.belongsTo(visitor.memberId(), paymentOrderNo)) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        model.addAttribute("paymentOrderNo", paymentOrderNo);
        model.addAttribute("statusReceiptToken", receptionTokens.issue(visitor.sessionId(), "CARD_STATUS"));
        model.addAttribute("loggedIn", true);
        addHeader(model, visitor);
        noStore(response);
        return "reservation/card-pending";
    }

    @MemberRequired
    @PostMapping("/reservations/cancel")
    public String cancel(@RequestParam MultiValueMap<String, String> values,
                         jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        long holdId = com.example.domain.input.WholeNumberInput.parse(values.getFirst("reservationHoldId"))
            .orElse(0);
        ReservationConfirmationResult result = cancelReservationHold.cancelHold(visitor.sessionId(), visitor.memberId(), holdId,
            values.getFirst("_receiptToken"));
        noStore(response);
        if (result instanceof ReservationConfirmationResult.Cancelled) {
            return "redirect:/tours";
        }
        return unavailable(model, response, visitor,
            confirmationRejectionMessage(((ReservationConfirmationResult.Rejected) result).reason()));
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

    private String showInput(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                             ReservationEntryResult.Started started, String receiptToken,
                             Map<String, String> values, Map<String, String> fieldErrors) {
        model.addAttribute("reservation", started);
        model.addAttribute("participantSlots", participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("formValues", values);
        model.addAttribute("fieldErrors", fieldErrors);
        List<String> summary = fieldErrors.entrySet().stream()
            .map(error -> errorLabel(error.getKey()) + "：" + error.getValue()).toList();
        model.addAttribute("errorHeadline", "入力内容にエラーが" + summary.size() + "件あります。");
        model.addAttribute("errorSummary", summary);
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receiptToken);
        addHeader(model, visitor);
        model.addAttribute("bankTransferErrorMessage", bankTransferMessage(started.bankTransferError()));
        noStore(response);
        return "reservation/input";
    }

    private String unavailable(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                              String message) {
        model.addAttribute("errorMessage", message);
        model.addAttribute("errorHeadline", "予約入力を開始できません。");
        model.addAttribute("errorSummary", List.of(message));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/unavailable";
    }

    private String showConfirmation(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                    Confirmation confirmation, String receiptToken, String transferError,
                                    String consentError, String cardReceiptToken, String cancelReceiptToken) {
        model.addAttribute("confirmation", confirmation);
        model.addAttribute("receiptToken", receiptToken);
        model.addAttribute("confirmationSignature", confirmationSignatures.sign(
            visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE, signatureContent(confirmation)));
        model.addAttribute("transferUnavailableMessage", transferError);
        model.addAttribute("consentError", consentError);
        model.addAttribute("cardErrorMessage", null);
        model.addAttribute("cardReceiptToken", cardReceiptToken);
        model.addAttribute("cancelReceiptToken", cancelReceiptToken);
        model.addAttribute("cancellationTerms", cancellationTerms(confirmation.reservation().tourType()));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/confirm";
    }

    private Confirmation submittedConfirmation(VisitorSession.Current visitor, MultiValueMap<String, String> values,
                                               Map<String, String> errors) {
        var requestedParty = ReservationParty.parse(values.getFirst("adultCount"), values.getFirst("childCount"),
            values.getFirst("infantCount")).orElse(null);
        if (requestedParty == null) {
            return null;
        }
        ReservationEntryResult entryResult = resumeReservationEntry.resume(visitor.sessionId(), visitor.memberId(),
            requestedParty.infants());
        if (!(entryResult instanceof ReservationEntryResult.Started started)
            || started.party().adults() != requestedParty.adults()
            || started.party().children() != requestedParty.children()
            || started.departureId() != com.example.domain.input.WholeNumberInput
                .parse(values.getFirst("departureId")).orElse(0)) {
            return null;
        }
        List<ParticipantView> participants = validateParticipants(started, values, errors);
        ReservationContact contact = ReservationContact.parse(
            values.getFirst("contactPhone"), values.getFirst("contactEmail")).orElse(null);
        if (contact == null) {
            errors.put("contact", MessageId.E_00001.text());
        }
        PaymentMethod method = paymentMethod(values.getFirst("paymentMethod"));
        if (method == null) {
            errors.put("paymentMethod", MessageId.E_00001.text());
        }
        LocalDate confirmedDeadline;
        try {
            confirmedDeadline = LocalDate.parse(values.getFirst("_confirmedPaymentDeadline"));
        } catch (DateTimeParseException | NullPointerException e) {
            errors.put("paymentDeadline", MessageId.E_00001.text());
            return null;
        }
        if (!errors.isEmpty() || contact == null || method == null) {
            return null;
        }
        return new Confirmation(started, participants, contact, method, confirmedDeadline);
    }

    private static ReservationBooking booking(Confirmation confirmation) {
        return new ReservationBooking(confirmation.reservation().reservationHoldId(),
            confirmation.reservation().departureId(), confirmation.reservation().party(), confirmation.contact(),
            confirmation.confirmedPaymentDeadline(), confirmation.participants().stream()
                .map(p -> new ReservationBooking.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                    p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
                .toList());
    }

    private static String signatureContent(Confirmation confirmation) {
        StringBuilder content = new StringBuilder();
        var reservation = confirmation.reservation();
        appendSigned(content, reservation.reservationHoldId());
        appendSigned(content, reservation.departureId());
        appendSigned(content, reservation.tourName());
        appendSigned(content, reservation.departureDate());
        appendSigned(content, reservation.tourType().name());
        appendSigned(content, reservation.adultPrice());
        appendSigned(content, reservation.childPrice());
        appendSigned(content, reservation.price().yen());
        appendSigned(content, reservation.party().adults());
        appendSigned(content, reservation.party().children());
        appendSigned(content, reservation.party().infants());
        appendSigned(content, confirmation.paymentMethod().name());
        appendSigned(content, confirmation.contact().phone());
        appendSigned(content, confirmation.contact().email());
        appendSigned(content, confirmation.confirmedPaymentDeadline());
        for (ParticipantView participant : confirmation.participants()) {
            appendSigned(content, participant.order());
            appendSigned(content, participant.type().name());
            appendSigned(content, participant.lastName());
            appendSigned(content, participant.firstName());
            appendSigned(content, participant.lastNameKana());
            appendSigned(content, participant.firstNameKana());
            appendSigned(content, participant.gender().name());
            appendSigned(content, participant.birthDate());
        }
        return content.toString();
    }

    private static void appendSigned(StringBuilder target, Object value) {
        String text = value.toString();
        target.append(text.length()).append(':').append(text);
    }

    private static List<String> cancellationTerms(TourType tourType) {
        int noFeeDays = tourType == TourType.OVERNIGHT ? 21 : 11;
        return List.of(
            "出発日の" + noFeeDays + "日前まで：無料",
            "出発日の" + (noFeeDays - 1) + "〜8日前：旅行代金の20%",
            "出発日の7〜2日前：旅行代金の30%",
            "出発日の前日：旅行代金の40%",
            "出発日当日：旅行代金の50%",
            "出発後：旅行代金の100%");
    }

    private List<ParticipantView> validateParticipants(ReservationEntryResult.Started started,
                                                        MultiValueMap<String, String> values,
                                                        Map<String, String> errors) {
        List<ParticipantSlot> slots = participantSlots(started.party(), started.member().participantType());
        List<ParticipantView> participants = new ArrayList<>();
        var member = started.member();
        participants.add(new ParticipantView(1, member.participantType(), member.lastName(), member.firstName(),
            member.lastNameKana(), member.firstNameKana(), Gender.valueOf(member.gender()), member.birthDate()));
        for (int slot = 1; slot < slots.size(); slot++) {
            int index = slot - 1;
            String prefix = "participants[" + index + "].";
            var input = ReservationParticipantInput.parse(values.getFirst(prefix + "lastName"),
                values.getFirst(prefix + "firstName"), values.getFirst(prefix + "lastNameKana"),
                values.getFirst(prefix + "firstNameKana"), values.getFirst(prefix + "gender"),
                values.getFirst(prefix + "birthDate")).orElse(null);
            if (input == null) {
                for (String field : List.of("lastName", "firstName", "lastNameKana", "firstNameKana",
                    "gender", "birthDate")) {
                    errors.put(prefix + field, MessageId.E_00001.text());
                }
                continue;
            }
            if (input.typeAt(started.departureDate()) != slots.get(slot).type()) {
                errors.put(prefix + "birthDate", "出発日時点の年齢区分を確認してください。");
                continue;
            }
            participants.add(new ParticipantView(slot + 1, slots.get(slot).type(), input.lastName(),
                input.firstName(), input.lastNameKana(), input.firstNameKana(), input.gender(), input.birthDate()));
        }
        return List.copyOf(participants);
    }

    private static PaymentMethod paymentMethod(String value) {
        if (value == null) {
            return null;
        }
        for (PaymentMethod method : PaymentMethod.values()) {
            if (method.name().equals(value)) {
                return method;
            }
        }
        return null;
    }

    private static Map<String, String> firstValues(MultiValueMap<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        values.forEach((key, items) -> {
            if (items != null && !items.isEmpty()) {
                result.put(key, items.get(0));
            }
        });
        return Map.copyOf(result);
    }

    private static String errorLabel(String field) {
        if (field.startsWith("participants[")) {
            return "参加者情報";
        }
        return switch (field) {
            case "contactPhone" -> "電話番号";
            case "contactEmail" -> "メールアドレス";
            case "paymentMethod" -> "支払方法";
            default -> "入力内容";
        };
    }

    private void addHeader(Model model, VisitorSession.Current visitor) {
        model.addAttribute("loggedIn", visitor.isLoggedIn());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("logoutReceiptToken",
            visitor.isLoggedIn() ? receptionTokens.issue(visitor.sessionId(), "LOGOUT") : null);
    }

    private static List<ParticipantSlot> participantSlots(ReservationParty party, ParticipantType firstType) {
        List<ParticipantSlot> slots = new ArrayList<>();
        slots.add(new ParticipantSlot(1, firstType, true));
        int adults = party.adults() - (firstType == ParticipantType.ADULT ? 1 : 0);
        int children = party.children() - (firstType == ParticipantType.CHILD ? 1 : 0);
        int infants = party.infants() - (firstType == ParticipantType.INFANT ? 1 : 0);
        int order = 2;
        order = addSlots(slots, order, ParticipantType.ADULT, adults);
        order = addSlots(slots, order, ParticipantType.CHILD, children);
        addSlots(slots, order, ParticipantType.INFANT, infants);
        return List.copyOf(slots);
    }

    private static int addSlots(List<ParticipantSlot> slots, int order, ParticipantType type, int count) {
        for (int i = 0; i < count; i++) {
            slots.add(new ParticipantSlot(order++, type, false));
        }
        return order;
    }

    private static String rejectionMessage(ReservationEntryResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                MessageId.E_00003.text();
            case MEMBER_HOLD_EXISTS ->
                "別の予約を仮押さえ中です。予約入力を続ける前に前の仮押さえを確認してください。";
            case SESSION_EXPIRED ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED ->
                "この操作はすでに受け付けています。画面を更新してください。";
            case MEMBER_UNAVAILABLE ->
                "会員情報を確認できません。ログインし直してください。";
            case INVALID_REQUEST ->
                MessageId.E_00001.text();
        };
    }

    private static String bankTransferMessage(String messageId) {
        if (messageId == null) {
            return null;
        }
        if (MessageId.E_00010.id().equals(messageId)) {
            return MessageId.E_00010.text();
        }
        if (MessageId.E_00006.id().equals(messageId)) {
            return MessageId.E_00006.text();
        }
        if (MessageId.E_00011.id().equals(messageId)) {
            return MessageId.E_00011.text();
        }
        return MessageId.E_00012.id().equals(messageId) ? MessageId.E_00012.text() : null;
    }

    private static String confirmationRejectionMessage(ReservationConfirmationResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                MessageId.E_00003.text();
            case SESSION_EXPIRED, MEMBER_UNAVAILABLE ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED, HOLD_UNAVAILABLE ->
                MessageId.E_00004.text();
            case INVALID_REQUEST ->
                MessageId.E_00001.text();
            case RESERVATION_NUMBER_UNAVAILABLE ->
                MessageId.S_00001.text();
        };
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    public record ParticipantSlot(int order, ParticipantType type, boolean member) {
    }

    public record ParticipantView(int order, ParticipantType type, String lastName, String firstName,
                                  String lastNameKana, String firstNameKana, Gender gender, java.time.LocalDate birthDate) {
    }

    public record Confirmation(ReservationEntryResult.Started reservation, List<ParticipantView> participants,
                              ReservationContact contact, PaymentMethod paymentMethod,
                              LocalDate confirmedPaymentDeadline) {
    }
}
