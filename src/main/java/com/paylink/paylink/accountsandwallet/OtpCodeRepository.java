package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface OtpCodeRepository extends JpaRepository<OtpCode, UUID> {

  // only the newest code for a phone and purpose counts
  Optional<OtpCode> findFirstByPhoneAndPurposeOrderByCreatedAtDesc(String phone,
      OtpPurpose purpose);

  // tries of one code are counted one after another, so parallel guesses are all counted
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from OtpCode o where o.id = :id")
  Optional<OtpCode> lockById(UUID id);
}
