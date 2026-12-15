package com.paylink.paylink.billercatalog;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface BillerRepository extends JpaRepository<Biller, UUID> {

  boolean existsByCode(String code);

  List<Biller> findAllByOrderByName();
}
