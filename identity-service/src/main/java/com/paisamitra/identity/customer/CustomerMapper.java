package com.paisamitra.identity.customer;

import com.paisamitra.identity.customer.CustomerDtos.CustomerResponse;
import com.paisamitra.identity.privacy.Masking;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", imports = Masking.class)
public interface CustomerMapper {

    @Mapping(target = "id", source = "userId")
    @Mapping(target = "fullName", source = "account.fullName")
    @Mapping(target = "phone", source = "account.phone")
    @Mapping(target = "status", source = "account.status")
    @Mapping(target = "createdAt", source = "account.createdAt")
    @Mapping(target = "onboardedByAgentId", source = "onboardedByAgent")
    // Even the full view only ever shows a MASKED Aadhaar: the full number doesn't exist in our system.
    @Mapping(target = "maskedAadhaar", expression = "java(Masking.maskAadhaar(profile.getAadhaarLast4()))")
    CustomerResponse toResponse(CustomerProfile profile);
}
