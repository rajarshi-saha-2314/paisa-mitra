package com.paisamitra.biller.strategy;

import com.paisamitra.common.events.BillerType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The three concrete strategies plus the resolver that picks one by biller type. */
public final class ValidationStrategies {

    private ValidationStrategies() {
    }

    @Component
    public static class Electricity implements BillerValidationStrategy {
        @Override
        public BillerType type() {
            return BillerType.ELECTRICITY;
        }

        @Override
        public void validate(String accountRef) {
            if (accountRef == null || !accountRef.matches("\\d{10,12}")) {
                throw invalid("Electricity consumer number must be 10 to 12 digits");
            }
        }
    }

    @Component
    public static class Dth implements BillerValidationStrategy {
        @Override
        public BillerType type() {
            return BillerType.DTH;
        }

        @Override
        public void validate(String accountRef) {
            if (accountRef == null || !accountRef.matches("\\d{10}")) {
                throw invalid("DTH subscriber ID must be 10 digits");
            }
        }
    }

    @Component
    public static class Recharge implements BillerValidationStrategy {
        @Override
        public BillerType type() {
            return BillerType.RECHARGE;
        }

        @Override
        public void validate(String accountRef) {
            if (accountRef == null || !accountRef.matches("[6-9]\\d{9}")) {
                throw invalid("Mobile number must be a 10-digit Indian mobile number");
            }
        }
    }

    @Component
    public static class Resolver {
        private final Map<BillerType, BillerValidationStrategy> byType = new EnumMap<>(BillerType.class);

        public Resolver(List<BillerValidationStrategy> strategies) {
            strategies.forEach(s -> byType.put(s.type(), s));
            for (BillerType t : BillerType.values()) {
                if (!byType.containsKey(t)) {
                    throw new IllegalStateException("No validation strategy for " + t);
                }
            }
        }

        public void validate(BillerType type, String accountRef) {
            byType.get(type).validate(accountRef);
        }
    }
}
