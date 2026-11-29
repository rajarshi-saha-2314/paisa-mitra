package com.paisamitra.ledger.internalapi;

import com.paisamitra.ledger.internalapi.SettlementPostingService.BillPaymentRow;
import com.paisamitra.ledger.internalapi.SettlementPostingService.CommissionPayable;
import com.paisamitra.ledger.internalapi.SettlementPostingService.PostingResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** For settlement-service only (X-Internal-Token; the gateway denies /internal/**). */
@RestController
@RequestMapping("/internal/v1")
public class InternalLedgerController {

    private final SettlementPostingService service;

    public InternalLedgerController(SettlementPostingService service) {
        this.service = service;
    }

    @GetMapping("/bill-payments")
    public List<BillPaymentRow> billPayments(@RequestParam String billerCode,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.completedBillPayments(billerCode, date);
    }

    /** 201 when posted now, 200 when this settlement already existed (idempotent replay). */
    @PostMapping("/settlements")
    public ResponseEntity<PostingResult> settle(@Valid @RequestBody SettlementRequest request) {
        return respond(service.settle(request.billerCode(), request.businessDate(), request.amountPaise()));
    }

    @GetMapping("/commission-payables")
    public List<CommissionPayable> commissionPayables() {
        return service.commissionPayables();
    }

    @PostMapping("/commission-payouts")
    public ResponseEntity<PostingResult> payout(@Valid @RequestBody PayoutRequest request) {
        return respond(service.payout(request.agentId(), request.period(), request.amountPaise()));
    }

    private static ResponseEntity<PostingResult> respond(PostingResult result) {
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    public record SettlementRequest(@NotBlank String billerCode, @NotNull LocalDate businessDate,
                                    @Positive long amountPaise) {
    }

    public record PayoutRequest(@NotNull UUID agentId,
                                @NotBlank @Pattern(regexp = "\\d{4}-\\d{2}", message = "must be yyyy-MM") String period,
                                @Positive long amountPaise) {
    }
}
