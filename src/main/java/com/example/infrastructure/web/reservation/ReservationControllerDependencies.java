package com.example.infrastructure.web.reservation;

import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.CheckCardReservationPayment;
import com.example.application.reservation.ConfirmBankReservation;
import com.example.application.reservation.ConfirmCardReservation;
import com.example.application.reservation.GetReservationCompletion;
import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.StartReservationHold;
import com.example.application.session.ReceptionTokens;
import com.example.domain.security.CsrfTokens;
import com.example.infrastructure.outbound.SmtpMailOutboundSender;
import com.example.infrastructure.web.MemberDataAuthorization;
import com.example.infrastructure.web.VisitorSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public record ReservationControllerDependencies(
    ConfirmCardReservation confirmCardReservation,
    CheckCardReservationPayment checkCardReservationPayment,
    ConfirmBankReservation confirmBankReservation,
    GetReservationCompletion getReservationCompletion,
    StartReservationHold startReservationHold,
    CancelReservationHold cancelReservationHold,
    ResumeReservationEntry resumeReservationEntry,
    VisitorSession visitors,
    ReceptionTokens receptionTokens,
    CsrfTokens confirmationSignatures,
    MemberDataAuthorization authorization,
    SmtpMailOutboundSender.Settings mailSettings,
    ReservationScreenCommon screenCommon,
    ReservationInputScreen inputScreen,
    @Value("${app.payment.widget-url:https://payment.invalid/widget}") String cardWidgetUrl) {
}
