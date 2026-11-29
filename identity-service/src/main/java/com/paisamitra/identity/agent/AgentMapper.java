package com.paisamitra.identity.agent;

import com.paisamitra.identity.agent.AgentDtos.AgentResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** MapStruct generates the implementation at compile time: plain getter calls, no reflection at runtime. */
@Mapper(componentModel = "spring")
public interface AgentMapper {

    @Mapping(target = "id", source = "userId")
    @Mapping(target = "fullName", source = "account.fullName")
    @Mapping(target = "phone", source = "account.phone")
    @Mapping(target = "status", source = "account.status")
    @Mapping(target = "createdAt", source = "account.createdAt")
    AgentResponse toResponse(AgentProfile profile);
}
