package com.paisamitra.ledger.billpay;

import com.paisamitra.common.events.BillerType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Strategy pattern: agent commission per biller type, in integer paise, always rounded DOWN (never overpay).
 * Approved rates (docs/billpay-design.md section 6).
 */
public interface CommissionRule {

    BillerType type();

    long commissionPaise(long amountPaise);

    /** 0.5% of the bill, at least Rs 2, at most Rs 25. */
    @Component
    class Electricity implements CommissionRule {
        @Override
        public BillerType type() {
            return BillerType.ELECTRICITY;
        }

        @Override
        public long commissionPaise(long amountPaise) {
            long halfPercent = Math.multiplyExact(amountPaise, 5) / 1000;   // integer division = round down
            return Math.min(2_500, Math.max(200, halfPercent));
        }
    }

    /** Flat Rs 5. */
    @Component
    class Dth implements CommissionRule {
        @Override
        public BillerType type() {
            return BillerType.DTH;
        }

        @Override
        public long commissionPaise(long amountPaise) {
            return 500;
        }
    }

    /** 2% of the recharge, at most Rs 20. */
    @Component
    class Recharge implements CommissionRule {
        @Override
        public BillerType type() {
            return BillerType.RECHARGE;
        }

        @Override
        public long commissionPaise(long amountPaise) {
            return Math.min(2_000, Math.multiplyExact(amountPaise, 2) / 100);
        }
    }

    /** Resolver: every biller type must have exactly one rule (checked at startup). */
    @Component
    class Rules {
        private final Map<BillerType, CommissionRule> byType = new EnumMap<>(BillerType.class);

        public Rules(List<CommissionRule> rules) {
            rules.forEach(r -> {
                if (byType.put(r.type(), r) != null) {
                    throw new IllegalStateException("Two commission rules for " + r.type());
                }
            });
            for (BillerType t : BillerType.values()) {
                if (!byType.containsKey(t)) {
                    throw new IllegalStateException("No commission rule for " + t);
                }
            }
        }

        public long commissionPaise(BillerType type, long amountPaise) {
            return byType.get(type).commissionPaise(amountPaise);
        }
    }
}
