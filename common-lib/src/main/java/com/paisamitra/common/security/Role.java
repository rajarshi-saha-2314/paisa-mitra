package com.paisamitra.common.security;

/** Every PaisaMitra user has exactly one role; it travels in the JWT {@code role} claim. */
public enum Role {
    /** Banking agent (kirana / recharge shop owner) operating the counter. */
    AGENT,
    /** End customer using the mobile app. */
    CUSTOMER,
    /** Operations staff: reconciliation, stuck payments, alerts. */
    OPS,
    /** Platform administrator: onboards agents. */
    ADMIN
}
