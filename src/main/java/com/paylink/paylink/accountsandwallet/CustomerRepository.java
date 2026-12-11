package com.paylink.paylink.accountsandwallet;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface CustomerRepository extends JpaRepository<Customer, UUID> {

  boolean existsByPhone(String phone);
}
