# NetCo Batch Integration Contract

## Overview
NetCo payments are queued for daily CSV batch processing.

## Outbound CSV
Filename: NETCO-YYYY-MM-DD-<uuid>.csv

Header:
batch_id,reference,account_number,amount

The application writes the batch to the configured outbound directory.
Operations must transfer it through the provider-approved channel.

## Inbound CSV
Header:
batch_id,reference,status,provider_reference,reason

Supported statuses:
- COMPLETED: requires provider_reference.
- FAILED: reason is optional.

Partial result files are supported. Payments without a result remain
unresolved and their wallet holds must remain in place.

## Idempotency
Each payment result is recorded independently.
Repeated identical results are ignored.
Conflicting results are rejected.
A batch is complete only when all its payment results are received.

## Important
The filesystem integration does not itself implement SFTP or HTTPS transport.
Confirm NetCo's official transport and CSV specification before production.
