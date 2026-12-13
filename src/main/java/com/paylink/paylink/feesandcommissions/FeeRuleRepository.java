package com.paylink.paylink.feesandcommissions;

import com.paylink.paylink.contract.BillerCategory;
import org.springframework.data.jpa.repository.JpaRepository;

interface FeeRuleRepository extends JpaRepository<FeeRule, BillerCategory> {
}
