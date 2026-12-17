
package com.paylink.paylink.reconciliation;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Reads the agreed simple CSV format for a single settlement day. */
final class SettlementFileReader {

  private SettlementFileReader() {
  }

  static List<SettlementEntry> read(Reader source) throws IOException {
    BufferedReader reader = new BufferedReader(source);
    if (!"reference,service_id,bill_amount,status".equals(reader.readLine())) {
      throw new IllegalArgumentException("invalid settlement header");
    }

    List<SettlementEntry> entries = new ArrayList<>();
    Set<String> references = new HashSet<>();
    String line;
    int number = 1;

    while ((line = reader.readLine()) != null) {
      number++;
      if (line.isBlank()) {
        continue;
      }

      try {
        String[] fields = line.split(",", -1);

        if (fields.length != 4 || !fields[2].matches("[0-9]+(\\.[0-9]{1,2})?")) {
          throw new IllegalArgumentException("invalid columns or amount");
        }

        SettlementEntry entry = new SettlementEntry(
            fields[0], UUID.fromString(fields[1]),
            new BigDecimal(fields[2]), SettlementEntry.Status.valueOf(fields[3]));

        if (entry.status() == SettlementEntry.Status.UNKNOWN) {
          throw new IllegalArgumentException("settlement status must be final");
        }

        if (!references.add(entry.reference())) {
          throw new IllegalArgumentException("duplicate reference");
        }

        entries.add(entry);

      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("invalid settlement row " + number, e);
      }
    }

    return List.copyOf(entries);
  }
}
