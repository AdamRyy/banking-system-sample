# 0004. Transfers: one transaction with optimistic locking

Status: Accepted
Date: 2026-11-13

## Context
A transfer changes two balances. Both must change or neither, and concurrent transfers must not overwrite
each other's changes.

## Decision
`TransferService.transfer` is one `@Transactional` unit:
1. Load the source, then the target (404 if either is missing).
2. Debit the source (422 if the limit or the funds are too low), then credit the target.
3. Generate one `transferId` via `TransferIdGenerator` (from the `transfer_id_seq` sequence) and write two
   `TransferHistory` rows via `TransferHistoryService.save`: OUTGOING on the source, INCOMING on the target.
   Both rows share `transfer_id`, and the event uses the same id.

Accounts are saved explicitly via `AccountService.save`; they are managed in the transaction, so JPA still
writes them on commit via dirty checking. `Account` has `@Version`,
so a concurrent change fails the commit with `OptimisticLockingFailureException` → 409 `CONCURRENT_MODIFICATION`.

## Consequences
- A 409 means nothing was committed: both balances and both history rows roll back together. The server
  doesn't retry, so the client may simply resend the transfer.
- Retries are only safe when the client got a response. There's no idempotency key, so resending after a
  timeout (outcome unknown) can execute the transfer twice.
- Accounts must be loaded and changed inside the transaction. `AccountService.getAccount` and `AccountService.save`
  join the caller's transaction instead of starting their own. `save()` on a managed entity doesn't flush
  immediately; the `UPDATE` and `@Version` check happen on commit.
- History rows have no `@Version`. That's enough, because they're only inserted, in the same transaction as
  the version-checked balance updates.
- No row locks are held while the transfer runs, so the order of loading (source, then target) can't cause
  deadlocks; it only decides which 404 is reported first. The price is that heavy contention on one account
  shows up as many 409s instead of waiting.
