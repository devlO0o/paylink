# ElectroCo API v2 — Change Request

## 1. Objective
Adapt PayLink to the revised ElectroCo REST/JSON protocol while keeping the internal payment and wallet contracts unchanged. This change addresses NFR-11 (modifiability and extensibility).

## 2. Protocol changes

| Aspect | V1 | V2 |
|---|---|---|
| Payment reference | `reference` | `payment_ref` |
| Meter identifier | `meterNumber` | `meter_id` |
| Payment amount | `amount` (EGP) | `amount_piasters` (integer) |
| Receipt | `receipt` | `receipt_id` |
| Outstanding amount | `amountDue` (EGP) | `amount_due_piasters` (integer) |
| Request authentication | No request signature | HMAC-SHA256 |

The exact field names and signing scheme are project-defined mock contract choices, not externally specified provider requirements.

## 3. Implementation

- Convert outbound amounts using `BigDecimal.movePointRight(2).longValueExact()`; convert inbound inquiry amounts back to EGP using `BigDecimal.valueOf(value, 2)`.
- Example: EGP 350.00 becomes 35000 piasters on the wire and remains EGP 350.00 internally.
- Sign payment, inquiry and query requests with HMAC-SHA256 over UTF-8 `METHOD + LF + raw request target + LF`, followed by the actual body bytes. Encode the digest in hexadecimal and send it in `X-ElectroCo-Signature`.
- Supply the shared secret via `ELECTROCO_SIGNING_SECRET`; do not commit credentials. Missing signing configuration or ambiguous payment responses must not be treated as successful payments.
- Preserve the adapter interface, internal meter field, routing key and payment result contract. Recognized HTTP 422 refusal codes are mapped to definitive refusals; unclear results remain TIMEOUT.

## 4. Change impact

| File | Purpose |
|---|---|
| `src/main/java/com/paylink/paylink/billerintegration/ElectroCoAdapter.java` | Translate V2 fields, amounts and signatures |
| `src/main/resources/application.properties` | Environment-backed signing configuration |
| `mock-billers/electroco/ElectroCoMock.java` | Simulate the V2 provider and verify signatures |
| `src/test/java/com/paylink/paylink/billerintegration/ElectroCoAdapterTest.java` | V2 contract and regression tests |
| `src/test/java/com/paylink/paylink/billerintegration/ElectroCoV2LiveTest.java` | Opt-in live Docker integration test |

The implementation does not require changes to Accounts/Wallet, Payment Processing, Fees, the adapter factory, routing gateway, or other biller adapters. The mock and test changes support verification of the isolated adapter/configuration change. V1 is preserved in the parent branch and Git history; simultaneous V1/V2 runtime support is not claimed.

## 5. Verification evidence

| Verification | Observed result |
|---|---|
| ElectroCoAdapterTest | 15 passed, no failures or errors |
| Full Maven regression suite before live test was added | 399 passed, 0 failures, 0 errors, 0 skipped |
| V2 Docker image build | Successful |
| Mock health endpoint | HTTP 200 |
| Unsigned bill inquiry | HTTP 401 |
| Correctly signed bill inquiry | HTTP 200; `amount_due_piasters: 35000` |
| Opt-in live adapter test | 1 passed, 0 failures, 0 errors, 0 skipped |

The live test covers signed inquiry, payment and payment query with receipt consistency against the running Docker mock. It does not exercise the full wallet/payment API lifecycle. The 399 regression tests and one live test were run separately. The live test is intentionally skipped in ordinary CI unless enabled.

Implementation commit: `f1ed504`. Live test commit: `ab8977e`.

## 6. Reproduction

Run the regression suite with `./mvnw test`. For the isolated live test, use a local test secret shared by the adapter and the mock:

```bash
docker build -t paylink-electroco-v2 ./mock-billers/electroco
export ELECTROCO_SIGNING_SECRET="$(openssl rand -hex 32)"
docker run -d --name paylink-electroco-v2 \
  -p 127.0.0.1:9111:9101 -e ELECTROCO_SIGNING_SECRET paylink-electroco-v2
ELECTROCO_LIVE_TEST=true ./mvnw -Dtest=ElectroCoV2LiveTest test
```

Use a free container name and port, or reuse the already-running test container with its matching secret. Do not regenerate the shell secret alone while reusing a container configured with an older secret.

For change isolation, run `git diff --name-status feature/hc08...feature/electroco-v2` and inspect the listed files before merging.

## 7. Remaining review and deployment considerations

- Confirm the mock protocol choices with the team.
- Coordinate Docker Compose secret injection for both PayLink and ElectroCo, and verify the deployed service URL. The local test port 9111 is temporary.
- The signing contract does not establish replay prevention by itself; production authentication and transport security would require separate agreement.
- Full wallet/API end-to-end verification, final CI and team review remain pending.
