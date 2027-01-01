package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ConfirmCardReservation;
import com.example.application.reservation.CheckCardReservationPayment;
import com.example.application.session.ReceptionTokens;
import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.CancellationRates;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import com.example.infrastructure.web.reservation.ReservationConfirmationScreen.Confirmation;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public final class ReservationCardController {
    private final ConfirmCardReservation confirmCardReservation;
    private final CheckCardReservationPayment checkCardReservationPayment;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;
    private final ReservationScreenCommon screenCommon;
    private final ReservationConfirmationScreen confirmationScreen;
    private final String cardWidgetUrl;
    private final CancellationRates cancellationRates;

    public ReservationCardController(ConfirmCardReservation confirmCardReservation,
        CheckCardReservationPayment checkCardReservationPayment, VisitorSession visitors, ReceptionTokens receptionTokens,
        ReservationScreenCommon screenCommon,
        ReservationConfirmationScreen confirmationScreen,
        CancellationRates cancellationRates,
        @Value("${app.payment.widget-url:https://payment.invalid/widget}") String cardWidgetUrl) {
        this.confirmCardReservation = confirmCardReservation;
        this.checkCardReservationPayment = checkCardReservationPayment;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
        this.screenCommon = screenCommon;
        this.confirmationScreen = confirmationScreen;
        this.cancellationRates = cancellationRates;
        this.cardWidgetUrl = allowedCardWidgetUrl(cardWidgetUrl);
    }

    static String allowedCardWidgetUrl(String value) {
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

    private String showCardEntry(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                 Confirmation confirmation, String error) {
        return showCardEntry(model, response, visitor, confirmation, error,
            receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD, confirmation.quote()));
    }

    private String showCardEntry(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                 Confirmation confirmation, String error, String receiptToken) {
        model.addAttribute("confirmation", confirmation);
        model.addAttribute("confirmationSignature", confirmationScreen.sign(visitor, confirmation));
        model.addAttribute("receiptToken", receiptToken);
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("cardErrorMessage", error);
        model.addAttribute("cardWidgetUrl", cardWidgetUrl);
        model.addAttribute("cancellationTerms",
            ReservationScreenFormat.cancellationTerms(confirmation.reservation().tourType(), cancellationRates));
        screenCommon.addHeader(model, visitor);
        screenCommon.noStore(response);
        return "reservation/card";
    }

    private String cardResponse(ReservationConfirmationResult result, Model model, HttpServletResponse response,
                                VisitorSession.Current visitor, Confirmation confirmation) {
        if (result instanceof ReservationConfirmationResult.Completed completed) {
            screenCommon.noStore(response);
            return "redirect:/reservations/completed/" + completed.reservationNo();
        }
        if (result instanceof ReservationConfirmationResult.CardFailed) {
            if (confirmation != null) {
                return showCardEntry(model, response, visitor, confirmation,
                    "カード決済が完了しませんでした。カード情報を再入力するか、振込に切り替えてください。");
            }
            model.addAttribute("resultMessage", "カード決済が完了しませんでした。予約は成立していません。");
            model.addAttribute("loggedIn", true);
            screenCommon.addHeader(model, visitor);
            screenCommon.noStore(response);
            return "reservation/card-result";
        }
        if (result instanceof ReservationConfirmationResult.CardPending pending) {
            model.addAttribute("paymentOrderNo", pending.paymentOrderNo());
            try {
                model.addAttribute("statusReceiptToken",
                    receptionTokens.issue(visitor.sessionId(), "CARD_STATUS"));
                    if (confirmation != null) {
                        model.addAttribute("reservationHoldId", confirmation.reservation().reservationHoldId());
                        model.addAttribute("cancelReceiptToken",
                            receptionTokens.issue(visitor.sessionId(), CancelReservationHold.ACTION));
                    }
                model.addAttribute("loggedIn", true);
                screenCommon.addHeader(model, visitor);
            } catch (RuntimeException e) {
                screenCommon.noStore(response);
                return "redirect:/reservations/card/status/" + pending.paymentOrderNo();
            }
            screenCommon.noStore(response);
            return "reservation/card-pending";
        }
        if (result instanceof ReservationConfirmationResult.CardCancelled) {
            model.addAttribute("resultMessage", "催行中止または退会のため予約は成立せず、カード決済を全額取り消しました。");
            model.addAttribute("loggedIn", false);
            screenCommon.noStore(response);
            return "reservation/card-result";
        }
        ReservationConfirmationResult.Rejected rejected = (ReservationConfirmationResult.Rejected) result;
        return screenCommon.unavailable(model, response, visitor,
            screenCommon.confirmationRejectionMessage(rejected.reason()));
    }

    @MemberRequired
    @PostMapping("/reservations/card/input")
    public String cardInput(@RequestParam MultiValueMap<String, String> values,
                            jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                            Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = confirmationScreen.submittedConfirmation(visitor, values, errors,
            ReservationActions.CARD);
        boolean switchToCard = "true".equals(values.getFirst("switchToCard"));
        if (confirmation == null || !errors.isEmpty()
            || (confirmation.paymentMethod() != PaymentMethod.CARD
                && !(switchToCard && confirmation.paymentMethod() == PaymentMethod.BANK_TRANSFER))
            || !confirmationScreen.isValidSignature(visitor, confirmation, values.getFirst("_confirmationSignature"))) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        if (switchToCard) {
            confirmation = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), PaymentMethod.CARD, confirmation.confirmedPaymentDeadline(),
                confirmation.quote());
        }
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return confirmationScreen.showConfirmation(model, response, visitor, confirmation,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD, confirmation.quote()), null,
                "旅行条件書への同意が必要です。", null, null);
        }
        var quote = confirmation.quote();
        var nextToken = receptionTokens.execute(visitor.sessionId(), ReservationActions.CARD,
            values.getFirst("_receiptToken"), () -> receptionTokens.issue(visitor.sessionId(),
                ReservationActions.CARD, quote));
        if (nextToken.isEmpty()) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        return showCardEntry(model, response, visitor, confirmation, null, nextToken.get());
    }

    @MemberRequired
    @PostMapping("/reservations/card")
    public String card(@RequestParam MultiValueMap<String, String> values,
                       jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = confirmationScreen.submittedConfirmation(visitor, values, errors,
            ReservationActions.CARD);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationScreen.isValidSignature(visitor, confirmation, values.getFirst("_confirmationSignature"))) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showCardEntry(model, response, visitor, confirmation, "旅行条件書への同意が必要です。");
        }
        ReservationBooking booking = ReservationConfirmationScreen.booking(confirmation);
        ReservationConfirmationResult result = confirmCardReservation.confirm(visitor.sessionId(),
            visitor.memberId(), booking, values.getFirst("paymentToken"), values.getFirst("_receiptToken"));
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
            return screenCommon.unavailable(model, response, visitor, "この照会はすでに受け付けています。画面を更新してください。");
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
        Confirmation confirmation = confirmationScreen.submittedConfirmation(visitor, values, errors,
            ReservationActions.CARD);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationScreen.isValidSignature(visitor, confirmation, values.getFirst("_confirmationSignature"))
            || !"true".equals(values.getFirst("termsAgreed"))
            || !confirmation.reservation().bankTransferAvailable()) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        Confirmation transfer = new Confirmation(confirmation.reservation(), confirmation.participants(),
            confirmation.contact(), PaymentMethod.BANK_TRANSFER, confirmation.reservation().paymentDeadline(),
            confirmation.quote());
        var nextToken = receptionTokens.execute(visitor.sessionId(), ReservationActions.CARD,
            values.getFirst("_receiptToken"), () -> receptionTokens.issue(visitor.sessionId(),
                ReservationActions.BOOK, confirmation.quote()));
        if (nextToken.isEmpty()) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        return confirmationScreen.showConfirmation(model, response, visitor, transfer,
            nextToken.get(), null, null, null, null);
    }

    @MemberRequired
    @org.springframework.web.bind.annotation.GetMapping("/reservations/card/status/{paymentOrderNo}")
    public String cardStatusPage(@org.springframework.web.bind.annotation.PathVariable String paymentOrderNo,
                                 jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                                 Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        if (!checkCardReservationPayment.belongsTo(visitor.memberId(), paymentOrderNo)) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        model.addAttribute("paymentOrderNo", paymentOrderNo);
        model.addAttribute("statusReceiptToken", receptionTokens.issue(visitor.sessionId(), "CARD_STATUS"));
        model.addAttribute("loggedIn", true);
        screenCommon.addHeader(model, visitor);
        screenCommon.noStore(response);
        return "reservation/card-pending";
    }
}
