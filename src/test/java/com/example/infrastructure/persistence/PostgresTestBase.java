package com.example.infrastructure.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 実際の PostgreSQL（Testcontainers）に Flyway で DDL を適用し、Hibernate の validate で DDL との一致も確かめる。 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
abstract class PostgresTestBase {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final String RESERVATION_NO_DIGITS = "23456789";
    static final String ACTOR = "test";

    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired TourRepository tours;
    @Autowired DepartureRepository departures;
    @Autowired ReservationRepository reservations;
    @Autowired ParticipantRepository participants;
    @Autowired PaymentRepository payments;
    @Autowired PaymentOrderRepository paymentOrders;
    @Autowired RefundRepository refunds;
    @Autowired ClaimRepository claims;
    @Autowired BankDepositRepository bankDeposits;
    @Autowired ArrangementRepository arrangements;
    @Autowired VirtualAccountRepository virtualAccounts;
    @Autowired ReservationHoldRepository holds;
    @Autowired OutboundRequestRepository outboundRequests;
    @Autowired AccountAssignmentRepository accountAssignments;
    @Autowired JobExecutionRepository jobExecutions;
    @Autowired ReportOutputRepository reportOutputs;
    @Autowired BankHolidayRepository bankHolidays;
    @Autowired AppSessionRepository appSessions;

    static int next() {
        return SEQ.incrementAndGet();
    }

    /** 予約番号の書式（O・I・L・0・1を除く英数字12桁）に合う、重ならない番号。 */
    static String reservationNo() {
        int n = next();
        StringBuilder suffix = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            suffix.append(RESERVATION_NO_DIGITS.charAt(n % 8));
            n /= 8;
        }
        return "ABCDEFGH" + suffix;
    }

    static String sessionHash() {
        return String.format("%064x", next());
    }

    static void assertViolates(String constraint, Executable action) {
        DataIntegrityViolationException e = assertThrows(DataIntegrityViolationException.class, action);
        assertThat(e.getMostSpecificCause().getMessage()).contains(constraint);
    }

    static MemberEntity.MemberEntityBuilder member() {
        return MemberEntity.builder()
            .lastName("山田").firstName("太郎").lastNameKana("ヤマダ").firstNameKana("タロウ")
            .birthDate(LocalDate.of(1980, 1, 1)).gender("MALE").postalCode("1000001")
            .address("東京都千代田区").phone("0312345678").email("member" + next() + "@example.com")
            .passwordHash("$2a$10$hash").audit(Audit.by(ACTOR));
    }

    static TourEntity.TourEntityBuilder tour() {
        return TourEntity.builder()
            .tourName("京都").destination("京都府").days((short) 2).tourType("OVERNIGHT")
            .itinerary("清水寺").inclusions("宿泊").audit(Audit.by(ACTOR));
    }

    static DepartureEntity.DepartureEntityBuilder departure(long tourId) {
        return DepartureEntity.builder()
            .tourId(tourId).departureDate(LocalDate.of(2027, 4, 1)).capacity((short) 20)
            .remainingSeats((short) 20).adultPrice(30000).childPrice(20000).minParticipants((short) 10)
            .audit(Audit.by(ACTOR));
    }

    static ReservationEntity.ReservationEntityBuilder reservation(Long memberId, long departureId) {
        return ReservationEntity.builder()
            .reservationNo(reservationNo()).memberId(memberId).departureId(departureId)
            .adultCount((short) 2).childCount((short) 1).infantCount((short) 0).totalPrice(80000)
            .exclusivePrice(80000).taxAmount(0).taxRate(java.math.BigDecimal.ZERO)
            .contactPhone("0312345678").contactEmail("contact@example.com").paymentMethod("BANK_TRANSFER")
            .paymentDueDate(LocalDate.of(2027, 3, 1)).audit(Audit.by(ACTOR));
    }

    static ParticipantEntity.ParticipantEntityBuilder participant(long reservationId, int order) {
        return ParticipantEntity.builder()
            .reservationId(reservationId).displayOrder((short) order)
            .lastName("山田").firstName("花子").lastNameKana("ヤマダ").firstNameKana("ハナコ")
            .gender("FEMALE").birthDate(LocalDate.of(1990, 5, 5)).participantType("ADULT")
            .audit(Audit.by(ACTOR));
    }

    static PaymentEntity.PaymentEntityBuilder bankTransferPayment(long reservationId) {
        return PaymentEntity.builder()
            .reservationId(reservationId).paymentMethod("BANK_TRANSFER").amount(80000).status("UNPAID")
            .audit(Audit.by(ACTOR));
    }

    static PaymentOrderEntity.PaymentOrderEntityBuilder paymentOrder() {
        return PaymentOrderEntity.builder()
            .paymentOrderNo(UUID.randomUUID().toString()).operationKey("op-" + next()).amount(80000)
            .reservationInput("{\"adult\":2}").audit(Audit.by(ACTOR));
    }

    static ReservationHoldEntity.ReservationHoldEntityBuilder hold(Long memberId, long departureId) {
        return ReservationHoldEntity.builder()
            .memberId(memberId).departureId(departureId).adultSeats((short) 2).childSeats((short) 0)
            .expiresAt(Instant.now().plusSeconds(1800)).audit(Audit.by(ACTOR));
    }

    static VirtualAccountEntity.VirtualAccountEntityBuilder virtualAccount() {
        return VirtualAccountEntity.builder().accountNumber(String.format("%010d", next())).audit(Audit.by(ACTOR));
    }

    static OutboundRequestEntity.OutboundRequestEntityBuilder outboundMail() {
        return OutboundRequestEntity.builder()
            .requestId(UUID.randomUUID()).requestKey("mail-" + next()).requestType("MAIL")
            .payload("{}").audit(Audit.by(ACTOR));
    }

    long savedMember() {
        return members.saveAndFlush(member().build()).getMemberId();
    }

    long savedDeparture() {
        long tourId = tours.saveAndFlush(tour().build()).getTourId();
        return departures.saveAndFlush(departure(tourId).build()).getDepartureId();
    }

    long savedReservation(Long memberId) {
        return reservations.saveAndFlush(reservation(memberId, savedDeparture()).build()).getReservationId();
    }
}
