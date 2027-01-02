package com.example.infrastructure.config;

import com.example.application.job.HeartbeatScheduler;
import com.example.application.job.JobBody;
import com.example.application.job.JobRunner;
import com.example.application.job.LeasePolicy;
import com.example.application.job.RetentionPurgeJob;
import com.example.application.job.ReservationHoldCleanupJob;
import com.example.application.reservation.CardPaymentResultInquiry;
import com.example.application.reservation.CardPaymentResultProcessor;
import com.example.application.log.AppLogger;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.job.LeaseStore;
import com.example.domain.job.FilePurgeTarget;
import com.example.domain.job.PurgeTarget;
import com.example.domain.job.RunStore;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationHoldCleanupStore;
import com.example.domain.time.BankCalendar;
import com.example.infrastructure.banktransfer.BankTransferImportJob;
import com.example.infrastructure.banktransfer.If11FileParser;
import com.example.infrastructure.banktransfer.If11Properties;
import com.example.infrastructure.job.ExecutorHeartbeatScheduler;
import com.example.infrastructure.job.JdbcLeaseStore;
import com.example.infrastructure.job.JdbcRunStore;
import com.example.infrastructure.job.JobCommandRunner;
import com.example.infrastructure.job.JobExecutionPurgeTarget;
import com.example.infrastructure.report.R02FilePurgeTarget;
import com.example.infrastructure.reservation.JdbcReservationHoldCleanupStore;
import com.example.domain.lock.RowLocker;
import com.example.infrastructure.tx.RetryableErrors;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

/** ジョブの起動（S-18-001）の組み立て。起動口はバッチのプロファイルでだけ有効にする。個々のジョブの処理は JobBody の Bean で足す。 */
@Configuration
@EnableConfigurationProperties(If11Properties.class)
public class BatchConfig {

    @Bean
    public LeaseStore leaseStore(JdbcTemplate jdbc, TransactionBoundary tx) {
        return new JdbcLeaseStore(jdbc, tx);
    }

    @Bean
    public RunStore runStore(JdbcTemplate jdbc) {
        return new JdbcRunStore(jdbc);
    }

    @Bean(destroyMethod = "close")
    public ExecutorHeartbeatScheduler heartbeatScheduler() {
        return new ExecutorHeartbeatScheduler();
    }

    @Bean
    public PurgeTarget jobExecutionPurgeTarget(JdbcTemplate jdbc,
                                              @Value("${app.retention.job-execution-years}") int retentionYears) {
        return new JobExecutionPurgeTarget(jdbc, retentionYears);
    }

    @Bean
    public FilePurgeTarget r02FilePurgeTarget(If11Properties properties,
                                             @Value("${app.retention.r02-days}") int retentionDays) {
        return new R02FilePurgeTarget(properties.reportDirectoryPath(), retentionDays);
    }

    @Bean
    public JobBody retentionPurgeJob(List<PurgeTarget> targets, Clock clock, FilePurgeTarget files) {
        return new RetentionPurgeJob(targets, clock, files);
    }

    @Bean
    public If11FileParser if11FileParser(If11Properties properties) {
        return properties.fileParser();
    }

    @Bean
    public JobBody bankTransferImportJob(If11Properties properties, If11FileParser parser, BankCalendar calendar,
                                        JdbcTemplate jdbc, OutboundRequestStore outbound, Clock clock) {
        return new BankTransferImportJob(properties, parser, calendar, jdbc, outbound, clock);
    }

    @Bean
    public ReservationHoldCleanupStore reservationHoldCleanupStore(JdbcTemplate jdbc, RowLocker locker) {
        return new JdbcReservationHoldCleanupStore(jdbc, locker);
    }

    @Bean
    public JobBody reservationHoldCleanupJob(ReservationHoldCleanupStore holds,
                                              CardPaymentOrderStore paymentOrders,
                                              CardPaymentResultInquiry paymentResults, Clock clock) {
        return new ReservationHoldCleanupJob(holds, paymentOrders, paymentResults, clock);
    }

    @Bean
    public JobRunner jobRunner(LeaseStore leases, RunStore runs, TransactionBoundary tx, Clock clock, AppLogger log,
                               HeartbeatScheduler scheduler, List<JobBody> bodies) {
        return new JobRunner(leases, runs, tx, clock, log, LeasePolicy.STANDARD, scheduler,
            RetryableErrors::isRetryable, () -> UUID.randomUUID().toString(), () -> UUID.randomUUID().toString(),
            bodies);
    }

    @Bean
    @Profile("batch")
    public JobCommandRunner jobCommandRunner(JobRunner runner) {
        return new JobCommandRunner(runner);
    }
}
