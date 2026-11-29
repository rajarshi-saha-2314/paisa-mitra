package com.paisamitra.mockbiller.report;

import com.paisamitra.mockbiller.engine.BillerEngine;
import com.paisamitra.mockbiller.engine.BillerEngine.Outcome;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The biller's end-of-day settlement file: every payment it considers SUCCESSFUL for a business day (Indian time).
 * Real files are never perfect, so mismatches can be injected for reconciliation demos and tests. Injection is
 * DETERMINISTIC (based on a hash of the reference), so re-downloading the same day gives the same file.
 */
@Component
public class DailyReportGenerator {

    public static final String HEADER = "biller_txn_id,reference,account_ref,amount_paise,status,paid_at";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    /**
     * @param dropRate           0..1 share of real payments missing from the file (we'll see MISSING_THEIRS)
     * @param phantomCount       payments the biller reports that we never made (MISSING_OURS)
     * @param amountMismatchRate 0..1 share of rows with the amount off by Rs 1 (AMOUNT_MISMATCH)
     */
    public record ReportConfig(double dropRate, int phantomCount, double amountMismatchRate) {
        public static final ReportConfig CLEAN = new ReportConfig(0, 0, 0);

        public ReportConfig {
            if (dropRate < 0 || dropRate > 1 || amountMismatchRate < 0 || amountMismatchRate > 1 || phantomCount < 0) {
                throw new IllegalArgumentException("rates must be 0..1 and phantomCount >= 0");
            }
        }
    }

    private final BillerEngine engine;
    private final Clock clock;
    private final AtomicReference<ReportConfig> config = new AtomicReference<>(ReportConfig.CLEAN);

    public DailyReportGenerator(BillerEngine engine) {
        this.engine = engine;
        this.clock = Clock.systemUTC();
    }

    public ReportConfig config() {
        return config.get();
    }

    public void configure(ReportConfig newConfig) {
        config.set(newConfig);
    }

    public String csv(String type, LocalDate date) {
        ReportConfig cfg = config.get();
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        engine.all().stream()
                .filter(p -> p.type().equals(type))
                .filter(p -> p.outcome() == Outcome.SUCCESS && !p.visibleAt().isAfter(clock.instant()))
                .filter(p -> p.createdAt().atZone(IST).toLocalDate().equals(date))
                .sorted(Comparator.comparing(BillerEngine.Payment::createdAt))
                .forEach(p -> {
                    if (bucket(p.reference(), "drop") < cfg.dropRate()) {
                        return;   // the biller "lost" this one
                    }
                    long amount = bucket(p.reference(), "amount") < cfg.amountMismatchRate()
                            ? p.amountPaise() + 100 : p.amountPaise();
                    lines.add(String.join(",", p.billerTxnId(), p.reference(), p.accountRef(), Long.toString(amount),
                            "SUCCESS", p.createdAt().toString()));
                });
        String day = date.format(DateTimeFormatter.BASIC_ISO_DATE);
        for (int i = 1; i <= cfg.phantomCount(); i++) {
            lines.add(String.join(",", "MB-PHANTOM-" + i, "PHANTOM-" + day + "-" + i, "0000000000", "9900",
                    "SUCCESS", date.atStartOfDay(IST).plusHours(12).toInstant().toString()));
        }
        return String.join("\n", lines) + "\n";
    }

    /** Stable pseudo-random number in [0,1) per (reference, purpose). */
    private static double bucket(String reference, String salt) {
        return Math.floorMod((reference + "|" + salt).hashCode(), 10_000) / 10_000.0;
    }
}
