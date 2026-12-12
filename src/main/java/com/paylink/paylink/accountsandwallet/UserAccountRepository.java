package com.paylink.paylink.accountsandwallet;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

  Optional<UserAccount> findByLogin(String login);

  boolean existsByLogin(String login);

  boolean existsByRole(Role role);
}
