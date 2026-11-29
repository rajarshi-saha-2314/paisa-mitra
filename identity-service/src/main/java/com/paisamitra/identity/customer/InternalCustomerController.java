package com.paisamitra.identity.customer;

import com.paisamitra.identity.customer.CustomerDtos.CustomerKycResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** KYC tier lookup for ledger-service's limit checks (X-Internal-Token; never routed by the gateway). */
@RestController
public class InternalCustomerController {

    private final CustomerService customerService;

    public InternalCustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping("/internal/v1/customers/{id}/kyc")
    public CustomerKycResponse kyc(@PathVariable UUID id) {
        return customerService.kycStatus(id);
    }
}
