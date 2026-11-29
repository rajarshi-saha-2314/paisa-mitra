package com.paisamitra.identity.customer;

import com.paisamitra.identity.customer.CustomerDtos.CustomerContactResponse;
import com.paisamitra.identity.customer.CustomerDtos.CustomerKycResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Internal lookups for other services (X-Internal-Token; never routed by the gateway). */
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

    /** notification-service: phone + language for SMS receipts (PII never travels inside events). */
    @GetMapping("/internal/v1/customers/{id}/contact")
    public CustomerContactResponse contact(@PathVariable UUID id) {
        return customerService.contact(id);
    }
}
