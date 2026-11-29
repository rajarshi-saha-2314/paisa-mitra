package com.paisamitra.settlement.exception;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.settlement.scheduler.JobRunner;
import com.paisamitra.settlement.scheduler.JobRunner.RunResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Ops endpoints (OPS/ADMIN, enforced in SecurityConfig): run jobs on demand, inspect them, work recon exceptions. */
@RestController
@RequestMapping("/api/v1/settlement")
public class SettlementOpsController {

    private final JobRunner runner;
    private final JobRepository jobRepository;
    private final JdbcTemplate jdbc;

    public SettlementOpsController(JobRunner runner, JobRepository jobRepository, JdbcTemplate jdbc) {
        this.runner = runner;
        this.jobRepository = jobRepository;
        this.jdbc = jdbc;
    }

    @PostMapping("/jobs/recon/run")
    public List<RunResult> runRecon(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return runner.reconcile(date);
    }

    @PostMapping("/jobs/settlement/run")
    public RunResult runSettlement(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return runner.settle(date);
    }

    @PostMapping("/jobs/payout/run")
    public RunResult runPayout(@RequestParam String period) {
        return runner.payout(YearMonth.parse(period));
    }

    @GetMapping("/jobs/{executionId}")
    public Map<String, Object> job(@PathVariable long executionId) {
        var e = jobRepository.getJobExecution(executionId);
        if (e == null) {
            throw new PaisaMitraException(ErrorCode.NOT_FOUND, "No such job execution");
        }
        return Map.of("executionId", e.getId(), "job", e.getJobInstance().getJobName(), "status", e.getStatus().name(),
                "exitCode", e.getExitStatus().getExitCode(),
                "steps", e.getStepExecutions().stream().map(s -> Map.of("step", s.getStepName(),
                        "status", s.getStatus().name(), "read", s.getReadCount(), "written", s.getWriteCount())).toList());
    }

    @GetMapping("/recon-exceptions")
    public List<Map<String, Object>> exceptions(@RequestParam(defaultValue = "OPEN") String status,
                                                @RequestParam(required = false)
                                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return jdbc.queryForList("""
                select id, biller_code, business_date, reference, type, our_amount_paise, their_amount_paise, status,
                       resolution_note, created_at, resolved_at
                from recon_exceptions where status = ? and (cast(? as date) is null or business_date = ?)
                order by business_date desc, biller_code, reference limit 500""",
                status, date == null ? null : java.sql.Date.valueOf(date), date == null ? null : java.sql.Date.valueOf(date));
    }

    @PostMapping("/recon-exceptions/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable UUID id, @Valid @RequestBody ResolveRequest request,
                                       @AuthenticationPrincipal Jwt jwt) {
        int updated = jdbc.update("""
                update recon_exceptions set status = 'RESOLVED', resolution_note = ?, resolved_by = ?, resolved_at = now()
                where id = ? and status = 'OPEN'""", request.note(), UUID.fromString(jwt.getSubject()), id);
        if (updated == 0) {
            throw new PaisaMitraException(ErrorCode.NOT_FOUND, "No OPEN exception with that id");
        }
        return Map.of("id", id, "status", "RESOLVED");
    }

    public record ResolveRequest(@NotBlank @Size(max = 500) String note) {
    }
}
