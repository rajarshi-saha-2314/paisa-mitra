package com.paisamitra.ledger.txn;

import com.paisamitra.ledger.commission.AgentCommissionService;
import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.common.security.Role;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.client.IdentityClient;
import com.paisamitra.ledger.idempotency.Idempotent;
import com.paisamitra.ledger.billpay.BillPayService;
import com.paisamitra.ledger.txn.TxnDtos.BalanceResponse;
import com.paisamitra.ledger.txn.TxnDtos.BillPaymentRequest;
import com.paisamitra.ledger.txn.TxnDtos.CashInRequest;
import com.paisamitra.ledger.txn.TxnDtos.CashOutRequest;
import com.paisamitra.ledger.txn.TxnDtos.ConfirmCashOutRequest;
import com.paisamitra.ledger.txn.TxnDtos.FloatTopUpRequest;
import com.paisamitra.ledger.txn.TxnDtos.PageResponse;
import com.paisamitra.ledger.txn.TxnDtos.TxnDetailResponse;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import com.paisamitra.ledger.txn.TxnDtos.WalletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/** Role rules are enforced at URL level in SecurityConfig (before validation). */
@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {

    private final FloatTopUpService topUps;
    private final CashInService cashIns;
    private final CashOutService cashOuts;
    private final TxnQueryService queries;
    private final AccountService accounts;
    private final IdentityClient identity;
    private final BillPayService billPay;
    private final AgentCommissionService commissions;

    public LedgerController(FloatTopUpService topUps, CashInService cashIns, CashOutService cashOuts,
                            TxnQueryService queries, AccountService accounts, IdentityClient identity,
                            BillPayService billPay, AgentCommissionService commissions) {
        this.billPay = billPay;
        this.commissions = commissions;
        this.topUps = topUps;
        this.cashIns = cashIns;
        this.cashOuts = cashOuts;
        this.queries = queries;
        this.accounts = accounts;
        this.identity = identity;
    }

    @PostMapping("/float-topups")
    @Idempotent
    public ResponseEntity<?> topUp(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FloatTopUpRequest request) {
        return created(topUps.topUp(userId(jwt), request.agentId(), request.amountPaise()));
    }

    @PostMapping("/cash-ins")
    @Idempotent
    public ResponseEntity<?> cashIn(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CashInRequest request) {
        return created(cashIns.cashIn(userId(jwt), request.customerId(), request.amountPaise()));
    }

    @PostMapping("/cash-outs")
    @Idempotent
    public ResponseEntity<?> cashOut(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CashOutRequest request) {
        TxnResponse txn = cashOuts.initiate(userId(jwt), request.customerId(), request.amountPaise());
        return ResponseEntity.status(HttpStatus.ACCEPTED).location(location(txn)).body(txn);
    }

    @PostMapping("/cash-outs/{reference}/confirm")
    @Idempotent
    public ResponseEntity<?> confirmCashOut(@AuthenticationPrincipal Jwt jwt, @PathVariable String reference,
                                            @Valid @RequestBody ConfirmCashOutRequest request) {
        return ResponseEntity.ok(cashOuts.confirm(userId(jwt), reference, request.otp()));
    }

    @PostMapping("/bill-payments")
    @Idempotent
    public ResponseEntity<?> payBill(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BillPaymentRequest request) {
        TxnResponse txn = billPay.initiate(userId(jwt), request.billerCode(), request.accountRef(),
                request.amountPaise(), request.customerId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).location(location(txn)).body(txn);   // outcome is async
    }

    @GetMapping("/agents/me/float")
    public BalanceResponse myFloat(@AuthenticationPrincipal Jwt jwt) {
        return new BalanceResponse(accounts.displayBalance(AccountType.AGENT_FLOAT, userId(jwt)));
    }

    @GetMapping("/agents/me/commission")
    public AgentCommissionService.CommissionSummary myCommission(@AuthenticationPrincipal Jwt jwt,
                                                                 @RequestParam(defaultValue = "50") int limit) {
        return commissions.forAgent(userId(jwt), limit);
    }

    @GetMapping("/customers/me/wallet")
    public WalletResponse myWallet(@AuthenticationPrincipal Jwt jwt) {
        UUID customerId = userId(jwt);
        return new WalletResponse(accounts.displayBalance(AccountType.CUSTOMER_WALLET, customerId),
                identity.customerKyc(customerId).kycTier());
    }

    @GetMapping("/transactions/{reference}")
    public TxnDetailResponse transaction(@AuthenticationPrincipal Jwt jwt, @PathVariable String reference) {
        return queries.get(reference, userId(jwt), role(jwt));
    }

    @GetMapping("/transactions")
    public PageResponse<TxnResponse> transactions(@AuthenticationPrincipal Jwt jwt,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return queries.list(userId(jwt), role(jwt), page, size);
    }

    private static ResponseEntity<?> created(TxnResponse txn) {
        return ResponseEntity.created(location(txn)).body(txn);
    }

    private static URI location(TxnResponse txn) {
        return URI.create("/api/v1/ledger/transactions/" + txn.reference());
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static Role role(Jwt jwt) {
        return Role.valueOf(jwt.getClaimAsString(JwtClaims.ROLE));
    }
}
