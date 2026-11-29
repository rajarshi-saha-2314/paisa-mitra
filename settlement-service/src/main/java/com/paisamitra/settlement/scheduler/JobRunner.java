package com.paisamitra.settlement.scheduler;

import com.paisamitra.settlement.client.Clients.BillerCatalogClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** Launches the batch jobs with the right parameters; used by both the cron scheduler and the ops endpoints. */
@Service
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

    private final JobOperator jobs;
    private final Job reconJob;
    private final Job settlementJob;
    private final Job payoutJob;
    private final BillerCatalogClient billers;

    public JobRunner(JobOperator jobs, @Qualifier("billerReconJob") Job reconJob,
                     @Qualifier("settlementJob") Job settlementJob, @Qualifier("commissionPayoutJob") Job payoutJob,
                     BillerCatalogClient billers) {
        this.jobs = jobs;
        this.reconJob = reconJob;
        this.settlementJob = settlementJob;
        this.payoutJob = payoutJob;
        this.billers = billers;
    }

    public record RunResult(String job, String params, Long executionId, String status, String exitDescription) {
        static RunResult of(String job, String params, JobExecution e) {
            return new RunResult(job, params, e.getId(), e.getStatus().name(), e.getExitStatus().getExitDescription());
        }
    }

    /** One recon run per active biller for the day. */
    public List<RunResult> reconcile(LocalDate day) {
        List<RunResult> results = new ArrayList<>();
        for (var biller : billers.activeBillers()) {
            JobParameters params = new JobParametersBuilder()
                    .addString("billerCode", biller.code())
                    .addString("billerType", biller.type())
                    .addString("businessDate", day.toString())
                    .addLong("runId", System.nanoTime())   // unique: allows reruns of the same day
                    .toJobParameters();
            results.add(RunResult.of(reconJob.getName(), biller.code() + " " + day, start(reconJob, params)));
        }
        return results;
    }

    public RunResult settle(LocalDate day) {
        JobParameters params = new JobParametersBuilder()
                .addString("businessDate", day.toString()).addLong("runId", System.nanoTime()).toJobParameters();
        return RunResult.of(settlementJob.getName(), day.toString(), start(settlementJob, params));
    }

    public RunResult payout(YearMonth period) {
        JobParameters params = new JobParametersBuilder()
                .addString("period", period.toString()).addLong("runId", System.nanoTime()).toJobParameters();
        return RunResult.of(payoutJob.getName(), period.toString(), start(payoutJob, params));
    }

    private JobExecution start(Job job, JobParameters params) {
        try {
            JobExecution execution = jobs.start(job, params);
            log.info("{} {} -> {}", job.getName(), params, execution.getStatus());
            return execution;
        } catch (Exception e) {
            throw new IllegalStateException("Could not start " + job.getName() + ": " + e.getMessage(), e);
        }
    }
}
