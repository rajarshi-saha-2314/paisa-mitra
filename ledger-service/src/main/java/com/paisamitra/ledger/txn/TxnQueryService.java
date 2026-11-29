package com.paisamitra.ledger.txn;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.ledger.txn.TxnDtos.PageResponse;
import com.paisamitra.ledger.txn.TxnDtos.StateChange;
import com.paisamitra.ledger.txn.TxnDtos.TxnDetailResponse;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class TxnQueryService {

    private final TransactionRepository transactions;

    public TxnQueryService(TransactionRepository transactions) {
        this.transactions = transactions;
    }

    /** Visible to the agent and customer involved, and to OPS/ADMIN. Others get 404 (don't confirm it exists). */
    @Transactional(readOnly = true)
    public TxnDetailResponse get(String reference, UUID callerId, Role role) {
        Transaction t = transactions.findByReference(reference)
                .filter(txn -> role == Role.OPS || role == Role.ADMIN
                        || callerId.equals(txn.getAgentId()) || callerId.equals(txn.getCustomerId()))
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.TXN_NOT_FOUND, "Transaction not found"));
        var history = transactions.historyOf(t.getId()).stream()
                .map(h -> new StateChange(h.getFromState(), h.getToState(), h.getReason(), h.getCreatedAt()))
                .toList();
        return new TxnDetailResponse(TxnResponse.of(t), history);
    }

    @Transactional(readOnly = true)
    public PageResponse<TxnResponse> list(UUID callerId, Role role, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        Page<Transaction> result = switch (role) {
            case AGENT -> transactions.findByAgentIdOrderByCreatedAtDesc(callerId, pageable);
            case CUSTOMER -> transactions.findByCustomerIdOrderByCreatedAtDesc(callerId, pageable);
            case OPS, ADMIN -> transactions.findAllByOrderByCreatedAtDesc(pageable);
        };
        return new PageResponse<>(result.map(TxnResponse::of).getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements());
    }
}
