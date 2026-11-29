package com.paisamitra.biller.catalogue;

import com.paisamitra.common.events.BillerType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "billers")
public class Biller {

    @Id
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BillerType type;

    @Column(nullable = false)
    private boolean active;

    protected Biller() {
    }

    public Biller(String code, String name, BillerType type, boolean active) {
        this.code = code;
        this.name = name;
        this.type = type;
        this.active = active;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public BillerType getType() {
        return type;
    }

    public boolean isActive() {
        return active;
    }
}
