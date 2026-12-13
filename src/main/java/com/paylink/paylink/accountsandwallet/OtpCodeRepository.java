package com.paylink.paylink.accountsandwallet;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface OtpCodeRepository extends JpaRepository<OtpCode, UUID> {

  // only the newest code for a phone and purpose counts
  Optional<OtpCode> findFirstByPhoneAndPurposeOrderByCreatedAtDesc(String phone,
      OtpPurpose purpose);
}
