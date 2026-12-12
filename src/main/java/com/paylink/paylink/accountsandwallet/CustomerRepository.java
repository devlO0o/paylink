package com.paylink.paylink.accountsandwallet;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface CustomerRepository extends JpaRepository<Customer, UUID> {

  boolean existsByPhone(String phone);

  Optional<Customer> findByPhone(String phone);
}
