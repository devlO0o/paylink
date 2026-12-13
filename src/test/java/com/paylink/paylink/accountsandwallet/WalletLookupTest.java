package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.contract.WalletLookup;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The wallet ids the payment core asks for. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WalletLookupTest {

  @Autowired
  private WalletLookup lookup;

  @Autowired
  private WalletService wallets;

  @Test
  void findsEachKindOfWallet() {
    String unique = UUID.randomUUID().toString().substring(0, 20);
    UUID customer = wallets.createCustomer("Sara", unique).getId();
    UUID agent = wallets.createAgent("Corner Shop", unique).getId();

    assertThat(wallets.getWallet(lookup.customerWallet(customer)).getOwnerId())
        .isEqualTo(customer);
    assertThat(wallets.getWallet(lookup.agentWallet(agent)).getOwnerId()).isEqualTo(agent);
    assertThat(wallets.getWallet(lookup.feeIncomeWallet()).getWalletType())
        .isEqualTo(WalletType.SYSTEM);
  }

  @Test
  void unknownOwnerHasNoWallet() {
    UUID customer = wallets.createCustomer("Omar",
        UUID.randomUUID().toString().substring(0, 20)).getId();

    assertThatThrownBy(() -> lookup.agentWallet(customer)).isInstanceOf(WalletException.class)
        .hasMessage("wallet not found");
    assertThatThrownBy(() -> lookup.customerWallet(UUID.randomUUID()))
        .isInstanceOf(WalletException.class);
  }
}
