package com.example.infrastructure.job;

import com.example.application.job.JobRequest;
import com.example.application.job.JobRunner;
import com.example.domain.job.JobExitCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;

/**
 * バッチの起動口（S-18-001/D-08001）。{@code --job=J160 [--rerun-date=yyyy-MM-dd]} を受けて1つのジョブを実行し、
 * 終了コード（0 正常・1 要確認・2 再実行可能・3 異常）でプロセスを終える。--rerun-date があれば手動の再実行。
 */
public final class JobCommandRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger LOG = LoggerFactory.getLogger(JobCommandRunner.class);

    private final JobRunner runner;
    private volatile JobExitCode exitCode = JobExitCode.ABNORMAL;

    public JobCommandRunner(JobRunner runner) {
        this.runner = runner;
    }

    @Override
    public void run(ApplicationArguments args) {
        JobRequest request;
        try {
            request = JobRequest.parse(first(args, "job"), first(args, "rerun-date"));
        } catch (IllegalArgumentException e) {
            LOG.error("ジョブの起動の指定が不正です: {}", e.getMessage().replaceAll("[\r\n]", "_"));
            exitCode = JobExitCode.ABNORMAL;
            return;
        }
        exitCode = runner.run(request);
    }

    @Override
    public int getExitCode() {
        return exitCode.value();
    }

    private static String first(ApplicationArguments args, String name) {
        var values = args.getOptionValues(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }
}
