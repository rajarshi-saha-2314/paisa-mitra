package com.paisamitra.biller.catalogue;

import com.paisamitra.biller.strategy.ValidationStrategies;
import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.events.BillerType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class BillerService {

    private final BillerRepository billers;
    private final ValidationStrategies.Resolver validators;

    public BillerService(BillerRepository billers, ValidationStrategies.Resolver validators) {
        this.billers = billers;
        this.validators = validators;
    }

    public record BillerView(String code, String name, BillerType type, boolean active) {
        static BillerView of(Biller b) {
            return new BillerView(b.getCode(), b.getName(), b.getType(), b.isActive());
        }
    }

    @Transactional(readOnly = true)
    public List<BillerView> activeBillers() {
        return billers.findByActiveTrueOrderByName().stream().map(BillerView::of).toList();
    }

    @Transactional(readOnly = true)
    public BillerView get(String code) {
        return billers.findById(code).filter(Biller::isActive).map(BillerView::of)
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.BILLER_NOT_FOUND, "Unknown biller " + code));
    }

    public void validateAccount(String code, String accountRef) {
        validators.validate(get(code).type(), accountRef);
    }
}
