# ADR: Architecture style

- **Status:** proposed, waits for the team's review
- **Date:** 17 December 2026
- **Author:** Thomas Sameh

## Context

PayLink moves customers' money. One payment changes several things that must agree: the payment status, the held money, the ledger and the status history. If one of them is saved and another is not, money is lost or appears from nowhere.

We are three people with about three weeks, and each of us owns different modules. The system also has to change: new billers come, and ElectroCo changes its API. So we need parts that can change alone, without making the money harder to keep correct.

## Options

| | A. Layered monolith | B. Modular monolith | C. Microservices |
|---|---|---|---|
| How the code is split | By technical layer: all controllers, all services, all tables | By business: payments, wallet, fees, billers | By business, each one is its own application |
| Money and status in one transaction | Yes | Yes | No. It needs steps that undo each other when one fails |
| Work in parallel | Hard, everyone edits the same layers | Easy, each person has their own modules | Easy |
| Adding a biller | Usually touches several layers | One adapter and configuration | One adapter and configuration |
| A crash in one part | Can stop everything | Can stop everything | Only that service |
| Scaling one part alone | No | No | Yes |
| What we must run | One app and a database | One app and a database | Many apps, many databases, and the network between them |

## Decision

We use a **modular monolith**: one application and one database, split into modules by business.

1. **Each module is a package** with its own rules, and its own tables when it needs them: `paymentprocessing`, `accountsandwallet`, `billercatalog`, `billerintegration`, `feesandcommissions`, `fraudchecks`, `notifications` and `reconciliation`.
2. **Modules meet in `contract`.** It has only interfaces, events and small data records. For example Payment Processing calls `FeeCalculator`, and does not know which class answers.
3. **What is inside a module is hidden.** In Fees, Fraud Checks, Biller Catalog, Biller Integration and Reconciliation no class is public, so the compiler stops other modules from using them.
4. **Inside a module we use simple layers:** controller, service, repository.
5. **The outside world is behind adapters.** Only `billerintegration` knows how a biller talks. This idea comes from the hexagonal style, and we use it only where the outside really changes.

In Phase 2 we moved Notifications and Reconciliation behind RabbitMQ. They can be late or down, and a payment still completes. How this works is in `how-modules-communicate.md`.

## Why not the others

- **Layered monolith:** it is the simplest to start. But three people would edit the same folders every day, and the code of one business rule would be spread over all the layers.
- **Microservices:** the hold, the status and the ledger would live in different databases. One transaction could not protect them any more, and a network problem between two services would become a money problem. We also have no part that needs to scale alone today.

## Consequences

**Good**
- `PaymentService` saves the status, moves the money and writes the history in **one** transaction. All of it happens, or none.
- We worked in parallel. Payment Processing was built and tested with fakes before the real wallet lookup, fees, fraud checks and billers existed.
- There are no circles between the modules.
- One application to start, test and deploy.

**Bad**
- A serious crash, or memory that runs out, stops all the modules.
- We cannot scale only the payments. We would have to run a second copy of the whole application.
- Every change deploys everything again.

**Known limits**
- The modules share one database, and `payment` has foreign keys to the customer, wallet and agent tables. Splitting them later means removing these first.
- `contract` does not cover everything. Payment Processing and Fraud Checks call `WalletService` directly, and most modules use `WalletException` and `AuditLog` from other modules.
- The retry job and the SMS job are written for one running copy of the application.

**When we would change our mind**

If one part needs much more power than the others, or a separate team takes it over, we would move it to its own service. Notifications is the first candidate, because it already gets its work from a queue. It would need two changes first: the audit log has to move out of it, and it has to get the customer's phone number another way.

## Where it is in the code

| Part | Place |
|---|---|
| Modules | one package each under `src/main/java/com/paylink/paylink` |
| What they share | `contract` |
| One transaction for status, money and history | `PaymentService.changeStatus` |
| Adapters for the billers | `billerintegration` |
| Events to RabbitMQ | `messaging` |
