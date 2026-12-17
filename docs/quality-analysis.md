# Quality analysis of our architecture

- **Date:** 17 December 2026
- **Author:** Thomas Sameh

We chose a modular monolith with events through RabbitMQ (see `docs/adr`). This page checks what that choice means for performance, availability and modifiability. Where we have a number, it was measured. Where we only calculated or did not test, we say so.

| Quality | How good is it today? | Weakest point |
|---|---|---|
| Performance | **90 payments per second** on our laptop. The target is 100 | The fee wallet, every payment locks it |
| Availability | A payment survives a slow biller, a broken SMS provider and a stopped RabbitMQ | One app and one database |
| Modifiability | The strongest one, we have proof from Git | Some modules still use classes of the wallet module |

## Performance

We ran a load test on our laptop, with the app, the database, the mock biller and the test script on the same machine, and 1,500 logged-in customers.

| Test | Failed | Completed per second | Time for one payment (half / 95%) |
|---|---|---|---|
| One at a time | 0 of 100 | 8 | 0.11 s / 0.17 s |
| 40 at the same time | 0 of 4,000 | 102 | 0.36 s / 0.70 s |
| 100 per second for 1 minute | 0 of 6,000 | 90 | 5.1 s / 7.3 s |

**We do not reach the target of 100 per second.** The 102 is real, but that run took only 39 seconds. When more payments come than we can handle, they wait in a queue, so they get slow but they do not fail. In the whole test of 14,100 payments nobody was charged twice, no balance was negative, and every wallet matched its ledger.

**What limits it:** every payment adds its fee to one shared wallet, and it locks that row to do it, so the payments finish one after another. The laptop was also almost full (91% CPU), because the load test runs on it too. The next step is to add the fees in groups. That changes how we record money, so we did not do it just before the deadline.

**What the tests found:** the first run completed 52 payments per second, and about 1 in 4 of the simultaneous payments got an error. Each payment read the shared fee wallet first and locked it after, so another payment could change it in between. The money was still right, because the retry completed these payments later. Our 352 tests had not seen it, because they used a fake wallet. After the fix it was 78 with no errors. Then the PIN check was the limit: BCrypt is slow on purpose, and the check kept one of the 10 database connections while it ran. Now it runs without a connection, and we have 30 of them. Both fixes have their own tests.

**What helps:** the modules call each other inside one application, so there is no network between the steps. No database connection is held while we wait for the biller, and SMS and reconciliation run after the payment.

## Availability

| What fails | What happens | How we know |
|---|---|---|
| The biller is slow | After 10.0 seconds the payment is `UNKNOWN` and the money stays held. The retry completed it 60 seconds later, charged once | Tried in Docker |
| One biller is slow, and the customer pays another one | The other payment completed in 2 seconds | Tried in Docker, with one slow payment |
| The biller refuses | The money is back at once | Tried in Docker |
| The SMS provider is down | The payment completes. The SMS is tried 3 more times, then marked undelivered | Automated test |
| RabbitMQ is down | Payments go on, the events wait in the outbox table | Automated test, and tried in Docker |
| The app stops during the biller call | After a restart the payment becomes `UNKNOWN` and is asked about again | From the design, we did not try it |
| The app or the database is down | Everything stops | This is the price of one application |

**Known gaps**
- If the app stops after the money is held and before the biller is called, the payment stays there and a person has to fix it.
- Many slow payments at the same moment can use all the request threads. There are 200 and a slow payment keeps one for 10 seconds, so by our calculation about 20 slow payments a second are enough. Then payments to the other billers wait too. A limit for each biller would fix it.

## Modifiability

We looked at three big changes in Git and counted the files they touched:

| Change | Modules that changed | Files in Payment Processing |
|---|---|---|
| ElectroCo connected for real (pull request 22) | Biller Integration 5, `contract` 2, Biller Catalog 1, one error code in the wallet module | **0** |
| Notifications and Reconciliation moved to RabbitMQ (pull request 15) | Notifications 9, the new `messaging` 5, Reconciliation 3, `contract` 2 | **0** |
| ElectroCo API version 2 (commits `f1ed504` and `ab8977e`) | Biller Integration 1, and one setting | **0** |

The payment code did not change in any of them, because it knows only the interfaces and events in `contract`. The tests protect the next change too: 429 tests run on every push, and the build fails under 70% line coverage.

**What makes changes harder.** Payment Processing and Fraud Checks call `WalletService` directly. The shared error codes live in the wallet module, so a new error in any module changes a file there, as the first row shows.

## What we would do next

1. Add the fees to the fee wallet in groups, and measure again.
2. Give each biller its own limit of waiting payments.
3. Add a lock to the retry and SMS jobs, so a second copy of the app can run. That is the way to survive a crash of one copy.
