
package com.paylink.paylink.reconciliation;

import com.paylink.paylink.reconciliation.ReconciliationDiscrepancy.Kind;
import com.paylink.paylink.reconciliation.ReconciliationDiscrepancy.Priority;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/** Compares payment snapshots without directly changing payment states or wallet balances. */
final class ReconciliationService {

  ReconciliationReport compare(LocalDate day, List<SettlementEntry> paylink,
      List<SettlementEntry> biller) {
    Objects.requireNonNull(day);
    Map<String, SettlementEntry> local = index(paylink);
    Map<String, SettlementEntry> remote = index(biller);
    TreeSet<String> references = new TreeSet<>(local.keySet());
    references.addAll(remote.keySet());
    List<ReconciliationDiscrepancy> differences = new ArrayList<>();
    int matched = 0;
    for (String reference : references) {
      int before = differences.size();
      compareEntry(reference, local.get(reference), remote.get(reference), differences);
      if (before == differences.size()) {
        matched++;
      }
    }
    return new ReconciliationReport(UUID.randomUUID(), day, matched, local.size(), remote.size(),
        differences);
  }

  private static Map<String, SettlementEntry> index(List<SettlementEntry> entries) {
    Map<String, SettlementEntry> result = new TreeMap<>();
    for (SettlementEntry entry : entries) {
      if (result.putIfAbsent(entry.reference(), entry) != null) {
        throw new IllegalArgumentException("duplicate settlement reference");
      }
    }
    return result;
  }

  private static void compareEntry(String reference, SettlementEntry local,
      SettlementEntry remote, List<ReconciliationDiscrepancy> differences) {
    if (local == null) {
      add(reference, Kind.MISSING_IN_PAYLINK, Priority.HIGH, local, remote, differences);
    } else if (local.status() == SettlementEntry.Status.UNKNOWN) {
      add(reference, Kind.UNRESOLVED_PAYMENT, Priority.HIGH, local, remote, differences);
      if (remote != null) {
        compareService(reference, local, remote, differences);
        compareAmount(reference, local, remote, differences);
      }
    } else if (remote == null) {
      add(reference, Kind.MISSING_IN_BILLER, Priority.NORMAL, local, remote, differences);
    } else {
      compareService(reference, local, remote, differences);
      if (local.status() != remote.status()) {
        add(reference, Kind.STATUS_MISMATCH, Priority.HIGH, local, remote, differences);
      }
      compareAmount(reference, local, remote, differences);
    }
  }

  private static void compareService(String reference, SettlementEntry local,
      SettlementEntry remote, List<ReconciliationDiscrepancy> differences) {
    if (!local.serviceId().equals(remote.serviceId())) {
      add(reference, Kind.SERVICE_MISMATCH, Priority.HIGH, local, remote, differences);
    }
  }

  private static void compareAmount(String reference, SettlementEntry local,
      SettlementEntry remote, List<ReconciliationDiscrepancy> differences) {
    if (local.billAmount().compareTo(remote.billAmount()) != 0) {
      add(reference, Kind.AMOUNT_MISMATCH, Priority.HIGH, local, remote, differences);
    }
  }

  private static void add(String reference, Kind kind, Priority priority, SettlementEntry local,
      SettlementEntry remote, List<ReconciliationDiscrepancy> differences) {
    differences.add(new ReconciliationDiscrepancy(UUID.randomUUID(), reference, kind, priority,
        local, remote));
  }
}
