package com.paisamitra.ledger.txn;

import com.paisamitra.ledger.limits.KycTier;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request/response bodies for /api/v1/ledger. All amounts are paise. */
public final class TxnDtos {

    /** Rs 10,00,000: a sanity cap far above every KYC limit, so absurd values fail validation, not arithmetic. */
    static final long MAX_AMOUNT_PAISE = 100_000_000L;

    private TxnDtos() {
    }

    public record FloatTopUpRequest(@NotNull UUID agentId, @Positive @Max(MAX_AMOUNT_PAISE) long amountPaise) {
    }

    public record CashInRequest(@NotNull UUID customerId, @Positive @Max(MAX_AMOUNT_PAISE) long amountPaise) {
    }

    public record CashOutRequest(@NotNull UUID customerId, @Positive @Max(MAX_AMOUNT_PAISE) long amountPaise) {
    }

    public record ConfirmCashOutRequest(@NotBlank @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String otp) {
        @Override
        public String toString() {
            return "ConfirmCashOutRequest[otp=******]";
        }
    }

    /** Bill pay for a customer at the counter; customerId is optional (walk-in payers needn't be registered). */
    public record BillPaymentRequest(@NotBlank @Size(max = 32) String billerCode,
                                     @NotBlank @Size(max = 32) @Pattern(regexp = "[A-Za-z0-9]+") String accountRef,
                                     @Positive @Max(MAX_AMOUNT_PAISE) long amountPaise,
                                     UUID customerId) {
    }

    /** billerCode/accountRef are null for non-bill-pay transactions. */
    public record TxnResponse(String reference, TxnType type, TxnState state, long amountPaise, UUID agentId,
                              UUID customerId, String billerCode, String accountRef, Instant createdAt,
                              Instant updatedAt) {
        public static TxnResponse of(Transaction t) {
            return new TxnResponse(t.getReference(), t.getType(), t.getState(), t.getAmountPaise(), t.getAgentId(),
                    t.getCustomerId(), t.getBillerCode(), t.getAccountRef(), t.getCreatedAt(), t.getUpdatedAt());
        }
    }

    public record StateChange(TxnState from, TxnState to, String reason, Instant at) {
    }

    public record TxnDetailResponse(TxnResponse transaction, List<StateChange> history) {
    }

    public record BalanceResponse(long balancePaise) {
    }

    public record WalletResponse(long balancePaise, KycTier kycTier) {
    }

    public record PageResponse<T>(List<T> items, int page, int size, long totalItems) {
    }
}
