package com.paisamitra.settlement.recon;

import com.paisamitra.settlement.client.Clients.BillerReportClient;
import com.paisamitra.settlement.client.Clients.LedgerBillPayment;
import com.paisamitra.settlement.client.Clients.LedgerClient;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.item.file.FlatFileItemReader;
import org.springframework.batch.infrastructure.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * BillerReconJob: for one (biller, business day), compare the biller's end-of-day file with the ledger.
 * <pre>
 *  prepare        clear the previous run's results for this day (OPEN exceptions only: RESOLVED ones are kept)
 *  fetchReport    download the biller's CSV                      (tasklet)
 *  loadLedger     snapshot OUR completed bill payments for the day (tasklet)
 *  match          CSV row → MATCHED | AMOUNT_MISMATCH | MISSING_OURS   (chunk: reader → processor → writer)
 *  missingTheirs  ledger rows the file never mentioned → MISSING_THEIRS (tasklet)
 * </pre>
 * Job parameters: billerCode, billerType, businessDate (yyyy-MM-dd), runId (lets ops rerun the same day).
 */
@Configuration
public class ReconJobConfig {

    public static final String JOB_NAME = "billerReconJob";
    private static final String REPORT_FILE = "reportFile";

    @Bean
    public Job billerReconJob(JobRepository jobs, Step reconPrepareStep, Step reconFetchReportStep,
                              Step reconLoadLedgerStep, Step reconMatchStep, Step reconMissingTheirsStep) {
        return new JobBuilder(JOB_NAME, jobs)
                .start(reconPrepareStep)
                .next(reconFetchReportStep)
                .next(reconLoadLedgerStep)
                .next(reconMatchStep)
                .next(reconMissingTheirsStep)
                .build();
    }

    @Bean
    public Step reconPrepareStep(JobRepository jobs, PlatformTransactionManager tx, JdbcTemplate jdbc) {
        Tasklet prepare = (contribution, chunk) -> {
            Map<String, Object> p = chunk.getStepContext().getJobParameters();
            String biller = (String) p.get("billerCode");
            Date day = Date.valueOf((String) p.get("businessDate"));
            jdbc.update("delete from recon_ledger_snapshot where biller_code = ? and business_date = ?", biller, day);
            jdbc.update("delete from recon_items where biller_code = ? and business_date = ?", biller, day);
            jdbc.update("delete from recon_exceptions where biller_code = ? and business_date = ? and status = 'OPEN'",
                    biller, day);
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("reconPrepare", jobs).tasklet(prepare, tx).build();
    }

    @Bean
    public Step reconFetchReportStep(JobRepository jobs, PlatformTransactionManager tx, BillerReportClient reports) {
        Tasklet fetch = (contribution, chunk) -> {
            Map<String, Object> p = chunk.getStepContext().getJobParameters();
            Path file = reports.downloadDaily((String) p.get("billerType"), LocalDate.parse((String) p.get("businessDate")));
            // Hand the file path to the next steps through the JOB execution context.
            chunk.getStepContext().getStepExecution().getJobExecution().getExecutionContext()
                    .putString(REPORT_FILE, file.toString());
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("reconFetchReport", jobs).tasklet(fetch, tx).build();
    }

    @Bean
    public Step reconLoadLedgerStep(JobRepository jobs, PlatformTransactionManager tx, LedgerClient ledger,
                                    JdbcTemplate jdbc) {
        Tasklet load = (contribution, chunk) -> {
            Map<String, Object> p = chunk.getStepContext().getJobParameters();
            String biller = (String) p.get("billerCode");
            LocalDate day = LocalDate.parse((String) p.get("businessDate"));
            List<LedgerBillPayment> ours = ledger.completedBillPayments(biller, day);
            for (LedgerBillPayment b : ours) {
                jdbc.update("""
                        insert into recon_ledger_snapshot (biller_code, business_date, reference, account_ref, amount_paise)
                        values (?, ?, ?, ?, ?)""", biller, Date.valueOf(day), b.reference(), b.accountRef(), b.amountPaise());
            }
            contribution.incrementWriteCount(ours.size());
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("reconLoadLedger", jobs).tasklet(load, tx).build();
    }

    @Bean
    public Step reconMatchStep(JobRepository jobs, PlatformTransactionManager tx, FlatFileItemReader<ReportRow> reportReader,
                               ItemProcessor<ReportRow, ReconItem> matchProcessor, ItemWriter<ReconItem> reconItemWriter) {
        return new StepBuilder("reconMatch", jobs)
                .<ReportRow, ReconItem>chunk(100, tx)   // 100 rows per transaction: a crash resumes from the last chunk
                .reader(reportReader)
                .processor(matchProcessor)
                .writer(reconItemWriter)
                .build();
    }

    /** Reads the downloaded CSV (path from the job context; @StepScope = created when the step starts). */
    @Bean
    @StepScope
    public FlatFileItemReader<ReportRow> reportReader(@Value("#{jobExecutionContext['" + REPORT_FILE + "']}") String file) {
        return new FlatFileItemReaderBuilder<ReportRow>()
                .name("billerReportReader")
                .resource(new FileSystemResource(file))
                .linesToSkip(1)   // header
                .delimited()
                .names("billerTxnId", "reference", "accountRef", "amountPaise", "status", "paidAt")
                .fieldSetMapper(fs -> new ReportRow(fs.readString("billerTxnId"), fs.readString("reference"),
                        fs.readString("accountRef"), fs.readLong("amountPaise"), fs.readString("status"),
                        fs.readString("paidAt")))
                .build();
    }

    @Bean
    @StepScope
    public ItemProcessor<ReportRow, ReconItem> matchProcessor(JdbcTemplate jdbc,
                                                              @Value("#{jobParameters['billerCode']}") String biller,
                                                              @Value("#{jobParameters['businessDate']}") String day) {
        return row -> {
            List<Long> ours = jdbc.queryForList("""
                    select amount_paise from recon_ledger_snapshot
                    where biller_code = ? and business_date = ? and reference = ?""", Long.class,
                    biller, Date.valueOf(day), row.reference());
            if (ours.isEmpty()) {
                return new ReconItem(row.reference(), row.billerTxnId(), null, row.amountPaise(), ReconResult.MISSING_OURS);
            }
            long our = ours.getFirst();
            ReconResult result = our == row.amountPaise() ? ReconResult.MATCHED : ReconResult.AMOUNT_MISMATCH;
            return new ReconItem(row.reference(), row.billerTxnId(), our, row.amountPaise(), result);
        };
    }

    @Bean
    @StepScope
    public ItemWriter<ReconItem> reconItemWriter(ReconRecorder recorder,
                                                 @Value("#{jobParameters['billerCode']}") String biller,
                                                 @Value("#{jobParameters['businessDate']}") String day) {
        return items -> {
            for (ReconItem item : items) {
                recorder.record(biller, LocalDate.parse(day), item);
            }
        };
    }

    @Bean
    public Step reconMissingTheirsStep(JobRepository jobs, PlatformTransactionManager tx, JdbcTemplate jdbc,
                                       ReconRecorder recorder) {
        Tasklet missing = (contribution, chunk) -> {
            Map<String, Object> p = chunk.getStepContext().getJobParameters();
            String biller = (String) p.get("billerCode");
            LocalDate day = LocalDate.parse((String) p.get("businessDate"));
            jdbc.query("""
                    select reference, amount_paise from recon_ledger_snapshot
                    where biller_code = ? and business_date = ? and not matched""",
                    rs -> {
                        recorder.record(biller, day, new ReconItem(rs.getString(1), null, rs.getLong(2), null,
                                ReconResult.MISSING_THEIRS));
                    }, biller, Date.valueOf(day));
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("reconMissingTheirs", jobs).tasklet(missing, tx).build();
    }

    // ---- types ----

    public record ReportRow(String billerTxnId, String reference, String accountRef, long amountPaise, String status,
                            String paidAt) {
    }

    public enum ReconResult { MATCHED, MISSING_OURS, MISSING_THEIRS, AMOUNT_MISMATCH }

    public record ReconItem(String reference, String billerTxnId, Long ourAmountPaise, Long theirAmountPaise,
                            ReconResult result) {
    }

    /** Writes one recon outcome: the item, the snapshot "seen" flag, and (if not MATCHED) an ops exception. */
    @org.springframework.stereotype.Component
    public static class ReconRecorder {
        private final JdbcTemplate jdbc;

        public ReconRecorder(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        public void record(String biller, LocalDate day, ReconItem item) {
            Date d = Date.valueOf(day);
            jdbc.update("""
                    insert into recon_items (id, biller_code, business_date, reference, biller_txn_id,
                                             our_amount_paise, their_amount_paise, result)
                    values (?, ?, ?, ?, ?, ?, ?, ?) on conflict (biller_code, business_date, reference) do nothing""",
                    UUID.randomUUID(), biller, d, item.reference(), item.billerTxnId(), item.ourAmountPaise(),
                    item.theirAmountPaise(), item.result().name());
            if (item.result() != ReconResult.MISSING_THEIRS) {
                jdbc.update("""
                        update recon_ledger_snapshot set matched = true
                        where biller_code = ? and business_date = ? and reference = ?""", biller, d, item.reference());
            }
            if (item.result() != ReconResult.MATCHED) {
                // ON CONFLICT DO NOTHING: an exception ops already RESOLVED on an earlier run stays resolved.
                jdbc.update("""
                        insert into recon_exceptions (id, biller_code, business_date, reference, type,
                                                      our_amount_paise, their_amount_paise)
                        values (?, ?, ?, ?, ?, ?, ?) on conflict (biller_code, business_date, reference) do nothing""",
                        UUID.randomUUID(), biller, d, item.reference(), item.result().name(), item.ourAmountPaise(),
                        item.theirAmountPaise());
            }
        }
    }
}
