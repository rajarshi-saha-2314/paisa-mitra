package com.paisamitra.identity.customer;

import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.customer.CustomerDtos.BiometricKycRequest;
import com.paisamitra.identity.customer.CustomerDtos.CustomerResponse;
import com.paisamitra.identity.customer.CustomerDtos.CustomerView;
import com.paisamitra.identity.customer.CustomerDtos.MaskedCustomerResponse;
import com.paisamitra.identity.customer.CustomerDtos.OnboardCustomerRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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

@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @PostMapping
    @PreAuthorize("hasRole('AGENT')")
    public ResponseEntity<CustomerResponse> onboard(@AuthenticationPrincipal Jwt jwt,
                                                    @Valid @RequestBody OnboardCustomerRequest request) {
        CustomerResponse customer = customerService.onboard(userId(jwt), request);
        return ResponseEntity.created(URI.create("/api/v1/customers/" + customer.id())).body(customer);
    }

    @GetMapping(params = "phone")
    @PreAuthorize("hasAnyRole('AGENT', 'OPS', 'ADMIN')")
    public MaskedCustomerResponse lookup(@AuthenticationPrincipal Jwt jwt,
                                         @RequestParam @Pattern(regexp = "^\\+91[6-9][0-9]{9}$",
                                                 message = "must be a valid Indian mobile number (+91XXXXXXXXXX)")
                                         String phone) {
        return customerService.lookupByPhone(userId(jwt), phone);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('AGENT', 'OPS', 'ADMIN') or #id.toString() == authentication.name")
    public CustomerView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return customerService.get(id, userId(jwt), Role.valueOf(jwt.getClaimAsString(JwtClaims.ROLE)));
    }

    @PostMapping("/{id}/kyc/biometric")
    @PreAuthorize("hasRole('AGENT')")
    public CustomerResponse upgradeKyc(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                       @Valid @RequestBody BiometricKycRequest request) {
        return customerService.upgradeWithBiometric(userId(jwt), id, request);
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
