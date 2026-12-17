
# PayLink – Biller Integration

## 1. Overview

PayLink integrates three mandatory billers using a modular adapter-based
architecture. Each biller communicates through its own protocol while
sharing a common payment processing and wallet management workflow.

| Biller | Integration | Supported Operations |
| --- | --- | --- |
| ElectroCo | REST API, HMAC signing | Inquiry, Payment, Status Query |
| AquaCo | SOAP/XML | Inquiry, Payment, Status Query |
| TopUpNet | Asynchronous REST API | Payment, Callback, Status Query |

## 2. Implemented Features

- Biller catalog and dynamic service input validation.
- Configurable biller adapters.
- ElectroCo V1 and V2 integration.
- ElectroCo V2 HMAC-SHA256 request signing.
- Integer piastre amounts for ElectroCo V2.
- AquaCo SOAP/XML integration.
- TopUpNet asynchronous payment processing.
- Signed TopUpNet callbacks.
- Duplicate callback handling.
- Payment reconciliation.
- UNKNOWN payment recovery.
- Wallet fund reservation and settlement.
- Payment fee calculation.
- Idempotent payment requests.
- Extensible biller adapter architecture.

## 3. Docker Compose Environment

The integration environment contains six services:

| Service | Internal Port | Default Host Port |
| --- | --- | --- |
| PayLink Application | 8080 | 8080 |
| PostgreSQL | 5432 | Internal |
| RabbitMQ | 5672 | Internal |
| ElectroCo Mock | 9101 | 9101 |
| AquaCo Mock | 9102 | 9102 |
| TopUpNet Mock | 9103 | 9103 |

The application communicates with the mock billers through the
internal Docker network.

PostgreSQL, RabbitMQ and the application have health checks.

## 4. Environment Variables

The following secrets must be configured before starting the system:

| Variable | Purpose |
| --- | --- |
| PAYLINK_ADMIN_PASSWORD | Administrator password |
| ELECTROCO_SIGNING_SECRET | ElectroCo request signing |
| TOPUPNET_CALLBACK_SECRET | TopUpNet callback authentication |

Optional configuration:

| Variable | Default |
| --- | --- |
| APP_PORT | 8080 |
| ELECTROCO_PORT | 9101 |
| AQUACO_PORT | 9102 |
| TOPUPNET_PORT | 9103 |
| CALLBACK_DELAY_SECONDS | 120 |
| POSTGRES_DB | paylink |
| POSTGRES_USER | paylink |
| POSTGRES_PASSWORD | paylink |

Secrets must not be committed to version control.

The default database credentials are intended for local development
only.

## 5. Running the Integration Environment

From the repository root:

```bash
export PAYLINK_ADMIN_PASSWORD="$(openssl rand -hex 16)"
export ELECTROCO_SIGNING_SECRET="$(openssl rand -hex 32)"
export TOPUPNET_CALLBACK_SECRET="$(openssl rand -hex 32)"

mkdir -p settlements

docker compose config --quiet
docker compose -p paylink-integration up -d --build
docker compose -p paylink-integration ps
```

Optional alternative host ports:

```bash
export APP_PORT=8280
export ELECTROCO_PORT=9211
export AQUACO_PORT=9212
export TOPUPNET_PORT=9213
```

Set alternative ports before starting Docker Compose.

## 6. Health Verification

Using the default host ports:

```bash
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:9101/health
curl -fsS http://localhost:9102/health
curl -fsS http://localhost:9103/health
```

Internal network verification:

```bash
docker compose -p paylink-integration exec -T app \
  curl -fsS http://electroco:9101/health

docker compose -p paylink-integration exec -T app \
  curl -fsS http://aquaco:9102/health

docker compose -p paylink-integration exec -T app \
  curl -fsS http://topupnet:9103/health
```

## 7. Main API Endpoints

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | /api/auth/csrf | Obtain CSRF token |
| POST | /api/customers/register/otp | Request registration OTP |
| POST | /api/customers/register | Register customer |
| POST | /api/auth/login | Authenticate customer |
| GET | /api/customers/me | Read customer profile |
| POST | /api/customers/me/pin/otp | Request PIN OTP |
| PUT | /api/customers/me/pin | Set customer PIN |
| POST | /api/wallets/{walletId}/top-ups | Fund wallet |
| GET | /api/wallets/{walletId}/balance | Check wallet balance |
| POST | /api/bills/inquiry | Retrieve bill amount and fee |
| POST | /api/payments | Submit payment |
| GET | /api/payments/{id} | Retrieve payment status |
| POST | /api/callbacks/topupnet | Receive signed callback |

Customer requests use session authentication and CSRF protection.

Payment requests require an Idempotency-Key header.

## 8. Automated Testing

The full automated test suite was executed using:

```bash
ELECTROCO_LIVE_TEST=true ./mvnw test
```

Recorded results before the final Docker Compose changes:

- Tests run: 414
- Failures: 0
- Errors: 0
- Skipped: 0

The ElectroCo live test requires a running compatible mock and
matching signing credentials.

## 9. End-to-End Integration Testing

Date: December 17, 2026

Environment: GitHub Codespaces and Docker Compose.

All six containers started successfully.

The integration test used a newly registered BASIC customer with
an activated PIN and an initial wallet balance of EGP 1,000.00.

### Test Results

| Test | Result |
| --- | --- |
| Docker build and startup | PASS |
| Application health check | PASS |
| Mock biller health checks | PASS |
| Internal Docker networking | PASS |
| CSRF token generation | PASS |
| Registration OTP | PASS |
| Customer registration | PASS |
| Customer login | PASS |
| Wallet creation | PASS |
| PIN activation | PASS |
| Wallet top-up | PASS |
| ElectroCo inquiry | PASS |
| ElectroCo payment | PASS |
| AquaCo inquiry | PASS |
| AquaCo payment | PASS |
| TopUpNet payment acknowledgment | PASS |
| TopUpNet funds reservation | PASS |
| TopUpNet callback delivery | PASS |
| UNKNOWN payment recovery | PASS |
| Final wallet balance | PASS |

### ElectroCo

- Bill amount: EGP 350.00
- Fee: EGP 2.50
- Total: EGP 352.50
- Inquiry response: HTTP 200
- Payment response: HTTP 200
- Final status: COMPLETED

### AquaCo

- Bill amount: EGP 350.00
- Fee: EGP 2.50
- Total: EGP 352.50
- Inquiry response: HTTP 200
- Payment response: HTTP 200
- Final status: COMPLETED

### TopUpNet

- Payment amount: EGP 100.00
- Fee: EGP 1.50
- Total: EGP 101.50
- Initial response: HTTP 202
- Initial status: SENT_TO_BILLER
- Intermediate status: UNKNOWN
- Callback response: HTTP 204
- Final status: COMPLETED

The payment remained financially reserved while its final outcome
was unknown. The signed callback successfully completed the payment
and settled the reserved funds.

## 10. Wallet Verification

All amounts are in EGP.

| Operation | Available | Held | Total |
| --- | ---: | ---: | ---: |
| Initial top-up | 1000.00 | 0.00 | 1000.00 |
| ElectroCo completed | 647.50 | 0.00 | 647.50 |
| AquaCo completed | 295.00 | 0.00 | 295.00 |
| TopUpNet pending | 193.50 | 101.50 | 295.00 |
| TopUpNet completed | 193.50 | 0.00 | 193.50 |

Financial calculation:

- Initial balance: EGP 1,000.00
- Total biller payments: EGP 800.00
- Total fees: EGP 6.50
- Total deducted: EGP 806.50
- Final available balance: EGP 193.50
- Final held balance: EGP 0.00

The observed final wallet balance matched the expected amount.

The intermediate ElectroCo-only balance is calculated from the
successful payment response. The subsequent balances were verified
through the wallet API.

## 11. Reconciliation Configuration

The settlement directory is mounted at:

```text
/app/settlements
```

The host directory is mounted as read-only.

The reconciliation timezone is configured as Africa/Cairo.

## 12. Stopping the Environment

```bash
docker compose -p paylink-integration down
```

The PostgreSQL named volume is preserved.

Do not remove volumes unless the development database is intentionally
being reset.

## 13. Conclusion

The successful end-to-end payment flows for all three mandatory
billers were verified in the integrated Docker Compose environment.

The integration supports synchronous payments, asynchronous payments,
signed callbacks, wallet reservations and final financial settlement.

This verification uses local mock billers and does not constitute
production certification or verification of every project requirement.

Team review and pull request approval remain required before merging.
