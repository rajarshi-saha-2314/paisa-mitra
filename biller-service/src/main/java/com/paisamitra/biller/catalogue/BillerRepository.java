package com.paisamitra.biller.catalogue;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BillerRepository extends JpaRepository<Biller, String> {

    List<Biller> findByActiveTrueOrderByName();
}
