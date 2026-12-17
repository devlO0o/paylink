# NetCo Integration

تمت إضافة تكامل NetCo لمعالجة مدفوعات الإنترنت بنظام الدفعات اليومية.

## الملفات
- NetCoAdapter.java
- NetCoBatchJob.java
- NetCoBatchSettings.java
- Database migrations for NetCo batch processing.
- NETCO_BATCH_CONTRACT.md

## Configuration
The integration uses the following properties:

paylink.billers.netco.outbound-directory
paylink.billers.netco.inbound-directory
paylink.billers.netco.export-cron
paylink.billers.netco.result-cron

## Directories
- netco/outbound: generated payment batches.
- netco/inbound: provider result files.

## Payment handling
Payments remain unresolved until a provider result is received.
Successful results confirm payments.
Failed results release the wallet hold.
Repeated results must not cause duplicate financial operations.

## Production requirement
The current implementation provides filesystem-based CSV exchange.
Official NetCo transport credentials and file specifications must be
confirmed before production deployment.
