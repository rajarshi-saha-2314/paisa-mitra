package com.paisamitra.mockbiller.report;

import com.paisamitra.mockbiller.report.DailyReportGenerator.ReportConfig;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
public class ReportController {

    private static final Set<String> TYPES = Set.of("electricity", "dth", "recharge");

    private final DailyReportGenerator reports;

    public ReportController(DailyReportGenerator reports) {
        this.reports = reports;
    }

    /** End-of-day settlement file, fetched by settlement-service's reconciliation job. */
    @GetMapping("/{type}/reports/daily")
    public ResponseEntity<String> daily(@PathVariable String type,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        if (!TYPES.contains(type)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv")).body(reports.csv(type, date));
    }

    @GetMapping("/reports/config")
    public ReportConfig config() {
        return reports.config();
    }

    @PutMapping("/reports/config")
    public ReportConfig configure(@RequestBody ReportConfig config) {
        reports.configure(config);
        return config;
    }
}
