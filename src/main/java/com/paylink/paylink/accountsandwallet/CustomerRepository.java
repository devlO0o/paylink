package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface CustomerRepository extends JpaRepository<Customer, UUID> {

  boolean existsByPhone(String phone);

  Optional<Customer> findByPhone(String phone);

  // PIN checks of one customer run one after another, so parallel guesses are all counted
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from Customer c where c.id = :id")
  Optional<Customer> lockById(UUID id);
}
