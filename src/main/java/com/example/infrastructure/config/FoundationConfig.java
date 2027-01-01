package com.example.infrastructure.config;

import com.example.application.auth.Authenticator;
import com.example.application.log.AppLogger;
import com.example.application.log.OperationLogger;
import com.example.application.member.MemberRegistration;
import com.example.application.member.MemberProfileChange;
import com.example.application.member.MemberWithdrawal;
import com.example.application.outbound.OutboundPolicy;
import com.example.application.outbound.OutboundRequests;
import com.example.application.reservation.ConfirmCardReservation;
import com.example.application.reservation.CardPaymentResultProcessor;
import com.example.application.reservation.ConfirmBankReservation;
import com.example.application.reservation.CheckCardReservationPayment;
import com.example.application.reservation.PrepareCardReservation;
import com.example.application.reservation.GetReservationCompletion;
import com.example.application.reservation.ReservationInquiry;
import com.example.application.reservation.StartReservationHold;
import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.CardReservationSnapshotCodec;
import com.example.application.session.SharedSessions;
import com.example.application.session.ReceptionTokens;
import com.example.application.tx.LockedExecutor;
import com.example.application.tx.RetryPolicy;
import com.example.application.tx.Retrier;
import com.example.application.tx.Sleeper;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.auth.CredentialStore;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.lock.RowLocker;
import com.example.domain.member.MemberProfileDraftStore;
import com.example.domain.member.MemberProfileStore;
import com.example.domain.member.MemberStore;
import com.example.domain.member.MemberWithdrawalStore;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.TaxRates;
import com.example.domain.reservation.CancellationRates;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.infrastructure.auth.BCryptPasswordHasher;
import com.example.infrastructure.auth.JdbcCredentialStore;
import com.example.infrastructure.log.LogStorageMonitor;
import com.example.infrastructure.log.Slf4jLogSink;
import com.example.infrastructure.log.Slf4jOperationLogSink;
import com.example.domain.outbound.OutboundSender;
import com.example.domain.session.SessionStore;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.time.BusinessTime;
import com.example.domain.time.BankCalendar;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.infrastructure.member.JdbcMemberStore;
import com.example.infrastructure.member.JdbcMemberWithdrawalStore;
import com.example.infrastructure.outbound.JdbcOutboundRequestStore;
import com.example.infrastructure.outbound.SmtpMailOutboundSender;
import com.example.infrastructure.reservation.JdbcReservationEntryStore;
import com.example.infrastructure.reservation.JdbcReservationInquiryStore;
import com.example.infrastructure.reservation.JacksonCardReservationSnapshotCodec;
import com.example.infrastructure.client.HttpCardPaymentGateway;
import com.example.infrastructure.persistence.BankHolidayRepository;
import com.example.infrastructure.session.JdbcSessionStore;
import com.example.infrastructure.tx.JdbcRowLocker;
import com.example.infrastructure.web.member.PendingMemberChanges;
import com.example.infrastructure.tx.RetryableErrors;
import com.example.infrastructure.tx.SpringTransactionBoundary;
import com.example.infrastructure.tx.ThreadSleeper;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** 全機能で共通の方式部品の組み立て（S-11-001・S-17-001）。application の部品は Spring に依存しないので、ここで作る。 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(TaxSettings.class)
public class FoundationConfig {

    private static final Logger LOG = LoggerFactory.getLogger(FoundationConfig.class);

    @Bean
    public Clock clock() {
        return BusinessTime.systemClock();
    }

    @Bean
    public TaxRates taxRates(TaxSettings settings, Clock clock) {
        return new TaxRates(settings.rates(), BusinessTime.today(clock));
    }

    @Bean
    public BankCalendar bankCalendar(BankHolidayRepository holidays) {
        return new BankCalendar(holidays::existsById);
    }

    @Bean
    public ReservationParameters reservationParameters(
        @Value("${app.reservation.booking-days-before-departure}") int bookingDaysBeforeDeparture,
        @Value("${app.reservation.bank-transfer-days-before-departure}") int bankTransferDaysBeforeDeparture,
        @Value("${app.reservation.payment-due-days-after-reservation}") int paymentDueDaysAfterReservation,
        @Value("${app.reservation.payment-due-days-before-departure}") int paymentDueDaysBeforeDeparture,
        @Value("${app.reservation.departure-decision-days-before-departure}") int departureDecisionDaysBeforeDeparture,
        @Value("${app.reservation.adult-min-age}") int adultMinAge,
        @Value("${app.reservation.child-min-age}") int childMinAge,
        @Value("${app.reservation.max-party-size}") int maxPartySize) {
        return new ReservationParameters(bookingDaysBeforeDeparture, bankTransferDaysBeforeDeparture,
            paymentDueDaysAfterReservation, paymentDueDaysBeforeDeparture, departureDecisionDaysBeforeDeparture,
            adultMinAge, childMinAge, maxPartySize);
    }

    @Bean
    public CancellationRates cancellationRates(
        @Value("${app.reservation.cancellation-rates.overnight-no-fee-days}") int overnightNoFeeDays,
        @Value("${app.reservation.cancellation-rates.day-trip-no-fee-days}") int dayTripNoFeeDays,
        @Value("${app.reservation.cancellation-rates.twenty-percent-from-days}") int twentyPercentFromDays,
        @Value("${app.reservation.cancellation-rates.thirty-percent-from-days}") int thirtyPercentFromDays,
        @Value("${app.reservation.cancellation-rates.forty-percent-from-days}") int fortyPercentFromDays,
        @Value("${app.reservation.cancellation-rates.fifty-percent-from-days}") int fiftyPercentFromDays,
        @Value("${app.reservation.cancellation-rates.forty-percent-day-label}") String fortyPercentDayLabel,
        @Value("${app.reservation.cancellation-rates.zero}") BigDecimal zero,
        @Value("${app.reservation.cancellation-rates.twenty-percent}") BigDecimal twentyPercent,
        @Value("${app.reservation.cancellation-rates.thirty-percent}") BigDecimal thirtyPercent,
        @Value("${app.reservation.cancellation-rates.forty-percent}") BigDecimal fortyPercent,
        @Value("${app.reservation.cancellation-rates.fifty-percent}") BigDecimal fiftyPercent,
        @Value("${app.reservation.cancellation-rates.full}") BigDecimal full) {
        return new CancellationRates(overnightNoFeeDays, dayTripNoFeeDays, twentyPercentFromDays,
            thirtyPercentFromDays, fortyPercentFromDays, fiftyPercentFromDays, fortyPercentDayLabel, zero, twentyPercent,
            thirtyPercent, fortyPercent, fiftyPercent, full);
    }

    @Bean
    public TransactionBoundary transactionBoundary(
        PlatformTransactionManager manager,
        @Value("${app.tx.slow-threshold:PT1S}") Duration slowThreshold) {
        return new SpringTransactionBoundary(manager, slowThreshold,
            elapsed -> LOG.warn("トランザクションが目標を超えました: {} ms", elapsed.toMillis()), System::nanoTime);
    }

    @Bean
    public Sleeper sleeper() {
        return new ThreadSleeper();
    }

    @Bean
    public Retrier retrier(Sleeper sleeper, TransactionBoundary tx,
                           @Value("${app.retry.initial-delay:PT0.2S}") Duration initialDelay) {
        return new Retrier(new RetryPolicy(RetryPolicy.MAX_RETRIES_LIMIT, initialDelay),
            RetryableErrors::isRetryable, sleeper, tx);
    }

    @Bean
    public RowLocker rowLocker(JdbcTemplate jdbc) {
        return new JdbcRowLocker(jdbc);
    }

    @Bean
    public LockedExecutor lockedExecutor(TransactionBoundary tx, RowLocker locker,
                                         @Value("${app.lock.max-attempts:3}") int maxAttempts) {
        return new LockedExecutor(tx, locker, maxAttempts);
    }

    @Bean
    public OutboundRequestStore outboundRequestStore(JdbcTemplate jdbc) {
        return new JdbcOutboundRequestStore(jdbc);
    }

    @Bean
    public SmtpMailOutboundSender.Settings mailSettings(
        @Value("${app.mail.from}") String from,
        @Value("${app.mail.service-name}") String serviceName,
        @Value("${app.mail.contact}") String contact,
        @Value("${app.mail.site-url}") String siteUrl) {
        return new SmtpMailOutboundSender.Settings(from, serviceName, contact, siteUrl);
    }

    @Bean
    public TransferAccountSettings transferAccountSettings(
        @Value("${app.transfer-account.bank-name}") String bankName,
        @Value("${app.transfer-account.bank-branch}") String bankBranch,
        @Value("${app.transfer-account.account-type}") String accountType,
        @Value("${app.transfer-account.account-holder}") String accountHolder) {
        return new TransferAccountSettings(bankName, bankBranch, accountType, accountHolder);
    }

    @Bean
    @ConditionalOnBean(JavaMailSender.class)
    public SmtpMailOutboundSender smtpMailOutboundSender(
        JavaMailSender mailSender, ObjectMapper objectMapper, SmtpMailOutboundSender.Settings mailSettings,
        TransferAccountSettings transferAccountSettings) {
        return new SmtpMailOutboundSender(mailSender, objectMapper, mailSettings, transferAccountSettings);
    }

    @Bean
    public OutboundRequests outboundRequests(
        OutboundRequestStore store, ObjectProvider<OutboundSender> senders, TransactionBoundary tx, Clock clock,
        @Value("${app.outbound.max-resends:4}") int maxResends,
        @Value("${app.outbound.interval:PT30M}") Duration interval) {
        return new OutboundRequests(store, senders.orderedStream().toList(), tx, clock,
            new OutboundPolicy(maxResends, interval), message -> LOG.error("{}", message.replaceAll("[\r\n]", "_")));
    }

    @Bean
    public SessionStore sessionStore(JdbcTemplate jdbc) {
        return new JdbcSessionStore(jdbc);
    }

    @Bean
    public SharedSessions sharedSessions(SessionStore store, TransactionBoundary tx) {
        return new SharedSessions(store, tx);
    }

    @Bean
    public ReceptionTokens receptionTokens(ReceptionTokenStore store, TransactionBoundary tx) {
        return new ReceptionTokens(store, tx);
    }

    @Bean
    public JdbcReservationEntryStore reservationEntryStore(JdbcTemplate jdbc) {
        return new JdbcReservationEntryStore(jdbc);
    }

    @Bean
    public ReservationInquiry reservationInquiry(JdbcTemplate jdbc, CancellationRates rates, TaxRates taxRates,
                                                  Clock clock,
                                                  @Value("${app.reservation.inquiry-page-size}") int pageSize) {
        return new ReservationInquiry(new JdbcReservationInquiryStore(jdbc), rates, taxRates, clock, pageSize);
    }

    @Bean
    public CardReservationSnapshotCodec cardReservationSnapshotCodec(ObjectProvider<ObjectMapper> objectMappers) {
        ObjectMapper objectMapper = objectMappers.getIfAvailable();
        return new JacksonCardReservationSnapshotCodec(objectMapper == null
            ? new ObjectMapper().findAndRegisterModules() : objectMapper);
    }

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(CardPaymentGateway.class)
    public CardPaymentGateway cardPaymentGateway(ObjectProvider<ObjectMapper> objectMappers,
                                                 @Value("${app.payment.api-url:https://api.payment.invalid/v1/}")
                                                 String apiUrl,
                                                 @Value("${app.payment.api-key:}") String apiKey) {
        ObjectMapper objectMapper = objectMappers.getIfAvailable();
        return new HttpCardPaymentGateway(objectMapper == null
            ? new ObjectMapper().findAndRegisterModules() : objectMapper, apiUrl, apiKey);
    }

    @Bean
    public StartReservationHold startReservationHold(JdbcReservationEntryStore store, SessionStore sessions,
                                                     TransactionBoundary tx, RowLocker locker,
                                                     ReceptionTokens receptionTokens,
                                                     ReservationParameters parameters, BankCalendar bankCalendar,
                                                     Clock clock, AppLogger appLogger) {
        return new StartReservationHold(store, sessions, tx, locker, receptionTokens, parameters, bankCalendar,
            clock, appLogger);
    }

    @Bean
    public ResumeReservationEntry resumeReservationEntry(JdbcReservationEntryStore store, TransactionBoundary tx,
                                                         Clock clock, ReservationParameters parameters,
                                                         BankCalendar calendar, AppLogger appLogger) {
        return new ResumeReservationEntry(store, tx, clock, parameters, calendar, appLogger);
    }

    @Bean
    public CancelReservationHold cancelReservationHold(JdbcReservationEntryStore store, SessionStore sessions,
                                                        RowLocker locker, ReceptionTokens receptionTokens) {
        return new CancelReservationHold(store, sessions, locker, receptionTokens);
    }

    @Bean
    public ConfirmBankReservation confirmBankReservation(JdbcReservationEntryStore store, SessionStore sessions,
                                                         OutboundRequests outbound, RowLocker locker,
                                                         ReceptionTokens receptionTokens,
                                                         ReservationParameters parameters, BankCalendar bankCalendar,
                                                         Clock clock, AppLogger appLogger) {
        return new ConfirmBankReservation(store, sessions, outbound, locker, receptionTokens, parameters,
            bankCalendar, clock, appLogger);
    }

    @Bean
    public PrepareCardReservation prepareCardReservation(JdbcReservationEntryStore store,
                                                         CardPaymentOrderStore paymentOrders,
                                                         CardReservationSnapshotCodec snapshotCodec,
                                                         SessionStore sessions, RowLocker locker,
                                                         ReceptionTokens receptionTokens,
                                                         ReservationParameters parameters, Clock clock) {
        return new PrepareCardReservation(store, paymentOrders, snapshotCodec, sessions, locker,
            receptionTokens, parameters, clock);
    }

    @Bean
    public GetReservationCompletion getReservationCompletion(JdbcReservationEntryStore store) {
        return new GetReservationCompletion(store);
    }

    @Bean
    public CardPaymentResultProcessor cardPaymentResultProcessor(JdbcReservationEntryStore store,
                                                         CardPaymentOrderStore paymentOrders,
                                                         CardPaymentGateway paymentGateway,
                                                         CardReservationSnapshotCodec snapshotCodec,
                                                         OutboundRequests outbound, TransactionBoundary tx,
                                                         RowLocker locker, Clock clock,
                                                         ReservationParameters parameters) {
        return new CardPaymentResultProcessor(store, paymentOrders, paymentGateway, snapshotCodec,
            outbound, tx, locker, clock, parameters);
    }

    @Bean
    public ConfirmCardReservation confirmCardReservation(PrepareCardReservation prepareCardReservation,
                                                         CardPaymentGateway paymentGateway, TransactionBoundary tx,
                                                         CardPaymentResultProcessor results) {
        return new ConfirmCardReservation(prepareCardReservation, paymentGateway, tx, results);
    }

    @Bean
    public CheckCardReservationPayment checkCardReservationPayment(CardPaymentOrderStore paymentOrders,
                                                                  CardReservationSnapshotCodec snapshotCodec,
                                                                  CardPaymentResultProcessor results) {
        return new CheckCardReservationPayment(paymentOrders, snapshotCodec, results);
    }

    @Bean
    public PasswordHasher passwordHasher() {
        return new BCryptPasswordHasher();
    }

    @Bean
    public CredentialStore credentialStore(JdbcTemplate jdbc) {
        return new JdbcCredentialStore(jdbc);
    }

    @Bean
    public Authenticator authenticator(CredentialStore store, PasswordHasher hasher, SharedSessions sessions,
                                       TransactionBoundary tx, OperationLogger operationLogger) {
        return new Authenticator(store, hasher, sessions, tx, operationLogger);
    }

    @Bean
    public JdbcMemberStore memberStore(JdbcTemplate jdbc) {
        return new JdbcMemberStore(jdbc);
    }

    @Bean
    public MemberProfileDraftStore memberProfileDraftStore(JdbcTemplate jdbc) {
        return new PendingMemberChanges(jdbc);
    }

    @Bean
    public MemberProfileChange memberProfileChange(MemberProfileStore store, MemberProfileDraftStore drafts,
                                                   PasswordHasher hasher, TransactionBoundary tx) {
        return new MemberProfileChange(store, drafts, hasher, tx);
    }

    @Bean
    public MemberWithdrawalStore memberWithdrawalStore(JdbcTemplate jdbc) {
        return new JdbcMemberWithdrawalStore(jdbc);
    }

    @Bean
    public MemberWithdrawal memberWithdrawal(MemberWithdrawalStore store, OutboundRequests outbound, PasswordHasher hasher,
                                             TransactionBoundary tx, RowLocker locker, Clock clock) {
        return new MemberWithdrawal(store, outbound, hasher, tx, locker, clock);
    }

    @Bean
    public MemberRegistration memberRegistration(MemberStore store, PasswordHasher hasher, OutboundRequests outbound,
                                                 TransactionBoundary tx, OperationLogger operationLogger) {
        return new MemberRegistration(store, hasher, outbound, tx, operationLogger);
    }

    @Bean
    public AppLogger appLogger(Clock clock) {
        return new AppLogger(new Slf4jLogSink(), clock);
    }

    @Bean
    public OperationLogger operationLogger(Clock clock) {
        return new OperationLogger(new Slf4jOperationLogSink(), clock,
            () -> Optional.ofNullable(MDC.get("correlationId")).orElse("-"));
    }

    @Bean
    public LogStorageMonitor logStorageMonitor(
        AppLogger logger, Clock clock, @Value("${APP_LOG_DIR:./logs}") String directory) {
        return new LogStorageMonitor(Path.of(directory), logger, clock);
    }
}
