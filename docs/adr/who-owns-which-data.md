# ADR: Who owns which data

- **Status:** proposed, waits for the team's review
- **Date:** 17 December 2026
- **Author:** Thomas William. The plan gave this ADR to Tarek Walid, who reviews it.

## Context

PayLink has 9 modules and one PostgreSQL database with 26 tables. One payment touches several modules in the same request: the wallet holds the money, the payment saves its new state, the event goes into the outbox, and an audit record is written. If one of these is saved without the others, money can be held for a payment that does not exist, or a payment can complete without its SMS and reconciliation ever hearing about it.

The brief also wants each module to have a clear public interface, and Notifications and Reconciliation must be able to become separate services later (see the ADR "How modules communicate"). A module that writes into another module's tables can never be moved out, and a change to a table can break a module that does not own it.

So we must decide where the data lives, and who may read and write which table.

## Options

| | A. One database, each module owns its tables | B. One database, one schema per module | C. One database per module | D. Shared tables, every module writes |
|---|---|---|---|---|
| A payment, its hold, its event and its audit record in one transaction | Yes | Yes, it is still one database | No, it needs a saga across databases | Yes |
| What stops a module from writing another module's table | Package rules and code review | Database permissions | The network | Nothing |
| Migrations | One Flyway folder | One per schema | One per database | One Flyway folder |
| What we must run | One Postgres | One Postgres, with users and grants per module | One database per module | One Postgres |
| A module moves out to its own service | After its reads of other data are replaced by calls or events | Its schema moves with it | It is already separate | Very hard |
| Main risk | A module can still read another table with SQL | A wrong grant stops a module | Money is spread over several databases | Any module can break any data |

## Decision

**Option A.** One PostgreSQL database and one Flyway folder, and every table has exactly one owning module:

- Only the owner has the JPA entity and the repository of its tables, inside its own package.
- Only the owner's code writes to its tables.
- Other modules get the data through the owner's interface in `contract`, or from an event.

| Module | Tables it owns |
|---|---|
| Accounts and Wallet | `customer`, `agent`, `user_account`, `otp_code`, `upgrade_request`, `wallet`, `ledger_entry`, `wallet_restriction`, `cash_deposit` |
| Biller Catalog | `biller`, `biller_service`, `service_input_field` |
| Payment Processing | `payment`, `payment_status_history`, `idempotency_key` |
| Fees and Commissions | `fee_rule`, `promotion` |
| Fraud Checks | `payment_limits` |
| Notifications | `notification`, `notification_template`, `audit_log` |
| Messaging | `payment_event_outbox` |
| Reconciliation | `reconciliation_payment`, `reconciliation_report`, `reconciliation_discrepancy`, `reconciliation_pending` |
| Biller Integration | None. It keeps no data and only talks to the billers |

**How other modules read data they do not own:**

| Data | Owner | Read by | Through |
|---|---|---|---|
| Wallets and balances | Accounts and Wallet | Payment Processing | `WalletLookup` |
| A customer's phone number | Accounts and Wallet | Notifications | `CustomerContacts` |
| Services, limits and input fields | Biller Catalog | Payment Processing, Fees and Commissions | `ServiceCatalog` |
| Which adapter a biller uses | Biller Catalog | Biller Integration | `BillerLookup` |
| Today's payments of a customer | Payment Processing | Fraud Checks | `PaymentHistory` |
| Finished and Unknown payments | Payment Processing | Reconciliation | The payment events through RabbitMQ, kept in its own `reconciliation_payment` and `reconciliation_pending` |

**Shared on purpose:** `audit_log`. Every module writes its own audit records through `AuditLog`, which joins the caller's transaction, so a money movement or admin action is never saved without its record (FR-25). Like `ledger_entry`, the table refuses every update and delete, so nobody can change a record after it was written.

**Two rules for everyone:**

1. Migration files are named with the date and time, like `V20261213_1430__fees.sql`, so two people never pick the same version.
2. A balance changes only in the wallet module, and always together with a ledger entry.

## Why not the others

- **B. A schema per module:** it gives the same single transaction as A, and the database would enforce what A only promises. But it needs a schema, a user and grants for 9 modules, and every migration and test setup changes. It is the natural next step, not something to start in the last week.
- **C. A database per module:** a payment would need a saga across the wallet and payment databases. A crash between the steps could leave money held with no payment, which is exactly what the brief warns about. The ADR "Architecture style" also chose a modular monolith.
- **D. Shared tables:** nobody could change a table safely, and no module could ever move out.

## Consequences

**Good**
- The hold, the payment's state, its event in the outbox and its audit record are saved together or not at all.
- One database to run, migrate and back up.
- Each module can be tested with fakes of the others, because it only knows their interfaces.

**Bad**
- The ownership is a rule we keep in code review. The database itself does not stop a module from reading another module's table.
- One database is one point of failure for every module (see `docs/quality-analysis.md`).

**Known exceptions**
- `DailyReconciliation` reads the `payment` table directly with SQL and locks the row, for a payment that is still Unknown when the settlement file arrives. It changes nothing in that table: it publishes `BillerResultReceived`, and Payment Processing decides the new state. A method in `contract` would remove this direct read.
- Some modules use classes of the wallet module, such as `WalletService`, `Money` and `ErrorCode`, and not only `contract`. That is code, not data, but it ties them to the wallet module.

## Where it is in the code

| Part | Place |
|---|---|
| All migrations | `src/main/resources/db/migration` |
| Entities and repositories | In the package of the owning module |
| Interfaces for reading other modules' data | `contract` |
| The shared audit log | `notifications/AuditLog` |
| Append-only `ledger_entry` and `audit_log` | `V20261210_1600__accounts_and_wallet.sql` |
| The known exception | `reconciliation/DailyReconciliation` |
