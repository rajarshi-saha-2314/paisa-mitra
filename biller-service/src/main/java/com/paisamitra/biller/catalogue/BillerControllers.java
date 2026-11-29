package com.paisamitra.biller.catalogue;

import com.paisamitra.biller.catalogue.BillerService.BillerView;
import com.paisamitra.biller.payment.BillerPayment;
import com.paisamitra.biller.payment.BillerPaymentRepository;
import com.paisamitra.biller.payment.PaymentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public (via gateway) and internal (ledger-only) endpoints. */
public final class BillerControllers {

    private BillerControllers() {
    }

    @RestController
    public static class PublicBillerController {
        private final BillerService billers;
        private final BillerPaymentRepository payments;

        public PublicBillerController(BillerService billers, BillerPaymentRepository payments) {
            this.billers = billers;
            this.payments = payments;
        }

        /** Catalogue for the agent's bill-pay screen. */
        @GetMapping("/api/v1/billers")
        public List<BillerView> list() {
            return billers.activeBillers();
        }

        /** Ops: payments by status, or the stuck ones (DLQ'd / unresolved 24 h). OPS/ADMIN only (SecurityConfig). */
        @GetMapping("/api/v1/billers/payments")
        public List<PaymentView> payments(@RequestParam(required = false) PaymentStatus status,
                                          @RequestParam(defaultValue = "false") boolean stuck) {
            var page = PageRequest.of(0, 100);
            List<BillerPayment> found = stuck ? payments.findByStuckTrueOrderByCreatedAtDesc(page)
                    : payments.findByStatusOrderByCreatedAtDesc(status == null ? PaymentStatus.UNKNOWN : status, page);
            return found.stream().map(PaymentView::of).toList();
        }
    }

    public record PaymentView(UUID txnId, String reference, String billerCode, long amountPaise, PaymentStatus status,
                              String billerTxnId, String failureReason, int attempts, int pollCount, boolean stuck,
                              Instant nextPollAt, Instant createdAt) {
        static PaymentView of(BillerPayment p) {
            return new PaymentView(p.getTxnId(), p.getReference(), p.getBillerCode(), p.getAmountPaise(), p.getStatus(),
                    p.getBillerTxnId(), p.getFailureReason(), p.getAttempts(), p.getPollCount(), p.isStuck(),
                    p.getNextPollAt(), p.getCreatedAt());
        }
    }

    @RestController
    public static class InternalBillerController {
        private final BillerService billers;

        public InternalBillerController(BillerService billers) {
            this.billers = billers;
        }

        /** settlement-service: which billers to reconcile each night. */
        @GetMapping("/internal/v1/billers")
        public List<BillerView> all() {
            return billers.activeBillers();
        }

        @GetMapping("/internal/v1/billers/{code}")
        public BillerView get(@PathVariable String code) {
            return billers.get(code);
        }

        /** Called by ledger BEFORE blocking funds: catches a mistyped consumer number up front. */
        @PostMapping("/internal/v1/billers/{code}/validate")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void validate(@PathVariable String code, @Valid @RequestBody ValidateRequest request) {
            billers.validateAccount(code, request.accountRef());
        }

        public record ValidateRequest(@NotBlank String accountRef) {
        }
    }
}
